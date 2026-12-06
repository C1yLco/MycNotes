package com.philkes.notallyx.utils.backup.remote

import android.content.Context
import com.philkes.notallyx.utils.backup.BackupCrypto
import com.philkes.notallyx.utils.network.BackupNetworkAccess
import com.philkes.notallyx.utils.network.BackupNetworkPurpose
import com.philkes.notallyx.utils.network.BackupNetworkRequest
import com.philkes.notallyx.utils.network.BackupRequestTransport
import com.philkes.notallyx.utils.network.BackupTlsOutcome
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

private const val BACKUP_PREFIX = "MycNotes-backup-"
private const val UUID_PATTERN = "[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}"
private val backupName = Regex(
    "${BACKUP_PREFIX}[0-9]{17}_${UUID_PATTERN}_${UUID_PATTERN}_[0-9a-f]{64}\\.zip"
)
private val octetStream = "application/octet-stream".toMediaType()
private val emptyBody = ByteArray(0).toRequestBody()
private val propfindBody = """
    <d:propfind xmlns:d="DAV:"><d:prop><d:resourcetype/><d:getcontentlength/></d:prop></d:propfind>
""".trimIndent().toRequestBody("application/xml; charset=utf-8".toMediaType())

internal fun isRemoteBackupName(name: String) = backupName.matches(name)

internal data class RemoteBackup(val name: String, val size: Long) {
    val owner: String get() = name.split('_')[1]
    val digest: String get() = name.substringAfterLast('_').removeSuffix(".zip")
    val displayTime: String
        get() {
            val time = name.removePrefix(BACKUP_PREFIX).substringBefore('_')
            return "${time.take(4)}-${time.substring(4, 6)}-${time.substring(6, 8)} " +
                "${time.substring(8, 10)}:${time.substring(10, 12)}:${time.substring(12, 14)}"
        }
}

internal fun expiredRemoteBackups(
    backups: List<RemoteBackup>,
    published: RemoteBackup,
    keep: Int,
): List<RemoteBackup> {
    require(keep > 0)
    val sorted = backups.filter { isRemoteBackupName(it.name) && it.size > 0 && it.owner == published.owner }
        .distinctBy { it.name }
        .sortedByDescending { it.name }
    // An incomplete listing or a clock rollback must not evict the verified publication.
    if (published !in sorted.take(keep)) return emptyList()
    return sorted.drop(keep)
}

internal class RemoteHttpException(val status: Int) : IOException("Remote storage HTTP $status") {
    val retryable: Boolean get() = status in listOf(408, 409, 423, 425, 429) || status >= 500
}

