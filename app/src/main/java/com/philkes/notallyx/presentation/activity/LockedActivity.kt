package com.philkes.notallyx.presentation.activity

import android.app.Activity
import android.app.KeyguardManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.View.INVISIBLE
import android.view.View.VISIBLE
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.viewbinding.ViewBinding
import com.philkes.notallyx.NotallyXApplication
import com.philkes.notallyx.data.NotallyDatabase
import com.philkes.notallyx.presentation.appearance.applyRandomAccent
import com.philkes.notallyx.presentation.viewmodel.preference.NotallyXPreferences
import com.philkes.notallyx.presentation.viewmodel.preference.applyNotesTheme
import com.philkes.notallyx.presentation.viewmodel.progress.MigrationProgress
import com.philkes.notallyx.utils.security.AuthenticatorProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.ext.android.inject

abstract class LockedActivity<T : ViewBinding> : AppCompatActivity() {

    private lateinit var notallyXApplication: NotallyXApplication
    private lateinit var biometricAuthenticationActivityResultLauncher:
        ActivityResultLauncher<Intent>

    val migrationProgress: StateFlow<MigrationProgress?>
        field = MutableStateFlow<MigrationProgress?>(null)

    protected fun setMigrationProgress(progress: MigrationProgress?) {
        migrationProgress.value = progress
    }

    internal lateinit var binding: T
    internal val preferences: NotallyXPreferences by inject()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        initViewModel()
        notallyXApplication = (application as NotallyXApplication)
        applyNotesTheme(preferences)
        biometricAuthenticationActivityResultLauncher =
            registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
                if (result.resultCode == Activity.RESULT_OK) {
                    unlock()
                } else {
                    finish()
                }
            }
        applyRandomAccent(preferences.randomAccent.value)
    }

    open fun initViewModel() {}

    override fun onResume() {
        super.onResume()
        if (!::binding.isInitialized) return
        if (NotallyDatabase.instance.value != null) {
            updateLockScreen()
        } else {
            hide()
            lifecycleScope.launch {
                val ready =
                    withContext(Dispatchers.IO) { NotallyDatabase.openDatabase(application) }
                if (isFinishing || isDestroyed) return@launch
                if (!ready) {
                    openDatabaseRecovery()
                } else if (
                    lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
                ) {
                    updateLockScreen()
                }
            }
        }
    }

    private fun updateLockScreen() {
        if (preferences.isLockEnabled && hasToAuthenticateWithBiometric()) {
            hide()
            showLockScreen()
        } else {
            show()
        }
    }

    override fun onPause() {
        super.onPause()
        if (
            ::binding.isInitialized && preferences.isLockEnabled && notallyXApplication.locked.value
        ) {
            hide()
        }
    }

    open fun showLockScreen() {
        try {
            AuthenticatorProvider.instance.authenticate(
                this,
                preferences.iv.value,
                isForDecrypt = true,
                onSuccess = { unlock() },
                onError = { finish() },
            )
        } catch (e: Exception) {
            lifecycleScope.launch {
                val failed =
                    withContext(Dispatchers.IO) {
                        if (!preferences.biometricLockEncryptsDb.value) return@withContext false
                        NotallyDatabase.withStartupBlocked {
                            NotallyDatabase.clearInstance()
                            !NotallyDatabase.openDatabase(application, retry = true)
                        }
                    }
                if (failed) openDatabaseRecovery() else finish()
            }
        }
    }

    private fun openDatabaseRecovery() {
        if (isFinishing || isDestroyed) return
        startActivity(
            Intent(this, DatabaseRecoveryActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            }
        )
        finish()
    }

    private fun unlock() {
        notallyXApplication.locked.value = false
        show()
    }

    protected fun show() {
        binding.root.visibility = VISIBLE
    }

    protected fun hide() {
        binding.root.visibility = INVISIBLE
    }

    private fun hasToAuthenticateWithBiometric(): Boolean {
        return ContextCompat.getSystemService(this, KeyguardManager::class.java)?.let {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP_MR1) {
                (it.isDeviceLocked || notallyXApplication.locked.value)
            } else {
                false
            }
        } ?: false
    }
}
