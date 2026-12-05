package com.philkes.notallyx.utils.backup

import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters

internal open class BackupCryptoException(message: String, cause: Exception? = null) :
    IOException(message, cause)

internal class BackupAuthenticationException(cause: AEADBadTagException) :
    BackupCryptoException("Backup authentication failed", cause)

internal class UnsupportedBackupVersionException(version: Int) :
    BackupCryptoException("Unsupported backup format version: $version")

internal object BackupCrypto {
    private val magic = "MYCNBACK".toByteArray(Charsets.US_ASCII)
    private const val VERSION = 1
    private const val SALT_SIZE = 16
    private const val NONCE_SIZE = 12
    private const val HEADER_SIZE = 8 + 1 + 3 * 4 + SALT_SIZE + NONCE_SIZE
    internal const val CHUNK_SIZE = 1024 * 1024
    private const val TAG_SIZE = 16
    private const val MAX_DATA_CHUNKS = 1_048_576L
    private const val MAX_MEMORY_KIB = 64 * 1024
    private val random = SecureRandom()
    private val derivationLock = Any()

    data class KdfParams(
        val memoryKiB: Int = MAX_MEMORY_KIB,
        val iterations: Int = 3,
        val parallelism: Int = 1,
    ) {
        fun validate() {
            if (
                parallelism !in 1..4 ||
                    memoryKiB !in (8 * parallelism)..MAX_MEMORY_KIB ||
                    iterations !in 1..6
            ) {
                throw BackupCryptoException("Invalid backup key derivation parameters")
            }
        }
    }

    fun matchesMagic(input: BufferedInputStream): Boolean {
        input.mark(magic.size)
        return try {
            magic.all { input.read() == (it.toInt() and 0xff) }
        } finally {
            input.reset()
        }
    }

    fun encrypt(
        input: InputStream,
        output: OutputStream,
        password: String,
        params: KdfParams = KdfParams(),
    ) {
        params.validate()
        val salt = ByteArray(SALT_SIZE).also(random::nextBytes)
        val nonce = ByteArray(NONCE_SIZE).also(random::nextBytes)
        val header =
            ByteBuffer.allocate(HEADER_SIZE)
                .put(magic)
                .put(VERSION.toByte())
                .putInt(params.memoryKiB)
                .putInt(params.iterations)
                .putInt(params.parallelism)
                .put(salt)
                .put(nonce)
                .array()

        val key = deriveKey(password, salt, params)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val records = DataOutputStream(output)
        records.write(header)
        val plaintext = ByteArray(CHUNK_SIZE)
        try {
            var index = 0L
            while (true) {
                var length = 0
                while (length < plaintext.size) {
                    val count = input.read(plaintext, length, plaintext.size - length)
                    if (count == -1) break
                    length += count
                }
                validateRecord(index, length)
                initRecord(cipher, Cipher.ENCRYPT_MODE, key, header, nonce, index, length)
                records.writeInt(length)
                records.write(cipher.doFinal(plaintext, 0, length))
                if (length == 0) break
                index++
            }
        } finally {
            plaintext.fill(0)
        }
    }

    // The caller must keep output private and discard it on any failure. Authentication is
    // complete only after the terminal record and EOF have both been checked.
    fun decrypt(input: InputStream, output: OutputStream, password: String) {
        try {
            val records = DataInputStream(input)
            val header = ByteArray(HEADER_SIZE)
            records.readFully(header, 0, magic.size + 1)
            val fields = ByteBuffer.wrap(header)
            val signature = ByteArray(magic.size).also { fields.get(it) }
            if (!signature.contentEquals(magic)) throw BackupCryptoException("Invalid backup magic")
            val version = fields.get().toInt() and 0xff
            if (version != VERSION) throw UnsupportedBackupVersionException(version)
            records.readFully(header, fields.position(), header.size - fields.position())
            val params = KdfParams(fields.int, fields.int, fields.int)
            params.validate()
            val salt = ByteArray(SALT_SIZE).also { fields.get(it) }
            val nonce = ByteArray(NONCE_SIZE).also { fields.get(it) }
            val key = deriveKey(password, salt, params)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            val ciphertext = ByteArray(CHUNK_SIZE + TAG_SIZE)
            var index = 0L
            while (true) {
                val length = records.readInt()
                validateRecord(index, length)
                records.readFully(ciphertext, 0, length + TAG_SIZE)
                initRecord(cipher, Cipher.DECRYPT_MODE, key, header, nonce, index, length)
                val plaintext = cipher.doFinal(ciphertext, 0, length + TAG_SIZE)
                try {
                    output.write(plaintext)
                } finally {
                    plaintext.fill(0)
                }
                if (length == 0) {
                    if (records.read() != -1) throw BackupCryptoException("Trailing backup data")
                    return
                }
                index++
            }
        } catch (e: EOFException) {
            throw BackupCryptoException("Truncated backup", e)
        } catch (e: AEADBadTagException) {
            throw BackupAuthenticationException(e)
        }
    }

    private fun validateRecord(index: Long, length: Int) {
        if (length !in 0..CHUNK_SIZE || (length > 0 && index >= MAX_DATA_CHUNKS)) {
            throw BackupCryptoException("Invalid backup record length or count")
        }
    }

    private fun deriveKey(password: String, salt: ByteArray, params: KdfParams): SecretKeySpec {
        val argon2 =
            Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
                .withVersion(Argon2Parameters.ARGON2_VERSION_13)
                .withMemoryAsKB(params.memoryKiB)
                .withIterations(params.iterations)
                .withParallelism(params.parallelism)
                .withSalt(salt)
                .build()
        val passwordBytes = password.toByteArray(Charsets.UTF_8)
        val key = ByteArray(32)
        try {
            synchronized(derivationLock) {
                val generator = Argon2BytesGenerator()
                generator.init(argon2)
                generator.generateBytes(passwordBytes, key)
            }
            return SecretKeySpec(key, "AES")
        } finally {
            passwordBytes.fill(0)
            key.fill(0)
        }
    }

    private fun initRecord(
        cipher: Cipher,
        mode: Int,
        key: SecretKeySpec,
        header: ByteArray,
        nonce: ByteArray,
        index: Long,
        length: Int,
    ) {
        val recordNonce = nonce.copyOf()
        val counter = ByteBuffer.wrap(recordNonce)
        val counterOffset = NONCE_SIZE - Long.SIZE_BYTES
        counter.putLong(counterOffset, counter.getLong(counterOffset) xor index)
        val metadata =
            ByteBuffer.allocate(Long.SIZE_BYTES + 1 + Int.SIZE_BYTES)
                .putLong(index)
                .put(if (length == 0) 1.toByte() else 0.toByte())
                .putInt(length)
                .array()
        cipher.init(mode, key, GCMParameterSpec(TAG_SIZE * 8, recordNonce))
        cipher.updateAAD(header)
        cipher.updateAAD(metadata)
    }
}
