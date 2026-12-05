package com.philkes.notallyx.data

import android.content.ContextWrapper
import android.system.Os
import android.system.OsConstants
import android.util.AtomicFile
import com.philkes.notallyx.presentation.viewmodel.preference.BiometricLock
import com.philkes.notallyx.presentation.viewmodel.preference.NotallyXPreferences
import com.philkes.notallyx.utils.security.openCipherDatabase
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

internal class DatabaseReplacementFiles(private val context: ContextWrapper, val live: File) {
    val staged = File(live.path + ".replacement")
    val restoreStage = File(live.path + ".restore")
    val restoreTemp = File(live.path + ".restore.tmp")
    private val recoveryRoot =
        File(
            context.noBackupFilesDir,
            "database-recovery/" +
                if (live == NotallyDatabase.getInternalDatabaseFile(context)) "internal"
                else "public",
        )
    private val original = File(recoveryRoot, "conversion")
    private val marker = AtomicFile(File(recoveryRoot, "replacement"))
    private val knownDatabase = File(recoveryRoot, "initialized")
    private val sidecars = listOf("-wal", "-shm", "-journal").map { File(live.path + it) }

    private fun pending(): DatabaseReplacement? {
        if (!marker.baseFile.exists()) return null
        return DatabaseReplacement.valueOf(marker.readFully().decodeToString())
    }

    fun prepareStartup(preferences: NotallyXPreferences): DatabaseReplacement? {
        val replacement = pending()
        return when (
            databaseStartupAction(
                replacement,
                live.exists(),
                if (replacement == DatabaseReplacement.RESTORE) restoreStage.exists()
                else staged.exists(),
                sidecars.any { it.exists() } ||
                    recoveryRoot.listFiles().orEmpty().isNotEmpty() ||
                    legacyCopies().isNotEmpty() ||
                    restoreStage.exists() ||
                    restoreTemp.exists(),
                preferences.biometricLockEncryptsDb.value,
            )
        ) {
            DatabaseStartupAction.OPEN -> null
            DatabaseStartupAction.RECOVER -> error("Database file is missing")
            DatabaseStartupAction.FINISH -> replacement
            DatabaseStartupAction.INSTALL_RESTORE -> {
                openCipherDatabase(restoreStage, byteArrayOf()).use { it.verifyContents() }
                installRestore()
                replacement
            }
        }
    }

    fun applySettings(replacement: DatabaseReplacement, preferences: NotallyXPreferences) {
        val encrypted = replacement == DatabaseReplacement.ENCRYPT
        val lock =
            if (encrypted || replacement == DatabaseReplacement.DECRYPT_KEEP_LOCK)
                BiometricLock.ENABLED
            else BiometricLock.DISABLED
        preferences.biometricLockEncryptsDb.saveChecked(encrypted)
        preferences.biometricLock.saveChecked(lock)
    }

    fun finishStartup() {
        ensureRecoveryDirectory()
        if (knownDatabase.createNewFile()) syncDirectory(recoveryRoot)
        listOf(
                restoreTemp,
                restoreStage,
                staged,
                File(staged.path + "-wal"),
                File(staged.path + "-shm"),
                File(staged.path + "-journal"),
            )
            .forEach { file ->
                check(!file.exists() || file.delete()) { "Could not remove ${file.name}" }
            }
        check(original.deleteRecursively()) { "Could not remove the previous database copy" }
    }

    fun clearMarker() {
        marker.delete()
        check(!marker.baseFile.exists()) { "Could not clear database replacement record" }
        syncDirectory(recoveryRoot)
    }

    fun replaceConverted(replacement: DatabaseReplacement) {
        check(sidecars.none { it.exists() && it.length() > 0 }) {
            "Database has outstanding journals"
        }
        check(sidecars.all { !it.exists() || it.delete() })
        ensureRecoveryDirectory()
        check(original.mkdir() || original.isDirectory)
        live.copyAndSync(File(original, live.name))
        syncDirectory(original)
        begin(replacement)
        installStaged(staged)
    }

