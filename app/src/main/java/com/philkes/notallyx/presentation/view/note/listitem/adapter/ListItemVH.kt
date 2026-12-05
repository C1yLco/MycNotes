package com.philkes.notallyx.presentation.view.note.listitem.adapter

import android.graphics.Paint
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View.GONE
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.InputMethodManager
import android.widget.CompoundButton.OnCheckedChangeListener
import android.widget.EditText
import android.widget.TextView.INVISIBLE
import android.widget.TextView.VISIBLE
import androidx.annotation.ColorInt
import androidx.appcompat.widget.PopupMenu
import androidx.core.view.updateLayoutParams
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.RecyclerView.NO_POSITION
import cn.leaqi.drawer.SwipeDrawer.DIRECTION_LEFT
import cn.leaqi.drawer.SwipeDrawer.STATE_CLOSE
import cn.leaqi.drawer.SwipeDrawer.STATE_OPEN
import com.philkes.notallyx.R
import com.philkes.notallyx.data.imports.txt.extractListItems
import com.philkes.notallyx.data.imports.txt.findListSyntaxRegex
import com.philkes.notallyx.data.model.ListItem
import com.philkes.notallyx.data.model.NoteViewMode
import com.philkes.notallyx.databinding.RecyclerListItemBinding
import com.philkes.notallyx.presentation.clone
import com.philkes.notallyx.presentation.createListTextWatcherWithHistory
import com.philkes.notallyx.presentation.setControlsContrastColorForAllViews
import com.philkes.notallyx.presentation.setOnNextAction
import com.philkes.notallyx.presentation.setTextSizeSp
import com.philkes.notallyx.presentation.view.misc.EditTextAutoClearFocus
import com.philkes.notallyx.presentation.view.note.listitem.ListManager
import com.philkes.notallyx.presentation.view.note.listitem.firstBodyOrEmptyString
import com.philkes.notallyx.presentation.viewmodel.preference.ListItemSort
import com.philkes.notallyx.presentation.viewmodel.preference.editBodySize
import com.philkes.notallyx.presentation.viewmodel.preference.isAutoSortChecked
import com.philkes.notallyx.utils.changehistory.EditTextState
import com.philkes.notallyx.utils.copyToClipBoard
import com.philkes.notallyx.utils.textMaxLengthFilter

