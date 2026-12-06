package com.philkes.notallyx.utils.network

import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.net.ssl.X509ExtendedTrustManager
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import okhttp3.ConnectionPool
import okhttp3.ConnectionSpec
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.TlsVersion
import org.bouncycastle.tls.TlsFatalAlertReceived

/** All variants share the base dispatcher, so revoking network permission cancels each of them. */
internal class BackupRequestTransport(
    private val policy: NetworkPolicy,
    private val base: OkHttpClient = policy.createBackupClient(),
    private val platformTrust: () -> X509ExtendedTrustManager = ::backupPlatformTrust,
) {
    private val standard by lazy { client(BackupTlsOutcome.STANDARD) }
    private val fallback by lazy { client(BackupTlsOutcome.STANDARD_FALLBACK) }
    private fun client(
        outcome: BackupTlsOutcome,
        factory: HybridBackupSocketFactory? = null,
        trust: X509ExtendedTrustManager? = null,
    ): OkHttpClient = base.newBuilder().apply {
        if (outcome != BackupTlsOutcome.STANDARD) {
            connectionPool(ConnectionPool(0, 1, TimeUnit.SECONDS))
            protocols(listOf(Protocol.HTTP_1_1))
        }
        if (factory != null && trust != null) {
            sslSocketFactory(factory, trust)
            connectionSpecs(listOf(
                ConnectionSpec.Builder(ConnectionSpec.MODERN_TLS)
                    .tlsVersions(TlsVersion.TLS_1_3)
                    .build(),
            ))
        }
        addNetworkInterceptor { chain ->
            val request = chain.request()
            val attempt = request.tag(BackupTlsAttempt::class.java)
                ?: throw NetworkDeniedException()
            val connection = chain.connection() ?: throw NetworkDeniedException()
            if (attempt.outcome != outcome || connection.handshake() == null) {
                throw NetworkDeniedException()
            }
            if (factory != null &&
                (!factory.verified(connection.socket()) ||
                    connection.handshake()?.tlsVersion != TlsVersion.TLS_1_3)
            ) throw HybridUnavailableException()
            if (!attempt.enteredNetwork.compareAndSet(false, true)) throw NetworkDeniedException()
            policy.recordAuthenticated(request, attempt, chain.call().isCanceled())
            chain.proceed(request)
        }
    }.build()

    fun cancelAll() = base.dispatcher.cancelAll()

    // Keep the response consumer inside the coroutine cancellation hook to cover long bodies.
    suspend fun <T> execute(
        request: Request,
        mode: BackupTlsMode,
        read: (Response, BackupTlsOutcome) -> T,
    ): T {
        val lease = policy.lease()
        if (mode == BackupTlsMode.STANDARD) {
            return attempt(standard, request, BackupTlsOutcome.STANDARD, lease, false, read)
        }
        return try {
            val trust = platformTrust()
            // Per-call factory: even an alert from another request cannot cause fallback.
            val factory = HybridBackupSocketFactory(trust)
            attempt(
                client(BackupTlsOutcome.HYBRID, factory, trust),
                request, BackupTlsOutcome.HYBRID, lease,
                allowPeerDecline = mode == BackupTlsMode.PREFER_HYBRID,
                read = read, hybridFactory = factory,
            )
        } catch (_: BeforeNetworkPeerDecline) {
            currentCoroutineContext().ensureActive()
            attempt(fallback, request, BackupTlsOutcome.STANDARD_FALLBACK, lease, false, read)
        } catch (e: java.security.GeneralSecurityException) {
            throw HybridUnavailableException(e)
        } catch (e: LinkageError) {
            throw HybridUnavailableException(e)
        }
    }

    private suspend fun <T> attempt(
        client: OkHttpClient,
        request: Request,
        outcome: BackupTlsOutcome,
        lease: Long,
        allowPeerDecline: Boolean,
        read: (Response, BackupTlsOutcome) -> T,
        hybridFactory: HybridBackupSocketFactory? = null,
    ): T = coroutineScope {
        currentCoroutineContext().ensureActive()
        val tlsAttempt = BackupTlsAttempt(outcome, lease)
        val call = client.newCall(request.newBuilder().tag(BackupTlsAttempt::class.java, tlsAttempt).build())
        val cancellation = launch(Dispatchers.Default, start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                call.cancel()
            }
        }
        try {
            val response = try {
                call.execute()
            } catch (e: TlsFatalAlertReceived) {
                currentCoroutineContext().ensureActive()
                if (hybridFactory?.peerDeclinedBeforeAuthentication(e) == true) {
                    // A generic rejection does not prove the server lacks hybrid support.
                    // Prefer permits this one early peer alert, never a trust exception.
                    if (allowPeerDecline && !call.isCanceled() && !tlsAttempt.enteredNetwork.get()) {
                        throw BeforeNetworkPeerDecline()
                    }
                    throw HybridUnavailableException(e)
                }
                throw e
            }
            response.use {
                if (!tlsAttempt.enteredNetwork.get()) throw NetworkDeniedException()
                read(it, outcome)
            }
        } finally {
            cancellation.cancel()
        }
    }

    private class BeforeNetworkPeerDecline : IOException()
}
