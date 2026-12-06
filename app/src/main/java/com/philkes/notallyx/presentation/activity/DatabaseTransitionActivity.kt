package com.philkes.notallyx.presentation.activity

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.philkes.notallyx.NotallyXApplication
import com.philkes.notallyx.R
import com.philkes.notallyx.presentation.appearance.applyRandomAccent
import com.philkes.notallyx.data.DatabaseReplacement
import com.philkes.notallyx.data.DatabaseReplacementFiles
import com.philkes.notallyx.data.NotallyDatabase
import com.philkes.notallyx.databinding.ActivityDatabaseTransitionBinding
import com.philkes.notallyx.presentation.activity.main.MainActivity
import com.philkes.notallyx.presentation.showToast
import com.philkes.notallyx.presentation.viewmodel.preference.BiometricLock
import com.philkes.notallyx.presentation.viewmodel.preference.NotallyXPreferences
import com.philkes.notallyx.presentation.viewmodel.preference.Theme
import com.philkes.notallyx.utils.copyToLarge
import com.philkes.notallyx.utils.log
import com.philkes.notallyx.utils.migrateAllAttachments
import com.philkes.notallyx.utils.security.DecryptionException
import com.philkes.notallyx.utils.security.EncryptionException
import com.philkes.notallyx.utils.security.convertDatabaseFile
import com.philkes.notallyx.utils.security.getInitializedCipherForDecryption
import com.philkes.notallyx.utils.security.isUnencryptedDatabase
import com.philkes.notallyx.utils.showErrorDialog
import java.io.File
import javax.crypto.Cipher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.ext.android.inject

class DatabaseTransitionActivity : AppCompatActivity() {

    private val preferences: NotallyXPreferences by inject()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        when (preferences.theme.value) {
            Theme.SUPER_DARK -> theme.applyStyle(R.style.AppTheme_SuperDark, true)
            else -> theme.applyStyle(R.style.AppTheme, true)
        }

        applyRandomAccent(preferences.randomAccent.value)
        val binding = ActivityDatabaseTransitionBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val actionName = intent.getStringExtra(EXTRA_ACTION)
        val action =
            actionName?.let { DatabaseAction.valueOf(it) } ?: DatabaseAction.ENABLE_DATA_IN_PUBLIC

        val enableBiometricLock =
            if (intent.hasExtra(EXTRA_ENABLE_BIOMETRIC_LOCK)) {
                intent.getBooleanExtra(EXTRA_ENABLE_BIOMETRIC_LOCK, false)
            } else {
                action == DatabaseAction.ENABLE_BIOMETRIC_LOCK
            }

        val encryptDatabase =
            if (intent.hasExtra(EXTRA_ENCRYPT_DATABASE)) {
                intent.getBooleanExtra(EXTRA_ENCRYPT_DATABASE, false)
            } else {
                action == DatabaseAction.ENABLE_BIOMETRIC_LOCK
            }

        val cipher = pendingCipher
        pendingCipher = null

        val messageResId =
            when (action) {
                DatabaseAction.ENABLE_DATA_IN_PUBLIC -> R.string.moving_database_to_external
                DatabaseAction.DISABLE_DATA_IN_PUBLIC -> R.string.moving_database_to_internal
                DatabaseAction.ENABLE_BIOMETRIC_LOCK,
                DatabaseAction.DISABLE_BIOMETRIC_LOCK -> {
                    if (encryptDatabase) R.string.encrypting_database_biometric
                    else R.string.decrypting_database_biometric
                }
            }
        binding.TransitionText.setText(messageResId)

