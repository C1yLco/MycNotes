package com.philkes.notallyx.presentation.activity.note

import android.content.Context
import android.content.DialogInterface
import android.text.InputType
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.TableRow
import androidx.appcompat.widget.AppCompatEditText
import androidx.appcompat.widget.PopupMenu
import androidx.core.view.children
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.philkes.notallyx.R
import com.philkes.notallyx.data.model.NoteTable
import com.philkes.notallyx.databinding.DialogNoteTableBinding
import com.philkes.notallyx.presentation.dp

/** Changes stay in the grid until Save commits the entire table as one editor operation. */
internal class NoteTableDialog(
    private val context: Context,
    private val binding: DialogNoteTableBinding,
    initial: NoteTable,
    private val save: (NoteTable) -> Boolean,
) {
    private val cells = initial.rows.map { it.toMutableList() }.toMutableList()

    fun show() {
        render()
        binding.root.isFocusableInTouchMode = true
        binding.root.requestFocus()
        binding.tableStructure.setOnClickListener { anchor ->
            val (row, column) = readGrid()
            PopupMenu(context, anchor).apply {
                action(R.string.editor_add_row, cells.size < NoteTable.MAX_ROWS) {
                    cells.add(row + 1, MutableList(cells.first().size) { "" })
                }
                action(R.string.editor_remove_row, cells.size > 1) { cells.removeAt(row) }
                action(R.string.editor_add_column, cells.first().size < NoteTable.MAX_COLUMNS) {
                    cells.forEach { it.add(column + 1, "") }
                }
                action(R.string.editor_remove_column, cells.first().size > 1) {
                    cells.forEach { it.removeAt(column) }
                }
                show()
            }
        }

        val dialog = MaterialAlertDialogBuilder(context)
            .setTitle(R.string.editor_table)
            .setView(binding.root)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.save, null)
            .show()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
            readGrid()
            if (save(NoteTable(cells.map { it.toList() }))) dialog.dismiss()
        }
    }

    private fun PopupMenu.action(label: Int, enabled: Boolean, change: () -> Unit) {
        menu.add(label).apply {
            isEnabled = enabled
            setOnMenuItemClickListener {
                change()
                render()
                true
            }
        }
    }

    private fun readGrid(): Pair<Int, Int> {
        var rowIndex = cells.lastIndex
        var columnIndex = cells.first().lastIndex
        binding.tableGrid.children.forEachIndexed { row, view ->
            (view as TableRow).children.forEachIndexed { column, child ->
                val cell = child as AppCompatEditText
                cells[row][column] = cell.text?.toString().orEmpty()
                if (cell.hasFocus()) {
                    rowIndex = row
                    columnIndex = column
                }
            }
        }
        return rowIndex to columnIndex
    }

    private fun render() {
        binding.tableGrid.removeAllViews()
        val gap = context.resources.getDimensionPixelSize(R.dimen.design_gap)
        cells.forEachIndexed { row, values ->
            val tableRow = TableRow(context)
            values.forEachIndexed { column, value ->
                val cell = AppCompatEditText(context).apply {
                    setBackgroundResource(R.drawable.design_filter_tray)
                    val appearance = if (row == 0) R.style.DesignText_Title else R.style.DesignText_Body
                    setTextAppearance(appearance)
                    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    minHeight = 48.dp
                    maxLines = 3
                    setPadding(gap, gap, gap, gap)
                    contentDescription =
                        context.getString(R.string.editor_table_cell, row + 1, column + 1)
                    setText(value)
                }
                tableRow.addView(
                    cell,
                    TableRow.LayoutParams(120.dp, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        marginEnd = gap
                        bottomMargin = gap
                    },
                )
            }
            binding.tableGrid.addView(tableRow)
        }
    }
}
