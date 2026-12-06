package com.philkes.notallyx.presentation.view.main

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.philkes.notallyx.R
import com.philkes.notallyx.databinding.ChoiceItemBinding
import com.philkes.notallyx.databinding.DialogNotesSortBinding
import com.philkes.notallyx.presentation.checkedTag
import com.philkes.notallyx.presentation.setCancelButton
import com.philkes.notallyx.presentation.viewmodel.preference.NotesSort
import com.philkes.notallyx.presentation.viewmodel.preference.NotesSortBy
import com.philkes.notallyx.presentation.viewmodel.preference.SortDirection

fun showNotesSortDialog(context: Context, value: NotesSort, onSave: (NotesSort) -> Unit) {
    val inflater = LayoutInflater.from(context)
    val layout = DialogNotesSortBinding.inflate(inflater)
    NotesSortBy.entries.forEach { sortBy ->
        val choice = ChoiceItemBinding.inflate(inflater, layout.NotesSortByRadioGroup, false).root
        choice.id = View.generateViewId()
        choice.setText(sortBy.textResId)
        choice.tag = sortBy
        choice.setCompoundDrawablesRelativeWithIntrinsicBounds(sortBy.iconResId, 0, 0, 0)
        layout.NotesSortByRadioGroup.addView(choice)
        if (sortBy == value.sortedBy) {
            layout.NotesSortByRadioGroup.check(choice.id)
        }
    }

    SortDirection.entries.forEach { direction ->
        val choice =
            ChoiceItemBinding.inflate(inflater, layout.NotesSortDirectionRadioGroup, false).root
        choice.id = View.generateViewId()
        choice.setText(direction.textResId)
        choice.tag = direction
        choice.setCompoundDrawablesRelativeWithIntrinsicBounds(direction.iconResId, 0, 0, 0)
        layout.NotesSortDirectionRadioGroup.addView(choice)
        if (direction == value.sortDirection) {
            layout.NotesSortDirectionRadioGroup.check(choice.id)
        }
    }

    MaterialAlertDialogBuilder(context)
        .setTitle(R.string.notes_sorted_by)
        .setView(layout.root)
        .setPositiveButton(R.string.save) { _, _ ->
            val sortBy = layout.NotesSortByRadioGroup.checkedTag() as NotesSortBy
            val direction = layout.NotesSortDirectionRadioGroup.checkedTag() as SortDirection
            onSave(NotesSort(sortBy, direction))
        }
        .setCancelButton()
        .show()
}