        val notallyXApplication = application as NotallyXApplication
        lifecycleScope.launch {
            try {
                when (action) {
                    DatabaseAction.ENABLE_DATA_IN_PUBLIC ->
                        enableDataInPublic(notallyXApplication, preferences)
                    DatabaseAction.DISABLE_DATA_IN_PUBLIC ->
                        disableDataInPublic(notallyXApplication, preferences)
                    DatabaseAction.ENABLE_BIOMETRIC_LOCK,
                    DatabaseAction.DISABLE_BIOMETRIC_LOCK -> {
                        if (encryptDatabase) {
                            requireNotNull(cipher) { "Missing cipher for biometric encryption" }
                            enableBiometricsEncryption(notallyXApplication, preferences, cipher)
                        } else {
                            if (preferences.biometricLockEncryptsDb.value) {
                                disableBiometricsEncryption(
                                    notallyXApplication,
                                    preferences,
                                    cipher,
                                    keepBiometricLockEnabled = enableBiometricLock,
                                )
                            } else {
                                preferences.biometricLockEncryptsDb.save(false)
                                preferences.biometricLock.save(
                                    if (enableBiometricLock) BiometricLock.ENABLED
                                    else BiometricLock.DISABLED
                                )
                            }
                        }
                        notallyXApplication.locked.value = false
                        showToast(
                            if (enableBiometricLock && !encryptDatabase)
                                R.string.biometrics_decrypted_success
                            else if (enableBiometricLock) R.string.biometrics_setup_success
                            else R.string.biometrics_disable_success
                        )
                    }
                }
                launchMainActivity()
            } catch (e: Exception) {
                notallyXApplication.log(TAG, throwable = e)
                when (e) {
                    is EncryptionException -> {
                        val dialog =
                            showErrorDialog(
                                e,
                                R.string.biometrics_setup_failure,
                                getString(
                                    R.string.biometrics_setup_failure_encrypt,
                                    getString(R.string.report_bug),
                                ),
                            )
                        dialog?.setOnDismissListener { launchMainActivity() }
                            ?: launchMainActivity()
                    }
                    is DecryptionException -> {
                        val dialog =
                            showErrorDialog(
                                e,
                                R.string.biometrics_setup_failure,
                                getString(
                                    R.string.biometrics_setup_failure_decrypt,
                                    getString(R.string.report_bug),
                                ),
                            )
                        dialog?.setOnDismissListener { launchMainActivity() }
                            ?: launchMainActivity()
                    }
                    else -> {
                        val dialog =
                            showErrorDialog(
                                e,
                                R.string.error,
                                e.message ?: "Database migration failed",
                            )
                        dialog?.setOnDismissListener { launchMainActivity() }
                            ?: launchMainActivity()
                    }
                }
            }
        }
    }

    private fun launchMainActivity() {
        val intent =
            Intent(this, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_FRAGMENT_TO_OPEN, R.id.Settings)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
        startActivity(intent)
        finish()
    }

    companion object {
        private const val TAG = "DatabaseTransitionActivity"
        const val EXTRA_ACTION = "notallyx.intent.extra.DATABASE_ACTION"
        const val EXTRA_ENABLE_BIOMETRIC_LOCK = "notallyx.intent.extra.ENABLE_BIOMETRIC_LOCK"
        const val EXTRA_ENCRYPT_DATABASE = "notallyx.intent.extra.ENCRYPT_DATABASE"
        private var pendingCipher: Cipher? = null

        fun start(
            context: Context,
            enableBiometricLock: Boolean,
            encryptDatabase: Boolean,
            cipher: Cipher? = null,
        ) {
            pendingCipher = cipher
            val action =
                if (enableBiometricLock) DatabaseAction.ENABLE_BIOMETRIC_LOCK
                else DatabaseAction.DISABLE_BIOMETRIC_LOCK
            val intent =
                Intent(context, DatabaseTransitionActivity::class.java).apply {
                    putExtra(EXTRA_ACTION, action.name)
                    putExtra(EXTRA_ENABLE_BIOMETRIC_LOCK, enableBiometricLock)
                    putExtra(EXTRA_ENCRYPT_DATABASE, encryptDatabase)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                }
            context.startActivity(intent)
        }

        fun start(context: Context, action: DatabaseAction, cipher: Cipher? = null) {
            pendingCipher = cipher
            val intent =
                Intent(context, DatabaseTransitionActivity::class.java).apply {
                    putExtra(EXTRA_ACTION, action.name)
                    if (action == DatabaseAction.ENABLE_BIOMETRIC_LOCK) {
                        putExtra(EXTRA_ENABLE_BIOMETRIC_LOCK, true)
                        putExtra(EXTRA_ENCRYPT_DATABASE, true)
                    } else if (action == DatabaseAction.DISABLE_BIOMETRIC_LOCK) {
                        putExtra(EXTRA_ENABLE_BIOMETRIC_LOCK, false)
                        putExtra(EXTRA_ENCRYPT_DATABASE, false)
                    }
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                }
            context.startActivity(intent)
        }

        suspend fun enableDataInPublic(
            app: Application,
            preferences: NotallyXPreferences,
            callback: (() -> Unit)? = null,
        ) {
            withContext(Dispatchers.IO) {
                val database = checkNotNull(NotallyDatabase.getDatabase(app).value)
                NotallyDatabase.startReplacement()
                try {
                    database.checkpointForReplacement()
                    NotallyDatabase.clearInstance()
                    val targetDirectory = NotallyDatabase.getExternalDatabaseFile(app).parentFile
                    NotallyDatabase.getExternalDatabaseFiles(app).forEach { it.delete() }
                    val internalDatabaseFiles = NotallyDatabase.getInternalDatabaseFiles(app)
                    internalDatabaseFiles.forEach {
                        it.copyToLarge(File(targetDirectory, it.name), overwrite = true)
                    }
                    val notallyDatabase =
                        NotallyDatabase.getFreshDatabase(
                            app,
                            true,
                            preferences.biometricLock.value,
                        )
                    val ping =
                        try {
                            notallyDatabase.ping()
                        } catch (e: Exception) {
                            throw RuntimeException(
                                "Moving internal '${internalDatabaseFiles.map { it.name }}' to public '$targetDirectory' folder failed",
                                e,
                            )
                        } finally {
                            notallyDatabase.close()
                        }
                    if (!ping) {
                        throw RuntimeException(
                            "Moving internal '${internalDatabaseFiles.map { it.name }}' to public '$targetDirectory' folder failed"
                        )
                    }
                    app.migrateAllAttachments(toPrivate = false)
                } catch (e: Exception) {
                    NotallyDatabase.postNewInstance(app, dataInPublic = false)
                    throw e
                }
            }
            NotallyDatabase.postNewInstance(app, dataInPublic = true)
            preferences.dataInPublicFolder.save(true)
            callback?.invoke()
        }

        suspend fun disableDataInPublic(
            app: Application,
            preferences: NotallyXPreferences,
            callback: (() -> Unit)? = null,
        ) {
            withContext(Dispatchers.IO) {
                val database = checkNotNull(NotallyDatabase.getDatabase(app).value)
                NotallyDatabase.startReplacement()
                try {
                    database.checkpointForReplacement()
                    NotallyDatabase.clearInstance()
                    val targetDirectory = NotallyDatabase.getInternalDatabaseFile(app).parentFile
                    NotallyDatabase.getInternalDatabaseFiles(app).forEach { it.delete() }
                    val externalDatabaseFiles = NotallyDatabase.getExternalDatabaseFiles(app)
                    externalDatabaseFiles.forEach {
                        it.copyToLarge(File(targetDirectory, it.name), overwrite = true)
                    }
                    val notallyDatabase =
                        NotallyDatabase.getFreshDatabase(
                            app,
                            false,
                            preferences.biometricLock.value,
                        )
                    val ping =
                        try {
                            notallyDatabase.ping()
                        } catch (e: Exception) {
                            throw RuntimeException(
                                "Moving public '${externalDatabaseFiles.map { it.name }}' to internal '$targetDirectory' folder failed",
                                e,
                            )
                        } finally {
                            notallyDatabase.close()
                        }
                    if (!ping) {
                        throw RuntimeException(
                            "Moving public '${externalDatabaseFiles.map { it.name }}' to internal '$targetDirectory' folder failed"
                        )
                    }
                    app.migrateAllAttachments(toPrivate = true)
                } catch (e: Exception) {
                    NotallyDatabase.postNewInstance(app, dataInPublic = true)
                    throw e
                }
            }
            NotallyDatabase.postNewInstance(app, dataInPublic = false)
            preferences.dataInPublicFolder.save(false)
            callback?.invoke()
        }

        suspend fun enableBiometricsEncryption(
            app: Application,
            preferences: NotallyXPreferences,
            cipher: Cipher,
        ) {
            try {
                replaceEncryption(app, DatabaseReplacement.ENCRYPT) {
                    preferences.iv.saveChecked(cipher.iv)
                    preferences.databaseEncryptionKey.init(cipher)
                }
            } catch (e: Exception) {
                throw EncryptionException("Database encryption failed", e)
            }
        }

        suspend fun disableBiometricsEncryption(
            app: Application,
            preferences: NotallyXPreferences,
            cipher: Cipher? = null,
            keepBiometricLockEnabled: Boolean = false,
            callback: (() -> Unit)? = null,
        ) {
            val replacement =
                if (keepBiometricLockEnabled) DatabaseReplacement.DECRYPT_KEEP_LOCK
                else DatabaseReplacement.DECRYPT
            try {
                if (preferences.biometricLockEncryptsDb.value) {
                    replaceEncryption(app, replacement) {
                        val decryptor =
                            cipher
                                ?: getInitializedCipherForDecryption(
                                    iv = requireNotNull(preferences.iv.value)
                                )
                        decryptor.doFinal(preferences.databaseEncryptionKey.value)
                    }
                } else {
                    withContext(Dispatchers.IO) {
                        preferences.biometricLock.saveChecked(
                            if (keepBiometricLockEnabled) BiometricLock.ENABLED
                            else BiometricLock.DISABLED
                        )
                    }
                }
            } catch (e: Exception) {
                throw DecryptionException("Database decryption failed", e)
            }
            callback?.invoke()
        }

        private suspend fun replaceEncryption(
            app: Application,
            replacement: DatabaseReplacement,
            getKey: () -> ByteArray,
        ) =
            withContext(Dispatchers.IO) {
                NotallyDatabase.withStartupBlocked {
                    check(NotallyDatabase.openDatabase(app)) { "Database is unavailable" }
                    val database = checkNotNull(NotallyDatabase.instance.value)
                    val files =
                        DatabaseReplacementFiles(app, NotallyDatabase.getCurrentDatabaseFile(app))
                    val encrypt = replacement == DatabaseReplacement.ENCRYPT
                    check(files.live.isUnencryptedDatabase(app) == encrypt) {
                        "Database format changed before conversion"
                    }
                    NotallyDatabase.startReplacement()
                    try {
                        database.checkpointForReplacement()
                        NotallyDatabase.clearInstance()
                        val key = getKey()
                        try {
                            convertDatabaseFile(files.live, files.staged, key, encrypt)
                            files.replaceConverted(replacement)
                        } finally {
                            key.fill(0)
                        }
                    } finally {
                        NotallyDatabase.endReplacement()
                        // Startup resolves both a completed swap and any failure before the swap.
                        NotallyDatabase.openDatabase(app, retry = true)
                    }
                    check(NotallyDatabase.instance.value != null) {
                        "Could not reopen database after replacement"
                    }
                }
            }
    }
}

enum class DatabaseAction {
    ENABLE_DATA_IN_PUBLIC,
    DISABLE_DATA_IN_PUBLIC,
    ENABLE_BIOMETRIC_LOCK,
    DISABLE_BIOMETRIC_LOCK,
}
