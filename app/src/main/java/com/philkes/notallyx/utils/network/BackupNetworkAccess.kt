package com.philkes.notallyx.utils.network

import android.content.Context
import android.content.SharedPreferences
import java.io.IOException
import okhttp3.HttpUrl
import okhttp3.OkHttpClient

internal data class NetworkUse(val time: Long, val host: String, val purpose: BackupNetworkPurpose)

internal class BackupNetworkAccess private constructor(private val store: SharedPreferences) {
    private val lock = Any()

    val client: OkHttpClient = NetworkPolicy({ enabled }, ::recordAttempt, lock).createBackupClient()

    val enabled: Boolean
        get() = store.getBoolean("enabled", false)

    fun setEnabled(enabled: Boolean) = synchronized(lock) {
        if (!enabled) client.dispatcher.cancelAll()
        if (!store.edit().putBoolean("enabled", enabled).commit()) {
            store.edit().putBoolean("enabled", false).apply()
            client.dispatcher.cancelAll()
            throw IOException("Could not save network consent")
        }
    }

    fun recentUses(): List<NetworkUse> =
        store.getString("recent", null).orEmpty().lineSequence().mapNotNull { line ->
            val fields = line.split('\t')
            val time = fields.getOrNull(0)?.toLongOrNull() ?: return@mapNotNull null
            val host = fields.getOrNull(1) ?: return@mapNotNull null
            val purpose = BackupNetworkPurpose.entries.firstOrNull { it.name == fields.getOrNull(2) }
                ?: return@mapNotNull null
            NetworkUse(time, host, purpose)
        }.toList()

    private fun recordAttempt(url: HttpUrl, purpose: BackupNetworkPurpose): Boolean {
        val recent = listOf(NetworkUse(System.currentTimeMillis(), url.host, purpose)) +
            recentUses().take(MAX_USES - 1)
        // Persist the attempt before DNS or connection establishment.
        val encoded = recent.joinToString("\n") { "${it.time}\t${it.host}\t${it.purpose.name}" }
        return store.edit().putString("recent", encoded).commit()
    }

    companion object {
        private const val MAX_USES = 50

        @Volatile
        private var instance: BackupNetworkAccess? = null

        fun get(context: Context): BackupNetworkAccess =
            instance ?: synchronized(this) {
                instance ?: BackupNetworkAccess(
                    context.applicationContext.getSharedPreferences("backup_network", Context.MODE_PRIVATE)
                ).also { instance = it }
            }
    }
}