internal class RemoteBackupDestination(
    private val config: RemoteBackupConfig,
    private val purpose: BackupNetworkPurpose,
    private val transport: BackupRequestTransport,
) {
    constructor(context: Context, config: RemoteBackupConfig, purpose: BackupNetworkPurpose) :
        this(config, purpose, BackupNetworkAccess.get(context).transport)

    var usedTlsFallback: Boolean = false
        private set
    var lastTlsOutcome: BackupTlsOutcome? = null
        private set
    private val s3 = config.protocol == RemoteProtocol.S3
    private val folder = config.url().let { endpoint ->
        val builder = endpoint.newBuilder()
        if (endpoint.pathSegments.last().isEmpty() && endpoint.pathSize > 1) {
            builder.removePathSegment(endpoint.pathSize - 1)
        }
        if (s3) {
            if (config.pathStyle) builder.addPathSegment(config.bucket)
            else builder.host("${config.bucket}.${endpoint.host}")
            builder.build()
        } else {
            // A bare single-segment DAV URL ("/dav") is a collection too; without the
            // trailing slash objectUrl() replaces "dav" and writes into the server root.
            if (endpoint.pathSegments.any { it.isNotEmpty() }) builder.addPathSegment("")
            builder.build()
        }
    }
    private val prefix = config.prefix.takeIf { it.isNotEmpty() }?.plus('/').orEmpty()

    suspend fun testConnection(): BackupTlsOutcome {
        if (s3) listS3Page(null, 1) else listWebDav(depth = 0)
        return checkNotNull(lastTlsOutcome)
    }

    suspend fun list(): List<RemoteBackup> {
        if (!s3) return listWebDav().distinctBy { it.name }.sortedByDescending { it.name }
        val backups = mutableListOf<RemoteBackup>()
        val tokens = mutableSetOf<String>()
        var token: String? = null
        do {
            val page = listS3Page(token)
            page.children.filter { it.name == "Contents" }.forEach { entry ->
                val key = entry.child("Key")?.text ?: return@forEach
                val size = entry.child("Size")?.text?.trim()?.toLongOrNull() ?: return@forEach
                val name = key.removePrefix(prefix)
                if (key == prefix + name && isRemoteBackupName(name) && size > 0) {
                    backups.add(RemoteBackup(name, size))
                }
            }
            token = when (page.child("IsTruncated")?.text?.trim()) {
                "true" -> page.child("NextContinuationToken")?.text
                    ?.takeIf { it.isNotEmpty() && tokens.add(it) }
                    ?: throw IOException("Missing or repeated S3 continuation token")
                "false" -> null
                else -> throw IOException("Missing S3 listing pagination status")
            }
        } while (token != null)
        return backups.distinctBy { it.name }.sortedByDescending { it.name }
    }

    private suspend fun listS3Page(token: String?, limit: Int = 1000): XmlElement {
        val url = folder.newBuilder()
            .addQueryParameter("list-type", "2")
            .addQueryParameter("prefix", prefix + BACKUP_PREFIX)
            .addQueryParameter("max-keys", limit.toString())
            .apply { if (token != null) addQueryParameter("continuation-token", token) }
            .build()
        return request("GET", url) { response ->
            response.xml().also {
                if (it.name != "ListBucketResult") throw IOException("Invalid S3 listing")
            }
        }
    }

    private suspend fun listWebDav(depth: Int = 1): List<RemoteBackup> =
        request("PROPFIND", folder, propfindBody, mapOf("Depth" to depth.toString())) { response ->
            if (response.code != 207) throw IOException("Unexpected WebDAV PROPFIND response")
            val xml = response.xml()
            if (depth == 0) {
                val collection = xml.children.any { entry ->
                    entry.name == "response" && entry.namespace == "DAV:" &&
                        entry.children.any { propstat ->
                            val status = propstat.child("status")?.text?.trim()?.split(Regex("\\s+"))
                                ?.getOrNull(1)?.toIntOrNull()
                            propstat.name == "propstat" && propstat.namespace == "DAV:" &&
                                status != null && status in 200..299 &&
                                propstat.child("prop")?.child("resourcetype")?.child("collection") != null
                        }
                }
                if (!collection) throw IOException("WebDAV URL is not a readable collection")
            }
            parseWebDav(xml, folder)
        }

    suspend fun publish(
        archive: File,
        owner: String,
        keep: Int,
        canPublish: () -> Boolean,
    ): Boolean {
        if (!canPublish()) return false
        val size = archive.length()
        val digest = archive.inputStream().buffered().use { input ->
            check(BackupCrypto.matchesMagic(input)) { "Expected an encrypted backup archive" }
            input.hash(size)
        }
        val time = utc("yyyyMMddHHmmssSSS")
        val id = UUID.randomUUID()
        val backup = RemoteBackup("$BACKUP_PREFIX${time}_${owner}_${id}_$digest.zip", size)
        val temporary = "MycNotes-upload-$id.partial"
        try {
            request("PUT", objectUrl(temporary), archive.asRequestBody(octetStream), digest = digest) {}
            verify(temporary, backup)
            if (!canPublish()) return false
            if (s3) {
                val sourceKey =
                    (prefix + temporary).split('/').joinToString("/", transform = S3Signature::encode)
                request<Unit>(
                    "PUT",
                    objectUrl(backup.name),
                    emptyBody,
                    mapOf("x-amz-copy-source" to "/${config.bucket}/$sourceKey"),
                ) { response ->
                    val result = response.xml()
                    if (result.name != "CopyObjectResult" || result.child("ETag")?.text.isNullOrBlank()) {
                        throw IOException("S3 did not confirm the copy")
                    }
                }
            } else {
                request<Unit>(
                    "MOVE",
                    objectUrl(temporary),
                    headers = mapOf(
                        "Destination" to objectUrl(backup.name).toString(),
                        "Overwrite" to "F",
                    ),
                ) { response ->
                    if (response.code != 201 && response.code != 204) {
                        throw IOException("WebDAV did not confirm the move")
                    }
                }
            }
            try {
                verify(backup.name, backup)
            } catch (e: RemoteIntegrityException) {
                cleanUp(backup.name)
                throw e
            }
            if (!canPublish()) return false
            for (expired in expiredRemoteBackups(list(), backup, keep)) {
                if (!canPublish()) return false
                delete(expired.name)
            }
            return true
        } finally {
            cleanUp(temporary)
        }
    }

    private suspend fun cleanUp(name: String) = withContext(NonCancellable) {
        withTimeoutOrNull(5_000) {
            try {
                delete(name)
            } catch (_: IOException) {
                // A failed cleanup must not hide the original upload error.
            }
        }
    }

    suspend fun download(backup: RemoteBackup, file: File) {
        require(isRemoteBackupName(backup.name))
        file.outputStream().use { output ->
            verify(backup.name, backup, output)
        }
    }

    private suspend fun verify(name: String, backup: RemoteBackup, output: OutputStream? = null) {
        request<Unit>("GET", objectUrl(name)) { response ->
            if (response.code != 200) throw IOException("Expected a complete remote backup")
            if (response.body.byteStream().use { it.hash(backup.size, output) } != backup.digest) {
                throw RemoteIntegrityException("Remote backup failed SHA-256 verification")
            }
        }
    }

    private suspend fun delete(name: String) =
        request<Unit>("DELETE", objectUrl(name), allowMissing = true) { response ->
            if (response.code == 207) throw IOException("WebDAV reported a partial deletion")
        }

    private fun objectUrl(name: String): HttpUrl = folder.newBuilder().apply {
        if (s3) {
            if (prefix.isNotEmpty()) {
                prefix.dropLast(1).split('/').forEach {
                    addEncodedPathSegment(S3Signature.encode(it))
                }
            }
            addPathSegment(name)
        } else {
            setPathSegment(folder.pathSize - 1, name)
        }
    }.build()

    private suspend fun <T> request(
        method: String,
        url: HttpUrl,
        body: RequestBody? = null,
        headers: Map<String, String> = emptyMap(),
        digest: String = S3Signature.emptyHash,
        allowMissing: Boolean = false,
        read: (Response) -> T,
    ): T = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url).method(method, body)
            .tag(BackupNetworkRequest::class.java, BackupNetworkRequest(purpose, folder))
            .header("Accept-Encoding", "identity")
        headers.forEach { (name, value) -> request.header(name, value) }
        if (s3) {
            val signed = headers + mapOf(
                "Host" to S3Signature.host(url),
                "x-amz-date" to utc("yyyyMMdd'T'HHmmss'Z'"),
                "x-amz-content-sha256" to digest,
            )
            signed.forEach { (name, value) -> request.header(name, value) }
            request.header(
                "Authorization",
                S3Signature.authorization(method, url, signed, config.region, config.username, config.secret),
            )
        } else {
            request.header(
                "Authorization",
                Credentials.basic(config.username, config.secret, Charsets.UTF_8),
            )
        }
        transport.execute(request.build(), config.tlsMode) { response, outcome ->
            lastTlsOutcome = outcome
            usedTlsFallback = usedTlsFallback || outcome == BackupTlsOutcome.STANDARD_FALLBACK
            if (!response.isSuccessful && !(allowMissing && response.code == 404)) {
                throw RemoteHttpException(response.code)
            }
            read(response)
        }
    }

    private fun Response.xml(): XmlElement {
        val source = body.source()
        if (source.request(8L * 1024 * 1024 + 1)) throw IOException("Remote XML response is too large")
        return XmlElement.parse(source.inputStream())
    }
}

private fun utc(pattern: String): String =
    SimpleDateFormat(pattern, Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date())

private class RemoteIntegrityException(message: String) : IOException(message)

private fun InputStream.hash(size: Long, output: OutputStream? = null): String {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(64 * 1024)
    var length = 0L
    while (true) {
        val read = read(buffer)
        if (read < 0) break
        length += read
        if (length > size) throw RemoteIntegrityException("Remote backup exceeds the expected size")
        digest.update(buffer, 0, read)
        output?.write(buffer, 0, read)
    }
    if (length != size) throw RemoteIntegrityException("Remote backup does not match the expected size")
    return digest.digest().hex()
}
