package com.philkes.notallyx.presentation.activity.main

import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.transition.TransitionManager
import android.view.Menu
import android.view.Menu.CATEGORY_CONTAINER
import android.view.Menu.CATEGORY_SYSTEM
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.RelativeLayout
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.graphics.ColorUtils
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.MenuItemCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.children
import androidx.core.view.updateLayoutParams
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavController
import androidx.navigation.fragment.NavHostFragment
import androidx.navigation.navOptions
import androidx.navigation.ui.AppBarConfiguration
import androidx.navigation.ui.navigateUp
import androidx.navigation.ui.setupActionBarWithNavController
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.transition.platform.MaterialFade
import com.philkes.notallyx.R
import com.philkes.notallyx.data.NotallyDatabase
import com.philkes.notallyx.data.model.BaseNote
import com.philkes.notallyx.data.model.ConverterErrorReporter
import com.philkes.notallyx.data.model.Label
import com.philkes.notallyx.databinding.ActivityMainBinding
import com.philkes.notallyx.presentation.activity.DatabaseTransitionActivity
import com.philkes.notallyx.presentation.activity.LockedActivity
import com.philkes.notallyx.presentation.activity.main.fragment.DisplayLabelFragment.Companion.EXTRA_DISPLAYED_LABEL
import com.philkes.notallyx.presentation.activity.main.fragment.NotesFragment
import com.philkes.notallyx.presentation.activity.main.fragment.SearchFragment
import com.philkes.notallyx.presentation.activity.note.EditListActivity
import com.philkes.notallyx.presentation.activity.note.EditNoteActivity
import com.philkes.notallyx.presentation.activity.note.NoteActionHandler
import com.philkes.notallyx.presentation.activity.note.handleRejection
import com.philkes.notallyx.presentation.collectIn
import com.philkes.notallyx.presentation.dp
import com.philkes.notallyx.presentation.getColorFromAttr
import com.philkes.notallyx.presentation.repeatOnLifecycleScope
import com.philkes.notallyx.presentation.setupProgressDialog
import com.philkes.notallyx.presentation.showToast
import com.philkes.notallyx.presentation.view.main.OverviewPage
import com.philkes.notallyx.presentation.view.main.page
import com.philkes.notallyx.presentation.view.main.showNotesSortDialog
import com.philkes.notallyx.presentation.viewmodel.ExportMimeType
import com.philkes.notallyx.presentation.viewmodel.main.MainActivityViewModel
import com.philkes.notallyx.presentation.viewmodel.main.fragment.NotesFragmentViewModel
import com.philkes.notallyx.presentation.viewmodel.main.fragment.NotesFragmentViewModel.Companion.CURRENT_LABEL_EMPTY
import com.philkes.notallyx.presentation.viewmodel.main.fragment.NotesFragmentViewModel.Companion.CURRENT_LABEL_NONE
import com.philkes.notallyx.presentation.viewmodel.main.fragment.NotesTypeFilter
import com.philkes.notallyx.presentation.viewmodel.main.fragment.NotesViewModel
import com.philkes.notallyx.presentation.viewmodel.preference.NotallyXPreferences.Companion.START_VIEW_DEFAULT
import com.philkes.notallyx.presentation.viewmodel.preference.NotallyXPreferences.Companion.START_VIEW_NOTES
import com.philkes.notallyx.presentation.viewmodel.preference.NotallyXPreferences.Companion.START_VIEW_TASKS
import com.philkes.notallyx.presentation.viewmodel.preference.NotallyXPreferences.Companion.START_VIEW_UNLABELED
import com.philkes.notallyx.presentation.viewmodel.progress.MigrationProgress
import com.philkes.notallyx.utils.LATEST_DATA_SCHEMA
import com.philkes.notallyx.utils.backup.exportNotes
import com.philkes.notallyx.utils.log
import com.philkes.notallyx.utils.oversizedRepairMarker
import com.philkes.notallyx.utils.runMigrations
import com.philkes.notallyx.utils.security.AuthenticatorProvider
import com.philkes.notallyx.utils.showErrorDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.androidx.viewmodel.ext.android.viewModel

