package com.philkes.notallyx.utils.backup.remote

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.philkes.notallyx.utils.backup.BackupCrypto
import com.philkes.notallyx.utils.network.BackupNetworkPurpose
import com.philkes.notallyx.utils.network.BackupRequestTransport
import com.philkes.notallyx.utils.network.BackupTlsMode
import com.philkes.notallyx.utils.network.BackupTlsOutcome
import com.philkes.notallyx.utils.network.NetworkPolicy
import java.io.ByteArrayInputStream
import java.io.Closeable
import java.io.EOFException
import java.io.File
import java.io.InputStream
import java.net.InetAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.URI
import java.security.KeyStore
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509ExtendedTrustManager
import kotlinx.coroutines.runBlocking
import okhttp3.Dns
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.jsse.BCSSLSocket
import org.bouncycastle.jsse.provider.BouncyCastleJsseProvider
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Real request/auth/body paths and TLS sockets; the server accepts only disposable fixture data. */
/** Android run of the JVM transport contract; fixture key and trust are only for the local test. */
@RunWith(AndroidJUnit4::class)
class RemoteBackupTlsAndroid14Test {
    private val device = InstrumentationRegistry.getInstrumentation()
    @Test
    fun WebDavAndS3SendAuthAndEncryptedDataOnlyAfterHybridVerification() = runBlocking {
        for (protocol in RemoteProtocol.entries) Fixture("X25519MLKEM768").use { server ->
            val seen = mutableListOf<BackupTlsOutcome>()
            val backend = destination(protocol, BackupTlsMode.REQUIRE_HYBRID, server, seen)
            assertEquals(BackupTlsOutcome.HYBRID, backend.testConnection())
            checkBackupTransfer(server, backend)
            assertTrue(seen.isNotEmpty())
            assertTrue(seen.all { it == BackupTlsOutcome.HYBRID })
            assertTrue(server.requests.all {
                if (protocol == RemoteProtocol.S3) it.headers.getValue("authorization")
                    .startsWith("AWS4-HMAC-SHA256 Credential=fixture-user/")
                else it.headers.getValue("authorization").startsWith("Basic ")
            })
        }
    }

    @Test
    fun RequireRejectsOrdinaryTlsBeforeWebDavOrS3CredentialsReachThePeer() = runBlocking {
        for (protocol in RemoteProtocol.entries) Fixture("X25519").use { server ->
            val unavailable = runCatching {
                destination(protocol, BackupTlsMode.REQUIRE_HYBRID, server).testConnection()
            }
            assertTrue(unavailable.isFailure)
            assertEquals(1, server.connections.get())
            assertTrue(server.requests.isEmpty())
        }
    }

    @Test
    fun PreferReportsStandardFallbackAndNeverReplaysAWebDavOrS3UploadBody() = runBlocking {
        for (protocol in RemoteProtocol.entries) Fixture("X25519").use { server ->
            val seen = mutableListOf<BackupTlsOutcome>()
            val backend = destination(protocol, BackupTlsMode.PREFER_HYBRID, server, seen)
            assertEquals(BackupTlsOutcome.STANDARD_FALLBACK, backend.testConnection())
            checkBackupTransfer(server, backend)
            assertTrue(backend.usedTlsFallback)
            assertTrue(seen.all { it == BackupTlsOutcome.STANDARD_FALLBACK })
            assertEquals(1, server.requests.count {
                it.method == "PUT" && it.path.endsWith(".partial") && it.body.isNotEmpty()
            })
            // Every successful request followed a rejected no-data strict connection.
            assertEquals(server.requests.size * 2, server.connections.get())
        }
    }

    @Test
    fun PreferNeverFallsBackOnWrongHostnameOrUntrustedCertificateForEitherProtocol() = runBlocking {
        for (protocol in RemoteProtocol.entries) for (wrongHost in listOf(true, false)) {
            Fixture("X25519MLKEM768").use { server ->
                val seen = mutableListOf<BackupTlsOutcome>()
                assertTrue(runCatching {
                    destination(
                        protocol, BackupTlsMode.PREFER_HYBRID, server, seen,
                        hostname = if (wrongHost) "wrong.test" else "backup.test",
                        trustFixture = wrongHost,
                    ).testConnection()
                }.isFailure)
                assertEquals(1, server.connections.get())
                assertTrue(server.requests.isEmpty())
                assertTrue(seen.isEmpty())
            }
        }
    }

