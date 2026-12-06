package com.philkes.notallyx.utils.security

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.system.Os
import com.philkes.notallyx.data.syncDirectory
import com.philkes.notallyx.utils.getUriForFile
import com.philkes.notallyx.utils.sha256Hash
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.KeyStore
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

internal object AttachmentStorage {
    private const val SHARE_DIRECTORY = "attachment-shares"
    private const val READ_DIRECTORY = "attachment-reads"
    private const val TEMP_PREFIX = ".mycnotes-attachment-"
    private const val KEY_ALIAS = "mycnotes-attachment-master-v1"
    private const val ENABLED = "enabled"
    private const val PREFERENCES = "attachment_encryption"
    private const val KEY_INITIALIZED = "key_initialized"
    private val keyLock = Any()
    private val activeCacheEntries = ConcurrentHashMap<File, Boolean>()

    // Serialize attachment replacements, directory moves and deletions in the app process.
    // Readers keep their open descriptor across an atomic replacement.
    val mutationLock = Any()

    private fun preferences(context: Context) =
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    // Writes protect new files immediately; existing files are upgraded by the maintenance worker.
    fun isEnabled(context: Context) = preferences(context).getBoolean(ENABLED, true)

    fun setEnabled(context: Context, enabled: Boolean) = synchronized(mutationLock) {
        if (enabled) keyForWriting(context)
        check(preferences(context).edit().putBoolean(ENABLED, enabled).commit())
    }

