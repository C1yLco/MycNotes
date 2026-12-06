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
import com.philkes.notallyx.utils.security.AttachmentStorage
import com.philkes.notallyx.utils.security.convertDatabaseFile
import com.philkes.notallyx.utils.security.isEncryptedDatabase
import java.io.File
import java.util.UUID
import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.exception.ZipException

internal fun ContextWrapper.latestRecoveryBackup(): Uri? {
    val path = NotallyXPreferences.getInstance(this).backupsFolder.value
    val configuredBackups =
        if (path == NotallyXPreferences.EMPTY_PATH) null else getDocumentFolder(path.toUri())
    val safetySnapshots = File(noBackupFilesDir, PRE_RESTORE_BACKUP_DIRECTORY)
        .listFiles().orEmpty()
        .filter { it.isFile && it.name.endsWith(".zip") }
    val automaticBackups =
        configuredBackups?.listFiles().orEmpty().filter { file ->
            val name = file.name.orEmpty()
            file.isFile &&
                file.length() > 0 &&
                name.endsWith(".zip") &&
                (name == "$ON_SAVE_BACKUP_FILE.zip" ||
                    name.startsWith(ON_SAVE_BACKUP_PREVIOUS_FILE) ||
                    name.startsWith(PERIODIC_BACKUP_FILE_PREFIX))
        }
    return (
        automaticBackups.map { it.uri to it.lastModified() } +
            safetySnapshots.map { it.toUri() to it.lastModified() }
        ).maxByOrNull { it.second }?.first
}

internal fun ContextWrapper.restoreRecoveryBackup(uri: Uri, password: String?) {
    NotallyDatabase.withStartupBlocked {
        check(NotallyDatabase.instance.value == null) { "Database is already open" }
        val files = DatabaseReplacementFiles(this, NotallyDatabase.getCurrentDatabaseFile(this))
        val work = File(cacheDir, "database-recovery-" + UUID.randomUUID()).apply { check(mkdir()) }
        try {
            val archive = File(work, "backup.zip")
            val preferences = NotallyXPreferences.getInstance(this)
            val snapshot = uri.path?.let(::File)
            val privateSnapshotDirectory = File(noBackupFilesDir, PRE_RESTORE_BACKUP_DIRECTORY)
            val deviceOnly =
                uri.scheme == "file" &&
                    snapshot != null &&
                    snapshot.name.startsWith(DEVICE_ONLY_SNAPSHOT_PREFIX) &&
                    snapshot.canonicalFile.parentFile == privateSnapshotDirectory.canonicalFile
            val savedPassword =
                if (deviceOnly) preferences.privateSnapshotPassword(create = false)
                else password ?: runCatching { preferences.backupPassword.value }.getOrNull()
            stageBackupZip(
                requireNotNull(contentResolver.openInputStream(uri)),
                archive,
                savedPassword.orEmpty(),
            )
            val zip = ZipFile(archive)
            if (zip.isEncrypted) {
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
    val manifest = zip.verifyManifest()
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
    usable.verifyBackupDatabase(manifest)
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

    files.preserve()
    restoreRecoveryAttachments(zip, usable, manifest)
    val temporary = files.restoreTemp
    try {
        usable.copyAndSync(temporary)
        Os.rename(temporary.path, files.restoreStage.path)
        syncDirectory(files.restoreStage.parentFile!!)
    } finally {
        temporary.delete()
    }
}

private fun ContextWrapper.restoreRecoveryAttachments(
    zip: ZipFile,
    database: File,
    manifest: BackupManifest?,
) {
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
                zip.getInputStream(entry).use { input ->
                    AttachmentStorage.write(this, target, input)
                }
            } else if (manifest != null) {
                val expected = manifest.attachments.getValue("$folder/$name")
                check(AttachmentStorage.open(target).use { it.backupDigest() } == expected) {
                    "An existing attachment differs from the backup"
                }
            }
        }
    }
}
