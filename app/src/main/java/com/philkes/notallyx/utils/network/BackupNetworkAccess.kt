package com.philkes.notallyx.utils.network

import android.content.Context
import android.content.SharedPreferences
import java.io.IOException
import okhttp3.HttpUrl

internal data class NetworkUse(
    val time: Long,
    val host: String,
    val purpose: BackupNetworkPurpose,
    val outcome: BackupTlsOutcome? = null,
    val attemptId: String? = null,
)

internal class BackupNetworkAccess private constructor(private val store: SharedPreferences) {
    private val lock = Any()

    private var generation = 0L
    val transport = BackupRequestTransport(NetworkPolicy(
        { enabled }, ::recordAttempt, lock, { generation }, ::recordTlsAttempt, ::recordHandshake,
    ))

    val enabled: Boolean
        get() = store.getBoolean("enabled", false)

    fun setEnabled(enabled: Boolean) = synchronized(lock) {
        generation++
        if (!enabled) transport.cancelAll()
        if (!store.edit().putBoolean("enabled", enabled).commit()) {
            store.edit().putBoolean("enabled", false).apply()
            transport.cancelAll()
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
            val outcome = BackupTlsOutcome.entries.firstOrNull { it.name == fields.getOrNull(3) }
            val id = fields.getOrNull(4)?.takeIf { it.isNotBlank() }
            NetworkUse(time, host, purpose, outcome, id)
        }.toList()

    private fun recordAttempt(url: HttpUrl, purpose: BackupNetworkPurpose): Boolean =
        addNetworkUse(NetworkUse(System.currentTimeMillis(), authority(url), purpose))

    private fun recordTlsAttempt(
        url: HttpUrl,
        purpose: BackupNetworkPurpose,
        attempt: BackupTlsAttempt,
    ): Boolean = addNetworkUse(
        NetworkUse(System.currentTimeMillis(), authority(url), purpose, attemptId = attempt.id)
    )

    private fun recordHandshake(
        url: HttpUrl,
        purpose: BackupNetworkPurpose,
        attempt: BackupTlsAttempt,
    ): Boolean {
        val recent = recentUses()
        return saveNetworkUses(recent.map {
            if (it.attemptId == attempt.id && it.host == authority(url) && it.purpose == purpose)
                it.copy(outcome = attempt.outcome) else it
        }.let { updated ->
            // An overlapping operation can displace an old entry between connection and send.
            if (updated.none { it.attemptId == attempt.id }) {
                listOf(NetworkUse(System.currentTimeMillis(), authority(url), purpose, attempt.outcome, attempt.id)) +
                    updated.take(MAX_USES - 1)
            } else updated
        })
    }

    private fun authority(url: HttpUrl): String =
        (if (':' in url.host) "[${url.host}]" else url.host) + ":${url.port}"

    private fun addNetworkUse(use: NetworkUse): Boolean =
        saveNetworkUses(listOf(use) + recentUses().take(MAX_USES - 1))

    private fun saveNetworkUses(uses: List<NetworkUse>): Boolean {
        val encoded = uses.joinToString("\n") {
            "${it.time}\t${it.host}\t${it.purpose.name}\t${it.outcome?.name.orEmpty()}\t${it.attemptId.orEmpty()}"
        }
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
