package com.philkes.notallyx.presentation.activity.main.fragment.settings

import android.Manifest
import android.app.Application
import android.content.ActivityNotFoundException
import android.content.ContextWrapper
import android.content.Intent
import android.content.Intent.ACTION_OPEN_DOCUMENT_TREE
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.Settings
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity.RESULT_OK
import androidx.core.net.toUri
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.work.ExistingWorkPolicy
import androidx.work.WorkManager
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textview.MaterialTextView
import com.philkes.notallyx.R
import com.philkes.notallyx.cancelAutoRemoveOldDeletedNotes
import com.philkes.notallyx.data.imports.Display
import com.philkes.notallyx.data.imports.FOLDER_OR_FILE_MIMETYPE
import com.philkes.notallyx.data.imports.ImportSource
import com.philkes.notallyx.data.imports.txt.APPLICATION_TEXT_MIME_TYPES
import com.philkes.notallyx.databinding.FragmentBackupSettingsBinding
import com.philkes.notallyx.databinding.FragmentSettingsBinding
import com.philkes.notallyx.presentation.activity.DatabaseAction
import com.philkes.notallyx.presentation.activity.DatabaseTransitionActivity
import com.philkes.notallyx.presentation.dp
import com.philkes.notallyx.presentation.format
import com.philkes.notallyx.presentation.getQuantityStringPlain
import com.philkes.notallyx.presentation.repeatOnLifecycleScope
import com.philkes.notallyx.presentation.setCancelButton
import com.philkes.notallyx.presentation.setEnabledSecureFlag
import com.philkes.notallyx.presentation.setupImportProgressDialog
import com.philkes.notallyx.presentation.showAndFocus
import com.philkes.notallyx.presentation.showDialog
import com.philkes.notallyx.presentation.showToast
import com.philkes.notallyx.presentation.view.misc.TextWithIconAdapter
import com.philkes.notallyx.presentation.viewmodel.main.fragment.SettingsViewModel
import com.philkes.notallyx.presentation.viewmodel.preference.BiometricLock
import com.philkes.notallyx.presentation.viewmodel.preference.LongPreference
import com.philkes.notallyx.presentation.viewmodel.preference.NotallyXPreferences
import com.philkes.notallyx.presentation.viewmodel.preference.NotallyXPreferences.Companion.EMPTY_PATH
import com.philkes.notallyx.presentation.viewmodel.preference.PeriodicBackup
import com.philkes.notallyx.presentation.viewmodel.preference.PeriodicBackup.Companion.BACKUP_MAX_MIN
import com.philkes.notallyx.presentation.viewmodel.preference.PeriodicBackup.Companion.BACKUP_PERIOD_DAYS_MIN
import com.philkes.notallyx.presentation.viewmodel.preference.PeriodicBackupsPreference
import com.philkes.notallyx.presentation.viewmodel.preference.usesDarkPalette
import com.philkes.notallyx.scheduleAutoRemoveOldDeletedNotes
import com.philkes.notallyx.utils.MIME_TYPE_JSON
import com.philkes.notallyx.utils.MIME_TYPE_ZIP
import com.philkes.notallyx.utils.backup.exportPreferences
import com.philkes.notallyx.utils.backup.isBackupPasswordSet
import com.philkes.notallyx.utils.catchNoBrowserInstalled
import com.philkes.notallyx.utils.copyToClipBoard
import com.philkes.notallyx.utils.getExternalCrashesDirectory
import com.philkes.notallyx.utils.getExtraBooleanFromBundleOrIntent
import com.philkes.notallyx.utils.getLastExceptionLog
import com.philkes.notallyx.utils.getLogFile
import com.philkes.notallyx.utils.getUriForFile
import com.philkes.notallyx.utils.isSystemInDarkMode
import com.philkes.notallyx.utils.openExternalMediaFolder
import com.philkes.notallyx.utils.reportBug
import com.philkes.notallyx.utils.security.ATTACHMENT_MIGRATION
import com.philkes.notallyx.utils.security.AttachmentStorage
import com.philkes.notallyx.utils.security.AuthenticatorProvider
import com.philkes.notallyx.utils.security.scheduleAttachmentMigration
import com.philkes.notallyx.utils.viewLogs
import com.philkes.notallyx.utils.wrapWithChooser
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.androidx.viewmodel.ext.android.viewModel

class SettingsFragment : Fragment() {

    private val model: SettingsViewModel by viewModel()
    private val isBackupSettings get() = arguments?.getBoolean("isBackupSettings") == true

    private lateinit var importBackupActivityResultLauncher: ActivityResultLauncher<Intent>
    private lateinit var importRawDatabaseActivityResultLauncher: ActivityResultLauncher<Intent>
    private lateinit var importOtherActivityResultLauncher: ActivityResultLauncher<Intent>
    private lateinit var exportBackupActivityResultLauncher: ActivityResultLauncher<Intent>
    private lateinit var chooseBackupFolderActivityResultLauncher: ActivityResultLauncher<Intent>
    private lateinit var setupLockActivityResultLauncher: ActivityResultLauncher<Intent>
    private lateinit var disableLockActivityResultLauncher: ActivityResultLauncher<Intent>
    private lateinit var exportSettingsActivityResultLauncher: ActivityResultLauncher<Intent>
    private lateinit var importSettingsActivityResultLauncher: ActivityResultLauncher<Intent>

