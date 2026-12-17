package com.philkes.notallyx.presentation.activity.note

import android.content.pm.PackageManager
import android.os.Bundle
import android.view.View
import android.widget.TimePicker
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.doOnPreDraw
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.SimpleItemAnimator
import androidx.recyclerview.widget.SortedList
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.philkes.notallyx.R
import com.philkes.notallyx.data.model.ChecklistSort
import com.philkes.notallyx.data.model.ListItem
import com.philkes.notallyx.data.model.NoteViewMode
import com.philkes.notallyx.data.model.Reminder
import com.philkes.notallyx.data.model.Repetition
import com.philkes.notallyx.data.model.RepetitionTimeUnit
import com.philkes.notallyx.data.model.Type
import com.philkes.notallyx.data.model.nextNotification
import com.philkes.notallyx.data.model.toCalendar
import com.philkes.notallyx.presentation.activity.note.reminders.DatePickerFragment
import com.philkes.notallyx.presentation.activity.note.reminders.TimePickerFragment
import com.philkes.notallyx.presentation.activity.note.reminders.TimePickerListener
import com.philkes.notallyx.presentation.activity.note.reminders.showRepeatWeekdays
import com.philkes.notallyx.presentation.activity.note.reminders.showTaskInterval
import com.philkes.notallyx.presentation.checkAlarmPermission
import com.philkes.notallyx.presentation.checkNotificationPermission
import com.philkes.notallyx.presentation.format
import com.philkes.notallyx.presentation.hideKeyboardOnFocusedItem
import com.philkes.notallyx.presentation.setOnNextAction
import com.philkes.notallyx.presentation.showKeyboardOnFocusedItem
import com.philkes.notallyx.presentation.view.note.action.MoreListBottomSheet
import com.philkes.notallyx.presentation.view.note.listitem.HighlightText
import com.philkes.notallyx.presentation.view.note.listitem.ListManager
import com.philkes.notallyx.presentation.view.note.listitem.adapter.CheckedListItemAdapter
import com.philkes.notallyx.presentation.view.note.listitem.adapter.ListItemAdapter
import com.philkes.notallyx.presentation.view.note.listitem.adapter.ListItemHighlight
import com.philkes.notallyx.presentation.view.note.listitem.adapter.ListItemVH
import com.philkes.notallyx.presentation.view.note.listitem.init
import com.philkes.notallyx.presentation.view.note.listitem.setItems
import com.philkes.notallyx.presentation.view.note.listitem.sorting.SortedItemsList
import com.philkes.notallyx.presentation.view.note.listitem.splitByChecked
import com.philkes.notallyx.presentation.viewmodel.preference.NotallyXPreferences
import com.philkes.notallyx.presentation.viewmodel.preference.autoSortByCheckedEnabled
import com.philkes.notallyx.presentation.viewmodel.preference.callback
import com.philkes.notallyx.utils.canScheduleAlarms
import com.philkes.notallyx.utils.findAllOccurrences
import com.philkes.notallyx.utils.indices
import com.philkes.notallyx.utils.mapIndexedSuspended
import java.util.Calendar
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class EditListActivity : EditActivity(Type.LIST) {

    private var pendingReminderItemId: Int? = null
    private val alarmPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            if (canScheduleAlarms()) openPendingTaskReminder()
        }

    private var adapter: ListItemAdapter? = null
    private var adapterChecked: CheckedListItemAdapter? = null
    private val items: MutableList<ListItem>
        get() = adapter!!.items

    private var itemsChecked: SortedItemsList? = null
    private lateinit var listManager: ListManager
    private val listActionHandler: NoteListActionHandler by lazy {
        NoteListActionHandler(listManager)
    }

    override suspend fun checkSave() {
        updateModel()
        super.checkSave()
    }

    override fun updateModel() {
        super.updateModel()
        if (::listManager.isInitialized && adapter != null) notallyModel.setItems(listManager.allItems())
    }

    override fun onSaveInstanceState(outState: Bundle) {
        updateModel()
        binding.MainListView.focusedChild?.let { focusedChild ->
            val viewHolder = binding.MainListView.findContainingViewHolder(focusedChild)
            if (viewHolder is ListItemVH) {
                val itemPos = binding.MainListView.getChildAdapterPosition(focusedChild)
                if (itemPos > -1) {
                    val (selectionStart, selectionEnd) = viewHolder.getSelection()
                    outState.apply {
                        putInt(EXTRA_ITEM_POS, itemPos)
                        putInt(EXTRA_SELECTION_START, selectionStart)
                        putInt(EXTRA_SELECTION_END, selectionEnd)
                    }
                }
            }
        }

        super.onSaveInstanceState(outState)
    }

    override fun toggleCanEdit(mode: NoteViewMode) {
        super.toggleCanEdit(mode)
        when (mode) {
            NoteViewMode.EDIT -> binding.MainListView.showKeyboardOnFocusedItem()
            NoteViewMode.READ_ONLY -> binding.MainListView.hideKeyboardOnFocusedItem()
        }
        binding.SortChecklist.visibility = if (mode == NoteViewMode.EDIT) View.VISIBLE else View.GONE
        adapter?.viewMode = mode
        adapterChecked?.viewMode = mode
        binding.AddItem.visibility =
            when (mode) {
                NoteViewMode.EDIT -> View.VISIBLE
                else -> View.GONE
            }
    }

    override fun openMoreOptionsBottomSheet() {
        val prefs = NotallyXPreferences.getInstance(this@EditListActivity)
        val topActions = prefs.getSafeEditNoteActivityTopActions()
        val bottomAction = prefs.editNoteActivityBottomAction.value

        MoreListBottomSheet(
                notallyModel,
                colorInt,
                actionHandler,
                listActionHandler,
                topActions,
                bottomAction,
            )
            .show(supportFragmentManager, MoreListBottomSheet.TAG)
    }

    private suspend fun SortedList<ListItem>.highlightSearch(
        search: String,
        adapter: HighlightText?,
        resultPosCounter: AtomicInteger,
        alreadyNotifiedItemPos: MutableSet<Int>,
    ): Int {
        return mapIndexedSuspended { idx, item ->
            val occurrences =
                withContext(Dispatchers.Default) { item.body.findAllOccurrences(search) }
            occurrences.onEach { (startIdx, endIdx) ->
                adapter?.highlightText(
                    ListItemHighlight(
                        idx,
                        resultPosCounter.getAndIncrement(),
                        startIdx,
                        endIdx,
                        false,
                    )
                )
            }
            if (occurrences.isNotEmpty()) {
                alreadyNotifiedItemPos.add(idx)
            }
            occurrences.size
        }
            .sum()
    }

    private suspend fun List<ListItem>.highlightSearch(
        search: String,
        adapter: ListItemAdapter?,
        resultPosCounter: AtomicInteger,
        alreadyNotifiedItemPos: MutableSet<Int>,
    ): Int {
        return mapIndexedSuspended { idx, item ->
            val occurrences =
                withContext(Dispatchers.Default) { item.body.findAllOccurrences(search) }
            occurrences.onEach { (startIdx, endIdx) ->
                adapter?.highlightText(
                    ListItemHighlight(
                        idx,
                        resultPosCounter.getAndIncrement(),
                        startIdx,
                        endIdx,
                        false,
                    )
                )
            }
            if (occurrences.isNotEmpty()) {
                alreadyNotifiedItemPos.add(idx)
            }
            occurrences.size
        }
            .sum()
    }

    override suspend fun highlightSearchResults(search: String): Int {
        listManager.showCollapsedChildren = search.isNotBlank()
        adapter?.notifyDataSetChanged()
        adapterChecked?.notifyDataSetChanged()
        val resultPosCounter = AtomicInteger(0)
        val alreadyNotifiedItemPos = mutableSetOf<Int>()
        adapter?.clearHighlights()
        adapterChecked?.clearHighlights()
        if (search.isEmpty()) return 0
        val amount =
            items.highlightSearch(search, adapter, resultPosCounter, alreadyNotifiedItemPos) +
                (itemsChecked?.highlightSearch(
                    search,
                    adapterChecked,
                    resultPosCounter,
                    alreadyNotifiedItemPos,
                ) ?: 0)
        items.indices
            .filter { !alreadyNotifiedItemPos.contains(it) }
            .forEach { adapter?.notifyItemChanged(it) }
        itemsChecked
            ?.indices
            ?.filter { !alreadyNotifiedItemPos.contains(it) }
            ?.forEach { adapter?.notifyItemChanged(it) }
        return amount
    }

    override fun endSearch() {
        super.endSearch()
        if (::listManager.isInitialized && listManager.showCollapsedChildren) {
            listManager.showCollapsedChildren = false
            adapter?.notifyDataSetChanged()
            adapterChecked?.notifyDataSetChanged()
        }
    }

    override fun selectSearchResult(resultPos: Int) {
        var selectedItemPos = adapter!!.selectHighlight(resultPos)
        if (selectedItemPos == -1 && adapterChecked != null) {
            selectedItemPos = adapterChecked!!.selectHighlight(resultPos)
            if (selectedItemPos != -1) {
                binding.CheckedListView.scrollToItemPosition(selectedItemPos)
            }
        } else if (selectedItemPos != -1) {
            binding.MainListView.scrollToItemPosition(selectedItemPos)
        }
    }

    private fun RecyclerView.scrollToItemPosition(position: Int) {
        doOnPreDraw {
            findViewHolderForAdapterPosition(position)?.itemView?.let {
                binding.ScrollView.scrollTo(0, top + it.top)
            }
        }
    }

    override fun configureUI() {
        binding.EnterTitle.setOnNextAction { listManager.moveFocusToNext(-1) }

        if (notallyModel.items.isEmpty()) {
            listManager.add(pushChange = false)
        }
    }

    override fun setupListeners() {
        super.setupListeners()
        binding.AddItem.setOnClickListener { listManager.add() }
        binding.SortChecklist.setOnClickListener {
            val options = listOf(
                ChecklistSort.MANUAL to R.string.todo_sort_manual,
                ChecklistSort.CREATED to R.string.todo_sort_created,
                ChecklistSort.ALPHABETICAL to R.string.todo_sort_alpha,
                ChecklistSort.CHECKED_LAST to R.string.todo_sort_checked,
            )
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.todo_sort)
                .setItems(options.map { getString(it.second) }.toTypedArray()) { _, index ->
                    listManager.sort(options[index].first)
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
    }

    override fun setStateFromModel(savedInstanceState: Bundle?) {
        super.setStateFromModel(savedInstanceState)
        val elevation = resources.displayMetrics.density * 2
        listManager =
            ListManager(
                binding.MainListView,
                changeHistory,
                preferences,
                inputMethodManager,
                {
                    if (isInSearchMode()) {
                        endSearch()
                    }
                },
                { _ ->
                    if (isInSearchMode() && search.results.value > 0) {
                        updateSearchResults(search.query)
                    }
                },
                { items -> updateJumpButtonsVisibility(items) },
                getReminders = { notallyModel.reminders.value },
                setReminders = notallyModel::setChecklistReminders,
                editTaskReminder = ::editTaskReminder,
            )
        adapter =
            ListItemAdapter(
                colorInt,
                notallyModel.textSize,
                elevation,
                preferences,
                listManager,
                false,
                binding.ScrollView,
            )
        val initializedItems = notallyModel.items.init(autoCheckParent = preferences.autoCheckParent.value)
        if (preferences.autoSortByCheckedEnabled) {
            val (checkedItems, uncheckedItems) = initializedItems.splitByChecked()
            adapter?.submitList(uncheckedItems.toMutableList())
            adapterChecked =
                CheckedListItemAdapter(
                    colorInt,
                    notallyModel.textSize,
                    elevation,
                    preferences,
                    listManager,
                    true,
                    binding.ScrollView,
                )
            itemsChecked =
                SortedItemsList(preferences.listItemSorting.value.callback(adapterChecked!!))
                    .apply { setItems(checkedItems.toMutableList()) }
            adapterChecked?.setList(itemsChecked!!)
            binding.CheckedListView.adapter = adapterChecked
        } else {
            adapter?.submitList(initializedItems.toMutableList())
        }
        listManager.init(adapter!!, itemsChecked, adapterChecked)
        binding.MainListView.adapter = adapter
        listOf(binding.MainListView, binding.CheckedListView).forEach { recycler ->
            (recycler.itemAnimator as? SimpleItemAnimator)?.supportsChangeAnimations = false
        }

        savedInstanceState?.let {
            val itemPos = it.getInt(EXTRA_ITEM_POS, -1)
            if (itemPos > -1) {
                binding.MainListView.apply {
                    post {
                        scrollToPosition(itemPos)
                        val viewHolder = findViewHolderForLayoutPosition(itemPos)
                        if (viewHolder is ListItemVH) {
                            val selectionStart = it.getInt(EXTRA_SELECTION_START, -1)
                            val selectionEnd = it.getInt(EXTRA_SELECTION_END, -1)
                            viewHolder.focusEditText(
                                selectionStart,
                                selectionEnd,
                                inputMethodManager,
                            )
                        }
                    }
                }
            }
        }
    }

    private fun editTaskReminder(item: ListItem) {
        if (item.taskReminder != null) {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.todo_edit_recurrence)
                .setMessage(item.taskReminder?.nextNotification()?.format())
                .setPositiveButton(R.string.edit) { _, _ -> requestTaskReminderPermissions(item.id) }
                .setNeutralButton(R.string.delete) { _, _ -> listManager.setTaskReminder(item.id, null) }
                .setNegativeButton(R.string.cancel, null)
                .show()
        } else requestTaskReminderPermissions(item.id)
    }

    private fun requestTaskReminderPermissions(itemId: Int) {
        pendingReminderItemId = itemId
        checkNotificationPermission(
            REQUEST_TASK_NOTIFICATIONS,
            alsoCheckAlarmPermission = true,
            alarmPermissionResultLauncher = alarmPermissionLauncher,
            onSuccess = ::openPendingTaskReminder,
        )
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_TASK_NOTIFICATIONS &&
            grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED
        ) {
            checkAlarmPermission(alarmPermissionLauncher, ::openPendingTaskReminder)
        }
    }

    private fun openPendingTaskReminder() {
        val itemId = pendingReminderItemId ?: return
        pendingReminderItemId = null
        if (!::listManager.isInitialized) return
        val item = listManager.allItems().firstOrNull { it.id == itemId } ?: return
        val date = item.taskReminder?.nextNotification()
        DatePickerFragment(date) { year, month, day ->
            val calendar = date?.toCalendar() ?: Calendar.getInstance()
            calendar.set(year, month, day)
            showTaskTime(itemId, calendar)
        }.show(supportFragmentManager, "taskDatePicker")
    }

    private fun showTaskTime(itemId: Int, calendar: Calendar) {
        TimePickerFragment(calendar, object : TimePickerListener {
            override fun onBack() {
                pendingReminderItemId = itemId
                openPendingTaskReminder()
            }

            override fun onTimeSet(view: TimePicker?, hourOfDay: Int, minute: Int) {
                calendar.set(Calendar.HOUR_OF_DAY, hourOfDay)
                calendar.set(Calendar.MINUTE, minute)
                calendar.set(Calendar.SECOND, 0)
                calendar.set(Calendar.MILLISECOND, 0)
                showTaskRepetition(itemId, calendar)
            }
        }).show(supportFragmentManager, "taskTimePicker")
    }

    private fun showTaskRepetition(itemId: Int, calendar: Calendar) {
        val existing = listManager.allItems().firstOrNull { it.id == itemId }?.taskReminder
        val save: (Repetition) -> Unit = { repetition ->
            val usedIds = listManager.allItems().mapNotNull { it.taskReminder?.id }.toSet() +
                notallyModel.reminders.value.map { it.id }
            val id = existing?.id ?: generateSequence {
                Random.nextInt(Int.MIN_VALUE, -2).toLong()
            }.first { it !in usedIds }
            listManager.setTaskReminder(
                itemId,
                Reminder(id, calendar.time, repetition, isTaskReminder = true),
            )
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.repetition)
            .setItems(arrayOf(R.string.daily, R.string.weekly, R.string.monthly, R.string.custom)
                .map(::getString).toTypedArray()) { _, index ->
                when (index) {
                    0 -> save(Repetition(1, RepetitionTimeUnit.DAYS))
                    1 -> showRepeatWeekdays(
                        existing?.repetition?.weekdays.orEmpty(),
                        calendar.get(Calendar.DAY_OF_WEEK),
                        save,
                    )
                    2 -> save(Repetition(1, RepetitionTimeUnit.MONTHS))
                    3 -> showTaskInterval(existing?.repetition, save)
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    override fun setColor() {
        super.setColor()
        adapter?.setBackgroundColor(colorInt)
        adapterChecked?.setBackgroundColor(colorInt)
    }

    companion object {
        private const val REQUEST_TASK_NOTIFICATIONS = 137
        private const val EXTRA_ITEM_POS = "notallyx.intent.extra.ITEM_POS"
        private const val EXTRA_SELECTION_START = "notallyx.intent.extra.EXTRA_SELECTION_START"
        private const val EXTRA_SELECTION_END = "notallyx.intent.extra.EXTRA_SELECTION_END"
    }
}
