package com.philkes.notallyx.presentation.view.note.listitem

import android.util.Log
import android.view.View
import android.view.inputmethod.InputMethodManager
import androidx.recyclerview.widget.RecyclerView
import com.philkes.notallyx.data.model.ChecklistSort
import com.philkes.notallyx.data.model.ListItem
import com.philkes.notallyx.data.model.Reminder
import com.philkes.notallyx.data.model.check
import com.philkes.notallyx.data.model.completeOccurrence
import com.philkes.notallyx.data.model.findChild
import com.philkes.notallyx.data.model.plus
import com.philkes.notallyx.data.model.setSubtask
import com.philkes.notallyx.data.model.shouldParentBeChecked
import com.philkes.notallyx.data.model.shouldParentBeUnchecked
import com.philkes.notallyx.data.model.sortChecklist
import com.philkes.notallyx.presentation.view.note.listitem.adapter.CheckedListItemAdapter
import com.philkes.notallyx.presentation.view.note.listitem.adapter.ListItemAdapter
import com.philkes.notallyx.presentation.view.note.listitem.adapter.ListItemVH
import com.philkes.notallyx.presentation.view.note.listitem.sorting.SortedItemsList
import com.philkes.notallyx.presentation.viewmodel.preference.NotallyXPreferences
import com.philkes.notallyx.presentation.viewmodel.preference.autoSortByCheckedEnabled
import com.philkes.notallyx.utils.changehistory.ChangeCheckedForAllChange
import com.philkes.notallyx.utils.changehistory.ChangeHistory
import com.philkes.notallyx.utils.changehistory.DeleteCheckedChange
import com.philkes.notallyx.utils.changehistory.EditTextState
import com.philkes.notallyx.utils.changehistory.ListAddChange
import com.philkes.notallyx.utils.changehistory.ListBatchChange
import com.philkes.notallyx.utils.changehistory.ListCheckedChange
import com.philkes.notallyx.utils.changehistory.ListDeleteChange
import com.philkes.notallyx.utils.changehistory.ListEditTextChange
import com.philkes.notallyx.utils.changehistory.ListIsChildChange
import com.philkes.notallyx.utils.changehistory.ListMoveChange
import com.philkes.notallyx.utils.lastIndex
import com.philkes.notallyx.utils.uniqueCurrentMillis
import java.util.Date

data class ListState(
    val items: MutableList<ListItem>,
    val checkedItems: MutableList<ListItem>?,
    val focusedItemPos: Int? = null,
    val cursorPos: Int? = null,
    val noteReminders: List<Reminder>? = null,
)

/**
 * Should be used for all changes to the items list. Notifies the [RecyclerView.Adapter] and pushes
 * according changes to the [ChangeHistory]
 */
