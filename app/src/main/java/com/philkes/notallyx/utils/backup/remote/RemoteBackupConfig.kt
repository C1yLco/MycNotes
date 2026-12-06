package com.philkes.notallyx.utils.backup.remote

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.philkes.notallyx.utils.network.BackupTlsMode
import java.io.IOException
import java.util.UUID
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject

internal enum class RemoteProtocol {
    S3,
    WEBDAV,
}

internal data class RemoteBackupConfig(
    val protocol: RemoteProtocol,
    val endpoint: String,
    val username: String,
    val secret: String,
    val bucket: String = "",
    val region: String = "us-east-1",
    val prefix: String = "",
    val pathStyle: Boolean = true,
    val keep: Int = 7,
    val enabled: Boolean = false,
    val tlsMode: BackupTlsMode = BackupTlsMode.STANDARD,
    val revision: String = "",
) {
    fun url(): HttpUrl {
        val url = requireNotNull(endpoint.toHttpUrlOrNull())
        require(url.isHttps && url.username.isEmpty() && url.password.isEmpty())
        require(url.query == null && url.fragment == null)
        return url
    }

    fun validate() {
        val url = url()
        require(username.isNotBlank() && secret.isNotBlank() && keep in 1..365)
        if (protocol == RemoteProtocol.S3) {
            require(username.matches(Regex("[A-Za-z0-9._-]+")))
            require(bucket.matches(Regex("[a-z0-9][a-z0-9.-]{1,61}[a-z0-9]")))
            require(region.matches(Regex("[a-z0-9-]+")))
            require(prefix.isEmpty() || prefix.split('/').all {
                it.isNotEmpty() && it != "." && it != ".."
            })
            if (!pathStyle) url.newBuilder().host("$bucket.${url.host}").build()
        } else {
            require(':' !in username)
        }
    }
}

@Suppress("DEPRECATION")
internal object RemoteBackupSettings {
    private val lock = Any()
    private var store: SharedPreferences? = null

    private fun preferences(context: Context): SharedPreferences =
        store ?: EncryptedSharedPreferences.create(
            context.applicationContext,
            "remote_backup",
            MasterKey.Builder(context.applicationContext)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build(),
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        ).also { store = it }

    fun load(context: Context): RemoteBackupConfig? = synchronized(lock) {
        val encoded = preferences(context).getString("destination", null) ?: return null
        val json = JSONObject(encoded)
        RemoteBackupConfig(
            RemoteProtocol.valueOf(json.getString("protocol")),
            json.getString("endpoint"),
            json.getString("username"),
            json.getString("secret"),
            json.getString("bucket"),
            json.getString("region"),
            json.getString("prefix"),
            json.getBoolean("pathStyle"),
            json.getInt("keep"),
            json.getBoolean("enabled"),
            BackupTlsMode.valueOf(json.optString("tlsMode", BackupTlsMode.STANDARD.name)),
            json.optString("revision", ""),
        ).also { it.validate() }
    }

    fun save(context: Context, config: RemoteBackupConfig) = synchronized(lock) {
        config.validate()
        val prefs = preferences(context)
        val json = JSONObject()
            .put("protocol", config.protocol.name)
            .put("endpoint", config.endpoint)
            .put("username", config.username)
            .put("secret", config.secret)
            .put("bucket", config.bucket)
            .put("region", config.region)
            .put("prefix", config.prefix)
            .put("pathStyle", config.pathStyle)
            .put("keep", config.keep)
            .put("enabled", config.enabled)
            .put("tlsMode", config.tlsMode.name)
            .put("revision", config.revision)
        if (!prefs.edit().putString("destination", json.toString()).commit()) {
            throw IOException("Could not save remote backup settings")
        }
    }

    fun installationId(context: Context): String = synchronized(lock) {
        val prefs = preferences(context)
        prefs.getString("installation", null) ?: UUID.randomUUID().toString().also { id ->
            if (!prefs.edit().putString("installation", id).commit()) {
                throw IOException("Could not save remote backup installation ID")
            }
        }
    }
}
