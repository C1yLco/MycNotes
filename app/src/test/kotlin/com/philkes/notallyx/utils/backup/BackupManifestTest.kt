package com.philkes.notallyx.utils.backup

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class BackupManifestTest {
    private val database = "NotallyDatabase"
    private val attachment = "Files/photo.jpg"
    private val entries = mapOf(
        database to "database snapshot".encodeToByteArray(),
        attachment to "attachment contents".encodeToByteArray(),
        BACKUP_MANIFEST to byteArrayOf(),
    )
    private val manifest = BackupManifest(
        noteCount = 2,
        attachments = mapOf(attachment to digest(attachment)),
        databaseSha256 = digest(database),
        appVersion = "1.0",
        databaseVersion = 11,
        createdAt = 1234L,
    )

    @Test
    fun usesSha256() {
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            "abc".byteInputStream().use { it.backupDigest() },
        )
    }

    @Test
    fun roundTripsAndVerifiesManifest() {
        val decoded = BackupManifest.decode(manifest.encode())
        assertEquals(manifest, decoded)
        verify(decoded)
        decoded.verifyDatabase(notes = 2, schemaVersion = 11)
    }

    @Test
    fun detectsCorruptedDatabaseOrAttachment() {
        for (entry in listOf(database, attachment)) {
            assertThrows(IOException::class.java) {
                verify(manifest, entries + (entry to "corrupted".encodeToByteArray()))
            }
        }
    }

    @Test
    fun rejectsMissingUnexpectedAndUnsafeEntries() {
        assertThrows(IOException::class.java) { verify(manifest, entries - attachment) }
        assertThrows(IOException::class.java) {
            verify(manifest, entries + ("Files/unlisted.jpg" to byteArrayOf()))
        }
        val unsafe = "../photo.jpg"
        assertThrows(IOException::class.java) {
            verify(
                manifest.copy(attachments = mapOf(unsafe to digest(attachment))),
                entries - attachment + (unsafe to entries.getValue(attachment)),
            )
        }
    }

    @Test
    fun rejectsNoteCountSchemaAndManifestVersionMismatch() {
        assertThrows(IOException::class.java) { manifest.verifyDatabase(3, 11) }
        assertThrows(IOException::class.java) { manifest.verifyDatabase(2, 10) }
        assertThrows(IOException::class.java) { verify(manifest.copy(version = 2)) }
    }

    private fun verify(value: BackupManifest, files: Map<String, ByteArray> = entries) {
        value.verify(database, files.keys) { files.getValue(it).inputStream() }
    }

    private fun digest(path: String) = entries.getValue(path).inputStream().use { it.backupDigest() }
}
