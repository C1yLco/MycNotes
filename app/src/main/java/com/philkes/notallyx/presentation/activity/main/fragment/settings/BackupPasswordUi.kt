package com.philkes.notallyx.presentation.activity.main.fragment.settings

import android.content.Context
import android.os.Build
import android.text.InputType
import android.text.method.PasswordTransformationMethod
import android.view.LayoutInflater
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputLayout.END_ICON_PASSWORD_TOGGLE
import com.philkes.notallyx.R
import com.philkes.notallyx.databinding.DialogImportBinding
import com.philkes.notallyx.presentation.setCancelButton
import com.philkes.notallyx.utils.backup.isBackupPasswordSet

internal fun EditText.configureBackupPasswordInput() {
    // Passwords must not survive instance state or be offered to the system autofill service.
    isSaveEnabled = false
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
    }
    imeOptions = imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
    setRawInputType(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
    transformationMethod = PasswordTransformationMethod.getInstance()
}

internal fun showRestorePasswordDialog(
    context: Context,
    inflater: LayoutInflater,
    preset: String,
    requirePassword: Boolean,
    onImport: (String, Boolean) -> Unit,
): AlertDialog {
    val layout = DialogImportBinding.inflate(inflater)
    layout.InputText.configureBackupPasswordInput()
    layout.InputTextLayout.endIconMode = END_ICON_PASSWORD_TOGGLE
    layout.InputTextLayout.hint = context.getString(R.string.restore_manual_password)
    layout.Message.apply {
        isVisible = true
        setText(
            if (requirePassword) R.string.restore_password_hint_remote
            else R.string.restore_password_hint_local
        )
    }
    val hasPreset = isBackupPasswordSet(preset)
    layout.UseBackupPreset.apply {
        isVisible = hasPreset
        isChecked = hasPreset
        layout.InputTextLayout.isVisible = !hasPreset
        setOnCheckedChangeListener { _, usePreset ->
            if (usePreset) {
                layout.InputText.text.clear()
                layout.InputTextLayout.error = null
            }
            layout.InputTextLayout.isVisible = !usePreset
        }
    }
    return MaterialAlertDialogBuilder(context)
        .setTitle(R.string.restore_password)
        .setView(layout.root)
        .setPositiveButton(R.string.import_backup, null)
        .setCancelButton()
        .show()
        .apply {
            getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val password =
                    if (hasPreset && layout.UseBackupPreset.isChecked) preset
                    else layout.InputText.text.toString()
                if (requirePassword && !isBackupPasswordSet(password)) {
                    layout.InputTextLayout.error = context.getString(R.string.restore_password_required)
                } else {
                    layout.InputText.text.clear()
                    dismiss()
                    onImport(password, layout.CheckDuplicates.isChecked)
                }
            }
            setOnDismissListener { layout.InputText.text.clear() }
        }
}
