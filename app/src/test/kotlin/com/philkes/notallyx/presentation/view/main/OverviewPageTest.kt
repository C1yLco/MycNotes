package com.philkes.notallyx.presentation.view.main

import com.philkes.notallyx.R
import com.philkes.notallyx.presentation.viewmodel.main.fragment.NotesTypeFilter
import org.junit.Assert.assertEquals
import org.junit.Test

class OverviewPageTest {
    @Test
    fun pagesUseMatchingTitlesAndDistinctArtwork() {
        assertEquals(R.string.overview_filter_tasks, NotesTypeFilter.TASKS.page.title)
        assertEquals(R.string.notes, NotesTypeFilter.NOTES.page.title)
        assertEquals(R.string.overview_filter_all, NotesTypeFilter.ALL.page.title)
        assertEquals(3, NotesTypeFilter.entries.map { it.page.icon }.distinct().size)
        assertEquals(3, NotesTypeFilter.entries.map { it.page.empty }.distinct().size)
    }

    @Test
    fun checklistRespectsCompactModeAndKeepsUntitledListsReadable() {
        assertEquals(0, previewCount(0, 5, true))
        assertEquals(0, previewCount(5, 0, false))
        assertEquals(1, previewCount(5, 0, true))
        assertEquals(2, previewCount(5, 2, false))
        assertEquals(2, previewCount(2, 5, false))
        assertEquals(3, previewCount(7, 10, false))
    }
}