    @Test
    fun StandardHttpsWorksWithClassicalPeerWithoutHybridRetry() = runBlocking {
        for (protocol in RemoteProtocol.entries) Fixture("X25519").use { server ->
            val backend = destination(protocol, BackupTlsMode.STANDARD, server)
            assertEquals(BackupTlsOutcome.STANDARD, backend.testConnection())
            assertFalse(backend.usedTlsFallback)
            assertEquals(1, server.requests.size)
            assertEquals(1, server.connections.get())
        }
    }

    private suspend fun checkBackupTransfer(server: Fixture, backend: RemoteBackupDestination) {
        val local = File.createTempFile("fixture-", ".zip", device.targetContext.cacheDir)
        val downloaded = File.createTempFile("restored-fixture-", ".zip", device.targetContext.cacheDir)
        try {
            local.outputStream().use {
                BackupCrypto.encrypt(ByteArrayInputStream("fixture data".toByteArray()), it,
                    "fixture-password", BackupCrypto.KdfParams(memoryKiB = 32, iterations = 1))
            }
            assertTrue(backend.publish(local, "61000000-0000-0000-0000-000000000000", 7) { true })
            val entries = backend.list()
            assertEquals(server.requests.map { it.method + " " + it.path }.toString(), 1, entries.size)
            val entry = entries.single()
            backend.download(entry, downloaded)
            assertArrayEquals(local.readBytes(), downloaded.readBytes())
            assertTrue(server.requests.any { it.method == "PUT" && it.body.isNotEmpty() })
        } finally {
            local.delete()
            downloaded.delete()
        }
    }

