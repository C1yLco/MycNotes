package com.philkes.notallyx.presentation.viewmodel.main.fragment

import com.philkes.notallyx.data.model.Type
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
    fun selectionSurvivesStateRestorationAndUnknownValuesFallBackToAll() {
        NotesTypeFilter.entries.forEach { assertEquals(it, NotesTypeFilter.restore(it.name)) }
        assertEquals(NotesTypeFilter.ALL, NotesTypeFilter.restore("obsolete"))
        assertEquals(NotesTypeFilter.ALL, NotesTypeFilter.restore(null))
    }
}