    fun replaceFromBackup() {
        begin(DatabaseReplacement.RESTORE)
        installRestore()
    }

    private fun installRestore() {
        check(sidecars.all { !it.exists() || it.delete() }) {
            "Could not detach old database journals"
        }
        syncDirectory(live.parentFile!!)
        installStaged(restoreStage)
    }

    private fun ensureRecoveryDirectory() {
        if (recoveryRoot.mkdirs()) {
            syncDirectory(recoveryRoot.parentFile!!)
            syncDirectory(context.noBackupFilesDir)
        } else {
            check(recoveryRoot.isDirectory)
        }
    }

    private fun begin(replacement: DatabaseReplacement) {
        ensureRecoveryDirectory()
        syncDirectory(staged.parentFile!!)
        val stream = marker.startWrite()
        try {
            stream.write(replacement.name.encodeToByteArray())
            stream.fd.sync()
        } catch (e: Exception) {
            marker.failWrite(stream)
            throw e
        }
        marker.finishWrite(stream)
        check(pending() == replacement)
        syncDirectory(recoveryRoot)
    }

    private fun installStaged(candidate: File) {
        Os.rename(candidate.path, live.path)
        syncDirectory(live.parentFile!!)
    }

    private fun legacyCopies(): List<File> {
        val oldCopies =
            context.cacheDir.listFiles().orEmpty().filter {
                it.name.startsWith(live.name) &&
                    listOf(
                            "-encrypt",
                            "-decrypt",
                            "-encrypt-backup",
                            "-decrypt-backup",
                        )
                        .any(it.name::endsWith)
            }
        val oldTemp =
            live.parentFile?.listFiles().orEmpty().filter {
                it.name.startsWith("sqlcipherutils") && it.name.endsWith("tmp")
            }
        return oldCopies + oldTemp
    }

    fun preserve(): File? {
        val sources = (listOf(live) + sidecars + legacyCopies()).filter(File::isFile)
        val conversion = original.listFiles().orEmpty()
        // Publish a completed snapshot so a failed copy can never replace a usable snapshot.
        val orphanStages =
            if (live.exists()) emptyList()
            else
                listOf(staged, restoreStage, restoreTemp)
                    .flatMap { candidate ->
                        listOf(candidate) +
                            listOf("-wal", "-shm", "-journal").map { File(candidate.path + it) }
                    }
                    .filter(File::isFile)
        if (sources.isEmpty() && conversion.isEmpty() && orphanStages.isEmpty()) {
            return latestSnapshot()
        }
        val id = UUID.randomUUID().toString()
        val working = File(recoveryRoot, "copy-$id")
        val snapshot = File(recoveryRoot, "saved-$id")
        ensureRecoveryDirectory()
        check(working.mkdir())
        try {
            sources.forEach { it.copyAndSync(File(working, it.name)) }
            if (conversion.isNotEmpty()) {
                val before = File(working, "before-conversion")
                check(before.mkdir())
                conversion.forEach { it.copyAndSync(File(before, it.name)) }
                syncDirectory(before)
            }
            orphanStages.forEach { it.copyAndSync(File(working, it.name)) }
            syncDirectory(working)
            Os.rename(working.path, snapshot.path)
            syncDirectory(recoveryRoot)
            return snapshot
        } finally {
            working.deleteRecursively()
        }
    }

    fun latestSnapshot(): File? =
        recoveryRoot
            .listFiles()
            .orEmpty()
            .filter { it.isDirectory && it.name.startsWith("saved-") }
            .maxByOrNull { it.lastModified() }
}

internal fun File.copyAndSync(target: File) {
    inputStream().use { input ->
        FileOutputStream(target).use { output ->
            input.copyTo(output)
            output.fd.sync()
        }
    }
}

internal fun syncDirectory(directory: File) {
    if (!directory.exists()) return
    val fd = Os.open(directory.path, OsConstants.O_RDONLY, 0)
    try {
        check(OsConstants.S_ISDIR(Os.fstat(fd).st_mode)) { "Not a directory: $directory" }
        Os.fsync(fd)
    } finally {
        Os.close(fd)
    }
}
