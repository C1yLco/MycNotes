package com.philkes.notallyx.presentation.view.note.listitem

import android.graphics.Canvas
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.RecyclerView.ViewHolder
import com.philkes.notallyx.data.model.ListItem

/** Moves a checklist parent and its subtasks as a block. */
class ListItemDragCallback(private val elevation: Float, internal val listManager: ListManager) :
    ItemTouchHelper.Callback() {

    private var stateBefore: ListState? = null
    private var parentBefore: ListItem? = null
    private var destination: Pair<Int, Int>? = null

    override fun isLongPressDragEnabled() = false

    override fun onSwiped(viewHolder: ViewHolder, direction: Int) {}

    override fun getMovementFlags(recyclerView: RecyclerView, viewHolder: ViewHolder): Int =
        makeMovementFlags(ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0)

    override fun canDropOver(recyclerView: RecyclerView, current: ViewHolder, target: ViewHolder) =
        target.itemView.visibility == View.VISIBLE

    override fun onMove(view: RecyclerView, viewHolder: ViewHolder, target: ViewHolder): Boolean {
        val from = viewHolder.absoluteAdapterPosition
        val to = target.absoluteAdapterPosition
        return from != RecyclerView.NO_POSITION && to != RecyclerView.NO_POSITION && move(from, to)
    }

    internal fun move(from: Int, to: Int): Boolean {
        if (stateBefore == null) {
            stateBefore = listManager.getState(selectedPos = from)
            val item = listManager.getItem(from)
            parentBefore = if (item.isChild) listManager.findParent(item)?.second else null
        }
        val result = listManager.move(from, to)
        if (result.first < 0) return false
        destination = result
        return true
    }

    override fun onSelectedChanged(viewHolder: ViewHolder?, actionState: Int) {
        when (actionState) {
            ItemTouchHelper.ACTION_STATE_DRAG -> {
                reset()
                viewHolder?.itemView?.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            }
            ItemTouchHelper.ACTION_STATE_IDLE -> onDragEnd()
        }
        super.onSelectedChanged(viewHolder, actionState)
    }

    override fun onChildDraw(
        c: Canvas,
        recyclerView: RecyclerView,
        viewHolder: ViewHolder,
        dX: Float,
        dY: Float,
        actionState: Int,
        isCurrentlyActive: Boolean,
    ) {
        super.onChildDraw(c, recyclerView, viewHolder, dX, dY, actionState, isCurrentlyActive)
        if (isCurrentlyActive) viewHolder.itemView.elevation =
            maxOf(elevation, viewHolder.itemView.elevation)
    }

    internal fun onDragEnd() {
        val before = stateBefore
        val moved = destination
        if (before != null && moved != null) {
            listManager.finishMove(moved.first, moved.second, parentBefore, before, pushChange = true)
        }
        reset()
    }

    internal fun reset() {
        stateBefore = null
        parentBefore = null
        destination = null
    }
}
