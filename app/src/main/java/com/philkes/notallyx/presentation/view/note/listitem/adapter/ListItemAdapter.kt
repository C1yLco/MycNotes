package com.philkes.notallyx.presentation.view.note.listitem.adapter

import android.view.ViewGroup
import androidx.annotation.ColorInt
import androidx.core.widget.NestedScrollView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import com.philkes.notallyx.data.model.ListItem
import com.philkes.notallyx.data.model.NoteViewMode
import com.philkes.notallyx.presentation.view.note.listitem.HighlightText
import com.philkes.notallyx.presentation.view.note.listitem.ListManager
import com.philkes.notallyx.presentation.viewmodel.preference.NotallyXPreferences
import com.philkes.notallyx.presentation.viewmodel.preference.TextSizeSp

class ListItemAdapter(
    @ColorInt var backgroundColor: Int,
    private val textSize: TextSizeSp,
    elevation: Float,
    private val preferences: NotallyXPreferences,
    private val listManager: ListManager,
    private val isCheckedListAdapter: Boolean,
    scrollView: NestedScrollView,
) : RecyclerView.Adapter<ListItemVH>(), HighlightText {

    private val itemAdapterBase =
        object :
            ListItemAdapterBase(
                this,
                backgroundColor,
                textSize,
                elevation,
                preferences,
                listManager,
                isCheckedListAdapter,
                scrollView,
            ) {
            override fun getItem(position: Int): ListItem = this@ListItemAdapter.getItem(position)
        }

    var viewMode: NoteViewMode = NoteViewMode.EDIT
        set(value) {
            field = value
            notifyDataSetChanged()
        }

    var items: MutableList<ListItem> = mutableListOf()
        private set

    private fun getItem(position: Int): ListItem = items[position]

    override fun getItemCount(): Int = items.size

    val currentList: List<ListItem>
        get() = items

    fun submitList(list: MutableList<ListItem>) = submitList(list, null)

    fun submitList(list: MutableList<ListItem>, commitCallback: Runnable?) {
        val previous = items
        val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize() = previous.size
            override fun getNewListSize() = list.size

            override fun areItemsTheSame(oldItemPosition: Int, newItemPosition: Int) =
                DIFF_CALLBACK.areItemsTheSame(previous[oldItemPosition], list[newItemPosition])

            override fun areContentsTheSame(oldItemPosition: Int, newItemPosition: Int) =
                DIFF_CALLBACK.areContentsTheSame(previous[oldItemPosition], list[newItemPosition])
        })
        items = list
        diff.dispatchUpdatesTo(this)
        val previousById = previous.associateBy { it.id }
        if (list.any { item ->
            previousById[item.id]?.let { it.collapsed != item.collapsed } == true
        }) {
            notifyDataSetChanged()
        }
        commitCallback?.run()
    }

    override fun onAttachedToRecyclerView(recyclerView: RecyclerView) {
        itemAdapterBase.onAttachedToRecyclerView(recyclerView)
    }

    override fun onBindViewHolder(holder: ListItemVH, position: Int) {
        itemAdapterBase.onBindViewHolder(holder, position, viewMode)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        itemAdapterBase.onCreateViewHolder(parent, viewType)

    internal fun setBackgroundColor(@ColorInt color: Int) =
        itemAdapterBase.setBackgroundColor(color)

    internal fun clearHighlights() = itemAdapterBase.clearHighlights()

    override fun highlightText(highlight: ListItemHighlight) =
        itemAdapterBase.highlightText(highlight)

    internal fun selectHighlight(pos: Int) = itemAdapterBase.selectHighlight(pos)

    internal fun notifyListItemChanged(id: Int) {
        val list = items
        val index = list.indexOfFirst { it.id == id }
        if (index < 0) return
        val item = list[index]
        if (item.isChild) {
            notifyItemChanged(index)
        } else {
            notifyItemRangeChanged(index, item.children.size + 1)
        }
    }

    companion object {
        private val DIFF_CALLBACK =
            object : DiffUtil.ItemCallback<ListItem>() {
                override fun areItemsTheSame(oldItem: ListItem, newItem: ListItem) =
                    oldItem.id == newItem.id

                override fun areContentsTheSame(oldItem: ListItem, newItem: ListItem) =
                    oldItem.body == newItem.body &&
                        oldItem.isChild == newItem.isChild &&
                        oldItem.checked == newItem.checked &&
                        oldItem.collapsed == newItem.collapsed &&
                        oldItem.taskReminder == newItem.taskReminder &&
                        oldItem.children.map { it.id } == newItem.children.map { it.id }
            }
    }
}
