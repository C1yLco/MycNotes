package com.philkes.notallyx.utils.backup

import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal const val BACKUP_MANIFEST = "manifest.json"
internal const val MANIFEST_COMMENT = "NotallyX manifest v1"

@Serializable
internal data class BackupManifest(
    val noteCount: Int,
    val attachments: Map<String, String>,
    val databaseSha256: String,
    val appVersion: String,
    val databaseVersion: Int,
    val createdAt: Long,
    val version: Int = 1,
) {
    fun encode(): ByteArray = format.encodeToString(this).encodeToByteArray()

    fun verify(
        databaseName: String,
        entries: Set<String>,
        open: (String) -> InputStream,
    ) {
        if (
            version != 1 || noteCount < 0 || databaseVersion < 0 || appVersion.isBlank() ||
                createdAt <= 0 || entries != attachments.keys + databaseName + BACKUP_MANIFEST ||
                attachments.keys.any { path ->
                    val parts = path.split('/')
                    parts.size != 2 || parts.any { it.isBlank() || it == "." || it == ".." } ||
                        '\\' in path
                }
        ) {
            throw IOException("Invalid backup manifest or archive entries")
        }
        (attachments + (databaseName to databaseSha256)).forEach { (name, expected) ->
            if (open(name).use { it.backupDigest() } != expected) {
                throw IOException("Backup checksum mismatch for '$name'")
            }
        }
    }

    fun verifyDatabase(notes: Int, schemaVersion: Int) {
        if (notes != noteCount || schemaVersion != databaseVersion) {
            throw IOException("Backup database does not match manifest")
        }
    }

    companion object {
        private val format = Json { encodeDefaults = true }

        fun decode(bytes: ByteArray): BackupManifest = format.decodeFromString(bytes.decodeToString())
    }
}

internal fun InputStream.backupDigest(): String {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    while (true) {
        val count = read(buffer)
        if (count < 0) break
        digest.update(buffer, 0, count)
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}