    private lateinit var selectedImportSource: ImportSource

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        return if (isBackupSettings) {
            FragmentBackupSettingsBinding.inflate(inflater, container, false).root
        } else {
            FragmentSettingsBinding.inflate(inflater, container, false).root
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setupActivityResultLaunchers()
        if (isBackupSettings) {
            val binding = FragmentBackupSettingsBinding.bind(view)
            model.preferences.apply {
                setupBackup(binding)
                setupAutoBackups(binding)
                setupBackupEncryption(binding)
            }
            setupRemoteBackup(binding, model.preferences) { config, backup ->
                promptBackupPassword(requirePassword = true) { password, checkDuplicates ->
                    model.importRemoteBackup(config, backup, password, checkDuplicates)
                }
            }
        } else {
            val binding = FragmentSettingsBinding.bind(view)
            model.preferences.apply {
                setupAppearance(binding)
                setupStartupSplash(binding)
                setupContentDensity(binding)
                setupSecurity(binding)
                setupSettings(binding)
            }
            binding.BackupAndRestore.apply {
                Title.setText(R.string.backup_and_restore)
                Value.isVisible = false
                root.setOnClickListener { findNavController().navigate(R.id.BackupSettings) }
            }
            setupNetworkPrivacy(binding)
            setupAbout(binding)
        }
        val showImportBackupsFolder =
            getExtraBooleanFromBundleOrIntent(
                savedInstanceState,
                EXTRA_SHOW_IMPORT_BACKUPS_FOLDER,
                false,
            )
        showImportBackupsFolder.let {
            if (it) {
                model.refreshBackupsFolder(
                    requireContext(),
                    askForUriPermissions = ::askForUriPermissions,
                )
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (model.showRefreshBackupsFolderAfterThemeChange) {
            outState.putBoolean(EXTRA_SHOW_IMPORT_BACKUPS_FOLDER, true)
        }
    }

    private fun setupActivityResultLaunchers() {
        importBackupActivityResultLauncher =
            registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
                if (result.resultCode == RESULT_OK) {
                    result.data?.data?.let { importBackup(it) }
                }
            }
        importRawDatabaseActivityResultLauncher =
            registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
                if (result.resultCode == RESULT_OK) {
                    result.data?.data?.let { model.importRawDatabase(it, false) }
                }
            }
        importOtherActivityResultLauncher =
            registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
                if (result.resultCode == RESULT_OK) {
                    result.data?.data?.let { uri ->
                        model.importFromOtherApp(uri, selectedImportSource)
                    }
                }
            }
        exportBackupActivityResultLauncher =
            registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
                if (result.resultCode == RESULT_OK) {
                    result.data?.data?.let { uri ->
                        model.exportBackup(uri) {
                            // Continue with pending biometric action (enable/disable) after export
                            pendingBiometricContinuation?.invoke()
                            pendingBiometricContinuation = null
                        }
                    }
                } else {
                    // User canceled export picker; do not keep a stale continuation around
                    pendingBiometricContinuation = null
                }
            }
        chooseBackupFolderActivityResultLauncher =
            registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
                if (result.resultCode == RESULT_OK) {
                    result.data?.data?.let { uri ->
                        model.setupBackupsFolder(uri)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            activity?.let {
                                val permission = Manifest.permission.POST_NOTIFICATIONS
                                if (
                                    it.checkSelfPermission(permission) !=
                                        PackageManager.PERMISSION_GRANTED
                                ) {
                                    MaterialAlertDialogBuilder(it)
                                        .setMessage(
                                            R.string.please_grant_notally_notification_auto_backup
                                        )
                                        .setNegativeButton(R.string.skip, null)
                                        .setPositiveButton(R.string.continue_) { _, _ ->
                                            it.requestPermissions(arrayOf(permission), 0)
                                        }
                                        .show()
                                }
                            }
                        }
                    }
                } else {
                    if (
                        model.showRefreshBackupsFolderAfterThemeChange ||
                            model.previousBackupsFolder != null
                    ) {
                        model.cancelFolderSelection()
                    }
                }
            }
        setupLockActivityResultLauncher =
            registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
                showEnableBiometricLock()
            }
        disableLockActivityResultLauncher =
            registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
                showDisableBiometricLock()
            }
        exportSettingsActivityResultLauncher =
            registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
                if (result.resultCode == RESULT_OK) {
                    result.data?.data?.let { uri ->
                        if (requireContext().exportPreferences(model.preferences, uri)) {
                            showToast(R.string.export_settings_success)
                        } else {
                            showToast(R.string.export_settings_failure)
                        }
                    }
                }
            }
        importSettingsActivityResultLauncher =
            registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
                if (result.resultCode == RESULT_OK) {
                    result.data?.data?.let { uri ->
                        model.importPreferences(
                            requireContext(),
                            uri,
                            ::askForUriPermissions,
                            { showToast(R.string.import_settings_success) },
                        ) {
                            showToast(R.string.import_settings_failure)
                        }
                    }
                }
            }
    }

    private fun importBackup(uri: Uri) {
        when (requireContext().contentResolver.getType(uri)) {
            "text/xml" -> {
                model.importXmlBackup(uri)
            }

            MIME_TYPE_ZIP, "application/x-zip-compressed", "application/octet-stream", null -> {
                promptBackupPassword { password, checkDuplicates ->
                    model.importZipBackup(uri, password, checkDuplicates)
                }
            }
        }
    }

    private fun promptBackupPassword(
        requirePassword: Boolean = false,
        onImport: (String, Boolean) -> Unit,
    ) {
        showRestorePasswordDialog(
            requireContext(),
            layoutInflater,
            model.preferences.backupPassword.value,
            requirePassword,
            onImport,
        )
    }

    private fun NotallyXPreferences.setupStartupSplash(binding: FragmentSettingsBinding) {
        viewLifecycleOwner.repeatOnLifecycleScope {
            launch {
                combine(startupSplashEnabled.flow, startupSplashStyle.flow, startupSplashPace.flow) {
                    enabled, style, pace -> Triple(enabled, style, pace)
                }.collect { (enabled, style, pace) ->
                    val context = requireContext()
                    binding.StartupSplashEnabled.apply {
                        setup(startupSplashEnabled, enabled, context, layoutInflater) {
                            model.savePreference(startupSplashEnabled, it)
                        }
                        root.setOnClickListener { Toggle.isChecked = !Toggle.isChecked }
                    }
                    binding.StartupSplashStyle.apply {
                        root.isVisible = enabled
                        setup(startupSplashStyle, style, context) {
                            model.savePreference(startupSplashStyle, it)
                        }
                    }
                    binding.StartupSplashPace.apply {
                        root.isVisible = enabled
                        setup(startupSplashPace, pace, context) {
                            model.savePreference(startupSplashPace, it)
                        }
                    }
                }
            }
        }
    }

    private fun NotallyXPreferences.setupAppearance(binding: FragmentSettingsBinding) {
        viewLifecycleOwner.repeatOnLifecycleScope {
            launch {
                notesView.flow.collect { value ->
                    binding.View.setup(notesView, value, requireContext()) { newValue ->
                        model.savePreference(notesView, newValue)
                    }
                }
            }

            launch {
                theme.flow.collect { themeValue ->
                    binding.Theme.setup(
                        theme,
                        themeValue,
                        requireContext(),
                        layoutInflater,
                    ) { newThemeValue ->
                        model.savePreference(theme, newThemeValue)
                    }
                }
            }

            launch {
                oledBlack.flow.collect { enabled ->
                    binding.OledBlack.apply {
                        setup(oledBlack, enabled, requireContext(), layoutInflater) { checked ->
                            if (checked != oledBlack.value) {
                                viewLifecycleOwner.lifecycleScope.launch {
                                    withContext(Dispatchers.IO) { oledBlack.save(checked) }
                                    activity?.let { current ->
                                        if (theme.value.usesDarkPalette(current.isSystemInDarkMode())) {
                                            current.recreate()
                                        }
                                    }
                                }
                            }
                        }
                        Value.setText(
                            if (enabled) R.string.theme_oled_black_only_dark else R.string.disabled
                        )
                        root.setOnClickListener { Toggle.isChecked = !Toggle.isChecked }
                    }
                }
            }

            launch {
                combine(dateFormatOverview.flow, timeFormatOverview.flow) { date, time ->
                        Pair(date, time)
                    }
                    .collect { (date, time) ->
                        binding.DateFormatOverview.setupDateTimeFormat(
                            R.string.date_format_overview,
                            dateFormatOverview,
                            timeFormatOverview,
                            requireContext(),
                            layoutInflater,
                        ) { newDate, newTime ->
                            model.savePreference(dateFormatOverview, newDate)
                            model.savePreference(timeFormatOverview, newTime)
                        }
                    }
            }

            launch {
                combine(dateFormatNoteView.flow, timeFormatNoteView.flow) { date, time ->
                        Pair(date, time)
                    }
                    .collect { (date, time) ->
                        binding.DateFormatNoteView.setupDateTimeFormat(
                            R.string.date_format_note_view,
                            dateFormatNoteView,
                            timeFormatNoteView,
                            requireContext(),
                            layoutInflater,
                        ) { newDate, newTime ->
                            model.savePreference(dateFormatNoteView, newDate)
                            model.savePreference(timeFormatNoteView, newTime)
                        }
                    }
            }

            launch {
                textSizeNoteEditor.flow.collect { value ->
                    binding.TextSize.setupTextSizePreference(
                        textSizeNoteEditor,
                        requireContext(),
                        value = value,
                    ) { newValue ->
                        model.savePreference(textSizeNoteEditor, newValue)
                    }
                }
            }

            launch {
                textSizeOverview.flow.collect { value ->
                    binding.TextSizeOverview.setupTextSizePreference(
                        textSizeOverview,
                        requireContext(),
                        value = value,
                    ) { newValue ->
                        model.savePreference(textSizeOverview, newValue)
                    }
                }
            }

            launch {
                randomAccent.flow.collect { enabled ->
                    binding.RandomAccent.apply {
                        setup(randomAccent, enabled, requireContext(), layoutInflater) { checked ->
                            if (checked != randomAccent.value) {
                                viewLifecycleOwner.lifecycleScope.launch {
                                    withContext(Dispatchers.IO) { randomAccent.save(checked) }
                                    activity?.recreate()
                                }
                            }
                        }
                        Value.setText(
                            if (enabled) R.string.random_accent_summary else R.string.disabled
                        )
                        root.setOnClickListener { Toggle.isChecked = !Toggle.isChecked }
                    }
                }
            }

            launch {
                alwaysShowSearchBar.flow.collect { value ->
                    binding.ShowSearchInTopBar.setup(
                        alwaysShowSearchBar,
                        value,
                        requireContext(),
                        layoutInflater,
                        message = getText(R.string.always_show_search_bar_hint),
                    ) { enabled ->
                        model.savePreference(alwaysShowSearchBar, enabled)
                    }
                }
            }

            launch {
                notesSorting.flow.collect { notesSort ->
                    binding.NotesSortOrder.setup(
                        notesSorting,
                        notesSort,
                        requireContext(),
                        model,
                    )
                }
            }

            launch {
                listItemSorting.flow.collect { value ->
                    binding.CheckedListItemSorting.setup(
                        listItemSorting,
                        value,
                        requireContext(),
                    ) { newValue ->
                        model.savePreference(listItemSorting, newValue)
                    }
                }
            }

            launch {
                autoCheckParent.flow.collect { value ->
                    binding.AutoCheckParent.setup(
                        autoCheckParent,
                        value,
                        requireContext(),
                        layoutInflater,
                    ) { enabled -> model.savePreference(autoCheckParent, enabled) }
                }
            }

            launch {
                defaultListNoteViewMode.flow.collect { value ->
                    binding.DefaultListNoteViewMode.setup(
                        defaultListNoteViewMode,
                        value,
                        requireContext(),
                    ) { newValue ->
                        model.savePreference(defaultListNoteViewMode, newValue)
                    }
                }
            }

            launch {
                autoRemoveDeletedNotesAfterDays.flow.collect { value ->
                    binding.AutoEmptyBin.setup(
                        autoRemoveDeletedNotesAfterDays,
                        requireContext(),
                        labelFormatter = { v ->
                            if (v == 0) requireContext().getString(R.string.off)
                            else "$v ${requireContext().getQuantityStringPlain(R.plurals.days, v)}"
                        },
                    ) { newValue ->
                        Log.d("Stepper", "save auto remove")
                        model.savePreference(autoRemoveDeletedNotesAfterDays, newValue)
                        val workManager = WorkManager.getInstance(requireContext())
                        if (newValue > 0) {
                            workManager.scheduleAutoRemoveOldDeletedNotes(
                                requireContext() as ContextWrapper
                            )
                        } else {
                            workManager.cancelAutoRemoveOldDeletedNotes()
                        }
                    }
                }
            }

            launch {
                combine(startView.flow, model.labels) { startViewValue, labelsValue ->
                        Pair(startViewValue, labelsValue)
                    }
                    .collect { (startViewValue, labelsValue) ->
                        binding.StartView.setupStartView(
                            startView,
                            startViewValue,
                            labelsValue.map { it.value },
                            requireContext(),
                            layoutInflater,
                        ) { newValue ->
                            model.savePreference(startView, newValue)
                        }
                    }
            }
        }
    }

    private fun NotallyXPreferences.setupContentDensity(binding: FragmentSettingsBinding) {
        binding.apply {
            MaxTitle.setup(maxTitle, requireContext()) { newValue ->
                model.savePreference(maxTitle, newValue)
            }
            MaxItems.setup(maxItems, requireContext()) { newValue ->
                model.savePreference(maxItems, newValue)
            }

            MaxLines.setup(maxLines, requireContext()) { newValue ->
                model.savePreference(maxLines, newValue)
            }
            MaxLabels.setup(maxLabels, requireContext()) { newValue ->
                model.savePreference(maxLabels, newValue)
            }
            viewLifecycleOwner.repeatOnLifecycleScope {
                launch {
                    labelTagsHiddenInOverview.flow.collect { value ->
                        binding.LabelsHiddenInOverview.setup(
                            labelTagsHiddenInOverview,
                            value,
                            requireContext(),
                            layoutInflater,
                            message = getText(R.string.labels_hidden_in_overview),
                        ) { enabled ->
                            model.savePreference(labelTagsHiddenInOverview, enabled)
                        }
                    }
                }
                launch {
                    imagesHiddenInOverview.flow.collect { value ->
                        binding.ImagesHiddenInOverview.setup(
                            imagesHiddenInOverview,
                            value,
                            requireContext(),
                            layoutInflater,
                            message = getText(R.string.images_hidden_in_overview),
                        ) { enabled ->
                            model.savePreference(imagesHiddenInOverview, enabled)
                        }
                    }
                }
            }
        }
    }

    private fun NotallyXPreferences.setupBackup(binding: FragmentBackupSettingsBinding) {
        binding.apply {
            ImportBackup.setOnClickListener {
                val intent =
                    Intent(Intent.ACTION_OPEN_DOCUMENT)
                        .apply {
                            type = "*/*"
                            putExtra(
                                Intent.EXTRA_MIME_TYPES,
                                arrayOf(
                                    MIME_TYPE_ZIP,
                                    "application/x-zip-compressed",
                                    "application/octet-stream",
                                    "text/xml",
                                ),
                            )
                            addCategory(Intent.CATEGORY_OPENABLE)
                        }
                        .wrapWithChooser(requireContext())
                importBackupActivityResultLauncher.launch(intent)
            }
            ImportOther.setOnClickListener { importFromOtherApp() }
            ExportBackup.setOnClickListener { startBackupExport() }
        }
        model.importProgress.setupImportProgressDialog(this@SettingsFragment)
    }

    private fun NotallyXPreferences.setupAutoBackups(binding: FragmentBackupSettingsBinding) {
        viewLifecycleOwner.repeatOnLifecycleScope {
            launch {
                combine(backupStatus.flow, periodicBackupLastExecution.flow) { status, periodic ->
                    val lastBackup = maxOf(status.lastSuccessAt, periodic)
                    val date = if (lastBackup > 0) {
                        DateFormat.getDateTimeInstance().format(Date(lastBackup))
                    } else {
                        getString(R.string.backup_status_never)
                    }
                    val verification = when (status.verified) {
                        true -> R.string.backup_verification_passed
                        false -> R.string.backup_verification_failed
                        null -> R.string.backup_verification_pending
                    }
                    getString(R.string.backup_last_time, date) + "\n" + getString(verification)
                }.collect { binding.BackupVerificationStatus.text = it }
            }
            launch {
                backupsFolder.flow.collect { value ->
                    binding.BackupsFolder.setupBackupsFolder(
                        value,
                        requireContext(),
                        ::displayChooseBackupFolderDialog,
                    ) {
                        model.disableBackups()
                    }
                }
            }
            launch {
                combine(backupOnSave.flow, backupsFolder.flow) { onSave, backupFolder ->
                        Pair(onSave, backupFolder)
                    }
                    .collect { (onSave, backupFolder) ->
                        binding.BackupOnSave.setup(
                            backupOnSave,
                            onSave,
                            requireContext(),
                            layoutInflater,
                            message = getText(R.string.auto_backup_on_save),
                            enabled = backupFolder != EMPTY_PATH,
                            disabledTextResId = R.string.auto_backups_folder_set,
                        ) { enabled ->
                            model.savePreference(backupOnSave, enabled)
                        }
                    }
            }
            launch {
                combine(periodicBackups.flow, backupsFolder.flow) { periodicBackup, backupFolder ->
                        Pair(periodicBackup, backupFolder)
                    }
                    .collect { (periodicBackup, backupFolder) ->
                        setupPeriodicBackup(
                            binding,
                            periodicBackup,
                            backupFolder,
                            periodicBackups,
                            periodicBackupLastExecution,
                        )
                    }
            }
        }
    }

    private fun importFromOtherApp() {
        val notallyItems =
            mutableListOf(
                object : Display {
                    override fun getTextId(): Int {
                        return R.string.notally
                    }

                    override fun getIconId(): Int {
                        return R.drawable.icon_notally
                    }
                },
                object : Display {
                    override fun getTextId(): Int {
                        return R.string.notallyx_raw_database
                    }

                    override fun getIconId(): Int {
                        return R.drawable.database
                    }
                },
            )
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.choose_other_app)
            .setAdapter(
                TextWithIconAdapter(
                    requireContext(),
                    notallyItems + ImportSource.entries.toMutableList(),
                    { item -> getString(item.getTextId()) },
                    Display::getIconId,
                )
            ) { _, which ->
                when (which) {
                    0 -> {
                        MaterialAlertDialogBuilder(requireContext())
                            .setMessage(
                                getString(
                                    R.string.import_from_notally,
                                    getString(R.string.import_backup),
                                )
                            )
                            .setPositiveButton(android.R.string.ok) { dialog, _ ->
                                dialog.dismiss()
                            }
                            .show()
                        return@setAdapter
                    }
                    1 -> {
                        importRawDatabaseActivityResultLauncher.launch(
                            Intent(Intent.ACTION_OPEN_DOCUMENT)
                                .apply {
                                    type = "*/*"
                                    addCategory(Intent.CATEGORY_OPENABLE)
                                    val mimeTypes =
                                        arrayOf("application/octet-stream", "application/x-sqlite3")
                                    putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes)
                                }
                                .wrapWithChooser(requireContext())
                        )
                        return@setAdapter
                    }
                }
                selectedImportSource = ImportSource.entries[which - notallyItems.size]
                MaterialAlertDialogBuilder(requireContext())
                    .setMessage(selectedImportSource.helpTextResId)
                    .setPositiveButton(R.string.import_action) { dialog, _ ->
                        dialog.cancel()
                        when (selectedImportSource.mimeType) {
                            FOLDER_OR_FILE_MIMETYPE ->
                                MaterialAlertDialogBuilder(requireContext())
                                    .setTitle(selectedImportSource.displayNameResId)
                                    .setItems(
                                        arrayOf(
                                            getString(R.string.folder),
                                            getString(R.string.single_file),
                                        )
                                    ) { _, which ->
                                        when (which) {
                                            0 ->
                                                importOtherActivityResultLauncher.launch(
                                                    Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                                                        .apply {
                                                            addCategory(Intent.CATEGORY_DEFAULT)
                                                        }
                                                        .wrapWithChooser(requireContext())
                                                )
                                            1 ->
                                                importOtherActivityResultLauncher.launch(
                                                    Intent(Intent.ACTION_OPEN_DOCUMENT)
                                                        .apply {
                                                            type = "text/*"
                                                            addCategory(Intent.CATEGORY_OPENABLE)
                                                            putExtra(
                                                                Intent.EXTRA_MIME_TYPES,
                                                                arrayOf("text/*") +
                                                                    APPLICATION_TEXT_MIME_TYPES,
                                                            )
                                                        }
                                                        .wrapWithChooser(requireContext())
                                                )
                                        }
                                    }
                                    .setCancelButton()
                                    .show()
                            else ->
                                importOtherActivityResultLauncher.launch(
                                    Intent(Intent.ACTION_OPEN_DOCUMENT)
                                        .apply {
                                            type = "application/*"
                                            putExtra(
                                                Intent.EXTRA_MIME_TYPES,
                                                arrayOf(selectedImportSource.mimeType),
                                            )
                                            addCategory(Intent.CATEGORY_OPENABLE)
                                        }
                                        .wrapWithChooser(requireContext())
                                )
                        }
                    }
                    .also {
                        selectedImportSource.documentationUrl?.let<String, Unit> { docUrl ->
                            it.setNegativeButton(R.string.help) { _, _ ->
                                val intent =
                                    Intent(Intent.ACTION_VIEW)
                                        .apply { data = Uri.parse(docUrl) }
                                        .wrapWithChooser(requireContext())
                                startActivity(intent)
                            }
                        }
                    }
                    .setNeutralButton(R.string.cancel) { dialog, _ -> dialog.cancel() }
                    .showAndFocus(allowFullSize = true)
            }
            .setCancelButton()
            .show()
    }

    private fun setupPeriodicBackup(
        binding: FragmentBackupSettingsBinding,
        value: PeriodicBackup,
        backupFolder: String,
        preference: PeriodicBackupsPreference,
        lastExecutionPreference: LongPreference,
    ) {
        val periodicBackupsEnabled = value.periodInDays > 0 && backupFolder != EMPTY_PATH
        binding.PeriodicBackups.setupPeriodicBackup(
            periodicBackupsEnabled,
            requireContext(),
            layoutInflater,
            enabled = backupFolder != EMPTY_PATH,
        ) { enabled ->
            if (enabled) {
                val periodInDays =
                    preference.value.periodInDays.let {
                        if (it >= BACKUP_PERIOD_DAYS_MIN) it else BACKUP_PERIOD_DAYS_MIN
                    }
                val maxBackups =
                    preference.value.maxBackups.let {
                        if (it >= BACKUP_MAX_MIN) it else BACKUP_MAX_MIN
                    }
                model.savePreference(
                    preference,
                    preference.value.copy(periodInDays = periodInDays, maxBackups = maxBackups),
                )
            } else {
                model.savePreference(preference, preference.value.copy(periodInDays = 0))
            }
        }
        viewLifecycleOwner.repeatOnLifecycleScope {
            combine(
                    lastExecutionPreference.flow,
                    model.preferences.dateFormatOverview.flow,
                    model.preferences.timeFormatOverview.flow,
                ) { time, dateFormat, timeFormat ->
                    Triple(time, dateFormat, timeFormat)
                }
                .collect { (time, dateFormat, timeFormat) ->
                    binding.PeriodicBackupLastExecution.apply {
                        if (time != -1L) {
                            isVisible = true
                            text =
                                Date(time)
                                    .format(
                                        dateFormat,
                                        timeFormat,
                                        ensureFullFormat = true,
                                    )
                                    .let { lastBackupFormatted ->
                                        "${requireContext().getString(R.string.auto_backup_last)}: $lastBackupFormatted"
                                    }
                        } else isVisible = false
                    }
                }
        }
        binding.PeriodicBackupsPeriodInDays.setup(
            value.periodInDays,
            R.string.backup_period_days,
            PeriodicBackup.BACKUP_PERIOD_DAYS_MIN,
            PeriodicBackup.BACKUP_PERIOD_DAYS_MAX,
            requireContext(),
            enabled = periodicBackupsEnabled,
        ) { newValue ->
            model.savePreference(preference, preference.value.copy(periodInDays = newValue))
        }
        binding.PeriodicBackupsMax.setup(
            value.maxBackups,
            R.string.max_backups,
            PeriodicBackup.BACKUP_MAX_MIN,
            PeriodicBackup.BACKUP_MAX_MAX,
            requireContext(),
            enabled = periodicBackupsEnabled,
        ) { newValue: Int ->
            model.savePreference(preference, preference.value.copy(maxBackups = newValue))
        }
    }

    private fun NotallyXPreferences.setupBackupEncryption(binding: FragmentBackupSettingsBinding) {
        viewLifecycleOwner.repeatOnLifecycleScope {
            launch {
                backupPassword.flow.collect { value ->
                    binding.BackupPasswordRequired.isVisible = !isBackupPasswordSet(value)
                    binding.BackupPassword.setupBackupPassword(
                        backupPassword,
                        value,
                        requireContext(),
                        layoutInflater,
                    ) { newValue ->
                        model.savePreference(backupPassword, newValue)
                    }
                }
            }
        }
    }

    private fun NotallyXPreferences.setupSecurity(binding: FragmentSettingsBinding) {
        viewLifecycleOwner.repeatOnLifecycleScope {
            launch {
                combine(biometricLock.flow, biometricLockEncryptsDb.flow) { lock, _ -> lock }
                    .collect { value ->
                        binding.BiometricLock.setup(
                            biometricLock,
                            value,
                            requireContext(),
                            model,
                            ::showEnableBiometricLock,
                            ::showDisableBiometricLock,
                            ::showBiometricsNotSetupDialog,
                        )
                    }
            }
            launch {
                secureFlag.flow.collect { value ->
                    binding.SecureFlag.setup(secureFlag, value, requireContext(), layoutInflater) {
                        newValue ->
                        model.savePreference(secureFlag, newValue)
                        activity?.setEnabledSecureFlag(newValue)
                    }
                }
            }
        }
    }

    private fun NotallyXPreferences.setupSettings(binding: FragmentSettingsBinding) {
        setupAttachmentEncryption(binding)
        binding.apply {
            ImportSettings.setOnClickListener {
                showDialog(
                    R.string.import_settings_message,
                    R.string.import_action,
                    { _, _ ->
                        val intent =
                            Intent(Intent.ACTION_OPEN_DOCUMENT)
                                .apply {
                                    type = MIME_TYPE_JSON
                                    addCategory(Intent.CATEGORY_OPENABLE)
                                    putExtra(Intent.EXTRA_TITLE, "NotallyX_Settings.json")
                                }
                                .wrapWithChooser(requireContext())
                        importSettingsActivityResultLauncher.launch(intent)
                    },
                )
            }
            ExportSettings.setOnClickListener {
                showDialog(
                    R.string.export_settings_message,
                    R.string.export,
                    { _, _ ->
                        val intent =
                            Intent(Intent.ACTION_CREATE_DOCUMENT)
                                .apply {
                                    type = MIME_TYPE_JSON
                                    addCategory(Intent.CATEGORY_OPENABLE)
                                    putExtra(Intent.EXTRA_TITLE, "NotallyX_Settings.json")
                                }
                                .wrapWithChooser(requireContext())
                        exportSettingsActivityResultLauncher.launch(intent)
                    },
                )
            }
            ResetSettings.setOnClickListener {
                showDialog(
                    R.string.reset_settings_message,
                    R.string.reset_settings,
                    { _, _ ->
                        lifecycleScope.launch {
                            model.resetPreferences { _ ->
                                showToast(R.string.reset_settings_success)
                            }
                        }
                    },
                )
            }
            viewLifecycleOwner.repeatOnLifecycleScope {
                dataInPublicFolder.flow.collect { value ->
                    binding.DataInPublicFolder.setup(
                        dataInPublicFolder,
                        value,
                        requireContext(),
                        layoutInflater,
                        message =
                            getString(
                                R.string.attachment_public_folder_message,
                                requireContext().packageName,
                            ),
                        showSwitch = false,
                    ) { enabled ->
                        if (enabled) {
                            DatabaseTransitionActivity.start(
                                requireActivity(),
                                DatabaseAction.ENABLE_DATA_IN_PUBLIC,
                            )
                        } else {
                            DatabaseTransitionActivity.start(
                                requireActivity(),
                                DatabaseAction.DISABLE_DATA_IN_PUBLIC,
                            )
                        }
                    }
                }
            }
            AutoSaveAfterIdle.setup(
                autoSaveAfterIdleTime,
                requireContext(),
                labelFormatter = { v ->
                    if (v == -1) requireContext().getString(R.string.off) else "${v}s"
                },
            ) { newValue ->
                model.savePreference(autoSaveAfterIdleTime, newValue)
            }

            ClearData.setOnClickListener {
                MaterialAlertDialogBuilder(requireContext())
                    .setMessage(R.string.clear_data_message)
                    .setPositiveButton(R.string.delete_all) { _, _ -> model.deleteAll() }
                    .setCancelButton()
                    .show()
            }
        }
    }

    private fun setupAttachmentEncryption(binding: FragmentSettingsBinding) {
        val context = requireContext().applicationContext
        val row = binding.AttachmentEncryption
        row.Title.setText(R.string.attachment_encryption)
        row.Value.setText(R.string.attachment_encryption_description)
        row.Chevron.isVisible = false
        row.Toggle.isVisible = true
        row.Toggle.contentDescription = row.Title.text
        var rendering = false

        fun renderToggle() {
            rendering = true
            row.Toggle.isChecked = AttachmentStorage.isEnabled(context)
            rendering = false
        }

        fun confirmChange(enable: Boolean) {
            renderToggle()
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.attachment_encryption)
                .setMessage(
                    if (enable) R.string.attachment_encryption_enable
                    else R.string.attachment_encryption_disable
                )
                .setPositiveButton(R.string.save) { _, _ ->
                    row.Toggle.isEnabled = false
                    row.root.isEnabled = false
                    viewLifecycleOwner.lifecycleScope.launch {
                        try {
                            withContext(Dispatchers.IO) {
                                AttachmentStorage.setEnabled(context, enable)
                                scheduleAttachmentMigration(context, ExistingWorkPolicy.REPLACE)
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.w("AttachmentEncryption", "Could not change attachment encryption", e)
                            showToast(R.string.attachment_encryption_change_failed)
                        } finally {
                            renderToggle()
                            row.Toggle.isEnabled = true
                            row.root.isEnabled = true
                        }
                    }
                }
                .setCancelButton()
                .show()
        }

        renderToggle()
        row.Toggle.setOnCheckedChangeListener { _, checked ->
            if (!rendering) confirmChange(checked)
        }
        row.root.setOnClickListener { confirmChange(!row.Toggle.isChecked) }
        viewLifecycleOwner.repeatOnLifecycleScope {
            val workManager = try {
                WorkManager.getInstance(context)
            } catch (e: IllegalStateException) {
                Log.w("AttachmentEncryption", "Attachment migration status is unavailable", e)
                return@repeatOnLifecycleScope
            }
            workManager.getWorkInfosForUniqueWorkFlow(ATTACHMENT_MIGRATION)
                .collect { work ->
                    val active = work.filter { !it.state.isFinished }
                    val status = when {
                        active.any { it.runAttemptCount > 0 } -> R.string.attachment_encryption_retry
                        active.isNotEmpty() -> R.string.attachment_encryption_running
                        else -> null
                    }
                    val description = getString(R.string.attachment_encryption_description)
                    row.Value.text = if (status == null) description
                    else "$description\n${getString(status)}"
                }
        }
    }

    private fun setupAbout(binding: FragmentSettingsBinding) {
        binding.apply {
            SendFeedback.setOnClickListener {
                val options =
                    arrayOf(
                        getString(R.string.report_bug),
                        getString(R.string.make_feature_request),
                        getString(R.string.send_feedback),
                    )
                MaterialAlertDialogBuilder(requireContext())
                    .setTitle(R.string.send_feedback)
                    .setItems(options) { _, which ->
                        when (which) {
                            0 -> {
                                val app = requireContext().applicationContext as Application
                                val logs = app.getLastExceptionLog()
                                reportBug(logs)
                            }

                            1 ->
                                requireContext().catchNoBrowserInstalled {
                                    startActivity(
                                        Intent(
                                                Intent.ACTION_VIEW,
                                                Uri.parse(
                                                    "https://github.com/Crustack/NotallyX/issues/new?labels=enhancement&template=feature_request.md"
                                                ),
                                            )
                                            .wrapWithChooser(requireContext())
                                    )
                                }
                            2 -> {
                                val intent =
                                    Intent(Intent.ACTION_SEND)
                                        .apply {
                                            selector =
                                                Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))
                                            putExtra(
                                                Intent.EXTRA_EMAIL,
                                                arrayOf("notallyx@yahoo.com"),
                                            )
                                            putExtra(
                                                Intent.EXTRA_SUBJECT,
                                                getString(
                                                    R.string.feedback_email_subject,
                                                    getString(R.string.app_name),
                                                ),
                                            )
                                            val app =
                                                requireContext().applicationContext as Application
                                            val log = app.getLogFile()
                                            if (log.exists()) {
                                                val uri = app.getUriForFile(log)
                                                putExtra(Intent.EXTRA_STREAM, uri)
                                            }
                                        }
                                        .wrapWithChooser(requireContext())
                                try {
                                    startActivity(intent)
                                } catch (exception: ActivityNotFoundException) {
                                    showToast(R.string.install_an_email)
                                }
                            }
                        }
                    }
                    .setCancelButton()
                    .show()
            }
            Rate.setOnClickListener {
                openLink("https://play.google.com/store/apps/details?id=com.philkes.notallyx")
            }
            Documentation.setOnClickListener { openLink("https://crustack.github.io/NotallyX") }
            SourceCode.setOnClickListener { openLink("https://github.com/Crustack/NotallyX") }
            Donate.setOnClickListener { openLink("https://ko-fi.com/crustack") }
            ViewLogs.setOnClickListener { (requireContext() as ContextWrapper).viewLogs() }
            ViewCrashes.setOnClickListener {
                (requireContext() as ContextWrapper).let { context ->
                    val externalCrashesDirectory = context.getExternalCrashesDirectory()
                    MaterialAlertDialogBuilder(context)
                        .setMessage(
                            "${getString(R.string.view_crash_logs)}: ${externalCrashesDirectory.absolutePath}"
                        )
                        .setPositiveButton(android.R.string.ok, null)
                        .setNeutralButton(R.string.copy) { _, _ ->
                            context.copyToClipBoard(externalCrashesDirectory.absolutePath)
                        }
                        .show()
                    context.openExternalMediaFolder(externalCrashesDirectory)
                }
            }

            try {
                val pInfo =
                    requireContext().packageManager.getPackageInfo(requireContext().packageName, 0)
                val version = pInfo.versionName
                VersionText.text = "v$version"
            } catch (_: PackageManager.NameNotFoundException) {}
        }
    }

    private fun displayChooseBackupFolderDialog() {
        val hintText =
            try {
                getString(R.string.auto_backups_folder_hint, getString(R.string.documentation))
            } catch (_: Exception) {
                getString(R.string.auto_backups_folder_hint)
            }
        showDialog(
            hintText,
            R.string.choose_folder,
            { _, _ ->
                val intent = Intent(ACTION_OPEN_DOCUMENT_TREE).wrapWithChooser(requireContext())
                chooseBackupFolderActivityResultLauncher.launch(intent)
            },
            R.string.documentation,
            { _, _ -> openDocsLink("features/backups#using-cloud-storagewebdav") },
            fullSize = true,
        )
    }

    // Holds a continuation to run (enable/disable biometric) after user-triggered export completes
    private var pendingBiometricContinuation: (() -> Unit)? = null

    private fun showEnableBiometricLock() {
        showBiometricBackupAdvice { showEncryptDatabaseDialog() }
    }

    private fun showEncryptDatabaseDialog() {
        val padding = 20.dp
        val layout =
            LinearLayout(requireContext()).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(padding, padding / 2, padding, 0)
            }
        val messageView =
            MaterialTextView(requireContext()).apply { setText(R.string.encrypt_database_advice) }
        val checkBox =
            MaterialCheckBox(requireContext()).apply {
                setText(R.string.encrypt_database_via_biometric)
                isChecked = false
            }
        layout.addView(messageView)
        layout.addView(checkBox)

        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.biometric_lock)
            .setView(layout)
            .setPositiveButton(R.string.continue_) { _, _ ->
                val shouldEncrypt = checkBox.isChecked
                if (shouldEncrypt) {
                    AuthenticatorProvider.instance.authenticate(
                        requireActivity(),
                        isForDecrypt = false,
                        onSuccess = { cipher ->
                            requireNotNull(cipher) { "Missing cipher for biometric encryption" }
                            DatabaseTransitionActivity.start(
                                requireActivity(),
                                enableBiometricLock = true,
                                encryptDatabase = true,
                                cipher = cipher,
                            )
                        },
                    ) {
                        showBiometricsNotSetupDialog()
                    }
                } else {
                    model.preferences.biometricLockEncryptsDb.save(false)
                    model.preferences.biometricLock.save(BiometricLock.ENABLED)
                    showToast(R.string.biometrics_setup_success)
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showDisableBiometricLock() {
        showBiometricBackupAdvice {
            if (model.preferences.biometricLockEncryptsDb.value) {
                AuthenticatorProvider.instance.authenticate(
                    requireActivity(),
                    model.preferences.iv.value,
                    isForDecrypt = true,
                    onSuccess = { cipher ->
                        DatabaseTransitionActivity.start(
                            requireActivity(),
                            enableBiometricLock = false,
                            encryptDatabase = false,
                            cipher = cipher,
                        )
                    },
                ) {}
            } else {
                model.preferences.biometricLock.save(BiometricLock.DISABLED)
                model.preferences.biometricLockEncryptsDb.save(false)
                showToast(R.string.biometrics_disable_success)
            }
        }
    }

    private fun startBackupExport(onComplete: (() -> Unit)? = null) {
        if (!isBackupPasswordSet(model.preferences.backupPassword.value)) {
            val dialog = MaterialAlertDialogBuilder(requireContext())
                .setMessage(R.string.backup_preset_required)
                .setCancelButton()
            if (isBackupSettings) {
                dialog.setPositiveButton(R.string.tap_to_set_up) { _, _ ->
                    view?.findViewById<View>(R.id.BackupPassword)?.performClick()
                }
            } else {
                dialog.setPositiveButton(R.string.backup_and_restore) { _, _ ->
                    findNavController().navigate(R.id.BackupSettings)
                }
            }
            dialog.show()
            return
        }
        pendingBiometricContinuation = onComplete
        exportBackupActivityResultLauncher.launch(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE))
    }

    private fun showBiometricBackupAdvice(onContinue: () -> Unit) {
        MaterialAlertDialogBuilder(requireContext())
            .setMessage(R.string.biometric_backup_advice)
            .setPositiveButton(R.string.export) { _, _ ->
                startBackupExport(onContinue)
            }
            .setNeutralButton(R.string.continue_) { _, _ -> onContinue() }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showBiometricsNotSetupDialog() {
        showDialog(
            R.string.biometrics_not_setup,
            R.string.tap_to_set_up,
            { _, _ ->
                val intent =
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        Intent(Settings.ACTION_BIOMETRIC_ENROLL)
                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        Intent(Settings.ACTION_FINGERPRINT_ENROLL)
                    } else {
                        Intent(Settings.ACTION_SECURITY_SETTINGS)
                    }
                setupLockActivityResultLauncher.launch(intent)
            },
        )
    }

    private fun openLink(link: String) {
        val uri = link.toUri()
        val intent = Intent(Intent.ACTION_VIEW, uri).wrapWithChooser(requireContext())
        startActivity(intent)
    }

    private fun openDocsLink(docPath: String) {
        openLink("https://crustack.github.io/NotallyX/docs/$docPath")
    }

    private fun askForUriPermissions(uri: Uri) {
        chooseBackupFolderActivityResultLauncher.launch(
            Intent(ACTION_OPEN_DOCUMENT_TREE).apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    putExtra(DocumentsContract.EXTRA_INITIAL_URI, uri)
                }
            }
        )
    }

    companion object {
        private const val TAG = "SettingsFragment"
        const val EXTRA_SHOW_IMPORT_BACKUPS_FOLDER =
            "notallyx.intent.extra.SHOW_IMPORT_BACKUPS_FOLDER"
    }
}