class ListManager(
    private val recyclerView: RecyclerView,
    private val changeHistory: ChangeHistory,
    private val preferences: NotallyXPreferences,
    private val inputMethodManager: InputMethodManager?,
    private val endSearch: (() -> Unit)?,
    val refreshSearch: ((refocusView: View?) -> Unit)?,
    val onItemSizeChanged: ((items: Int) -> Unit)?,
    private val getReminders: (() -> List<Reminder>)? = null,
    private val setReminders: ((List<Reminder>) -> Unit)? = null,
    val editTaskReminder: ((ListItem) -> Unit)? = null,
) {
    lateinit var adapter: ListItemAdapter
    var checkedAdapter: CheckedListItemAdapter? = null
    private var nextItemId: Int = 0
    private val items: MutableList<ListItem>
        get() = adapter.items

    private var itemsChecked: SortedItemsList? = null
    private var nextCreatedOrder = 0L
    var showCollapsedChildren = false
    private var batchChangeBeforeState: ListState? = null

    fun init(
        adapter: ListItemAdapter,
        itemsChecked: SortedItemsList? = null,
        adapterChecked: CheckedListItemAdapter? = null,
    ) {
        this.adapter = adapter
        this.itemsChecked = itemsChecked
        this.checkedAdapter = adapterChecked
        nextItemId = this.items.size + (this.itemsChecked?.size() ?: 0)
        nextCreatedOrder = (allItems().maxOfOrNull { it.createdOrder ?: -1L } ?: -1L) + 1
        Log.d(TAG, "initList:\n${this.items.toReadableString()}")
        this.itemsChecked?.let { Log.d(TAG, "itemsChecked:\n${it.toReadableString()}") }
    }

    internal fun getState(selectedPos: Int? = null): ListState {
        val (pos, cursorPos) = recyclerView.getFocusedPositionAndCursor()
        return ListState(
            items.cloneList(),
            itemsChecked?.toMutableList()?.cloneList(),
            selectedPos ?: pos,
            cursorPos,
            getReminders?.invoke(),
        )
    }

    internal fun setState(state: ListState) {
        adapter.submitList(state.items.cloneList()) {
            state.focusedItemPos?.let { itemPos -> focusItem(itemPos, state.cursorPos) }
        }
        this.itemsChecked?.setItems(state.checkedItems!!.cloneList())
        checkedAdapter?.notifyDataSetChanged()
        state.noteReminders?.let { setReminders?.invoke(it) }
    }

    private fun focusItem(itemPos: Int, cursorPos: Int?) {
        // Focus item's EditText and set cursor position
        recyclerView.post {
            if (itemPos in 0..items.size) {
                recyclerView.smoothScrollToPosition(itemPos)
                (recyclerView.findViewHolderForAdapterPosition(itemPos) as? ListItemVH?)?.let {
                    viewHolder ->
                    inputMethodManager?.let { inputManager ->
                        val maxCursorPos = viewHolder.binding.EditText.length()
                        viewHolder.focusEditText(
                            selectionStart = cursorPos?.coerceIn(0, maxCursorPos) ?: maxCursorPos,
                            inputMethodManager = inputManager,
                        )
                    }
                }
            }
        }
    }

    fun add(
        position: Int = items.size,
        item: ListItem = defaultNewItem(position.coerceAtMost(items.size)),
        pushChange: Boolean = true,
    ) {
        val stateBefore = getState()
        (item + item.children).forEach {
            setIdIfUnset(it)
            if (it.createdOrder == null) it.createdOrder = nextCreatedOrder++
        }

        val insertOrder =
            if (position < 1) {
                0
            } else if (position <= items.lastIndex) {
                items[position - 1].order!! + 1
            } else {
                items.lastOrNull()?.let { it.order!! + 1 } ?: 0
            }
        shiftItemOrdersHigher(insertOrder - 1, 1 + item.children.size)
        item.order = insertOrder
        item.children.forEachIndexed { index, child -> child.order = insertOrder + 1 + index }

        val parentPos = if (position in items.indices && items[position].isChild) {
            findParent(items[position])?.first
        } else null

        val (insertPos, count) = items.addWithChildren(item)
        if (item.isChild) {
            items.addToParent(insertPos)
            items.findParent(item)?.second?.collapsed = false
        } else if (parentPos != null) {
            val childrenBelow = items.removeChildrenBelowPositionFromParent(parentPos, insertPos)
            item.children.addAll(childrenBelow)
        }
        adapter.notifyItemRangeInserted(insertPos, count)
        if (item.isChild) items.findParent(item)?.second?.let {
            adapter.notifyListItemChanged(it.id)
            it.updateParentChecked()
        }
        items.notifyPreviousFirstItem(insertPos, count)
        if (pushChange) {
            changeHistory.push(ListAddChange(stateBefore, getState(selectedPos = insertPos), this))
        }

        recyclerView.post {
            val currentPosition = items.indexOfFirst { it.id == item.id }
            val viewHolder =
                recyclerView.findViewHolderForAdapterPosition(currentPosition) as? ListItemVH
            if (!item.checked && viewHolder != null) {
                inputMethodManager?.let { viewHolder.focusEditText(inputMethodManager = it) }
            }
        }
        onItemSizeChanged?.invoke(items.size + (itemsChecked?.size() ?: 0))
    }

    /**
     * Deletes item and its children at given position.
     *
     * @param force if false, deletion can be rejected, e.g. if trying to delete the first item
     * @param childrenToDelete can be used when a [ListAddChange] is undone to pass the item at the
     *   state before the insertion
     * @param allowFocusChange if true the UI will focus the last valid ListItem's EditText
     * @return the removed [ListItem] or null if deletion was rejected
     */
    fun delete(
        position: Int = items.lastIndex,
        inCheckedList: Boolean = false,
        force: Boolean = true,
        pushChange: Boolean = true,
        allowFocusChange: Boolean = true,
    ): Boolean {
        // TODO
        //        endSearch?.invoke()
        val stateBefore = getState()
        val items = this.items.toMutableList()
        var result = false
        if (position.isValidPosition(forCheckedList = inCheckedList)) {
            return false
        }
        if (force || position > 0) {
            val item = getItem(position, inCheckedList)
            shiftItemOrdersHigher(item.order!! - 1, -item.itemCount, items = items)
            if (inCheckedList) {
                itemsChecked!!.removeFromParent(item)
                itemsChecked!!.removeWithChildren(item)
            } else {
                val parent = items.removeFromParent(item)
                items.removeWithChildren(item)
                adapter.submitList(items)
                parent?.updateParentChecked()
                parent?.let { adapter.notifyListItemChanged(it.id) }
            }
            result = true
        }
        if (!force && allowFocusChange) {
            if (position > 0) {
                this.moveFocusToNext(position - 2)
            } else if (items.size > 1) {
                this.moveFocusToNext(position)
            }
        }
        if (pushChange && result) {
            changeHistory.push(ListDeleteChange(stateBefore, getState(), this))
        }
        onItemSizeChanged?.invoke(items.size + (itemsChecked?.size() ?: 0))
        return result
    }

    /** @return position of the moved item afterwards and the moved item count. */
    fun move(positionFrom: Int, target: Int): Pair<Int, Int> {
        val list = items.toMutableList()
        val movedItem = list[positionFrom]
        val targetItem = list[target]
        val targetParent = if (targetItem.isChild) list.findParent(targetItem)?.first else target
        val positionTo = if (!movedItem.isChild && targetParent != null) {
            if (positionFrom < targetParent) targetParent + list[targetParent].children.size
            else targetParent
        } else target
        // Do not allow to move parent into its own children
        if (
            !movedItem.isChild &&
                positionTo in (positionFrom..positionFrom + movedItem.children.size)
        ) {
            return Pair(-1, -1)
        }

        val itemCount = 1 + movedItem.children.size
        val isMoveUpwards = positionFrom < positionTo

        val fromOrder = list[positionFrom].order!!
        val toOrder = list[positionTo].order!!
        val insertOrder = if (isMoveUpwards) toOrder - itemCount + 1 else toOrder
        val (orderRange, valueToAdd) =
            if (isMoveUpwards) {
                Pair(fromOrder + itemCount until toOrder + 1, -itemCount)
            } else {
                Pair(toOrder until fromOrder, itemCount)
            }
        shiftItemOrders(orderRange, valueToAdd, items = list)

        list.removeFromParent(movedItem)
        list.removeWithChildren(movedItem)

        (movedItem + movedItem.children).forEachIndexed { index, item ->
            item.order = insertOrder + index
        }
        val (insertIdx, count) = list.addWithChildren(movedItem)
        adapter.submitList(list)
        return Pair(insertIdx, count)
    }

    /** Finishes a drag movement by updating [ListItem.isChild] accordingly. */
    fun finishMove(
        positionTo: Int,
        count: Int,
        parentBefore: ListItem?,
        stateBefore: ListState,
        pushChange: Boolean,
    ) {
        val item = items.getOrNull(positionTo) ?: return
        val positionFrom = stateBefore.items.indexOfFirst { it.id == item.id }
        var isChildChanged = false
        if (positionTo == 0) {
            item.isChild = false
            items.notifyPreviousFirstItem(0, count)
            isChildChanged = true
        }
        if (positionFrom == 0 && items.isNotEmpty()) {
            adapter.notifyItemChanged(0)
            isChildChanged = true
        }

        if (item.isChild) {
            items.refreshParent(positionTo)?.let { parent ->
                adapter.notifyListItemChanged(parent.id)
                parent.updateParentChecked()
            }
        }
        parentBefore?.updateParentChecked()
        parentBefore?.let { adapter.notifyListItemChanged(it.id) }
        if (isChildChanged) {
            adapter.notifyListItemChanged(item.id)
        }
        if (pushChange) {
            changeHistory.push(ListMoveChange(stateBefore, getState(), this))
        }
    }

    fun changeText(position: Int, value: EditTextState, pushChange: Boolean = true) {
        val stateBefore = getState()
        //        if(!pushChange) {
        endSearch?.invoke()
        //        }
        val item = items[position]
        item.body = value.getEditableText().toString()
        if (pushChange) {
            changeHistory.push(ListEditTextChange(stateBefore, getState(), this))
            // TODO: fix focus change
            // refreshSearch?.invoke(editText)
        }
    }

    fun changeChecked(
        position: Int,
        checked: Boolean,
        inCheckedList: Boolean = false,
        pushChange: Boolean = true,
    ) {
        val beforeState = getState()
        if (position.isValidPosition(inCheckedList)) return
        val item = getItem(position, inCheckedList)
        if (item.checked == checked) {
            return
        }
        if (checked && (item.taskReminder != null || item.children.any { it.taskReminder != null })) {
            completeRecurringItems(item)
        } else if (item.isChild) {
            changeCheckedChild(position, item, checked, inCheckedList)
        } else {
            changeCheckedParent(item, checked, changeChildren = true)
        }
        if (checked) completeListIfReady()
        if (pushChange) {
            changeHistory.push(ListCheckedChange(beforeState, getState(), this))
        }
    }

    fun changeCheckedForAll(checked: Boolean, pushChange: Boolean = true) {
        val stateBefore = getState()
        val parents = allItems().filter { !it.isChild &&
            (it.checked != checked || it.children.any { child -> child.checked != checked })
        }
        parents
            .sortedBy { it.order ?: -1 }
            .forEach { parent ->
                if (checked && (parent.taskReminder != null || parent.children.any { it.taskReminder != null })) {
                    completeRecurringItems(parent)
                } else if (!checked && !parent.checked) {
                    parent.check(false)
                    adapter.notifyListItemChanged(parent.id)
                } else changeCheckedParent(parent, checked, true)
            }
        if (checked) completeListIfReady()
        if (pushChange) {
            changeHistory.push(ChangeCheckedForAllChange(stateBefore, getState(), this))
        }
    }

    fun changeIsChild(
        position: Int,
        isChild: Boolean,
        pushChange: Boolean = true,
        inCheckedList: Boolean = false,
    ) {
        if (position.isValidPosition(inCheckedList)) return
        val stateBefore = getState()
        val rows = if (inCheckedList) {
            itemsChecked?.toMutableList() ?: return
        } else items
        val rowAdapter = if (inCheckedList) checkedAdapter else adapter
        val parent = rows.findParentPosition(position)?.let(rows::get)
        if (!rows.setSubtask(position, isChild)) {
            if (position in rows.indices) rowAdapter?.notifyItemChanged(position)
            return
        }
        val item = rows[position]
        val previousParentWasCollapsed = parent?.collapsed == true
        parent?.collapsed = false
        if (inCheckedList) {
            itemsChecked?.setItems(rows)
            rowAdapter?.notifyDataSetChanged()
        } else {
            if (previousParentWasCollapsed) adapter.notifyDataSetChanged()
            else {
                parent?.let { adapter.notifyListItemChanged(it.id) }
                adapter.notifyListItemChanged(item.id)
            }
            item.updateParentChecked()
            parent?.updateParentChecked()
        }
        if (pushChange) {
            changeHistory.push(ListIsChildChange(stateBefore, getState(), this))
        }
    }

    fun allItems(): List<ListItem> = items + (itemsChecked?.toMutableList() ?: emptyList())

    fun toggleCollapsed(position: Int, inCheckedList: Boolean) {
        if (position.isValidPosition(inCheckedList)) return
        val item = getItem(position, inCheckedList)
        if (item.children.isEmpty()) return
        val before = getState()
        item.collapsed = !item.collapsed
        val target = if (inCheckedList) checkedAdapter else adapter
        target?.notifyItemRangeChanged(position, item.itemCount)
        changeHistory.push(ListBatchChange(before, getState(), this))
    }

    fun setTaskReminder(itemId: Int, reminder: Reminder?) {
        val item = allItems().firstOrNull { it.id == itemId } ?: return
        val before = getState()
        if (item.checked && reminder != null) {
            val checkedPosition = itemsChecked?.indexOf(item) ?: -1
            val inChecked = checkedPosition >= 0
            val position = if (inChecked) checkedPosition else items.indexOfFirst { it.id == itemId }
            if (position >= 0) changeChecked(position, false, inChecked, pushChange = false)
        }
        item.taskReminder = reminder
        adapter.notifyListItemChanged(itemId)
        checkedAdapter?.notifyDataSetChanged()
        changeHistory.push(ListBatchChange(before, getState(), this))
    }

    fun sort(sort: ChecklistSort) {
        if (sort == ChecklistSort.MANUAL) return
        endSearch?.invoke()
        val before = getState()
        val sorted = allItems().sortChecklist(sort)
        sorted.forEachIndexed { index, item -> item.order = index }
        val (checked, active) = if (itemsChecked != null) sorted.splitByChecked()
            else emptyList<ListItem>() to sorted
        adapter.submitList(active.toMutableList())
        itemsChecked?.setItems(checked.toMutableList())
        changeHistory.push(ListBatchChange(before, getState(), this))
    }

    private fun completeRecurringItems(item: ListItem) {
        val now = Date()
        (item + item.children).forEach { row ->
            val reminder = row.taskReminder
            row.check(reminder == null, checkChildren = false)
            if (reminder != null) row.taskReminder = reminder.completeOccurrence(now)
        }
        val parent = if (item.isChild) findParent(item)?.second else item
        if (parent?.children?.any { !it.checked } == true) {
            parent.check(false, checkChildren = false)
        } else if (parent != null && parent !== item) {
            parent.updateParentChecked()
        }
        adapter.notifyListItemChanged(parent?.id ?: item.id)
    }

    private fun completeListIfReady() {
        val reminders = getReminders?.invoke() ?: return
        val groups = allItems().filter { row ->
            !row.isChild && (row.body.isNotEmpty() || row.children.any { it.body.isNotEmpty() })
        }
        if (groups.isEmpty() || groups.any { parent ->
            !parent.checked || parent.children.any { it.body.isNotEmpty() && !it.checked }
        }) return
        if (reminders.none { !it.isTaskReminder && it.repetition != null }) return
        val now = Date()
        setReminders?.invoke(reminders.map {
            if (!it.isTaskReminder && it.repetition != null) it.completeOccurrence(now) else it
        })
        groups.forEach { changeCheckedParent(it, false, true) }
    }

    fun moveFocusToNext(position: Int) {
        val viewHolder = recyclerView.findViewHolderForAdapterPosition(position + 1) as ListItemVH?
        if (viewHolder != null) {
            if (viewHolder.binding.CheckBox.isChecked || viewHolder.itemView.visibility != View.VISIBLE) {
                moveFocusToNext(position + 1)
            } else viewHolder.binding.EditText.apply { focusAndSelect(getTextClone().length, -1) }
        } else add(pushChange = false)
    }

    fun deleteCheckedItems(pushChange: Boolean = true) {
        endSearch?.invoke()
        val stateBefore = getState()
        val itemsUpdated = items.cloneList()
        itemsUpdated.deleteCheckedItems()
        adapter.submitList(itemsUpdated)
        itemsChecked?.deleteCheckedItems()
        if (pushChange) {
            changeHistory.push(DeleteCheckedChange(stateBefore, getState(), this))
        }
        onItemSizeChanged?.invoke(items.size + (itemsChecked?.size() ?: 0))
    }

    fun findParent(item: ListItem) = items.findParent(item) ?: itemsChecked?.findParent(item)

    internal fun startBatchChange(cursorPos: Int? = null) {
        batchChangeBeforeState = getState()
        cursorPos?.let { batchChangeBeforeState = batchChangeBeforeState!!.copy(cursorPos = it) }
    }

    internal fun finishBatchChange(focusedItemPos: Int? = null) {
        batchChangeBeforeState?.let {
            val state =
                focusedItemPos?.let {
                    getState().copy(focusedItemPos = focusedItemPos, cursorPos = null)
                } ?: getState()
            changeHistory.push(ListBatchChange(it, state, this))
        }
    }

    internal fun getItem(position: Int, fromCheckedList: Boolean = false): ListItem {
        return if (fromCheckedList) itemsChecked!![position] else items[position]
    }

    private fun RecyclerView.getFocusedPositionAndCursor(): Pair<Int?, Int?> {
        return focusedChild?.let { view ->
            val position = getChildAdapterPosition(view)
            if (position == RecyclerView.NO_POSITION) {
                return Pair(null, null)
            }
            val viewHolder = recyclerView.findViewHolderForAdapterPosition(position)
            val cursorPos = (viewHolder as? ListItemVH)?.binding?.EditText?.selectionStart
            return Pair(position, cursorPos)
        } ?: Pair(null, null)
    }

    internal fun defaultNewItem(position: Int) =
        ListItem(
            "",
            false,
            items.isNotEmpty() &&
                ((position < items.size && items[position].isChild) ||
                    (position > 0 && items[position - 1].isChild)),
            null,
            mutableListOf(),
            nextItemId++,
        )

    private fun changeCheckedParent(
        parent: ListItem,
        checked: Boolean,
        changeChildren: Boolean,
        items: MutableList<ListItem> = this@ListManager.items,
    ) {
        if (checked) {
            // A parent from unchecked is checked
            if (preferences.autoSortByCheckedEnabled) {
                checkWithAutoSort(parent, changeChildren, items)
            } else {
                parent.check(true, checkChildren = changeChildren)
                if (items === this@ListManager.items) {
                    adapter.notifyListItemChanged(parent.id)
                }
            }
        } else {
            if (preferences.autoSortByCheckedEnabled) {
                uncheckWithAutoSort(parent, uncheckChildren = changeChildren)
            } else {
                parent.check(false, checkChildren = changeChildren)
                if (items === this@ListManager.items) {
                    adapter.notifyListItemChanged(parent.id)
                }
            }
        }
    }

    private fun changeCheckedChild(
        position: Int,
        child: ListItem,
        checked: Boolean,
        inCheckedList: Boolean,
    ) {
        if (checked) {
            child.checked = true
            child.checkedTimestamp = uniqueCurrentMillis()
            adapter.notifyItemChanged(position)
            val (_, parent) = items.findParent(child) ?: return
            parent.updateParentChecked()
        } else {
            if (inCheckedList) {
                uncheckWithAutoSort(child)
            } else {
                child.checked = false
                child.checkedTimestamp = null
                adapter.notifyItemChanged(position)
                checkParent(child, false)
            }
        }
    }

    private fun checkWithAutoSort(
        parent: ListItem,
        checkChildren: Boolean,
        items: MutableList<ListItem> = this@ListManager.items,
    ) {
        if (items.none { it.id == parent.id }) return
        val (pos, count) = items.removeWithChildren(parent)
        if (items === this@ListManager.items) {
            adapter.notifyItemRangeRemoved(pos, count)
            items.notifyPreviousFirstItem(pos, 0)
        }
        parent.check(true, checkChildren)
        itemsChecked!!.addWithChildren(parent)
    }

    private fun uncheckWithAutoSort(
        item: ListItem,
        uncheckChildren: Boolean = true,
        items: MutableList<ListItem> = this@ListManager.items,
    ) {
        if (item.isChild) {
            val (_, parent) = itemsChecked!!.findParent(item)!!
            itemsChecked!!.removeWithChildren(parent)
            parent.findChild(item.id)?.check(false, checkChildren = false)
            parent.check(false, checkChildren = false)
            val (insertPos, count) = items.addWithChildren(parent)
            if (items === this@ListManager.items) {
                adapter.notifyItemRangeInserted(insertPos, count)
                items.notifyPreviousFirstItem(insertPos, count)
            }
        } else {
            itemsChecked!!.removeWithChildren(item)
            item.check(false, uncheckChildren)
            val (insertPos, count) = items.addWithChildren(item)
            if (items === this@ListManager.items) {
                adapter.notifyItemRangeInserted(insertPos, count)
                items.notifyPreviousFirstItem(insertPos, count)
            }
        }
    }

    private fun ListItem.updateParentChecked(
        items: MutableList<ListItem> = this@ListManager.items
    ) {
        if (isChild) {
            return
        }
        if (preferences.autoCheckParent.value && taskReminder == null && shouldParentBeChecked()) {
            changeCheckedParent(this, true, changeChildren = false, items = items)
        }
        if (shouldParentBeUnchecked()) {
            check(false, checkChildren = false)
            if (items === this@ListManager.items) adapter.notifyListItemChanged(id)
        }
    }

    private fun checkParent(item: ListItem, checked: Boolean) {
        val (parentPos, parent) = items.findParent(item) ?: return
        if (parent.checked != checked) {
            parent.checked = checked
            parent.checkedTimestamp = if (checked) uniqueCurrentMillis() else null
            adapter.notifyItemChanged(parentPos)
        }
    }

    private fun setIdIfUnset(newItem: ListItem) {
        if (newItem.id == -1) {
            newItem.id = nextItemId++
        }
    }

    /** Adds [valueToAdd] to all [ListItem.order] that are higher than [threshold] */
    private fun shiftItemOrdersHigher(
        threshold: Int,
        valueToAdd: Int,
        items: List<ListItem> = this.items,
    ) {
        items.shiftItemOrdersHigher(threshold, valueToAdd)
        itemsChecked?.shiftItemOrdersHigher(threshold, valueToAdd)
    }

    /** Adds [valueToAdd] to all [ListItem.order] that are in [orderRange] */
    private fun shiftItemOrders(
        orderRange: IntRange,
        valueToAdd: Int,
        items: List<ListItem> = this.items,
    ) {
        items.shiftItemOrders(orderRange, valueToAdd)
        itemsChecked?.shiftItemOrders(orderRange, valueToAdd)
    }

    private fun MutableList<ListItem>.notifyPreviousFirstItem(position: Int, count: Int) {
        if (position == 0 && size > count) {
            // To trigger enabling isChild swiping for the item that was previously at pos 0
            adapter.notifyItemChanged(count)
        }
    }

    private fun Int.isValidPosition(forCheckedList: Boolean = false): Boolean {
        return this < 0 ||
            this > (if (forCheckedList) itemsChecked!!.lastIndex else items.lastIndex)
    }

    companion object {
        private const val TAG = "ListManager"
    }
}
