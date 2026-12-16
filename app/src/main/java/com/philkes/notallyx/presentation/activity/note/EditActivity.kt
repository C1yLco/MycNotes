package com.philkes.notallyx.presentation.activity.note

import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.Spanned
import android.text.style.URLSpan
import android.util.Log
import android.view.MenuItem
import android.view.View
import android.view.View.GONE
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams
import android.view.ViewGroup.VISIBLE
import android.view.inputmethod.InputMethodManager
import androidx.annotation.ColorInt
import androidx.appcompat.widget.TooltipCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.children
import androidx.core.view.doOnPreDraw
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.PagerSnapHelper
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.philkes.notallyx.R
import com.philkes.notallyx.data.NotallyDatabase
import com.philkes.notallyx.data.model.FileAttachment
import com.philkes.notallyx.data.model.NoteViewMode
import com.philkes.notallyx.data.model.Type
import com.philkes.notallyx.data.model.generateBaseNote
import com.philkes.notallyx.databinding.ActivityEditBinding
import com.philkes.notallyx.presentation.INLINE_FILE_PREFIX
import com.philkes.notallyx.presentation.activity.LockedActivity
import com.philkes.notallyx.presentation.activity.main.MainActivity
import com.philkes.notallyx.presentation.activity.main.MainActivity.Companion.EXTRA_FRAGMENT_TO_OPEN
import com.philkes.notallyx.presentation.activity.main.MainActivity.Companion.EXTRA_SKIP_START_VIEW_ON_BACK
import com.philkes.notallyx.presentation.activity.main.fragment.DisplayLabelFragment.Companion.EXTRA_DISPLAYED_LABEL
import com.philkes.notallyx.presentation.activity.note.reminders.RemindersActivity
import com.philkes.notallyx.presentation.add
import com.philkes.notallyx.presentation.addIconButton
import com.philkes.notallyx.presentation.bindLabels
import com.philkes.notallyx.presentation.collectIn
import com.philkes.notallyx.presentation.displayEditLabelDialog
import com.philkes.notallyx.presentation.displayFormattedTimestamp
import com.philkes.notallyx.presentation.dp
import com.philkes.notallyx.presentation.extractColor
import com.philkes.notallyx.presentation.extractNoteSpans
import com.philkes.notallyx.presentation.getContrastFontColor
import com.philkes.notallyx.presentation.getQuantityString
import com.philkes.notallyx.presentation.getSlightContrastColor
import com.philkes.notallyx.presentation.hideKeyboard
import com.philkes.notallyx.presentation.isLightColor
import com.philkes.notallyx.presentation.repeatOnLifecycleScope
import com.philkes.notallyx.presentation.setCancelButton
import com.philkes.notallyx.presentation.setControlsContrastColorForAllViews
import com.philkes.notallyx.presentation.setLightStatusAndNavBar
import com.philkes.notallyx.presentation.setTextSizeSp
import com.philkes.notallyx.presentation.setupProgressDialog
import com.philkes.notallyx.presentation.setupReminderChip
import com.philkes.notallyx.presentation.showKeyboard
import com.philkes.notallyx.presentation.view.note.ErrorAdapter
import com.philkes.notallyx.presentation.view.note.action.ActionSelectionBottomSheet
import com.philkes.notallyx.presentation.view.note.action.AddBottomSheet
import com.philkes.notallyx.presentation.view.note.action.MoreNoteBottomSheet
import com.philkes.notallyx.presentation.view.note.audio.AudioAdapter
import com.philkes.notallyx.presentation.view.note.preview.PreviewFileAdapter
import com.philkes.notallyx.presentation.view.note.preview.PreviewImageAdapter
import com.philkes.notallyx.presentation.viewmodel.edit.EditActivityViewModel
import com.philkes.notallyx.presentation.viewmodel.edit.NoteModel
import com.philkes.notallyx.presentation.viewmodel.preference.EditAction
import com.philkes.notallyx.presentation.viewmodel.preference.NotallyXPreferences
import com.philkes.notallyx.presentation.viewmodel.preference.NotesSortBy
import com.philkes.notallyx.presentation.viewmodel.preference.displaySmallerSize
import com.philkes.notallyx.presentation.viewmodel.preference.editBodySize
import com.philkes.notallyx.presentation.viewmodel.preference.editTitleSize
import com.philkes.notallyx.presentation.viewmodel.preference.isAutoSortChecked
import com.philkes.notallyx.presentation.widget.WidgetProvider
import com.philkes.notallyx.utils.FileError
import com.philkes.notallyx.utils.SUBFOLDER_FILES
import com.philkes.notallyx.utils.changeStatusAndNavigationBarColor
import com.philkes.notallyx.utils.changehistory.ChangeHistory
import com.philkes.notallyx.utils.findWebUrls
import com.philkes.notallyx.utils.isInLandscapeMode
import com.philkes.notallyx.utils.log
import com.philkes.notallyx.utils.security.prepareAttachmentShare
import com.philkes.notallyx.utils.security.runAttachmentAction
import com.philkes.notallyx.utils.textMaxLengthFilter
import com.philkes.notallyx.utils.wrapWithChooser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.koin.androidx.viewmodel.ext.android.viewModel

