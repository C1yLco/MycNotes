package com.philkes.notallyx.utils.network

import java.io.IOException
import java.net.Proxy
import java.util.concurrent.TimeUnit
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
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
) {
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
            if (
                chain.call().isCanceled() ||
                    backup == null ||
                    !allows(enabled(), request.url, backup)
            ) {
                throw NetworkDeniedException()
            }
            if (!recordAttempt(request.url, backup.purpose)) {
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