class ListItemVH(
    val binding: RecyclerListItemBinding,
    val listManager: ListManager,
    touchHelper: ItemTouchHelper,
    textSize: Float,
    private val inCheckedList: Boolean,
) : RecyclerView.ViewHolder(binding.root) {

    private var dragHandleInitialY: Float = 0f
    private var dragStarted = false
    private var boundItemId = -1

    init {
        val body = textSize.editBodySize
        binding.EditText.apply {
            setTextSizeSp(body)
            filters = context.textMaxLengthFilter()
            textWatcher =
                createListTextWatcherWithHistory(
                    listManager,
                    this@ListItemVH::getAdapterPosition,
                ) { text, start, count ->
                    if (count > 1) {
                        checkListPasted(text, start, count, this)
                    } else {
                        false
                    }
                }
        }

        binding.DragHandle.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dragHandleInitialY = event.y
                    dragStarted = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dY = kotlin.math.abs(dragHandleInitialY - event.y)
                    if (!dragStarted && !inCheckedList &&
                        dY > ViewConfiguration.get(binding.root.context).scaledTouchSlop
                    ) {
                        dragStarted = true
                        touchHelper.startDrag(this)
                    }
                }
            }
            false
        }

        binding.SwipeLayout.setOnDrawerChange { _, state, _ ->
            if (absoluteAdapterPosition == NO_POSITION) return@setOnDrawerChange
            when (state) {
                STATE_OPEN -> listManager.changeIsChild(absoluteAdapterPosition, true, inCheckedList = inCheckedList)
                STATE_CLOSE -> listManager.changeIsChild(absoluteAdapterPosition, false, inCheckedList = inCheckedList)
            }
        }
    }

    fun bind(
        @ColorInt backgroundColor: Int,
        item: ListItem,
        position: Int,
        highlights: List<ListItemHighlight>?,
        autoSort: ListItemSort,
        viewMode: NoteViewMode,
    ) {
        boundItemId = item.id
        val parent = if (item.isChild) listManager.findParent(item)?.second else null
        val hidden = parent?.collapsed == true && !listManager.showCollapsedChildren
        itemView.visibility = if (hidden) GONE else VISIBLE
        itemView.updateLayoutParams<ViewGroup.LayoutParams> {
            height = if (hidden) 0 else WRAP_CONTENT
        }
        if (hidden) itemView.clearFocus()
        bindRowActions(item, position, viewMode)
        updateEditText(item, position, viewMode)

        updateCheckBox(item, position)

        updateDeleteButton(item, position, viewMode)

        updateSwipe(item.isChild, viewMode == NoteViewMode.EDIT &&
            position != 0 && item.children.isEmpty(), item.id)
        binding.DragHandle.apply {
            visibility =
                when {
                    viewMode != NoteViewMode.EDIT -> GONE
                    item.checked && autoSort.isAutoSortChecked -> INVISIBLE
                    else -> VISIBLE
                }
            contentDescription = "Drag$position"
        }

        highlights?.let {
            var selected: ListItemHighlight? = null
            val pairs = highlights.map { highlight ->
                if (highlight.selected) {
                    selected = highlight
                }
                Pair(highlight.startIdx, highlight.endIdx)
            }
            binding.EditText.highlight(pairs, -1)
            selected?.let { binding.EditText.select(it.startIdx, it.endIdx) }
        }
        binding.root.setControlsContrastColorForAllViews(backgroundColor)
    }

    private fun bindRowActions(item: ListItem, position: Int, mode: NoteViewMode) {
        binding.Collapse.apply {
            visibility = if (item.children.isEmpty()) GONE else VISIBLE
            contentDescription = context.getString(
                if (item.collapsed) R.string.todo_expand else R.string.todo_collapse
            )
            setImageResource(
                if (item.collapsed) R.drawable.design_chevron else R.drawable.design_chevron_down
            )
            setOnClickListener { listManager.toggleCollapsed(absoluteAdapterPosition, inCheckedList) }
        }
        binding.Indent.apply {
            visibility = if (mode == NoteViewMode.EDIT &&
                position != 0 && item.children.isEmpty()
            ) VISIBLE else GONE
            rotation = if (item.isChild) 180f else 0f
            contentDescription = context.getString(
                if (item.isChild) R.string.todo_outdent else R.string.todo_indent
            )
            setOnClickListener {
                listManager.changeIsChild(absoluteAdapterPosition, !item.isChild, inCheckedList = inCheckedList)
            }
        }
        binding.RowActions.apply {
            visibility = if (mode == NoteViewMode.EDIT) VISIBLE else GONE
            setImageResource(
                if (item.taskReminder == null) R.drawable.more_vert else R.drawable.notifications
            )
            contentDescription = context.getString(
                if (item.taskReminder != null) R.string.todo_edit_recurrence else R.string.todo_row_actions
            )
            setOnClickListener { anchor ->
                PopupMenu(context, anchor).apply {
                    if (item.body.isNotBlank() && listManager.editTaskReminder != null) {
                        menu.add(R.string.todo_edit_recurrence).setOnMenuItemClickListener {
                            listManager.editTaskReminder?.invoke(item)
                            true
                        }
                    }
                    menu.add(R.string.delete).setOnMenuItemClickListener {
                        listManager.delete(absoluteAdapterPosition, inCheckedList = inCheckedList)
                        true
                    }
                    show()
                }
            }
        }
    }

    fun focusEditText(
        selectionStart: Int = binding.EditText.text!!.length,
        selectionEnd: Int = selectionStart,
        inputMethodManager: InputMethodManager?,
    ) {
        binding.EditText.focusAndSelect(selectionStart, selectionEnd, inputMethodManager)
    }

    private fun updateDeleteButton(item: ListItem, position: Int, viewMode: NoteViewMode) {
        binding.Delete.apply {
            visibility =
                when {
                    viewMode != NoteViewMode.EDIT -> GONE
                    item.checked -> VISIBLE
                    else -> INVISIBLE
                }
            setOnClickListener {
                listManager.delete(absoluteAdapterPosition, inCheckedList = inCheckedList)
            }
            contentDescription = "Delete$position"
        }
    }

    private fun updateEditText(item: ListItem, position: Int, viewMode: NoteViewMode) {
        binding.EditText.apply {
            setText(item.body)
            paintFlags =
                if (item.checked) {
                    paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
                } else {
                    paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv()
                }
            alpha = if (item.checked) 0.5f else 1.0f
            contentDescription = "EditText$position"
            if (viewMode == NoteViewMode.EDIT) {
                setOnFocusChangeListener { _, hasFocus ->
                    binding.Delete.visibility = if (hasFocus) VISIBLE else INVISIBLE
                }
                binding.Content.descendantFocusability = ViewGroup.FOCUS_BEFORE_DESCENDANTS
            } else {
                onFocusChangeListener = null
                binding.Content.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            }
            setCanEdit(viewMode == NoteViewMode.EDIT)
            isFocusable = !item.checked
            when (viewMode) {
                NoteViewMode.EDIT -> {
                    setOnClickListener(null)
                    setOnLongClickListener(null)
                }
                NoteViewMode.READ_ONLY -> {
                    setOnClickListener {
                        if (absoluteAdapterPosition != NO_POSITION) {
                            listManager.changeChecked(
                                absoluteAdapterPosition,
                                !item.checked,
                                inCheckedList,
                            )
                        }
                    }
                    setOnLongClickListener {
                        context?.copyToClipBoard(item.body)
                        true
                    }
                }
            }
            setOnNextAction { listManager.add(bindingAdapterPosition + 1) }
            setOnKeyListener { _, keyCode, event ->
                if (
                    event.action == KeyEvent.ACTION_DOWN &&
                        keyCode == KeyEvent.KEYCODE_DEL &&
                        item.body.isEmpty()
                ) {
                    // TODO: when there are multiple checked items above it does not jump to the
                    // last
                    // unchecked item but always re-adds a new item
                    listManager.delete(
                        absoluteAdapterPosition,
                        inCheckedList = inCheckedList,
                        force = false,
                    )
                } else {
                    false
                }
            }
        }
    }

    private var checkBoxListener: OnCheckedChangeListener? = null

    private fun updateCheckBox(item: ListItem, position: Int) {
        if (checkBoxListener == null) {
            checkBoxListener = OnCheckedChangeListener { _, isChecked ->
                binding.CheckBox.setOnCheckedChangeListener(null)
                if (absoluteAdapterPosition != NO_POSITION) {
                    listManager.changeChecked(absoluteAdapterPosition, isChecked, inCheckedList)
                }
                listManager.allItems().firstOrNull { it.id == boundItemId }?.let {
                    binding.CheckBox.isChecked = it.checked
                }
                binding.CheckBox.setOnCheckedChangeListener(checkBoxListener)
            }
        }
        binding.CheckBox.apply {
            setOnCheckedChangeListener(null)
            isChecked = item.checked
            setOnCheckedChangeListener(checkBoxListener)
            contentDescription = "CheckBox$position"
        }
    }

    private fun updateSwipe(open: Boolean, canSwipe: Boolean, itemId: Int) {
        binding.SwipeLayout.apply {
            intercept = canSwipe
            post {
                if (boundItemId != itemId) return@post
                if (open) {
                    openDrawer(DIRECTION_LEFT, false, false)
                } else {
                    closeDrawer(DIRECTION_LEFT, false, false)
                }
            }
        }
    }

    private fun checkListPasted(
        text: CharSequence,
        start: Int,
        count: Int,
        editText: EditTextAutoClearFocus,
    ): Boolean {
        val changedText = text.substring(start, start + count)
        val containsLines = changedText.isNotBlank() && changedText.contains("\n")
        if (containsLines) {
            changedText
                .findListSyntaxRegex(checkContains = true, plainNewLineAllowed = true)
                ?.let { listSyntaxRegex ->
                    val items = changedText.extractListItems(listSyntaxRegex)
                    if (items.isNotEmpty()) {
                        listManager.startBatchChange(start)
                        val position = absoluteAdapterPosition
                        val itemHadTextBefore = text.trim().length > count
                        val firstPastedItemBody = items.firstBodyOrEmptyString()
                        val updatedText =
                            if (itemHadTextBefore) {
                                text.substring(0, start) + firstPastedItemBody
                            } else firstPastedItemBody
                        editText.changeText(position, updatedText)
                        items.drop(1).forEachIndexed { index, it ->
                            listManager.add(position + 1 + index, it, pushChange = false)
                        }
                        listManager.finishBatchChange(position + items.size - 1)
                    }
                }
        }
        return containsLines
    }

    private fun EditText.changeText(position: Int, after: CharSequence) {
        setText(after)
        val stateAfter = EditTextState(editableText.clone(), selectionStart)
        listManager.changeText(position, stateAfter, pushChange = false)
    }

    fun getSelection() = with(binding.EditText) { Pair(selectionStart, selectionEnd) }
}