abstract class EditActivity(
    private val type: Type,
    private val retainTextHistory: Boolean = false,
) : LockedActivity<ActivityEditBinding>() {
    private lateinit var audioAdapter: AudioAdapter
    private lateinit var fileAdapter: PreviewFileAdapter
    protected var search = Search()

    internal val notallyModel: EditActivityViewModel by viewModel()
    protected val actionHandler: NoteActionHandler by lazy { NoteActionHandler(this, notallyModel) }

    internal lateinit var changeHistory: ChangeHistory
    protected var undo: View? = null
    protected var redo: View? = null
    protected var jumpToTop: View? = null
    protected var jumpToBottom: View? = null

    internal var colorInt: Int = -1
    protected var inputMethodManager: InputMethodManager? = null

    protected val canEdit
        get() = notallyModel.viewMode.value == NoteViewMode.EDIT

    private val autoSaveHandler = Handler(Looper.getMainLooper())
    private val autoSaveRunnable = Runnable {
        lifecycleScope.launch(Dispatchers.Main) {
            updateModel()
            if (notallyModel.isModified()) {
                Log.d(TAG, "Auto-saving note...")
                saveNote(checkAutoSave = false)
            }
        }
    }

    override fun finish() {
        lifecycleScope.launch(Dispatchers.Main.immediate) {
            checkSave()
            super.finish()
        }
    }

    protected open suspend fun checkSave() {
        if (notallyModel.isEmpty()) {
            notallyModel.deleteBaseNote(checkAutoSave = false)
        } else if (notallyModel.isModified()) {
            saveNote()
        } else {
            notallyModel.checkBackupOnSave()
        }
    }

    internal open fun updateModel() {
        notallyModel.modifiedTimestamp = System.currentTimeMillis()
    }

    override fun onStop() {
        super.onStop()
        // Editor views no longer persist text in Android's activity state. Give an existing
        // draft a best-effort asynchronous flush to the encrypted Room database on backgrounding.
        if (!isFinishing && notallyModel.id != 0L && notallyModel.isModified()) {
            lifecycleScope.launch { saveNote(checkAutoSave = false) }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putLong("id", notallyModel.id)
        if (notallyModel.isModified()) {
            lifecycleScope.launch { saveNote() }
        }
    }

    open suspend fun saveNote(checkAutoSave: Boolean = true): Long {
        updateModel()
        return notallyModel.saveNote(checkAutoSave).also {
            WidgetProvider.sendBroadcast(application, longArrayOf(it))
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val selectedId = intent.getLongExtra(EXTRA_SELECTED_BASE_NOTE, -1L)
        if (selectedId != -1L) {
            lifecycleScope.launch {
                checkSave()
                loadNote(selectedId, null, null, false)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        actionHandler.setupActivityResultLaunchers()
        inputMethodManager =
            ContextCompat.getSystemService(baseContext, InputMethodManager::class.java)
        notallyModel.type = type
        initialiseBinding()
        setContentView(binding.root)
        configureEdgeToEdgeInsets()

        initChangeHistory()
        lifecycleScope.launch {
            if (
                NotallyDatabase.instance.value == null &&
                    !withContext(Dispatchers.IO) { NotallyDatabase.openDatabase(application) }
            )
                return@launch
            val persistedId = savedInstanceState?.getLong("id")
            val selectedId = intent.getLongExtra(EXTRA_SELECTED_BASE_NOTE, 0L)
            val id = persistedId ?: selectedId
            loadNote(id, persistedId, savedInstanceState, true)
        }
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                updateModel()
                runBlocking(Dispatchers.IO) { saveNote() }
            } catch (e: Exception) {
                log(TAG, msg = "Saving note on Crash failed", throwable = e)
            } finally {
                // Let the system handle the crash
                DEFAULT_EXCEPTION_HANDLER?.uncaughtException(thread, throwable)
            }
        }
    }

    private suspend fun loadNote(
        id: Long,
        persistedId: Long?,
        savedInstanceState: Bundle?,
        initListeners: Boolean,
    ) {
        initialHighlightJob?.cancel()
        val needsInitialState = persistedId == null || notallyModel.originalNote == null
        if (retainTextHistory && !needsInitialState) changeHistory.breakTypingGroup()
        else changeHistory.reset()
        if (needsInitialState) {
            notallyModel.setState(id, intent.data == null)
        }
        if (needsInitialState && notallyModel.isNewNote) {
            when (intent.action) {
                Intent.ACTION_SEND,
                Intent.ACTION_SEND_MULTIPLE,
                Intent.ACTION_VIEW -> handleSharedNote()

                else ->
                    intent.getStringExtra(EXTRA_DISPLAYED_LABEL)?.let {
                        notallyModel.setLabels(listOf(it))
                    }
            }
        }

        initBottomMenu()
        resetToolbars()
        if (initListeners) setupListeners()
        setStateFromModel(savedInstanceState)

        if (
            !notallyModel.isNewNote && notallyModel.type == Type.LIST && savedInstanceState == null
        ) {
            val lastUsedViewMode = notallyModel.viewMode.value
            notallyModel.setViewMode(
                preferences.defaultListNoteViewMode.value.toNoteViewMode(lastUsedViewMode)
            )
        }
        if (initListeners) configureUI()
        binding.ScrollView.visibility = VISIBLE
        setupEditNoteReminderChip()

        val query = intent.getStringExtra(EXTRA_INITIAL_SEARCH_QUERY)
        intent.removeExtra(EXTRA_INITIAL_SEARCH_QUERY)
        if (savedInstanceState == null && !query.isNullOrBlank()) {
            binding.ScrollView.doOnPreDraw {
                if (!isInSearchMode()) showInitialMatch(query)
            }
        }
    }

    override fun onRestart() {
        super.onRestart()
        lifecycleScope.launch {
            notallyModel.refreshOriginalNote()
            setupEditNoteReminderChip()
        }
    }

    private fun configureEdgeToEdgeInsets() {
        WindowCompat.setDecorFitsSystemWindows(window, false)

        ViewCompat.setOnApplyWindowInsetsListener(binding.mainContentLayout) { view, insets ->
            val systemBarsInsets = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val imeInsets = insets.getInsets(WindowInsetsCompat.Type.ime())
            // The single toolbar is part of the vertical layout, not overlaid on the editor.
            view.setPadding(
                systemBarsInsets.left,
                systemBarsInsets.top,
                systemBarsInsets.right,
                maxOf(systemBarsInsets.bottom, imeInsets.bottom),
            )
            insets
        }
    }

    open fun toggleCanEdit(mode: NoteViewMode) {
        binding.EnterTitle.apply {
            if (isFocused) {
                when {
                    mode == NoteViewMode.EDIT -> showKeyboard(this)
                    else -> hideKeyboard(this)
                }
            }
            setCanEdit(mode == NoteViewMode.EDIT)
        }
    }

    override fun onDestroy() {
        autoSaveHandler.removeCallbacks(autoSaveRunnable)
        super.onDestroy()
    }

    internal fun resetIdleTimer() {
        autoSaveHandler.removeCallbacks(autoSaveRunnable)
        val idleTime = preferences.autoSaveAfterIdleTime.value
        if (idleTime > -1) {
            autoSaveHandler.postDelayed(autoSaveRunnable, idleTime.toLong() * 1000)
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        when (requestCode) {
            REQUEST_AUDIO_PERMISSION -> {
                if (
                    grantResults.isNotEmpty() &&
                        grantResults[0] == PackageManager.PERMISSION_GRANTED
                ) {
                    actionHandler.startRecordAudioActivity()
                } else handleRejection(R.string.to_record_audio)
            }
            NoteActionHandler.REQUEST_NOTIFICATION_PERMISSION_PIN_TO_STATUS -> {
                if (
                    grantResults.isNotEmpty() &&
                        grantResults[0] == PackageManager.PERMISSION_GRANTED
                ) {
                    notallyModel.isPinnedToStatus = true
                    bindPinned()
                    refreshStatusBarPin(notallyModel.getBaseNote())
                } else handleRejection(R.string.to_pin_note_status_bar)
            }
        }
    }

    protected open fun initChangeHistory() {
        changeHistory =
            (if (retainTextHistory) notallyModel.editorHistory else ChangeHistory()).apply {
                canUndo.collectIn(this@EditActivity) { canUndo -> undo?.isEnabled = canUndo }
                canRedo.collectIn(this@EditActivity) { canRedo -> redo?.isEnabled = canRedo }
                stackPointer.collectIn(this@EditActivity) { _ -> resetIdleTimer() }
            }
    }

    fun finishAfterDeleteForever() = super.finish()

    private fun showActionSelectionDialog(
        oldAction: EditAction,
        index: Int,
        isBottomBar: Boolean = false,
    ) {
        val actions = EditAction.entries.filter { it != EditAction.RESTORE }
        ActionSelectionBottomSheet(
                actions,
                notallyModel,
                oldAction,
                title = getString(R.string.swap_action),
                onReset = {
                    val prefs = NotallyXPreferences.getInstance(this)
                    if (isBottomBar) {
                        prefs.editNoteActivityBottomAction.save(
                            NotallyXPreferences.DEFAULT_EDIT_NOTE_BOTTOM_ACTION
                        )
                    } else {
                        val currentActions =
                            prefs.getSafeEditNoteActivityTopActions().toMutableList()
                        if (index in currentActions.indices) {
                            currentActions[index] =
                                NotallyXPreferences.DEFAULT_EDIT_NOTE_TOP_ACTIONS[index]
                            prefs.editNoteActivityTopActions.save(currentActions)
                        }
                    }
                },
                colorInt,
            ) { newAction ->
                val prefs = NotallyXPreferences.getInstance(this)
                if (isBottomBar) {
                    prefs.editNoteActivityBottomAction.save(newAction)
                } else {
                    val currentActions = prefs.getSafeEditNoteActivityTopActions().toMutableList()
                    if (index in currentActions.indices) {
                        currentActions[index] = newAction
                        prefs.editNoteActivityTopActions.save(currentActions)
                    }
                }
            }
            .show(supportFragmentManager, ActionSelectionBottomSheet.TAG)
    }

    protected open fun resetToolbars() {
        binding.Toolbar.setNavigationOnClickListener { finish() }
        updateTopActions(preferences.getSafeEditNoteActivityTopActions())
        updateBottomActions(preferences.editNoteActivityBottomAction.value)
    }

    private var searchJob: Job? = null
    private var initialHighlightJob: Job? = null

    private fun showInitialMatch(query: String) {
        // Keep the preview independent of the manual search query and result counter.
        initialHighlightJob = lifecycleScope.launch {
            if (highlightSearchResults(query) > 0) {
                selectSearchResult(0)
                delay(2500)
            }
            highlightSearchResults("")
        }
    }

    protected fun scrollToBodyMatch(lineTop: Int) {
        val offset = if (isInSearchMode()) 0 else binding.EnterBody.top
        binding.ScrollView.scrollTo(0, offset + lineTop)
    }

    protected fun updateSearchResults(query: String) {
        initialHighlightJob?.cancel()
        val amountBefore = search.results.value
        searchJob?.cancel()
        searchJob = lifecycleScope.launch {
            val amount = highlightSearchResults(query)
            search.setResults(amount)
            if (amount > 0) {
                search.setResultPos(
                    when {
                        amountBefore < 1 -> 0
                        search.resultPos.value >= amount -> amount - 1
                        else -> search.resultPos.value
                    }
                )
            }
        }
    }

    /**
     * Visibly highlights found search results in the UI.
     *
     * @return amount of search results found
     */
    abstract suspend fun highlightSearchResults(search: String): Int

    abstract fun selectSearchResult(resultPos: Int)

    private var navigationIconBeforeSearch: Drawable? = null

    fun startSearch() {
        if (initialHighlightJob?.isActive == true) {
            updateSearchResults("")
        }
        binding.Toolbar.apply {
            menu.clear()
            search.nextMenuItem =
                menu
                    .add(R.string.previous, R.drawable.arrow_upward) {
                        val pos = search.resultPos.value
                        if (pos > 0) {
                            search.setResultPos(pos - 1)
                        } else {
                            search.setResultPos(search.results.value - 1)
                        }
                    }
                    .setEnabled(false)
            search.prevMenuItem =
                menu
                    .add(R.string.next, R.drawable.arrow_downward) {
                        val pos = search.resultPos.value
                        if (pos < search.results.value - 1) {
                            search.setResultPos(pos + 1)
                        } else {
                            search.setResultPos(0)
                        }
                    }
                    .setEnabled(false)
            setNavigationOnClickListener { endSearch() }
            navigationIconBeforeSearch = navigationIcon
            setNavigationIcon(R.drawable.close)
            tintTopControls(colorInt, overwriteBackground = false)
        }
        binding.EnterSearchKeyword.apply {
            visibility = VISIBLE
            requestFocus()
            showKeyboard(this)
        }
        binding.SearchResults.apply {
            text = ""
            visibility = VISIBLE
        }
    }

    protected fun isInSearchMode(): Boolean = binding.EnterSearchKeyword.visibility == VISIBLE

    protected fun updateJumpButtonsVisibility(manualSize: Int? = null) {
        jumpToTop?.post {
            val show =
                when (notallyModel.type) {
                    Type.NOTE ->
                        (manualSize ?: binding.EnterBody.lineCount) >
                            (if (isInLandscapeMode) 30 else 75)
                    Type.LIST ->
                        (manualSize ?: notallyModel.items.size) >
                            (if (isInLandscapeMode) 15 else 25)
                }
            jumpToTop?.isVisible = show
            jumpToBottom?.isVisible = show
        }
    }

    protected open fun endSearch() {
        binding.EnterSearchKeyword.apply {
            visibility = GONE
            setText("")
        }
        binding.SearchResults.apply {
            visibility = GONE
            text = ""
        }
        resetToolbars()
        binding.Toolbar.navigationIcon = navigationIconBeforeSearch
        tintTopControls(colorInt, overwriteBackground = false)
    }

    protected fun View.applyEditorLabel(label: Int, hasLongPressAction: Boolean = false) {
        val text = getString(label)
        contentDescription = text
        // On Android 7, the compat tooltip would replace the existing long-press listener.
        // Platform tooltips on later versions still defer to the explicit action.
        if (!hasLongPressAction || Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            TooltipCompat.setTooltipText(this, text)
        }
    }

    protected fun ViewGroup.addEditorIconButton(
        title: Int,
        drawable: Int,
        colorInt: Int,
        marginStart: Int = 10,
        onLongClick: View.OnLongClickListener? = null,
        onClick: View.OnClickListener,
    ) =
        addIconButton(title, drawable, colorInt, marginStart, onLongClick, onClick).apply {
            applyEditorLabel(title, hasLongPressAction = onLongClick != null)
        }

    protected open fun initBottomMenu() {
        binding.BottomAppBarLeft.apply {
            removeAllViews()
            addEditorIconButton(R.string.adding_files, R.drawable.add, colorInt, marginStart = 0) {
                AddBottomSheet(actionHandler, colorInt)
                    .show(supportFragmentManager, AddBottomSheet.TAG)
            }
        }
        binding.BottomAppBarCenter.apply {
            removeAllViews()
            jumpToTop =
                addEditorIconButton(
                    R.string.jump_to_top,
                    R.drawable.vertical_align_top,
                    colorInt,
                    marginStart = 0,
                ) {
                    binding.ScrollView.apply { post { fullScroll(View.FOCUS_UP) } }
                }
            if (!retainTextHistory) {
                undo = addEditorIconButton(
                    R.string.undo,
                    R.drawable.undo,
                    colorInt,
                    marginStart = 2,
                    onLongClick = {
                        navigateHistory(undo = true, all = true)
                        true
                    },
                ) { navigateHistory(undo = true) }
                    .apply { isEnabled = changeHistory.canUndo.value }

                redo = addEditorIconButton(
                    R.string.redo,
                    R.drawable.redo,
                    colorInt,
                    marginStart = 2,
                    onLongClick = {
                        navigateHistory(undo = false, all = true)
                        true
                    },
                ) { navigateHistory(undo = false) }
                    .apply { isEnabled = changeHistory.canRedo.value }
            }
            jumpToBottom =
                addEditorIconButton(
                    R.string.jump_to_bottom,
                    R.drawable.vertical_align_bottom,
                    colorInt,
                    marginStart = 2,
                ) {
                    binding.ScrollView.apply {
                        post {
                            val lastChild: View? = binding.ScrollView.getChildAt(0)
                            if (lastChild != null) {
                                val bottom: Int =
                                    lastChild.bottom + binding.ScrollView.paddingBottom
                                binding.ScrollView.smoothScrollTo(0, bottom)
                            } else {
                                fullScroll(View.FOCUS_DOWN)
                            }
                        }
                    }
                }
            updateJumpButtonsVisibility()
        }
        updateBottomActions(preferences.editNoteActivityBottomAction.value)
        setBottomAppBarColor(colorInt)
    }

    protected fun navigateHistory(undo: Boolean, all: Boolean = false) {
        try {
            when {
                undo && all -> changeHistory.undoAll()
                undo && changeHistory.canUndo.value -> changeHistory.undo()
                all -> changeHistory.redoAll()
                !undo && changeHistory.canRedo.value -> changeHistory.redo()
            }
        } catch (e: ChangeHistory.ChangeHistoryException) {
            application.log(TAG, throwable = e)
        }
    }

    protected open fun openMoreOptionsBottomSheet() {
        val topActions = preferences.getSafeEditNoteActivityTopActions()
        val bottomAction = preferences.editNoteActivityBottomAction.value

        MoreNoteBottomSheet(notallyModel, colorInt, actionHandler, topActions, bottomAction)
            .show(supportFragmentManager, MoreNoteBottomSheet.TAG)
    }

    private fun updateBottomActions(bottomAction: EditAction) {
        binding.BottomAppBarRight.apply {
            removeAllViews()

            addBottomAction(bottomAction)
            addEditorIconButton(
                R.string.tap_for_more_options,
                R.drawable.more_vert,
                colorInt,
                marginStart = 0,
            ) {
                openMoreOptionsBottomSheet()
            }
        }
    }

    fun ViewGroup.addBottomAction(action: EditAction) {
        val (title, icon) =
            action.getTitleAndIcon(
                notallyModel.pinned,
                notallyModel.viewMode.value,
                notallyModel.folder,
                notallyModel.type,
                notallyModel.isPinnedToStatus,
            )
        addEditorIconButton(
            title,
            icon,
            colorInt,
            onLongClick = {
                showActionSelectionDialog(action, index = 0, isBottomBar = true)
                true
            },
        ) {
            actionHandler.handleAction(action)
        }
    }

    fun updateToggleViewMode() {
        updateTopActions(preferences.editNoteActivityTopActions.value)
        updateBottomActions(preferences.editNoteActivityBottomAction.value)
    }

    abstract fun configureUI()

    open fun setupListeners() {
        binding.EnterTitle.initHistory(
            changeHistory,
            notallyModel.titleHistoryTarget,
            groupTyping = retainTextHistory,
        ) { text ->
            notallyModel.title = text.trim().toString()
            if (retainTextHistory) resetIdleTimer()
        }
        val textMaxLengthFilter = application.textMaxLengthFilter()
        binding.EnterTitle.filters = textMaxLengthFilter
        binding.EnterBody.filters = textMaxLengthFilter

        search.results
            .combine(search.resultPos) { amount, pos -> Pair(amount, pos) }
            .drop(1)
            .collectIn(this) { (amount, pos) ->
                val hasResults = amount > 0
                binding.SearchResults.text = if (hasResults) "${pos + 1}/$amount" else "0"
                search.nextMenuItem?.isEnabled = hasResults
                search.prevMenuItem?.isEnabled = hasResults
            }

        search.resultPos.drop(1).collectIn(this) { pos -> selectSearchResult(pos) }

        binding.EnterSearchKeyword.apply {
            doAfterTextChanged { text ->
                val textStr = text.toString()
                if (this@EditActivity.search.query != textStr) {
                    this@EditActivity.search.query = textStr
                    updateSearchResults(this@EditActivity.search.query)
                }
            }
        }
        setupAdditionalListeners()
    }

    protected open fun setupAdditionalListeners() {
        repeatOnLifecycleScope {
            launch {
                notallyModel.viewMode.collect { value ->
                    updateToggleViewMode()
                    toggleCanEdit(value)
                }
            }
            launch {
                preferences.editNoteActivityTopActions.flow.collect { topActions ->
                    updateTopActions(topActions)
                }
            }
            launch {
                preferences.editNoteActivityBottomAction.flow.collect { bottomAction ->
                    updateBottomActions(bottomAction)
                }
            }
        }
    }

    open fun setStateFromModel(savedInstanceState: Bundle?) {
        val (date, datePrefixResId) =
            when (preferences.notesSorting.value.sortedBy) {
                NotesSortBy.CREATION_DATE -> Pair(notallyModel.timestamp, R.string.creation_date)
                NotesSortBy.MODIFIED_DATE ->
                    Pair(notallyModel.modifiedTimestamp, R.string.modified_date)
                else -> Pair(null, null)
            }
        binding.Date.apply {
            displayFormattedTimestamp(
                date,
                preferences.dateFormatNoteView.value,
                preferences.timeFormatNoteView.value,
                datePrefixResId,
            )
            setTextSizeSp(notallyModel.textSize.displaySmallerSize)
        }
        binding.EnterTitle.setText(notallyModel.title)
        setColor()
        bindLabels()
    }

    private fun bindLabels() {
        binding.LabelGroup.bindLabels(
            notallyModel.labels,
            notallyModel.textSize,
            paddingTop = true,
            colorInt,
            onClick = { label ->
                val bundle = Bundle()
                bundle.putString(EXTRA_DISPLAYED_LABEL, label)
                startActivity(
                    Intent(this, MainActivity::class.java).apply {
                        putExtra(EXTRA_FRAGMENT_TO_OPEN, R.id.DisplayLabel)
                        putExtra(EXTRA_DISPLAYED_LABEL, label)
                        putExtra(EXTRA_SKIP_START_VIEW_ON_BACK, true)
                    }
                )
            },
            onLongClick = { label ->
                displayEditLabelDialog(label, notallyModel) { oldLabel, newLabel ->
                    notallyModel.labels.apply {
                        remove(oldLabel)
                        add(newLabel)
                    }
                    bindLabels()
                }
            },
        )
    }

    private fun handleSharedNote() {
        val baseNote = intent.generateBaseNote(this)
        notallyModel.apply {
            body =
                Editable.Factory.getInstance().newEditable(baseNote.text).apply {
                    findWebUrls().forEach { (urlStart, urlEnd) ->
                        setSpan(
                            URLSpan(baseNote.text.substring(urlStart, urlEnd)),
                            urlStart,
                            urlEnd,
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                        )
                    }
                }
            title = baseNote.title
            addImages(baseNote.images.map { Uri.parse(it.originalName) }.toTypedArray())
            addFiles(baseNote.files.map { Uri.parse(it.originalName) }.toTypedArray())
        }
    }

    private var updateAttachmentGallery: (() -> Unit)? = null
    private var updateFileGallery: (() -> Unit)? = null

    protected fun refreshAttachmentGallery() {
        updateAttachmentGallery?.invoke()
        updateFileGallery?.invoke()
    }

    private fun setupImages() {
        val showInBody = this is EditNoteActivity
        lateinit var imageAdapter: PreviewImageAdapter
        imageAdapter =
            PreviewImageAdapter(notallyModel.imageRoot, showInBody = showInBody) { position ->
                val intent =
                    Intent(this, ViewImageActivity::class.java).apply {
                        val item = imageAdapter.currentList.getOrNull(position)
                            ?: return@PreviewImageAdapter
                        val originalPosition = notallyModel.images.value.indexOf(item)
                        if (originalPosition < 0) return@PreviewImageAdapter
                        putExtra(ViewImageActivity.EXTRA_POSITION, originalPosition)
                        putExtra(EXTRA_SELECTED_BASE_NOTE, notallyModel.id)
                    }
                actionHandler.viewImagesActivityResultLauncher.launch(intent)
            }

        if (showInBody) {
            binding.ImageLayout.isVisible = false
            binding.NoteBodyImages.apply {
                adapter = imageAdapter
                layoutManager = LinearLayoutManager(this@EditActivity)
            }
        } else {
            imageAdapter.registerAdapterDataObserver(
                object : RecyclerView.AdapterDataObserver() {

                    override fun onItemRangeInserted(positionStart: Int, itemCount: Int) {
                        binding.ImagePreview.scrollToPosition(positionStart)
                        binding.ImagePreviewPosition.text =
                            "${positionStart + 1}/${imageAdapter.itemCount}"
                    }
                }
            )
            binding.ImagePreview.apply {
                setHasFixedSize(true)
                adapter = imageAdapter
                layoutManager = LinearLayoutManager(this@EditActivity, RecyclerView.HORIZONTAL, false)

                val pagerSnapHelper = PagerSnapHelper()
                pagerSnapHelper.attachToRecyclerView(this)
                addOnScrollListener(
                    object : RecyclerView.OnScrollListener() {
                        override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                            super.onScrollStateChanged(recyclerView, newState)
                            if (newState == RecyclerView.SCROLL_STATE_IDLE) {
                                val snappedView = pagerSnapHelper.findSnapView(layoutManager)
                                if (snappedView != null) {
                                    val position = recyclerView.getChildAdapterPosition(snappedView)
                                    binding.ImagePreviewPosition.text =
                                        "${position + 1}/${imageAdapter.itemCount}"
                                }
                            }
                        }
                    }
                )
            }
        }

        updateAttachmentGallery = {
            val list = notallyModel.images.value
            val inlineNames =
                if (this is EditNoteActivity) refreshInlineImages() else emptySet()
            val gallery = list.filterNot { it.localName in inlineNames }
            imageAdapter.submitList(gallery)
            if (showInBody) {
                binding.NoteBodyImages.isVisible = gallery.isNotEmpty()
            } else {
                binding.ImagePreview.isVisible = gallery.isNotEmpty()
                binding.ImagePreviewPosition.isVisible = gallery.size > 1
            }
        }
        repeatOnLifecycleScope {
            launch { notallyModel.images.collect { refreshAttachmentGallery() } }
        }
    }

    private fun setupFiles() {
        fileAdapter =
            PreviewFileAdapter({ fileAttachment ->
                openFileAttachment(fileAttachment)
            }) { fileAttachment ->
                MaterialAlertDialogBuilder(this)
                    .setMessage(getString(R.string.delete_file, fileAttachment.originalName))
                    .setCancelButton()
                    .setPositiveButton(R.string.delete) { _, _ ->
                        notallyModel.deleteFiles(arrayListOf(fileAttachment))
                    }
                    .show()
                return@PreviewFileAdapter true
            }

        binding.FilesPreview.apply {
            // Its height is wrap_content and the first visible file can arrive after
            // the previous layout measured the hidden/empty row at zero height.
            adapter = fileAdapter
            layoutManager =
                LinearLayoutManager(this@EditActivity, LinearLayoutManager.HORIZONTAL, false)
        }
        updateFileGallery = {
            val shownInline = if (this is EditNoteActivity) {
                notallyModel.body.extractNoteSpans().mapNotNullTo(mutableSetOf()) { it.inlineImage }
            } else emptySet()
            val gallery = notallyModel.files.value.filterNot {
                INLINE_FILE_PREFIX + it.localName in shownInline
            }
            fileAdapter.submitList(gallery)
            binding.FilesPreview.isVisible = gallery.isNotEmpty()
        }
        repeatOnLifecycleScope {
            launch { notallyModel.files.collect { refreshAttachmentGallery() } }
        }
    }

    protected fun openFileAttachment(file: FileAttachment) {
        runAttachmentAction {
            val uri = prepareAttachmentShare(SUBFOLDER_FILES, file.localName)
            val intent = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, file.mimeType)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .wrapWithChooser(this)
            startActivity(intent)
        }
    }

    private fun displayFileErrors(errors: List<FileError>) {
        val recyclerView =
            RecyclerView(this).apply {
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
                adapter = ErrorAdapter(errors)
                layoutManager = LinearLayoutManager(this@EditActivity)

                scrollIndicators = View.SCROLL_INDICATOR_TOP or View.SCROLL_INDICATOR_BOTTOM
            }

        val message =
            if (errors.isNotEmpty() && errors[0].fileType == NoteModel.FileType.IMAGE) {
                R.plurals.cant_add_images
            } else {
                R.plurals.cant_add_files
            }
        val title = getQuantityString(message, errors.size)
        MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setView(recyclerView)
            .setCancelButton()
            .setCancelable(false)
            .show()
    }

    private fun setupAudios() {
        audioAdapter = AudioAdapter { position: Int ->
            if (position != -1) {
                val audio = notallyModel.audios.value[position]
                val intent = Intent(this, PlayAudioActivity::class.java)
                intent.putExtra(PlayAudioActivity.EXTRA_AUDIO, audio)
                actionHandler.playAudioActivityResultLauncher.launch(intent)
            }
        }
        binding.AudioRecyclerView.adapter = audioAdapter

        repeatOnLifecycleScope {
            launch {
                notallyModel.audios.collect { list ->
                    audioAdapter.submitList(list)
                    binding.AudioHeader.isVisible = list.isNotEmpty()
                    binding.AudioRecyclerView.isVisible = list.isNotEmpty()
                }
            }
        }
    }

    open fun setColor() {
        colorInt = extractColor(notallyModel.color)
        changeStatusAndNavigationBarColor(colorInt)
        window.setLightStatusAndNavBar(colorInt.isLightColor())
        binding.apply {
            ScrollView.apply {
                setBackgroundColor(colorInt)
                setControlsContrastColorForAllViews(colorInt)
            }
            val labelTint = ColorStateList.valueOf(colorInt.getSlightContrastColor())
            LabelGroup.children.forEach { it.backgroundTintList = labelTint }
            root.setBackgroundColor(colorInt)
            MainListView.setBackgroundColor(colorInt)
            CheckedListView.setBackgroundColor(colorInt)
            EditNoteReminderChip.setControlsContrastColorForAllViews(colorInt)
        }
        setTopActionBarColor(colorInt)
        setBottomAppBarColor(colorInt)
        if (::fileAdapter.isInitialized) fileAdapter.setColor(colorInt)
        if (::audioAdapter.isInitialized) audioAdapter.setColor(colorInt)
    }

    protected fun setTopActionBarColor(@ColorInt color: Int) {
        binding.Toolbar.backgroundTintList = ColorStateList.valueOf(color)
        tintTopControls(color)
    }

    private fun tintTopControls(@ColorInt color: Int, overwriteBackground: Boolean = true) {
        binding.Toolbar.setControlsContrastColorForAllViews(color, overwriteBackground)
        binding.EnterSearchKeyword.apply {
            backgroundTintList = ColorStateList.valueOf(color.getSlightContrastColor())
            setHintTextColor(currentTextColor)
        }
    }

    protected fun setBottomAppBarColor(@ColorInt color: Int) {
        binding.apply {
            BottomAppBar.setBackgroundColor(color)
            BottomAppBarLayout.setBackgroundColor(color)
            // The format strip has stateful surfaces. The generic tint pass makes
            // its fill and glyph the same color, leaving solid blocks in dark mode.
            listOf(BottomAppBarLeft, BottomAppBarCenter, BottomAppBarRight).forEach {
                it.setControlsContrastColorForAllViews(color)
            }

            val ink = getContrastFontColor(color)
            val disabled = intArrayOf(-android.R.attr.state_enabled)
            val selected = intArrayOf(android.R.attr.state_selected)
            val iconTint = ColorStateList(
                arrayOf(disabled, intArrayOf()),
                intArrayOf(ColorUtils.setAlphaComponent(ink, 150), ink),
            )
            val backgroundTint = ColorStateList(
                arrayOf(disabled, selected, intArrayOf()),
                intArrayOf(Color.TRANSPARENT, ColorUtils.blendARGB(color, ink, 0.19f), Color.TRANSPARENT),
            )
            for (index in 0 until EditorFormatButtons.childCount) {
                (EditorFormatButtons.getChildAt(index) as? MaterialButton)?.apply {
                    this.iconTint = iconTint
                    backgroundTintList = backgroundTint
                }
            }
        }
    }

    private fun initialiseBinding() {
        binding = ActivityEditBinding.inflate(layoutInflater)
        if (retainTextHistory) {
            // The ViewModel and history own the text. The activity bundle only stores selection.
            binding.EnterTitle.isSaveEnabled = false
            binding.EnterBody.isSaveEnabled = false
        }
        when (type) {
            Type.NOTE -> {
                binding.AddItem.visibility = GONE
                binding.MainListView.visibility = GONE
                binding.CheckedListView.visibility = GONE
            }
            Type.LIST -> {
                binding.EnterBody.visibility = GONE
                binding.CheckedListView.visibility =
                    if (preferences.listItemSorting.value.isAutoSortChecked) VISIBLE else GONE
            }
        }

        binding.EnterTitle.setTextSizeSp(notallyModel.textSize.editTitleSize)
        binding.Date.setTextSizeSp(notallyModel.textSize.displaySmallerSize)
        binding.EnterBody.setTextSizeSp(notallyModel.textSize.editBodySize)

        setupImages()
        setupFiles()
        setupAudios()
        notallyModel.addingFiles.setupProgressDialog(this)
        repeatOnLifecycleScope {
            launch {
                notallyModel.eventBus.collect { event ->
                    event?.handle { errors -> displayFileErrors(errors) }
                }
            }
        }

        binding.root.isSaveFromParentEnabled = false
    }

    fun bindPinned() {
        updateTopActions(preferences.editNoteActivityTopActions.value)
        updateBottomActions(preferences.editNoteActivityBottomAction.value)
    }

    protected fun updateTopActions(topActions: List<EditAction>, changeable: Boolean = true) {
        binding.Toolbar.menu.apply {
            clear()
            topActions.forEachIndexed { idx, action ->
                val (title, icon) =
                    action.getTitleAndIcon(
                        notallyModel.pinned,
                        notallyModel.viewMode.value,
                        notallyModel.folder,
                        notallyModel.type,
                        notallyModel.isPinnedToStatus,
                    )
                add(title, icon, MenuItem.SHOW_AS_ACTION_ALWAYS, itemId = idx) {
                    actionHandler.handleAction(action)
                }
                // Try to get the view for long click
                if (changeable) {
                    binding.Toolbar.post {
                        findViewById<View>(idx)?.setOnLongClickListener {
                            showActionSelectionDialog(action, idx)
                            true
                        }
                    }
                }
            }
        }
        setTopActionBarColor(colorInt)
    }

    fun setupEditNoteReminderChip() {
        notallyModel.originalNote?.let { note ->
            binding.EditNoteReminderChip.setupReminderChip(
                note,
                preferences.dateFormatNoteView.value,
                preferences.timeFormatNoteView.value,
                notallyModel.textSize.displaySmallerSize,
            )
            binding.EditNoteReminderChip.setOnClickListener {
                val intent =
                    Intent(this@EditActivity, RemindersActivity::class.java)
                        .putExtra(RemindersActivity.NOTE_ID, note.id)
                startActivity(intent)
            }
        }
    }

    class Search(
        var query: String = "",
        var prevMenuItem: MenuItem? = null,
        var nextMenuItem: MenuItem? = null,
    ) {
        val resultPos: StateFlow<Int>
            field = MutableStateFlow(-1)
        val results: StateFlow<Int>
            field = MutableStateFlow(-1)

        fun setResultPos(pos: Int) {
            resultPos.value = pos
        }

        fun setResults(res: Int) {
            results.value = res
        }
    }

    companion object {
        private const val TAG = "EditActivity"
        const val REQUEST_AUDIO_PERMISSION = 36

        const val EXTRA_SELECTED_BASE_NOTE = "notallyx.intent.extra.SELECTED_BASE_NOTE"
        const val EXTRA_SELECTED_LABELS = "notallyx.intent.extra.SELECTED_LABELS"
        const val EXTRA_NOTE_ID = "notallyx.intent.extra.NOTE_ID"
        const val EXTRA_FOLDER_FROM = "notallyx.intent.extra.FOLDER_FROM"
        const val EXTRA_FOLDER_TO = "notallyx.intent.extra.FOLDER_TO"
        const val EXTRA_INITIAL_SEARCH_QUERY = "notallyx.intent.extra.INITIAL_SEARCH_QUERY"

        val DEFAULT_EXCEPTION_HANDLER = Thread.getDefaultUncaughtExceptionHandler()
    }
}
