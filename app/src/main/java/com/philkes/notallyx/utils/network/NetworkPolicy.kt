package com.philkes.notallyx.utils.network

import java.io.IOException
import java.net.Proxy
import java.util.concurrent.TimeUnit
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

internal enum class BackupNetworkPurpose {
    UPLOAD,
    RESTORE,
    CONNECTION_TEST,
}

internal data class BackupNetworkRequest(val purpose: BackupNetworkPurpose, val destination: HttpUrl)

internal class NetworkDeniedException : IOException("Network access is disabled or unauthorized")

internal class NetworkPolicy(
    private val enabled: () -> Boolean,
    private val recordAttempt: (HttpUrl, BackupNetworkPurpose) -> Boolean,
    private val lock: Any = Any(),
    private val currentLease: () -> Long = { 0L },
    private val recordTlsAttempt: (HttpUrl, BackupNetworkPurpose, BackupTlsAttempt) -> Boolean =
        { url, purpose, _ -> recordAttempt(url, purpose) },
    private val recordHandshake: (HttpUrl, BackupNetworkPurpose, BackupTlsAttempt) -> Boolean =
        { _, _, _ -> true },
) {
    fun lease(): Long = synchronized(lock) {
        if (!enabled()) throw NetworkDeniedException()
        currentLease()
    }

    fun recordAuthenticated(request: Request, attempt: BackupTlsAttempt, canceled: Boolean) {
        synchronized(lock) {
            val backup = request.tag(BackupNetworkRequest::class.java)
            if (canceled || attempt.lease != currentLease() ||
                backup == null || !allows(enabled(), request.url, backup)
            ) throw NetworkDeniedException()
            if (!recordHandshake(request.url, backup.purpose, attempt)) {
                throw IOException("Could not record verified backup transport")
            }
        }
    }

    fun createBackupClient(): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(Interceptor(::intercept))
            .proxy(Proxy.NO_PROXY)
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .callTimeout(3, TimeUnit.MINUTES)
            .build()

    private fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val backup = request.tag(BackupNetworkRequest::class.java)
        synchronized(lock) {
            val attempt = request.tag(BackupTlsAttempt::class.java)
            if (
                chain.call().isCanceled() ||
                    (attempt != null && attempt.lease != currentLease()) ||
                    backup == null ||
                    !allows(enabled(), request.url, backup)
            ) {
                throw NetworkDeniedException()
            }
            val recorded = if (attempt == null) recordAttempt(request.url, backup.purpose)
                else recordTlsAttempt(request.url, backup.purpose, attempt)
            if (!recorded) {
                throw IOException("Could not record backup network attempt")
            }
        }
        return chain.proceed(request)
    }

    companion object {
        fun allows(enabled: Boolean, url: HttpUrl, backup: BackupNetworkRequest?): Boolean =
            enabled && backup != null && url.isHttps && backup.destination.isHttps &&
                url.username.isEmpty() && url.password.isEmpty() &&
                url.host == backup.destination.host && url.port == backup.destination.port
    }
}
