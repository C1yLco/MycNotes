package com.philkes.notallyx.presentation.view.note.listitem.sorting

import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.SortedList
import androidx.recyclerview.widget.SortedListAdapterCallback
import com.philkes.notallyx.data.model.ListItem
import com.philkes.notallyx.presentation.view.note.listitem.findParent

/**
 * Sort algorithm that only sorts by [ListItem.order]. A children is always below it's parent and
 * above parents with a lower order.
 */
open class ListItemParentSortCallback(adapter: RecyclerView.Adapter<*>?) :
    SortedListAdapterCallback<ListItem>(adapter) {

    protected var items: SortedList<ListItem>? = null

    internal fun setItems(items: SortedList<ListItem>) {
        this.items = items
    }

    override fun compare(item1: ListItem?, item2: ListItem?): Int {
        if (item1 == null) return if (item2 == null) 0 else -1
        if (item2 == null) return 1
        if (item1.id == item2.id) return 0
        val first = parentOrSelf(item1)
        val second = parentOrSelf(item2)
        if (first.id == second.id) {
            val depth = item1.isChild.compareTo(item2.isChild)
            return if (depth != 0) depth else compareValues(item1.order, item2.order)
        }
        val comparison = compareItems(first, second)
        return if (comparison != 0) comparison else first.id.compareTo(second.id)
    }

    private fun parentOrSelf(item: ListItem): ListItem =
        if (item.isChild) items?.findParent(item)?.second ?: item else item

    protected open fun compareItems(item1: ListItem, item2: ListItem): Int =
        compareValues(item1.order, item2.order)

    override fun areContentsTheSame(oldItem: ListItem?, newItem: ListItem?): Boolean {
        return oldItem == newItem
    }

    override fun areItemsTheSame(item1: ListItem?, item2: ListItem?): Boolean {
        return item1?.id == item2?.id
    }
}
