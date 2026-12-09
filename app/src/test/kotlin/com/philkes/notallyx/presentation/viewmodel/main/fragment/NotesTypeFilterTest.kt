package com.philkes.notallyx.presentation.viewmodel.main.fragment

import com.philkes.notallyx.data.model.Type
import com.philkes.notallyx.presentation.viewmodel.preference.NotallyXPreferences.Companion.START_VIEW_DEFAULT
import com.philkes.notallyx.presentation.viewmodel.preference.NotallyXPreferences.Companion.START_VIEW_NOTES
import com.philkes.notallyx.presentation.viewmodel.preference.NotallyXPreferences.Companion.START_VIEW_TASKS
import com.philkes.notallyx.presentation.viewmodel.preference.NotallyXPreferences.Companion.START_VIEW_UNLABELED
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class NotesTypeFilterTest {
    private data class Row(val id: Int, val type: Type, val done: Boolean = false)

    private val note = Row(1, Type.NOTE)
    private val done = Row(2, Type.LIST, done = true)
    private val task = Row(3, Type.LIST)
    private val items = listOf(done, note, task)

    @Test
    fun allKeepsTheOriginalList() {
        assertSame(items, NotesTypeFilter.ALL.applyTo(items, Row::type))
    }

    @Test
    fun notesAndChecklistsAreDisjointWithoutHidingCompletedChecklists() {
        assertEquals(listOf(note), NotesTypeFilter.NOTES.applyTo(items, Row::type))
        assertEquals(listOf(done, task), NotesTypeFilter.TASKS.applyTo(items, Row::type))
        assertEquals(listOf(done, note, task), items)
    }

    @Test
    fun noMatchesReturnsAnEmptyList() {
        assertEquals(emptyList<Row>(), NotesTypeFilter.TASKS.applyTo(listOf(note), Row::type))
    }

    @Test
    fun coldStartChoosesTheConfiguredOverviewFilter() {
        assertEquals(
            NotesTypeFilter.ALL,
            NotesTypeFilter.onActivityStart(null, true, START_VIEW_DEFAULT),
        )
        assertEquals(
            NotesTypeFilter.NOTES,
            NotesTypeFilter.onActivityStart(null, true, START_VIEW_NOTES),
        )
        assertEquals(
            NotesTypeFilter.TASKS,
            NotesTypeFilter.onActivityStart(null, true, START_VIEW_TASKS),
        )
        assertEquals(
            NotesTypeFilter.ALL,
            NotesTypeFilter.onActivityStart(null, true, START_VIEW_UNLABELED),
        )
        assertEquals(
            NotesTypeFilter.ALL,
            NotesTypeFilter.onActivityStart(null, true, "Work"),
        )
    }

    @Test
    fun restoresManualFilterAndLeavesExplicitNavigationAlone() {
        assertEquals(
            NotesTypeFilter.NOTES,
            NotesTypeFilter.onActivityStart("NOTES", false, START_VIEW_TASKS),
        )
        assertEquals(
            NotesTypeFilter.ALL,
            NotesTypeFilter.onActivityStart(null, false, START_VIEW_TASKS),
        )
    }

    @Test
    fun selectionSurvivesStateRestorationAndUnknownValuesFallBackToAll() {
        NotesTypeFilter.entries.forEach { assertEquals(it, NotesTypeFilter.restore(it.name)) }
        assertEquals(NotesTypeFilter.ALL, NotesTypeFilter.restore("obsolete"))
        assertEquals(NotesTypeFilter.ALL, NotesTypeFilter.restore(null))
    }
}
