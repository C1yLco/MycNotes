package com.philkes.notallyx.utils.backup

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.EncryptionMethod
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BackupCryptoTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun roundTrip() {
        for (size in listOf(0, 17, BackupCrypto.CHUNK_SIZE, 2 * BackupCrypto.CHUNK_SIZE + 17)) {
            val payload = ByteArray(size) { (it * 31).toByte() }
            assertArrayEquals(payload, decrypt(encrypt(payload)))
        }
    }

    @Test
    fun wrongPasswordWritesNoPlaintext() {
        val archive = encrypt(byteArrayOf(1, 2, 3))
        val output = ByteArrayOutputStream()
        assertThrows(BackupAuthenticationException::class.java) {
            BackupCrypto.decrypt(archive.inputStream(), output, "wrong password")
        }
        assertTrue(output.size() == 0)
    }

    @Test
    fun tamperedCiphertextIsRejected() {
        val archive = encrypt(byteArrayOf(1, 2, 3))
        val offset = HEADER_SIZE + LENGTH_SIZE
        archive[offset] = (archive[offset].toInt() xor 1).toByte()
        assertThrows(BackupAuthenticationException::class.java) { decrypt(archive) }
    }

    @Test
    fun tamperedNonceIsRejected() {
        val archive = encrypt(byteArrayOf(1, 2, 3))
        val offset = HEADER_SIZE - 1
        archive[offset] = (archive[offset].toInt() xor 1).toByte()
        assertThrows(BackupAuthenticationException::class.java) { decrypt(archive) }
    }

    @Test
    fun truncatedFileIsRejected() {
        val archive = encrypt(byteArrayOf(1, 2, 3))
        for (size in listOf(8, HEADER_SIZE - 1, HEADER_SIZE + LENGTH_SIZE + 1, archive.size - 1)) {
            assertThrows(BackupCryptoException::class.java) { decrypt(archive.copyOf(size)) }
        }
        assertThrows(BackupCryptoException::class.java) {
            decrypt(archive.copyOf(archive.size - LENGTH_SIZE - TAG_SIZE))
        }
    }

    @Test
    fun reorderedChunksAndTrailingBytesAreRejected() {
        val archive = encrypt(ByteArray(2 * BackupCrypto.CHUNK_SIZE))
        val recordSize = LENGTH_SIZE + BackupCrypto.CHUNK_SIZE + TAG_SIZE
        val second = HEADER_SIZE + recordSize
        val terminal = second + recordSize
        val reordered = archive.copyOf()
        archive.copyInto(reordered, HEADER_SIZE, second, terminal)
        archive.copyInto(reordered, second, HEADER_SIZE, second)
        assertThrows(BackupAuthenticationException::class.java) { decrypt(reordered) }
        assertThrows(BackupCryptoException::class.java) { decrypt(archive + byteArrayOf(0)) }
    }

    @Test
    fun unknownVersionIsRejectedBeforeReadingVersionSpecificFields() {
        val archive = encrypt(byteArrayOf(1, 2, 3))
        archive[8] = 2
        assertThrows(UnsupportedBackupVersionException::class.java) {
            decrypt(archive.copyOf(9))
        }
    }

    @Test
    fun excessiveHeaderMemoryIsRejected() {
        val archive = encrypt(byteArrayOf(1, 2, 3))
        ByteBuffer.wrap(archive).putInt(9, Int.MAX_VALUE)
        assertThrows(BackupCryptoException::class.java) { decrypt(archive) }
    }

    @Test
    fun stagingDiscardsPlaintextWhenTerminalRecordIsMissing() {
        val archive = encrypt(byteArrayOf(1, 2, 3))
        val truncated = archive.copyOf(archive.size - LENGTH_SIZE - TAG_SIZE)
        val staged = temp.newFile()
        assertThrows(BackupCryptoException::class.java) {
            stageBackupZip(truncated.inputStream(), staged, password)
        }
        assertFalse(staged.exists())
    }

    @Test
    fun stagesPlainZipAndBothLegacyZipEncryptionMethods() {
        val payload = temp.newFile("payload").apply { writeText("legacy backup") }
        for (method in listOf(null, EncryptionMethod.ZIP_STANDARD, EncryptionMethod.AES)) {
            val archive = temp.root.resolve("legacy-$method.zip")
            ZipFile(archive, password.toCharArray()).use { zip ->
                val params =
                    ZipParameters().apply {
                        if (method != null) {
                            isEncryptFiles = true
                            encryptionMethod = method
                        }
                    }
                zip.addFile(payload, params)
            }
            val staged = temp.newFile("staged-$method.zip")
            stageBackupZip(archive.inputStream(), staged, password)
            ZipFile(staged, password.toCharArray()).use { zip ->
                zip.getInputStream(zip.getFileHeader(payload.name)).use { input ->
                    assertArrayEquals(payload.readBytes(), input.readBytes())
                }
            }
        }
    }

    private val password = "backup 密码 🔐"
    private val params = BackupCrypto.KdfParams(memoryKiB = 32, iterations = 1, parallelism = 1)

    private fun encrypt(payload: ByteArray): ByteArray =
        ByteArrayOutputStream()
            .also { BackupCrypto.encrypt(payload.inputStream(), it, password, params) }
            .toByteArray()

    private fun decrypt(archive: ByteArray): ByteArray =
        ByteArrayOutputStream().also { BackupCrypto.decrypt(archive.inputStream(), it, password) }
            .toByteArray()

    private companion object {
        const val HEADER_SIZE = 49
        const val LENGTH_SIZE = 4
        const val TAG_SIZE = 16
    }
}