    private fun destination(
        protocol: RemoteProtocol,
        mode: BackupTlsMode,
        server: Fixture,
        seen: MutableList<BackupTlsOutcome> = mutableListOf(),
        hostname: String = "backup.test",
        trustFixture: Boolean = true,
    ): RemoteBackupDestination {
        val trust = server.trustManager(trustFixture)
        val standard = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }
        val policy = NetworkPolicy(
            enabled = { true }, recordAttempt = { _, _ -> true },
            recordHandshake = { _, _, attempt -> seen.add(attempt.outcome) },
        )
        val client = policy.createBackupClient().newBuilder()
            .dns(Dns { listOf(InetAddress.getByName("127.0.0.1")) })
            .proxy(Proxy.NO_PROXY)
            .sslSocketFactory(standard.socketFactory, trust).build()
        return RemoteBackupDestination(
            RemoteBackupConfig(
                protocol, "https://$hostname:${server.port}/${if (protocol == RemoteProtocol.WEBDAV) "dav" else ""}",
                "fixture-user", "fixture-secret", bucket = "fixture-bucket", tlsMode = mode,
            ),
            BackupNetworkPurpose.UPLOAD,
            BackupRequestTransport(policy, client) { trust },
        )
    }

    private data class Received(
        val method: String,
        val path: String,
        val headers: Map<String, String>,
        val body: ByteArray,
    )

    private inner class Fixture(group: String) : Closeable {
        private val password = "test-only".toCharArray()
        private val keys = KeyStore.getInstance("PKCS12").apply {
            device.context.assets.open("pqt-backup-fixture.p12").use { load(it, password) }
        }
        private val tls = SSLContext.getInstance("TLSv1.3",
            BouncyCastleJsseProvider(BouncyCastleProvider())).apply {
            val manager = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
            manager.init(keys, password)
            init(manager.keyManagers, null, null)
        }
        private val listener = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val port: Int = listener.localPort
        val connections = AtomicInteger()
        val requests = Collections.synchronizedList(mutableListOf<Received>())
        private val objects = mutableMapOf<String, ByteArray>()
        private val thread = Thread {
            while (!listener.isClosed) {
                val raw = runCatching { listener.accept() }.getOrNull() ?: break
                connections.incrementAndGet()
                raw.use {
                    runCatching {
                        val socket = tls.socketFactory.createSocket(raw, "backup.test", raw.port, true) as SSLSocket
                        socket.use {
                            socket.useClientMode = false
                            socket.soTimeout = 5_000
                            val bc = socket as BCSSLSocket
                            bc.parameters = bc.parameters.apply {
                                namedGroups = arrayOf(group)
                                protocols = arrayOf("TLSv1.3")
                            }
                            handle(socket)
                        }
                    } // A declined TLS handshake is part of the suite.
                }
            }
        }.apply { isDaemon = true; start() }

        fun trustManager(trustFixture: Boolean): X509ExtendedTrustManager =
            TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).run {
                init(if (trustFixture) keys else null)
                trustManagers.filterIsInstance<X509ExtendedTrustManager>().single()
            }

        private fun handle(socket: SSLSocket) {
            val stream = socket.inputStream.buffered()
            val line = stream.line()
            val (method, path) = line.split(' ')
            val headers = linkedMapOf<String, String>()
            while (true) {
                val next = stream.line()
                if (next.isEmpty()) break
                headers[next.substringBefore(':').lowercase()] = next.substringAfter(':').trim()
            }
            val body = stream.readNBytes(headers["content-length"]?.toInt() ?: 0)
            requests += Received(method, path, headers, body)

            val source = headers["x-amz-copy-source"]
            var status = "200 OK"
            val outgoing = when {
                method == "PROPFIND" -> {
                    status = "207 Multi-Status"
                    val xml = objects.filterKeys { it.startsWith("/dav/") && it.endsWith(".zip") }
                        .entries.joinToString("") { (key, value) -> dav(key, value.size) }
                    "<D:multistatus xmlns:D=\"DAV:\">${dav("/dav/", null)}$xml</D:multistatus>".toByteArray()
                }
                method == "MOVE" -> {
                    objects[URI(headers.getValue("destination")).path] = objects.getValue(path)
                    objects.remove(path)
                    status = "201 Created"
                    byteArrayOf()
                }
                method == "PUT" && source != null -> {
                    objects[path] = objects.getValue(source)
                    "<CopyObjectResult><ETag>fixture</ETag></CopyObjectResult>".toByteArray()
                }
                method == "PUT" -> {
                    objects[path] = body
                    byteArrayOf()
                }
                method == "GET" && "list-type=2" in path -> {
                    val entries = objects.filterKeys { it.startsWith("/fixture-bucket/") && it.endsWith(".zip") }
                        .entries.joinToString("") { (key, value) ->
                            "<Contents><Key>${key.substringAfter("/fixture-bucket/")}</Key>" +
                                "<Size>${value.size}</Size></Contents>"
                        }
                    "<ListBucketResult><IsTruncated>false</IsTruncated>$entries</ListBucketResult>".toByteArray()
                }
                method == "GET" -> objects.getValue(path)
                method == "DELETE" -> {
                    objects.remove(path)
                    status = "204 No Content"
                    byteArrayOf()
                }
                else -> error("Unexpected fixture method: $method")
            }
            socket.outputStream.apply {
                write("HTTP/1.1 $status\r\nContent-Length: ${outgoing.size}\r\nConnection: close\r\n\r\n".toByteArray())
                write(outgoing)
                flush()
            }
        }

        private fun dav(path: String, size: Int?): String =
            "<D:response><D:href>$path</D:href><D:propstat><D:prop>" +
                (if (size == null) "<D:resourcetype><D:collection/></D:resourcetype>" else
                    "<D:resourcetype/><D:getcontentlength>$size</D:getcontentlength>") +
                "</D:prop><D:status>HTTP/1.1 200 OK</D:status></D:propstat></D:response>"

        private fun InputStream.line(): String {
            val result = StringBuilder()
            while (true) {
                val next = read()
                if (next < 0) throw EOFException()
                if (next == '\n'.code) return result.toString().removeSuffix("\r")
                check(result.length < 16_384)
                result.append(next.toChar())
            }
        }

        override fun close() {
            listener.close()
            thread.join(6_000)
        }
    }
}
