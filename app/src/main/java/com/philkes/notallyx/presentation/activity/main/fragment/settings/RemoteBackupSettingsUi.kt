package com.philkes.notallyx.presentation.activity.main.fragment.settings

import android.content.Context
import android.view.View
import android.view.WindowManager
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.philkes.notallyx.R
import com.philkes.notallyx.databinding.DialogRemoteBackupBinding
import com.philkes.notallyx.databinding.FragmentSettingsBinding
import com.philkes.notallyx.presentation.repeatOnLifecycleScope
import com.philkes.notallyx.presentation.showToast
import com.philkes.notallyx.presentation.viewmodel.preference.NotallyXPreferences
import com.philkes.notallyx.utils.backup.isBackupPasswordSet
import com.philkes.notallyx.utils.backup.remote.RemoteBackup
import com.philkes.notallyx.utils.backup.remote.RemoteBackupConfig
import com.philkes.notallyx.utils.backup.remote.RemoteBackupDestination
import com.philkes.notallyx.utils.backup.remote.RemoteBackupSettings
import com.philkes.notallyx.utils.backup.remote.RemoteBackupWork
import com.philkes.notallyx.utils.backup.remote.RemoteProtocol
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun Fragment.setupRemoteBackup(
    binding: FragmentSettingsBinding,
    preferences: NotallyXPreferences,
    restore: (RemoteBackupConfig, RemoteBackup) -> Unit,
) {
    val context = requireContext()
    val destination = binding.RemoteDestination
    val backupNow = binding.RemoteBackupNow
    val restoreRow = binding.RemoteRestore
    destination.Title.setText(R.string.remote_destination)
    destination.Value.setText(R.string.disabled)
    backupNow.Title.setText(R.string.remote_backup_now)
    backupNow.Value.isVisible = false
    restoreRow.Title.setText(R.string.remote_restore)
    restoreRow.Value.isVisible = false

    fun updateDestination(config: RemoteBackupConfig?) {
        val protocol = when (config?.protocol) {
            RemoteProtocol.S3 -> getString(R.string.remote_s3)
            RemoteProtocol.WEBDAV -> getString(R.string.remote_webdav)
            null -> null
        }
        destination.Value.text = when {
            protocol == null -> getString(R.string.disabled)
            config?.enabled == true -> getString(R.string.remote_schedule_on, protocol)
            else -> getString(R.string.remote_schedule_off, protocol)
        }
    }

    viewLifecycleOwner.repeatOnLifecycleScope {
        launch {
            try {
                WorkManager.getInstance(context)
                    .getWorkInfosForUniqueWorkFlow(RemoteBackupWork.MANUAL)
                    .collect { work ->
                        val status = when {
                            work.any { it.state == WorkInfo.State.RUNNING } -> R.string.remote_running
                            work.any { !it.state.isFinished } -> R.string.remote_queued
                            work.size == 1 && work.single().state == WorkInfo.State.SUCCEEDED ->
                                R.string.remote_backup_verified
                            work.size == 1 && work.single().state == WorkInfo.State.FAILED ->
                                R.string.remote_backup_failed
                            else -> null
                        }
                        backupNow.Value.isVisible = status != null
                        status?.let { backupNow.Value.setText(it) }
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                backupNow.Value.isVisible = false
            }
        }
    }

    runRemoteAction {
        updateDestination(withContext(Dispatchers.IO) { RemoteBackupSettings.load(context) })
    }
    destination.root.setOnClickListener {
        runRemoteAction {
            val config = withContext(Dispatchers.IO) { RemoteBackupSettings.load(context) }
            showRemoteConfiguration(config, preferences, ::updateDestination)
        }
    }
    backupNow.root.setOnClickListener {
        runRemoteAction {
            val config = withContext(Dispatchers.IO) { RemoteBackupSettings.load(context) }
            when {
                config?.enabled != true -> showToast(R.string.remote_enable_first)
                !isBackupPasswordSet(preferences.backupPassword.value) ->
                    showToast(R.string.remote_password_needed)
                else -> {
                    RemoteBackupWork.enqueue(context)
                    showToast(R.string.remote_queued)
                }
            }
        }
    }
    restoreRow.root.setOnClickListener {
        runRemoteAction {
            val config = withContext(Dispatchers.IO) { RemoteBackupSettings.load(context) }
            if (config == null) {
                showToast(R.string.remote_configure_first)
                return@runRemoteAction
            }
            restoreRow.root.isEnabled = false
            try {
                showToast(R.string.remote_loading)
                val backups = RemoteBackupDestination(config).list()
                if (backups.isEmpty()) {
                    showToast(R.string.remote_empty)
                } else {
                    val dialog = MaterialAlertDialogBuilder(context)
                        .setTitle(R.string.remote_restore)
                        .setItems(backups.map {
                            getString(R.string.remote_restore_entry, it.displayTime,
                                android.text.format.Formatter.formatFileSize(context, it.size))
                        }.toTypedArray()) { _, index -> restore(config, backups[index]) }
                        .setNegativeButton(R.string.cancel, null)
                        .create()
                    showForView(dialog)
                }
            } finally {
                restoreRow.root.isEnabled = true
            }
        }
    }
}

private fun Fragment.showRemoteConfiguration(
    previous: RemoteBackupConfig?,
    preferences: NotallyXPreferences,
    onSaved: (RemoteBackupConfig) -> Unit,
) {
    val context = requireContext()
    val fields = DialogRemoteBackupBinding.inflate(layoutInflater)
    fields.Endpoint.setText(previous?.endpoint.orEmpty())
    fields.Username.setText(previous?.username.orEmpty())
    fields.Secret.setText(previous?.secret.orEmpty())
    fields.Region.setText(previous?.region?.ifBlank { "us-east-1" } ?: "us-east-1")
    fields.Bucket.setText(previous?.bucket.orEmpty())
    fields.Prefix.setText(previous?.prefix.orEmpty())
    fields.Keep.setText((previous?.keep ?: 7).toString())
    fields.PathStyle.isChecked = previous?.pathStyle ?: true
    fields.Enabled.isChecked = previous?.enabled ?: false

    fun showProtocol(s3: Boolean) {
        fields.S3Options.isVisible = s3
        fields.EndpointLabel.hint = getString(if (s3) R.string.remote_s3_endpoint else R.string.remote_dav_url)
        fields.UsernameLabel.hint = getString(if (s3) R.string.remote_access_key else R.string.remote_username)
        fields.SecretLabel.hint = getString(if (s3) R.string.remote_secret_key else R.string.remote_password)
    }
    fields.Protocol.check(if (previous?.protocol == RemoteProtocol.WEBDAV) R.id.WebDav else R.id.S3)
    showProtocol(fields.Protocol.checkedRadioButtonId == R.id.S3)
    fields.Protocol.setOnCheckedChangeListener { _, id ->
        showProtocol(id == R.id.S3)
        fields.Username.text?.clear()
        fields.Secret.text?.clear()
    }

    fun readConfig(): RemoteBackupConfig? {
        val s3 = fields.Protocol.checkedRadioButtonId == R.id.S3
        val config = RemoteBackupConfig(
            protocol = if (s3) RemoteProtocol.S3 else RemoteProtocol.WEBDAV,
            endpoint = fields.Endpoint.text.toString().trim(),
            username = fields.Username.text.toString().trim(),
            secret = fields.Secret.text.toString(),
            bucket = if (s3) fields.Bucket.text.toString().trim() else "",
            region = if (s3) fields.Region.text.toString().trim() else "",
            prefix = if (s3) fields.Prefix.text.toString().trim().trim('/') else "",
            pathStyle = s3 && fields.PathStyle.isChecked,
            keep = fields.Keep.text.toString().toIntOrNull() ?: 0,
            enabled = fields.Enabled.isChecked,
        )
        try {
            config.validate()
        } catch (_: IllegalArgumentException) {
            showToast(R.string.remote_invalid_config)
            return null
        }
        return config
    }

    val dialog = createRemoteBackupDialog(context, fields)
    dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    showForView(dialog)
    val save = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
    val test = dialog.getButton(AlertDialog.BUTTON_NEUTRAL)

    save.setOnClickListener {
        val config = readConfig() ?: return@setOnClickListener
        if (config.enabled && !isBackupPasswordSet(preferences.backupPassword.value)) {
            showToast(R.string.remote_password_needed)
            return@setOnClickListener
        }
        runRemoteAction {
            save.isEnabled = false
            test.isEnabled = false
            try {
                withContext(Dispatchers.IO) { RemoteBackupWork.save(context, config) }
                onSaved(config)
                dialog.dismiss()
            } finally {
                save.isEnabled = true
                test.isEnabled = true
            }
        }
    }
    test.setOnClickListener {
        val config = readConfig() ?: return@setOnClickListener
        runRemoteAction {
            test.isEnabled = false
            try {
                RemoteBackupDestination(config).testConnection()
                if (dialog.isShowing) showToast(R.string.remote_test_success)
            } finally {
                test.isEnabled = true
            }
        }
    }
}

internal fun createRemoteBackupDialog(
    context: Context,
    fields: DialogRemoteBackupBinding,
): AlertDialog =
    MaterialAlertDialogBuilder(context)
        .setTitle(R.string.remote_destination)
        .setView(fields.root)
        .setNegativeButton(R.string.cancel, null)
        .setNeutralButton(R.string.remote_test, null)
        .setPositiveButton(R.string.save, null)
        .create()
        .apply {
            setOnShowListener {
                // AlertDialogLayout reserves only the button panel's minimum height before
                // measuring the form. Keep the stacked actions visible when the form scrolls.
                val actions =
                    listOf(
                        AlertDialog.BUTTON_POSITIVE,
                        AlertDialog.BUTTON_NEUTRAL,
                        AlertDialog.BUTTON_NEGATIVE,
                    )
                val separator =
                    context.resources.getDimensionPixelSize(R.dimen.design_separator_size)
                findViewById<View>(R.id.buttonPanel)?.minimumHeight =
                    actions.sumOf { getButton(it).minimumHeight + separator }
            }
        }

private fun Fragment.runRemoteAction(action: suspend () -> Unit) {
    viewLifecycleOwner.lifecycleScope.launch {
        try {
            action()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            showToast(R.string.remote_operation_failed)
        }
    }
}

private fun Fragment.showForView(dialog: AlertDialog) {
    val lifecycle = viewLifecycleOwner.lifecycle
    val observer = object : DefaultLifecycleObserver {
        override fun onDestroy(owner: LifecycleOwner) {
            dialog.dismiss()
        }
    }
    lifecycle.addObserver(observer)
    dialog.setOnDismissListener { lifecycle.removeObserver(observer) }
    dialog.show()
}