    private fun masterKey(create: Boolean): SecretKey = synchronized(keyLock) {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return@synchronized it }
        if (!create) throw IOException("Attachment key is unavailable")
        KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(
                        KEY_ALIAS,
                        KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                    )
                    .setKeySize(256)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build()
            )
            generateKey()
        }
    }

    private fun keyForWriting(context: Context): SecretKey {
        val settings = preferences(context)
        val initialized = settings.getBoolean(KEY_INITIALIZED, false)
        val key = masterKey(create = !initialized)
        if (!initialized) {
            check(settings.edit().putBoolean(KEY_INITIALIZED, true).commit()) {
                "Could not record the attachment encryption key"
            }
        }
        return key
    }

    fun open(file: File): InputStream {
        val input = file.inputStream().buffered()
        try {
            return if (AttachmentCipher.hasHeader(input)) {
                AttachmentCipher.decrypt(input, masterKey(create = false))
            } else input
        } catch (e: Exception) {
            input.close()
            throw e
        }
    }

    fun write(
        context: Context,
        destination: File,
        source: InputStream,
        expectedHash: ByteArray? = null,
    ) {
        synchronized(mutationLock) {
            val encrypt = isEnabled(context)
            replace(destination, verify = { candidate ->
                if (expectedHash != null) {
                    check(open(candidate).sha256Hash().contentEquals(expectedHash))
                }
            }) { output ->
                storePayload(context, source, output, encrypt)
            }
        }
    }

    fun convert(context: Context, file: File) = synchronized(mutationLock) {
        if (!file.isFile) return@synchronized
        if (file.name.startsWith(TEMP_PREFIX)) {
            check(file.delete())
            return@synchronized
        }
        val wanted = isEnabled(context)
        val encrypted = file.inputStream().buffered().use(AttachmentCipher::hasHeader)
        if (wanted == encrypted) return@synchronized
        val expected = open(file).sha256Hash()
        replace(file, verify = { candidate ->
            check(open(candidate).sha256Hash().contentEquals(expected)) {
                "Attachment migration verification failed"
            }
        }) { output ->
            open(file).use { storePayload(context, it, output, wanted) }
        }
    }

    fun move(context: Context, source: File, target: File) = synchronized(mutationLock) {
        if (!source.isFile || source.name.startsWith(TEMP_PREFIX)) return@synchronized false
        val expected = open(source).sha256Hash()
        if (target.exists()) {
            check(open(target).sha256Hash().contentEquals(expected)) {
                "Attachment already exists with different content"
            }
            convert(context, target)
        } else {
            replace(target, verify = { candidate ->
                check(open(candidate).sha256Hash().contentEquals(expected))
            }) { output ->
                open(source).use { storePayload(context, it, output, isEnabled(context)) }
            }
        }
        syncDirectory(target.parentFile!!)
        source.delete()
    }

    private fun storePayload(
        context: Context,
        source: InputStream,
        output: OutputStream,
        encrypt: Boolean,
    ) {
        if (encrypt) AttachmentCipher.encrypt(source, output, keyForWriting(context))
        else source.copyTo(output)
    }

    private fun replace(
        destination: File,
        verify: (File) -> Unit = {},
        write: (OutputStream) -> Unit,
    ) {
        val directory = requireNotNull(destination.parentFile)
        check(directory.isDirectory || directory.mkdirs())
        val temporary = File.createTempFile(TEMP_PREFIX, ".tmp", directory)
        try {
            temporary.outputStream().use { output ->
                write(output)
                output.fd.sync()
            }
            verify(temporary)
            Os.rename(temporary.path, destination.path)
            syncDirectory(directory)
        } finally {
            temporary.delete()
        }
    }

    /** Used by in-app consumers that need seeking. Unlink cleartext as soon as the FD opens. */
    fun openDescriptor(context: Context, file: File): ParcelFileDescriptor {
        val decoded = synchronized(mutationLock) {
            val input = file.inputStream().buffered()
            try {
                if (!AttachmentCipher.hasHeader(input)) {
                    input.close()
                    return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                }
                AttachmentCipher.decrypt(input, masterKey(create = false))
            } catch (e: Exception) {
                input.close()
                throw e
            }
        }
        return decoded.use { source ->
            withCleartextFile(context, source) { temporary ->
                ParcelFileDescriptor.open(temporary, ParcelFileDescriptor.MODE_READ_ONLY)
            }
        }
    }

    fun <T> withCleartextFile(context: Context, source: InputStream, useFile: (File) -> T): T {
        val directory = File(context.cacheDir, READ_DIRECTORY).apply { mkdirs() }
        val temporary = File.createTempFile("read-", ".tmp", directory)
        activeCacheEntries[temporary] = true
        try {
            temporary.outputStream().use { source.copyTo(it) }
            return useFile(temporary)
        } finally {
            temporary.delete()
            activeCacheEntries.remove(temporary)
        }
    }

    fun shareUri(context: Context, file: File): Uri {
        val id = UUID.randomUUID().toString()
        val directory = File(File(context.cacheDir, SHARE_DIRECTORY), id)
        check(directory.mkdirs())
        activeCacheEntries[directory] = true
        try {
            scheduleAttachmentShareCleanup(context, id)
            val temporary = File(directory, file.name)
            open(file).use { source -> temporary.outputStream().use { source.copyTo(it) } }
            // Schedule again from completion so a large copy gets the full sharing window.
            directory.setLastModified(System.currentTimeMillis())
            scheduleAttachmentShareCleanup(context, id)
            return context.getUriForFile(temporary)
        } catch (e: Exception) {
            directory.deleteRecursively()
            throw e
        } finally {
            activeCacheEntries.remove(directory)
        }
    }

    fun deleteShare(context: Context, id: String): Boolean {
        val root = File(context.cacheDir, SHARE_DIRECTORY)
        val entry = File(root, id)
        return !activeCacheEntries.containsKey(entry) && entry.deleteRecursively()
    }

    fun cleanStaleCache(context: Context) {
        val cutoff = System.currentTimeMillis() - ATTACHMENT_SHARE_MINUTES * 60_000
        for (directory in listOf(SHARE_DIRECTORY, READ_DIRECTORY)) {
            File(context.cacheDir, directory).listFiles()?.forEach {
                if (!activeCacheEntries.containsKey(it) && it.lastModified() < cutoff) {
                    it.deleteRecursively()
                }
            }
        }
    }
}
