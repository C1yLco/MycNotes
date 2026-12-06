package com.philkes.notallyx.data

import android.content.ContextWrapper
import android.system.Os
import com.philkes.notallyx.presentation.viewmodel.preference.NotallyXPreferences
import com.philkes.notallyx.utils.security.convertDatabaseFile
import com.philkes.notallyx.utils.security.getInitializedCipherForDecryption
import com.philkes.notallyx.utils.security.isEncryptedDatabase
import com.philkes.notallyx.utils.security.isUnencryptedDatabase
import com.philkes.notallyx.utils.security.openCipherDatabase
import java.io.File

/**
 * Upgrade only recognized plaintext SQLite files, on the database startup dispatcher. The source
 * remains untouched until the staged, verified encrypted copy can atomically replace it.
 */
internal fun migratePlaintextDatabase(context: ContextWrapper, source: File, key: ByteArray) {
    if (!source.isUnencryptedDatabase(context)) return
    val directory = requireNotNull(source.parentFile)
    val staged = File(directory, source.name + ".device-encryption")
    val sidecars = listOf("-wal", "-shm", "-journal")
    fun removeArtifacts(base: File) {
        sidecars.forEach { suffix ->
            val artifact = File(base.path + suffix)
            check(!artifact.exists() || artifact.delete()) { "Could not remove database journal" }
        }
    }
    try {
        // Preserve all committed WAL transactions before replacing the SQLite file.
        openCipherDatabase(source, byteArrayOf(), writable = true).use { database ->
            database.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use {
                check(it.moveToFirst() && it.getInt(0) == 0 && it.getInt(1) == it.getInt(2)) {
                    "Database checkpoint did not complete"
                }
            }
        }
        check(!staged.exists() || staged.delete())
        removeArtifacts(staged)
        convertDatabaseFile(source, staged, key, encrypt = true)
        check(staged.isEncryptedDatabase(context))
        check(!File(source.path + "-wal").let { it.exists() && it.length() > 0 }) {
            "Database journal was not empty after encryption"
        }
        check(!File(source.path + "-journal").let { it.exists() && it.length() > 0 }) {
            "Database rollback journal was not empty after encryption"
        }
        removeArtifacts(source)
        Os.rename(staged.path, source.path)
        syncDirectory(directory)
    } finally {
        staged.delete()
        removeArtifacts(staged)
    }
}

internal fun ContextWrapper.readDatabaseAccessKey(
    source: File,
    forceLegacyKey: Boolean = false,
): ByteArray? {
    if (!source.isEncryptedDatabase(this)) return null
    val preferences = NotallyXPreferences.getInstance(this)
    if (!forceLegacyKey && !preferences.biometricLockEncryptsDb.value) {
        preferences.readDeviceDatabaseKey()?.let { return it }
    }
    val iv = requireNotNull(preferences.iv.value) { "Missing database key IV" }
    return getInitializedCipherForDecryption(iv = iv)
        .doFinal(preferences.databaseEncryptionKey.value)
}
