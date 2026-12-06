package com.philkes.notallyx.presentation.activity

import android.app.KeyguardManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.FrameLayout
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.philkes.notallyx.R
import com.philkes.notallyx.presentation.appearance.applyRandomAccent
import com.philkes.notallyx.data.DatabaseReplacementFiles
import com.philkes.notallyx.data.NotallyDatabase
import com.philkes.notallyx.databinding.DialogDatabaseRecoveryPasswordBinding
import com.philkes.notallyx.presentation.activity.main.MainActivity
import com.philkes.notallyx.presentation.showToast
import com.philkes.notallyx.presentation.viewmodel.preference.NotallyXPreferences
import com.philkes.notallyx.presentation.viewmodel.preference.Theme
import com.philkes.notallyx.utils.backup.BackupAuthenticationException
import com.philkes.notallyx.utils.backup.BackupCryptoException
import com.philkes.notallyx.utils.backup.UnsupportedBackupVersionException
import com.philkes.notallyx.utils.backup.latestRecoveryBackup
import com.philkes.notallyx.utils.backup.publishBackup
import com.philkes.notallyx.utils.backup.restoreRecoveryBackup
import com.philkes.notallyx.utils.getDocumentFolder
import com.philkes.notallyx.utils.log
import com.philkes.notallyx.utils.sha256Hash
import java.io.File
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class DatabaseRecoveryActivity : AppCompatActivity() {
    private val export =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri == null) showOptions() else exportSnapshot(uri)
        }

    private var authenticating = false
    private val authenticate =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            authenticating = false
            if (it.resultCode == RESULT_OK) retry(explicit = false) else finish()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (NotallyXPreferences.getInstance(this).theme.value == Theme.SUPER_DARK) {
            theme.applyStyle(R.style.AppTheme_SuperDark, true)
        }
        setContentView(FrameLayout(this))
        applyRandomAccent(NotallyXPreferences.getInstance(this).randomAccent.value)
        if (savedInstanceState == null) {
            val preferences = NotallyXPreferences.getInstance(this)
            val keyguard = getSystemService(KeyguardManager::class.java)
            @Suppress("DEPRECATION")
            val credential =
                if (preferences.isLockEnabled && keyguard?.isDeviceSecure == true) {
                    keyguard.createConfirmDeviceCredentialIntent(
                        getString(R.string.database_recovery_title),
                        null,
                    )
                } else null
            if (credential != null) {
                authenticating = true
                authenticate.launch(credential)
            } else retry(explicit = false)
        } else {
            authenticating = savedInstanceState.getBoolean(AUTHENTICATING)
            if (!authenticating) showOptions()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean(AUTHENTICATING, authenticating)
        super.onSaveInstanceState(outState)
    }

    private fun showOptions() {
        if (isFinishing || isDestroyed) return
        val dialog =
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.database_recovery_title)
                .setMessage(R.string.database_recovery_message)
                .setPositiveButton(R.string.database_recovery_retry) { _, _ -> retry() }
                .setNegativeButton(R.string.database_recovery_restore) { _, _ -> confirmRestore() }
                .setNeutralButton(R.string.database_recovery_export) { _, _ ->
                    export.launch(null)
                }
                .create()
        dialog.setOnCancelListener { finish() }
        dialog.show()
    }

    private fun retry(explicit: Boolean = true) = runRecovery {
        if (
            withContext(Dispatchers.IO) {
                NotallyDatabase.openDatabase(application, retry = explicit)
            }
        ) {
            openMain()
        } else {
            showOptions()
        }
    }

    private fun confirmRestore() = runRecovery {
        val uri = withContext(Dispatchers.IO) { latestRecoveryBackup() }
        if (uri == null) {
            showMessage(R.string.database_recovery_no_backup)
        } else {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.database_recovery_restore)
                .setMessage(R.string.database_recovery_restore_confirm)
                .setPositiveButton(R.string.database_recovery_restore) { _, _ ->
                    restore(uri, null)
                }
                .setNegativeButton(R.string.cancel) { _, _ -> showOptions() }
                .setOnCancelListener { showOptions() }
                .show()
        }
    }

    private fun restore(uri: Uri, password: String?) = runRecovery {
        try {
            withContext(Dispatchers.IO) { application.restoreRecoveryBackup(uri, password) }
        } catch (e: BackupAuthenticationException) {
            promptForPassword(uri, R.string.backup_authentication_failed)
            return@runRecovery
        } catch (e: BackupCryptoException) {
            application.log("DatabaseRecovery", throwable = e)
            showMessage(
                if (e is UnsupportedBackupVersionException) R.string.backup_version_unsupported
                else R.string.backup_authentication_failed
            )
            return@runRecovery
        } catch (e: net.lingala.zip4j.exception.ZipException) {
            if (e.type != net.lingala.zip4j.exception.ZipException.Type.WRONG_PASSWORD) throw e
            promptForPassword(uri, if (password != null) R.string.wrong_password else null)
            return@runRecovery
        }
        check(
            withContext(Dispatchers.IO) { NotallyDatabase.openDatabase(application, retry = true) }
        )
        openMain()
    }

    private fun promptForPassword(uri: Uri, message: Int?) {
        val binding = DialogDatabaseRecoveryPasswordBinding.inflate(layoutInflater)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.backup_password)
            .apply { message?.let { setMessage(it) } }
            .setView(binding.root)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                restore(uri, binding.Password.text.toString())
            }
            .setNegativeButton(R.string.cancel) { _, _ -> showOptions() }
            .setOnCancelListener { showOptions() }
            .show()
    }

    private fun exportSnapshot(uri: Uri) = runRecovery {
        withContext(Dispatchers.IO) {
            val snapshot =
                requireNotNull(
                    NotallyDatabase.recoveryCopy
                        ?: DatabaseReplacementFiles(
                                application,
                                NotallyDatabase.getCurrentDatabaseFile(application),
                            )
                            .preserve()
                )
            val folder = requireNotNull(getDocumentFolder(uri))
            check(folder.isDirectory)
            val archive = File.createTempFile("recovery-snapshot", ".zip", cacheDir)
            try {
                val sourceFiles = snapshot.walkTopDown().filter { it.isFile }.associateBy {
                    it.relativeTo(snapshot).invariantSeparatorsPath
                }
                check(sourceFiles.isNotEmpty())
                ZipOutputStream(archive.outputStream()).use { zip ->
                    sourceFiles.forEach { (name, file) ->
                        zip.putNextEntry(ZipEntry(name))
                        file.inputStream().use { it.copyTo(zip) }
                        zip.closeEntry()
                    }
                }
                java.util.zip.ZipFile(archive).use { zip ->
                    check(zip.size() == sourceFiles.size)
                    sourceFiles.forEach { (name, file) ->
                        val entry = requireNotNull(zip.getEntry(name))
                        val hash = zip.getInputStream(entry).sha256Hash()
                        check(hash.contentEquals(file.sha256Hash()))
                    }
                }
                publishBackup(folder, "MycNotes-database-recovery-${UUID.randomUUID()}.zip", archive)
            } finally {
                archive.delete()
            }
        }
        showToast(R.string.database_recovery_exported)
        showOptions()
    }

    private fun runRecovery(action: suspend () -> Unit) {
        lifecycleScope.launch {
            val progress =
                MaterialAlertDialogBuilder(this@DatabaseRecoveryActivity)
                    .setMessage(R.string.database_recovery_working)
                    .setCancelable(false)
                    .show()
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                application.log("DatabaseRecovery", throwable = e)
                showMessage(R.string.database_recovery_failed)
            } finally {
                progress.dismiss()
            }
        }
    }

    private fun showMessage(message: Int) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.database_recovery_title)
            .setMessage(message)
            .setPositiveButton(android.R.string.ok) { _, _ -> showOptions() }
            .setOnCancelListener { showOptions() }
            .show()
    }

    private companion object {
        const val AUTHENTICATING = "database_recovery_authenticating"
    }

    private fun openMain() {
        startActivity(
            Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            }
        )
        finish()
    }
}