class MainActivity : LockedActivity<ActivityMainBinding>() {

    private val notallyFragmentModel: NotesFragmentViewModel by viewModel()
    private val notesViewModel: NotesViewModel by viewModel()
    private val mainActivityViewModel: MainActivityViewModel by viewModel()

    private lateinit var navController: NavController
    private lateinit var configuration: AppBarConfiguration
    private lateinit var exportFileActivityResultLauncher: ActivityResultLauncher<Intent>
    private lateinit var exportNotesActivityResultLauncher: ActivityResultLauncher<Intent>

    private val startupSplashMotion = StartupSplashMotion()
    private var bottomInset = 0
    private var isStartViewFragment = false
    private val actionModeCancelCallback =
        object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                notallyFragmentModel.actionMode.close(true)
            }
        }

    var getCurrentFragmentNotes: (() -> Collection<BaseNote>?)? = null

    override fun onStop() {
        startupSplashMotion.cancel()
        super.onStop()
    }

    override fun onSupportNavigateUp(): Boolean {
        notallyFragmentModel.keyword = ""
        return navController.navigateUp(configuration)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        notesViewModel.selectTypeFilter(
            NotesTypeFilter.onActivityStart(
                savedInstanceState?.getString(STATE_OVERVIEW_TYPE_FILTER),
                useStartView =
                    savedInstanceState == null && !intent.hasExtra(EXTRA_FRAGMENT_TO_OPEN),
                startView = preferences.startView.value,
            )
        )
        val launcherEntry =
            intent.action == Intent.ACTION_MAIN &&
                intent.hasCategory(Intent.CATEGORY_LAUNCHER) &&
                !intent.hasExtra(EXTRA_FRAGMENT_TO_OPEN)
        if (
            shouldAnimateStartupSplash(
                enabled = preferences.startupSplashEnabled.value,
                launcherEntry = launcherEntry,
                restoringState = savedInstanceState != null,
                systemAnimationsEnabled = startupAnimationsEnabled(this),
            )
        ) {
            val style = preferences.startupSplashStyle.value
            val pace = preferences.startupSplashPace.value
            splash.setOnExitAnimationListener { provider ->
                if (isFinishing || isDestroyed) provider.remove()
                else startupSplashMotion.play(provider, style, pace)
            }
        }
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.Toolbar)
        configureEdgeToEdgeInsets()

        setupFAB()
        setupMenu()
        setupActionMode()
        setupNavigation()

        setupActivityResultLaunchers()

        repeatOnLifecycleScope {
            launch { preferences.alwaysShowSearchBar.flow.collect { invalidateOptionsMenu() } }
            launch {
                notesViewModel.selectedTypeFilter.collect {
                    updateCreateButtons(navController.currentDestination?.id)
                }
            }
        }

        if (NotallyDatabase.instance.value != null) {
            checkForMigrations(savedInstanceState)
        } else {
            lifecycleScope.launch {
                if (withContext(Dispatchers.IO) { NotallyDatabase.openDatabase(application) }) {
                    checkForMigrations(savedInstanceState)
                }
            }
        }

        ConverterErrorReporter.errors.collectIn(this@MainActivity) { throwable ->
            if (throwable == null) {
                return@collectIn
            }
            application.log("Converters", throwable = throwable)
            if (ConverterErrorReporter.activeDialogs.isEmpty()) {
                showErrorDialog(
                        throwable,
                        R.string.error,
                        getString(R.string.error_loading_data, getString(R.string.clean_up)),
                        neutralButtonTextResId = R.string.clean_up,
                        neutralButtonClickListener = { dialog, _ ->
                            ConverterErrorReporter.dismissAllDialogs()
                            mainActivityViewModel.cleanupDatabase {
                                showToast(getString(R.string.cleanup_finished_title))
                            }
                        },
                    )
                    ?.let { ConverterErrorReporter.registerDialog(it) }
            }
        }

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (notallyFragmentModel.actionMode.enabled.value) {
                        return
                    }
                    if (
                        navController.currentDestination?.id in SETTINGS_SUBPAGES &&
                            navController.popBackStack()
                    ) {
                        return
                    }
                    if (
                        !isStartViewFragment &&
                            !intent.getBooleanExtra(EXTRA_SKIP_START_VIEW_ON_BACK, false)
                    ) {
                        navigateToStartView()
                    } else {
                        finish()
                    }
                }
            },
        )
        onBackPressedDispatcher.addCallback(this, actionModeCancelCallback)
        val drawerBackCallback =
            object : OnBackPressedCallback(binding.DrawerLayout.isOpen()) {
                override fun handleOnBackPressed() {
                    binding.DrawerLayout.close()
                }
            }
        onBackPressedDispatcher.addCallback(this, drawerBackCallback)
        binding.DrawerLayout.onOverlayVisibilityChanged = { drawerBackCallback.isEnabled = it }
        if (savedInstanceState?.getBoolean(STATE_DRAWER_OPEN) == true) {
            binding.DrawerLayout.openDrawer(animate = false)
        }

        mainActivityViewModel.progress.setupProgressDialog(this)
        notallyFragmentModel.progress.setupProgressDialog(this)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean(STATE_DRAWER_OPEN, binding.DrawerLayout.shouldRestoreOpen)
        outState.putString(STATE_OVERVIEW_TYPE_FILTER, notesViewModel.selectedTypeFilter.value.name)
        super.onSaveInstanceState(outState)
    }

    override fun initViewModel() {
        // Observers are started in checkForMigrations -> proceed()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        when (requestCode) {
            NoteActionHandler.REQUEST_NOTIFICATION_PERMISSION_PIN_TO_STATUS -> {
                if (
                    grantResults.isNotEmpty() &&
                        grantResults[0] == PackageManager.PERMISSION_GRANTED
                ) {
                    val baseNotes = notallyFragmentModel.actionMode.selectedNotes.values
                    notallyFragmentModel.pinBaseNotesToStatusBar(
                        this@MainActivity,
                        baseNotes.any { !it.isPinnedToStatus },
                    )
                } else handleRejection(R.string.to_pin_note_status_bar)
            }
        }
    }

    private fun checkForMigrations(savedInstanceState: Bundle?) {
        // Run migrations first (blocking dialog), then proceed with initial navigation
        val proceed: () -> Unit = {
            mainActivityViewModel.startObserving()
            val fragmentIdToLoad = intent.getIntExtra(EXTRA_FRAGMENT_TO_OPEN, -1)
            if (fragmentIdToLoad != -1) {
                navController.navigate(fragmentIdToLoad, intent.extras)
            } else if (savedInstanceState == null) {
                navigateToStartView()
            }
        }
        if (preferences.dataSchemaId.value < LATEST_DATA_SCHEMA || application.oversizedRepairMarker.exists()) {
            migrationProgress.setupProgressDialog(this)
            lifecycleScope.launch {
                // Initial title
                setMigrationProgress(
                    MigrationProgress(R.string.migrating_data, indeterminate = true)
                )
                val migrationResult = try {
                    application.runMigrations { titleId ->
                        setMigrationProgress(MigrationProgress(titleId, indeterminate = true))
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    showErrorDialog(e, R.string.error,
                        getString(R.string.error_loading_data, getString(R.string.migrating_data)))
                        ?.setOnDismissListener { finish() }
                    return@launch
                } finally {
                    setMigrationProgress(MigrationProgress(R.string.migrating_data, inProgress = false))
                }
                if (migrationResult.showBiometricWarning) {
                    showBiometricEncryptionWarningDialog()
                }
                proceed()
            }
        } else {
            proceed()
        }
    }

    private fun showBiometricEncryptionWarningDialog() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.biometric_lock)
            .setMessage(R.string.biometric_encryption_experimental_warning)
            .setPositiveButton(R.string.decrypt) { _, _ ->
                AuthenticatorProvider.instance.authenticate(
                    this,
                    preferences.iv.value,
                    isForDecrypt = true,
                    onSuccess = { cipher ->
                        DatabaseTransitionActivity.start(
                            this,
                            enableBiometricLock = true,
                            encryptDatabase = false,
                            cipher = cipher,
                        )
                    },
                ) {}
            }
            .setNegativeButton(android.R.string.ok, null)
            .show()
    }

    private fun configureEdgeToEdgeInsets() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val navHostFragment = binding.NavHostFragment
        ViewCompat.setOnApplyWindowInsetsListener(binding.DrawerPanel) { view, insets ->
            val safeInsets =
                insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
                )
            val bottom = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            val rtl = view.layoutDirection == View.LAYOUT_DIRECTION_RTL
            view.setPadding(
                if (rtl) 0 else safeInsets.left,
                safeInsets.top + resources.getDimensionPixelSize(R.dimen.design_gap),
                if (rtl) safeInsets.right else 0,
                maxOf(safeInsets.bottom, bottom),
            )
            insets
        }
        ViewCompat.setOnApplyWindowInsetsListener(binding.RelativeLayout) { view, insets ->
            val systemBarsInsets =
                insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
                )
            val imeInsets = insets.getInsets(WindowInsetsCompat.Type.ime())

            // Apply padding to the main content views
            // Top margin for the Toolbar to avoid being under the status bar
            binding.Toolbar.apply {
                (layoutParams as ViewGroup.MarginLayoutParams).topMargin = systemBarsInsets.top
                requestLayout()
            }

            binding.ActionMode.apply {
                (layoutParams as ViewGroup.MarginLayoutParams).topMargin = systemBarsInsets.top
                requestLayout()
            }

            bottomInset = maxOf(systemBarsInsets.bottom, imeInsets.bottom)
            navHostFragment.setPadding(0, 0, 0, bottomInset)
            val endInset =
                if (view.layoutDirection == View.LAYOUT_DIRECTION_RTL) systemBarsInsets.left
                else systemBarsInsets.right
            listOf(binding.TakeNote, binding.MakeList).forEach { button ->
                button.updateLayoutParams<RelativeLayout.LayoutParams> {
                    marginEnd = 16.dp + endInset
                }
            }
            if (::navController.isInitialized) updateButtonPosition(navController.currentDestination?.id)
            insets
        }
    }

    private fun getStartViewNavigation(): Pair<Int, Bundle> {
        return when (val startView = preferences.startView.value) {
            START_VIEW_DEFAULT, START_VIEW_NOTES, START_VIEW_TASKS -> Pair(R.id.Notes, Bundle())
            START_VIEW_UNLABELED -> Pair(R.id.Unlabeled, Bundle())
            else -> {
                val bundle = Bundle().apply { putString(EXTRA_DISPLAYED_LABEL, startView) }
                Pair(R.id.DisplayLabel, bundle)
            }
        }
    }

    private fun navigateToStartView() {
        val (id, bundle) = getStartViewNavigation()
        navController.navigate(id, bundle)
    }

    private fun setupFAB() {
        binding.TakeNote.setOnClickListener {
            val intent = Intent(this, EditNoteActivity::class.java)
            startActivity(prepareNewNoteIntent(intent))
        }
        binding.MakeList.setOnClickListener {
            val intent = Intent(this, EditListActivity::class.java)
            startActivity(prepareNewNoteIntent(intent))
        }
    }

    private fun updateButtonPosition(destinationId: Int?) {
        val overview = destinationId == R.id.Notes
        val barHeight = if (overview) resources.getDimensionPixelSize(R.dimen.overview_bar_height) else 0
        binding.TakeNote.updateLayoutParams<RelativeLayout.LayoutParams> {
            bottomMargin = 16.dp + bottomInset + barHeight
        }
        updateMakeListAnchor(overview && notesViewModel.selectedTypeFilter.value == NotesTypeFilter.TASKS)
    }

    private fun updateCreateButtons(destinationId: Int?) {
        val page =
            if (destinationId == R.id.Notes) notesViewModel.selectedTypeFilter.value.page else null
        binding.Toolbar.logo =
            page?.let { current ->
                supportActionBar?.setTitle(current.title)
                getDrawable(current.icon)?.mutate()?.apply {
                    setTint(current.accent(this@MainActivity))
                }
            }
        binding.Toolbar.titleMarginStart = if (page == null) 0 else 8.dp

        val customTint = page?.takeUnless { it == OverviewPage.NOTES }?.accent(this)
        val fill = customTint ?: getColorFromAttr(R.attr.notesAccentFill)
        val icon =
            when {
                customTint == null -> getColorFromAttr(R.attr.notesAccentOnFill)
                ColorUtils.calculateLuminance(fill) > 0.18 -> Color.BLACK
                else -> Color.WHITE
            }
        listOf(binding.TakeNote, binding.MakeList).forEach {
            it.backgroundTintList = ColorStateList.valueOf(fill)
            it.imageTintList = ColorStateList.valueOf(icon)
        }
        updateButtonPosition(destinationId)
        val filter =
            when (destinationId) {
                R.id.Notes -> notesViewModel.selectedTypeFilter.value
                R.id.DisplayLabel, R.id.Unlabeled -> NotesTypeFilter.ALL
                else -> null
            }
        if (page != null && notallyFragmentModel.actionMode.isEnabled()) {
            binding.TakeNote.hide()
            binding.MakeList.hide()
            return
        }
        if (filter == null || filter == NotesTypeFilter.TASKS) {
            binding.TakeNote.hide()
        } else {
            binding.TakeNote.show()
        }
        if (filter == null || filter == NotesTypeFilter.NOTES) {
            binding.MakeList.hide()
        } else {
            binding.MakeList.show()
        }
    }

    private fun updateMakeListAnchor(atBottom: Boolean) {
        val layout = binding.MakeList.layoutParams as RelativeLayout.LayoutParams
        val currentlyAtBottom = layout.getRule(RelativeLayout.ALIGN_PARENT_BOTTOM) != 0
        val bottomInset =
            if (atBottom) {
                (binding.TakeNote.layoutParams as RelativeLayout.LayoutParams).bottomMargin
            } else {
                16.dp
            }
        if (atBottom == currentlyAtBottom && layout.bottomMargin == bottomInset) return
        binding.MakeList.updateLayoutParams<RelativeLayout.LayoutParams> {
            if (atBottom) {
                removeRule(RelativeLayout.ABOVE)
                addRule(RelativeLayout.ALIGN_PARENT_BOTTOM)
            } else {
                removeRule(RelativeLayout.ALIGN_PARENT_BOTTOM)
                addRule(RelativeLayout.ABOVE, R.id.TakeNote)
            }
            bottomMargin = bottomInset
        }
    }

    private fun prepareNewNoteIntent(intent: Intent): Intent {
        return supportFragmentManager
            .findFragmentById(R.id.NavHostFragment)
            ?.childFragmentManager
            ?.fragments
            ?.firstOrNull()
            ?.let { fragment ->
                return if (fragment is NotesFragment) {
                    fragment.prepareNewNoteIntent(intent)
                } else intent
            } ?: intent
    }

    private var labelsMenuItems: List<MenuItem> = listOf()
    private var labelsMoreMenuItem: MenuItem? = null
    private var labels: List<Label> = listOf()

    private fun setupMenu() {
        binding.NavigationView.menu.apply {
            add(0, R.id.Notes, 0, R.string.notes).setCheckable(true).setIcon(R.drawable.home)

            addStaticLabelsMenuItems()

            add(2, R.id.Deleted, CATEGORY_SYSTEM + 1, R.string.deleted)
                .setCheckable(true)
                .setIcon(R.drawable.delete)
            add(2, R.id.Archived, CATEGORY_SYSTEM + 2, R.string.archived)
                .setCheckable(true)
                .setIcon(R.drawable.archive)
            add(3, R.id.Reminders, CATEGORY_SYSTEM + 3, R.string.reminders)
                .setCheckable(true)
                .setIcon(R.drawable.notifications)
            add(3, R.id.Settings, CATEGORY_SYSTEM + 4, R.string.settings)
                .setCheckable(true)
                .setIcon(R.drawable.settings)
        }
        binding.NavigationView.styleNestedDrawerLabels()
        repeatOnLifecycleScope {
            launch {
                mainActivityViewModel.labels.collect { labels ->
                    this@MainActivity.labels = labels
                    binding.NavigationView.menu.setupLabelsMenuItems(
                        labels,
                        mainActivityViewModel.preferences.maxLabels.value,
                    )
                }
            }
            launch {
                mainActivityViewModel.preferences.labelsHidden.flow.collect { hiddenLabels ->
                    hideLabelsInNavigation(
                        hiddenLabels,
                        mainActivityViewModel.preferences.maxLabels.value,
                    )
                }
            }
            launch {
                mainActivityViewModel.preferences.maxLabels.flow.collect { maxLabels ->
                    binding.NavigationView.menu.setupLabelsMenuItems(labels, maxLabels)
                }
            }
        }
    }

    private fun Menu.addStaticLabelsMenuItems() {
        add(1, R.id.Unlabeled, CATEGORY_CONTAINER + 1, R.string.unlabeled)
            .setCheckable(true)
            .setChecked(notallyFragmentModel.currentLabel == CURRENT_LABEL_NONE)
            .setIcon(R.drawable.label_off)
        add(1, R.id.Labels, CATEGORY_CONTAINER + 2, R.string.labels)
            .setCheckable(true)
            .setIcon(R.drawable.label_more)
    }

    private fun Menu.setupLabelsMenuItems(labels: List<Label>, maxLabelsToDisplay: Int) {
        removeGroup(1)
        addStaticLabelsMenuItems()
        labelsMenuItems =
            labels
                .mapIndexed { index, label ->
                    add(1, R.id.DisplayLabel, CATEGORY_CONTAINER + index + 3, label.value)
                        .setCheckable(true)
                        .setChecked(notallyFragmentModel.currentLabel == label.value)
                        .setVisible(index < maxLabelsToDisplay)
                        .setIcon(R.drawable.label)
                        .also { item ->
                            MenuItemCompat.setContentDescription(
                                item,
                                getString(R.string.drawer_label_destination, label.value),
                            )
                        }
                        .setOnMenuItemClickListener {
                            binding.DrawerLayout.close()
                            navigateToLabel(label.value)
                            true
                        }
                }
                .toList()

        labelsMoreMenuItem =
            if (labelsMenuItems.size > maxLabelsToDisplay) {
                add(
                        1,
                        R.id.Labels,
                        CATEGORY_CONTAINER + labelsMenuItems.size + 2,
                        getString(R.string.more, labelsMenuItems.size - maxLabelsToDisplay),
                    )
                    .setCheckable(true)
                    .setIcon(R.drawable.label)
            } else null
        hideLabelsInNavigation(
            mainActivityViewModel.preferences.labelsHidden.value,
            maxLabelsToDisplay,
        )
    }

    private fun navigateToLabel(label: String) {
        val bundle = Bundle().apply { putString(EXTRA_DISPLAYED_LABEL, label) }
        navController.navigate(R.id.DisplayLabel, bundle)
    }

    private fun hideLabelsInNavigation(hiddenLabels: Set<String>, maxLabelsToDisplay: Int) {
        var visibleLabels = 0
        labelsMenuItems.forEach { menuItem ->
            val visible =
                !hiddenLabels.contains(menuItem.title) && visibleLabels < maxLabelsToDisplay
            menuItem.setVisible(visible)
            if (visible) {
                visibleLabels++
            }
        }
        labelsMoreMenuItem?.setTitle(getString(R.string.more, labels.size - visibleLabels))
    }

    private fun setupActionMode() {
        binding.ActionMode.setNavigationOnClickListener {
            notallyFragmentModel.actionMode.close(true)
        }

        val transition =
            MaterialFade().apply {
                secondaryAnimatorProvider = null
                excludeTarget(binding.NavHostFragment, true)
                excludeChildren(binding.NavHostFragment, true)
                excludeTarget(binding.TakeNote, true)
                excludeTarget(binding.MakeList, true)
                excludeTarget(binding.NavigationView, true)
            }

        notallyFragmentModel.actionMode.enabled.collectIn(this) { enabled ->
            TransitionManager.beginDelayedTransition(binding.RelativeLayout, transition)
            if (enabled) {
                binding.Toolbar.visibility = View.GONE
                binding.ActionMode.visibility = View.VISIBLE
                binding.DrawerLayout.lockedClosed = true
            } else {
                binding.Toolbar.visibility = View.VISIBLE
                binding.ActionMode.visibility = View.GONE
                binding.DrawerLayout.lockedClosed = false
            }
            actionModeCancelCallback.isEnabled = enabled
            if (::navController.isInitialized) updateCreateButtons(navController.currentDestination?.id)
        }

        val menu = binding.ActionMode.menu
        val folderObserver = ModelFolderObserver(this, menu, notallyFragmentModel)
        repeatOnLifecycleScope {
            launch {
                notallyFragmentModel.folder.collect { folder -> folderObserver.onChanged(folder) }
            }
        }
        notallyFragmentModel.actionMode.loading.collectIn(this@MainActivity) { loading ->
            menu.setGroupEnabled(Menu.NONE, !loading)
        }
    }

    internal fun exportSelectedNotes(mimeType: ExportMimeType) {
        notallyFragmentModel.selectedExportMimeType = mimeType
        exportNotes(
            notallyFragmentModel.actionMode.selectedNotes.values,
            mimeType,
            exportFileActivityResultLauncher,
            exportNotesActivityResultLauncher,
        )
    }

    private fun setupNavigation() {
        val navHostFragment =
            supportFragmentManager.findFragmentById(R.id.NavHostFragment) as NavHostFragment
        navController = navHostFragment.navController
        configuration =
            AppBarConfiguration.Builder(
                    R.id.Notes,
                    R.id.Archived,
                    R.id.Reminders,
                    R.id.Deleted,
                    R.id.Unlabeled,
                    R.id.Labels,
                    R.id.DisplayLabel,
                    R.id.Settings,
                )
                .setOpenableLayout(binding.DrawerLayout)
                .build()
        setupActionBarWithNavController(navController, configuration)

        binding.NavigationView.setNavigationItemSelectedListener { item ->
            binding.DrawerLayout.close()
            if (navController.currentDestination?.id != item.itemId) {
                navigateWithAnimation(item.itemId)
            }
            true
        }

        navController.addOnDestinationChangedListener { _, destination, bundle ->
            binding.DrawerLayout.allowContentSwipe = destination.id in NOTE_LIST_DESTINATIONS
            invalidateOptionsMenu()
            when (destination.id) {
                R.id.DisplayLabel ->
                    bundle?.getString(EXTRA_DISPLAYED_LABEL)?.let {
                        notallyFragmentModel.currentLabel = it
                        binding.NavigationView.menu.children
                            .find { menuItem -> menuItem.title == it }
                            ?.let { menuItem -> menuItem.isChecked = true }
                    }
                R.id.Unlabeled -> {
                    notallyFragmentModel.currentLabel = CURRENT_LABEL_NONE
                    binding.NavigationView.setCheckedItem(destination.id)
                }
                else -> {
                    notallyFragmentModel.currentLabel = CURRENT_LABEL_EMPTY
                    val menu = binding.NavigationView.menu
                    menu.findItem(destination.id)?.let { binding.NavigationView.setCheckedItem(it) }
                        ?: menu.children.forEach { it.isChecked = false }
                }
            }
            updateCreateButtons(destination.id)
            isStartViewFragment = isStartViewFragment(destination.id, bundle)
        }
    }

    private fun isStartViewFragment(id: Int, bundle: Bundle?): Boolean {
        val (startViewId, startViewBundle) = getStartViewNavigation()
        return startViewId == id &&
            startViewBundle.getString(EXTRA_DISPLAYED_LABEL) ==
                bundle?.getString(EXTRA_DISPLAYED_LABEL)
    }

    internal fun navigateWithAnimation(id: Int) {
        val options = navOptions {
            launchSingleTop = true
            anim {
                exit = androidx.navigation.ui.R.anim.nav_default_exit_anim
                enter = androidx.navigation.ui.R.anim.nav_default_enter_anim
                popExit = androidx.navigation.ui.R.anim.nav_default_pop_exit_anim
                popEnter = androidx.navigation.ui.R.anim.nav_default_pop_enter_anim
            }
            popUpTo(navController.graph.startDestinationId) { inclusive = false }
        }
        navController.navigate(id, null, options)
    }

    private fun setupActivityResultLaunchers() {
        exportFileActivityResultLauncher =
            registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
                if (result.resultCode == RESULT_OK) {
                    result.data?.data?.let { uri ->
                        notallyFragmentModel.exportSelectedNoteToFile(uri, binding.root)
                    }
                }
            }
        exportNotesActivityResultLauncher =
            registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
                if (result.resultCode == RESULT_OK) {
                    result.data?.data?.let { uri ->
                        notallyFragmentModel.exportSelectedNotesToFolder(uri, binding.root)
                    }
                }
            }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        // Only show search icon if preference is not enabled and not in Reminders or Settings
        // fragments
        val currentDestinationId = navController.currentDestination?.id
        if (
            !preferences.alwaysShowSearchBar.value &&
                !ACTIVITES_WITHOUT_SEARCH.contains(currentDestinationId)
        ) {

            // If in Search fragment, show X icon instead of search icon
            val isInSearchFragment = currentDestinationId == R.id.Search
            val iconRes = if (isInSearchFragment) R.drawable.close else R.drawable.search
            val titleRes = if (isInSearchFragment) R.string.cancel else R.string.search

            menu
                .add(Menu.NONE, ACTION_SEARCH, Menu.NONE, titleRes)
                .setIcon(iconRes)
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        }

        if (currentDestinationId in NOTE_LIST_DESTINATIONS) {
            menu
                .add(Menu.NONE, ACTION_SORT_NOTES, 1, R.string.notes_sorted_by)
                .setIcon(R.drawable.sort_notes)
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        }

        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            ACTION_SORT_NOTES -> {
                val sortPreference = preferences.notesSorting
                showNotesSortDialog(this, sortPreference.value) {
                    notallyFragmentModel.savePreference(sortPreference, it)
                }
                true
            }
            ACTION_SEARCH -> {
                val isInSearchFragment = navController.currentDestination?.id == R.id.Search

                if (isInSearchFragment) {
                    // If in Search fragment, navigate back to cancel search
                    notallyFragmentModel.keyword = ""
                    navController.popBackStack()
                } else {
                    // Navigate to search fragment
                    val currentFragment =
                        supportFragmentManager
                            .findFragmentById(R.id.NavHostFragment)
                            ?.childFragmentManager
                            ?.fragments
                            ?.firstOrNull()

                    if (currentFragment is NotesFragment) {
                        navController.navigate(
                            R.id.Search,
                            Bundle().apply {
                                putSerializable(
                                    SearchFragment.EXTRA_INITIAL_FOLDER,
                                    notallyFragmentModel.folder.value,
                                )
                                putSerializable(
                                    SearchFragment.EXTRA_INITIAL_LABEL,
                                    notallyFragmentModel.currentLabel,
                                )
                            },
                        )
                    }
                }
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    companion object {
        const val EXTRA_FRAGMENT_TO_OPEN = "notallyx.intent.extra.FRAGMENT_TO_OPEN"
        const val EXTRA_SKIP_START_VIEW_ON_BACK = "notallyx.intent.extra.SKIP_START_VIEW_ON_BACK"
        private const val ACTION_SEARCH = 1001
        private const val ACTION_SORT_NOTES = 1002
        private const val STATE_DRAWER_OPEN = "drawerOpen"
        private const val STATE_OVERVIEW_TYPE_FILTER = "overview_type_filter"
        private val NOTE_LIST_DESTINATIONS =
            setOf(R.id.Notes, R.id.DisplayLabel, R.id.Unlabeled, R.id.Archived, R.id.Deleted)
        private val SETTINGS_SUBPAGES =
            setOf(
                R.id.BackupSettings,
                R.id.AppearanceSettings,
                R.id.NotesSettings,
                R.id.PrivacySettings,
                R.id.DataSettings,
                R.id.AboutSettings,
            )
        val ACTIVITES_WITHOUT_SEARCH =
            SETTINGS_SUBPAGES + setOf(R.id.Settings, R.id.Reminders, R.id.Labels)
    }
}
