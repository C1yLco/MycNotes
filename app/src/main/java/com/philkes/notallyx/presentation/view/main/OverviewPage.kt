package com.philkes.notallyx.presentation.view.main

import android.content.Context
import com.philkes.notallyx.R
import com.philkes.notallyx.presentation.getColorFromAttr
import com.philkes.notallyx.presentation.viewmodel.main.fragment.NotesTypeFilter

internal enum class OverviewPage(val title: Int, val icon: Int, val empty: Int) {
    TASKS(R.string.overview_filter_tasks, R.drawable.overview_tasks, R.string.overview_empty_tasks),
    NOTES(R.string.notes, R.drawable.overview_notes, R.string.overview_empty_notes),
    ALL(R.string.overview_filter_all, R.drawable.overview_all, R.string.overview_empty_all);

    fun accent(context: Context): Int =
        when (this) {
            TASKS -> context.getColor(R.color.design_tasks)
            NOTES -> context.getColorFromAttr(R.attr.notesAccentAction)
            ALL -> context.getColor(R.color.design_all)
        }
}

internal val NotesTypeFilter.page: OverviewPage
    get() =
        when (this) {
            NotesTypeFilter.TASKS -> OverviewPage.TASKS
            NotesTypeFilter.NOTES -> OverviewPage.NOTES
            NotesTypeFilter.ALL -> OverviewPage.ALL
        }

internal fun previewCount(total: Int, limit: Int, untitled: Boolean): Int =
    limit.coerceIn(if (untitled) 1 else 0, 3).coerceAtMost(total)
