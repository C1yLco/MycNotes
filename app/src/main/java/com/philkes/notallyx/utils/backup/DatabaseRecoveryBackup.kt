package com.philkes.notallyx.utils.backup

import android.content.ContextWrapper
import android.net.Uri
import android.system.Os
import androidx.core.net.toUri
import com.philkes.notallyx.data.BackupOpenHelperFactory
import com.philkes.notallyx.data.DatabaseReplacementFiles
import com.philkes.notallyx.data.NotallyDatabase
import com.philkes.notallyx.data.copyAndSync
import com.philkes.notallyx.data.syncDirectory
import com.philkes.notallyx.data.verifyContents
import com.philkes.notallyx.presentation.viewmodel.preference.NotallyXPreferences
import com.philkes.notallyx.utils.SUBFOLDER_AUDIOS
import com.philkes.notallyx.utils.SUBFOLDER_FILES
import com.philkes.notallyx.utils.SUBFOLDER_IMAGES
import com.philkes.notallyx.utils.getCurrentAudioDirectory
import com.philkes.notallyx.utils.getCurrentFilesDirectory
import com.philkes.notallyx.utils.getCurrentImagesDirectory
import com.philkes.notallyx.utils.getDocumentFolder
import com.philkes.notallyx.utils.security.convertDatabaseFile
import com.philkes.notallyx.utils.security.isEncryptedDatabase
import java.io.File
import java.util.UUID
import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.exception.ZipException

internal fun ContextWrapper.latestRecoveryBackup(): Uri? {
    val path = NotallyXPreferences.getInstance(this).backupsFolder.value
    if (path == NotallyXPreferences.EMPTY_PATH) return null
    return getDocumentFolder(path.toUri())
        ?.listFiles()
        ?.filter { file ->
            val name = file.name.orEmpty()
            file.isFile &&
                file.length() > 0 &&
                name.endsWith(".zip") &&
                (name == "$ON_SAVE_BACKUP_FILE.zip" ||
                    name == "$ON_SAVE_BACKUP_PREVIOUS_FILE.zip" ||
                    name.startsWith(PERIODIC_BACKUP_FILE_PREFIX))
        }
        ?.maxWithOrNull(compareBy({ it.lastModified() }, { it.name.orEmpty() }))
        ?.uri
}

internal fun ContextWrapper.restoreRecoveryBackup(uri: Uri, password: String?) {
    NotallyDatabase.withStartupBlocked {
        check(NotallyDatabase.instance.value == null) { "Database is already open" }
        val files = DatabaseReplacementFiles(this, NotallyDatabase.getCurrentDatabaseFile(this))
        val work = File(cacheDir, "database-recovery-" + UUID.randomUUID()).apply { check(mkdir()) }
        try {
            val archive = File(work, "backup.zip")
            requireNotNull(contentResolver.openInputStream(uri)).use { input ->
                archive.outputStream().use { input.copyTo(it) }
            }
            val zip = ZipFile(archive)
            if (zip.isEncrypted) {
                val savedPassword =
                    password
                        ?: runCatching {
                            NotallyXPreferences.getInstance(this).backupPassword.value
                        }
                            .getOrNull()
                if (savedPassword.isNullOrEmpty()) {
                    throw ZipException("Backup password required", ZipException.Type.WRONG_PASSWORD)
                }
                val chars = savedPassword.toCharArray()
                try {
                    zip.setPassword(chars)
                    stageRecoveryDatabase(zip, work, files)
                } finally {
                    chars.fill('\u0000')
                }
            } else {
                stageRecoveryDatabase(zip, work, files)
            }
            files.replaceFromBackup()
        } finally {
            work.deleteRecursively()
        }
    }
}

private fun ContextWrapper.stageRecoveryDatabase(
    zip: ZipFile,
    work: File,
    files: DatabaseReplacementFiles,
) {
    val name = NotallyDatabase.DATABASE_NAME
    zip.extractFile(name, work.path, name)
    val extracted = File(work, name)
    val usable =
        if (extracted.isEncryptedDatabase(this)) {
            val key =
                requireNotNull(
                    NotallyXPreferences.getInstance(this)
                        .fallbackDatabaseEncryptionKey
                        .getFreshValue()
                ) {
                    "Legacy backup key unavailable"
                }
            try {
                File(work, "decrypted").also {
                    convertDatabaseFile(extracted, it, key, encrypt = false)
                }
            } finally {
                key.fill(0)
            }
        } else {
            extracted
        }
    check(usable.isFile && usable.length() > 0) { "Backup database is empty" }
    // Apply Room migrations and validate the schema before touching the live files.
    val database =
        NotallyDatabase.builderForPath(this, usable.path)
            .openHelperFactory(BackupOpenHelperFactory(this))
            .build()
    try {
        database.openHelper.writableDatabase.verifyContents()
        database.checkpointForReplacement()
    } finally {
        database.close()
    }

    restoreRecoveryAttachments(zip, usable)
    files.preserve()
    val temporary = files.restoreTemp
    try {
        usable.copyAndSync(temporary)
        Os.rename(temporary.path, files.restoreStage.path)
        syncDirectory(files.restoreStage.parentFile!!)
    } finally {
        temporary.delete()
    }
}

private fun ContextWrapper.restoreRecoveryAttachments(zip: ZipFile, database: File) {
    val notes = readBaseNotes(database)
    val attachments = notes.baseNotes
    val groups =
        listOf(
            Triple(
                SUBFOLDER_IMAGES,
                getCurrentImagesDirectory(),
                attachments.flatMap { note -> note.images.map { it.localName } },
            ),
            Triple(
                SUBFOLDER_FILES,
                getCurrentFilesDirectory(),
                attachments.flatMap { note -> note.files.map { it.localName } },
            ),
            Triple(
                SUBFOLDER_AUDIOS,
                getCurrentAudioDirectory(),
                attachments.flatMap { note -> note.audios.map { it.name } },
            ),
        )
    groups.forEach { (folder, destination, names) ->
        names.distinct().forEach attachment@{ name ->
            require(
                name.isNotEmpty() &&
                    name != "." &&
                    name != ".." &&
                    File(name).name == name &&
                    '\\' !in name
            )
            val entry = zip.getFileHeader("$folder/$name") ?: return@attachment
            check(!entry.isDirectory)
            val directory = requireNotNull(destination)
            val target = File(directory, name)
            // Attachments use stable local names. Keep files already present with those names.
            if (!target.exists()) {
                val temporary = File.createTempFile("recovery-", ".tmp", directory)
                try {
                    zip.getInputStream(entry).use { input ->
                        temporary.outputStream().use { output ->
                            input.copyTo(output)
                            output.fd.sync()
                        }
                    }
                    Os.rename(temporary.path, target.path)
                    syncDirectory(directory)
                } finally {
                    temporary.delete()
                }
            }
        }
    }
}
