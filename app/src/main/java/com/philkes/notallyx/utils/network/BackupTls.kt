package com.philkes.notallyx.utils.network

import java.io.IOException
import java.net.InetAddress
import java.net.Socket
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.cert.X509Certificate
import java.util.Collections
import java.util.UUID
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509ExtendedTrustManager
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.jsse.BCSSLSocket
import org.bouncycastle.jsse.provider.BouncyCastleJsseProvider
import org.bouncycastle.tls.AlertDescription
import org.bouncycastle.tls.TlsFatalAlertReceived

internal enum class BackupTlsMode { STANDARD, PREFER_HYBRID, REQUIRE_HYBRID }

internal enum class BackupTlsOutcome { STANDARD, HYBRID, STANDARD_FALLBACK }

internal class BackupTlsAttempt(val outcome: BackupTlsOutcome, val lease: Long) {
    val id: String = UUID.randomUUID().toString()
    val enteredNetwork = AtomicBoolean()
}

internal class HybridUnavailableException(cause: Throwable? = null) :
    SSLHandshakeException("Verified hybrid HTTPS is unavailable") {
    init {
        if (cause != null) initCause(cause)
    }
}

internal fun backupPlatformTrust(): X509ExtendedTrustManager =
    TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).run {
        init(null as KeyStore?)
        trustManagers.filterIsInstance<X509ExtendedTrustManager>().singleOrNull()
            ?: throw HybridUnavailableException()
    }

/**
 * Wraps OkHttp's actual connection. Each socket gets a new JSSE context with no PSK or reusable
 * sessions. BCJSSE 1.84 will accept only a key share from its offered agreements. Because the
 * only offered group is X25519MLKEM768, the negotiated group follows from OkHttp's successful
 * full TLS 1.3 handshake. The network interceptor checks provenance after that single handshake
 * and before any request write. Never start a second handshake on the same BCJSSE socket.
 */
internal class HybridBackupSocketFactory(private val platformTrust: X509ExtendedTrustManager) :
    SSLSocketFactory() {

    private val provider = BouncyCastleJsseProvider(BouncyCastleProvider())
    private val owned = Collections.synchronizedMap(WeakHashMap<Socket, ObservedTrust>())
    private val createdSockets = AtomicInteger()
    private val anyCertificateChecked = AtomicBoolean()
    private val groups = arrayOf("X25519MLKEM768")
    private val tls13 = arrayOf("TLSv1.3")

    fun verified(socket: Socket): Boolean {
        val trust = owned[socket] ?: return false
        val tlsSocket = socket as? SSLSocket ?: return false
        val bc = socket as? BCSSLSocket ?: return false
        return trust.serverCertificateChecked && isRestricted(bc) &&
            tlsSocket.session.protocol == "TLSv1.3" && tlsSocket.session.peerCertificates.isNotEmpty()
    }

    fun peerDeclinedBeforeAuthentication(error: TlsFatalAlertReceived): Boolean =
        error.alertDescription == AlertDescription.handshake_failure &&
            createdSockets.get() == 1 &&
            !anyCertificateChecked.get()

    private fun isRestricted(socket: BCSSLSocket): Boolean = socket.parameters.run {
        namedGroups.contentEquals(groups) && protocols.contentEquals(tls13) &&
            endpointIdentificationAlgorithm == "HTTPS"
    }

    private fun newContext(trust: X509ExtendedTrustManager): SSLContext =
        SSLContext.getInstance("TLSv1.3", provider).apply { init(null, arrayOf<TrustManager>(trust), null) }

    override fun createSocket(
        raw: Socket,
        host: String,
        port: Int,
        autoClose: Boolean,
    ): Socket {
        var socket: SSLSocket? = null
        var configured = false
        val trust = ObservedTrust(platformTrust, anyCertificateChecked)
        createdSockets.incrementAndGet()
        try {
            val context = newContext(trust)
            socket = context.socketFactory.createSocket(raw, host, port, autoClose) as? SSLSocket
                ?: throw HybridUnavailableException()
            val bc = socket as? BCSSLSocket ?: throw HybridUnavailableException()
            socket.useClientMode = true
            bc.parameters = bc.parameters.apply {
                protocols = tls13
                namedGroups = groups
                endpointIdentificationAlgorithm = "HTTPS"
            }
            if (!isRestricted(bc)) throw HybridUnavailableException()
            owned[socket] = trust
            configured = true
            return socket
        } catch (e: GeneralSecurityException) {
            throw HybridUnavailableException(e)
        } finally {
            if (!configured) {
                runCatching { socket?.close() }
                // A failed factory must not leave its underlying connection alive.
                runCatching { raw.close() }
            }
        }
    }

    override fun getSupportedCipherSuites(): Array<String> =
        newContext(platformTrust).socketFactory.supportedCipherSuites

    override fun getDefaultCipherSuites(): Array<String> =
        newContext(platformTrust).socketFactory.defaultCipherSuites

    private fun unsupported(): Nothing = throw HybridUnavailableException()
    override fun createSocket(): Socket = unsupported()
    override fun createSocket(host: String, port: Int): Socket = unsupported()
    override fun createSocket(host: InetAddress, port: Int): Socket = unsupported()
    override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket =
        unsupported()
    override fun createSocket(host: InetAddress, port: Int, localHost: InetAddress, localPort: Int): Socket =
        unsupported()

    private class ObservedTrust(
        private val delegate: X509ExtendedTrustManager,
        private val anyCertificateChecked: AtomicBoolean,
    ) : X509ExtendedTrustManager() {
        @Volatile var serverCertificateChecked = false
            private set

        private fun markServerCertificate() {
            anyCertificateChecked.set(true)
            serverCertificateChecked = true
        }

        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String, socket: Socket) {
            markServerCertificate()
            delegate.checkServerTrusted(chain, authType, socket)
        }

        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String, engine: SSLEngine) {
            markServerCertificate()
            delegate.checkServerTrusted(chain, authType, engine)
        }

        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
            // No host means Android network security policy and endpoint verification cannot
            // apply; do not allow a provider to silently use this trust-manager overload.
            markServerCertificate()
            throw java.security.cert.CertificateException("Server trust requires a connection")
        }

        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String, socket: Socket) =
            delegate.checkClientTrusted(chain, authType, socket)
        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String, engine: SSLEngine) =
            delegate.checkClientTrusted(chain, authType, engine)
        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) =
            delegate.checkClientTrusted(chain, authType)
        override fun getAcceptedIssuers(): Array<X509Certificate> = delegate.acceptedIssuers
    }
}
