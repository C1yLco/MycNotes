package com.philkes.notallyx.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChecklistOperationsTest {
    @Test
    fun `indent and outdent maintain the two-level structure`() {
        val first = task("First", 0)
        val second = task("Second", 1)
        val third = task("Third", 2)
        val rows = listOf(first, second, third)

        assertFalse(rows.setSubtask(0, true))
        assertTrue(rows.setSubtask(1, true))
        assertTrue(rows.setSubtask(2, true))
        assertEquals(listOf(second, third), first.children)
        assertTrue(rows.setSubtask(1, false))
        assertFalse(second.isChild)
        assertTrue(first.children.isEmpty())
        assertEquals(listOf(third), second.children)
        assertTrue(rows.setSubtask(1, true))
        assertTrue(second.isChild)
        assertTrue(third.isChild)
        assertTrue(second.children.isEmpty())
        assertEquals(listOf(second, third), first.children)
    }

    @Test
    fun `checking a parent applies to every child even when collapsed`() {
        val parent = task("Parent", 0).apply { collapsed = true }
        val child = task("Child", 1)
        listOf(parent, child).setSubtask(1, true)

        parent.check(true)
        assertTrue(child.checked)
        parent.check(false)
        assertFalse(child.checked)
    }

    @Test
    fun `sorts keep subtasks in their original group and order`() {
        val zebra = task("Zebra", 0).apply { checked = true }
        val firstChild = task("Two", 1)
        val secondChild = task("One", 2)
        val apple = task("Apple", 3)
        val rows = listOf(zebra, firstChild, secondChild, apple)
        rows.setSubtask(1, true)
        rows.setSubtask(2, true)

        val appleFirst = listOf(apple, zebra, firstChild, secondChild)
        assertEquals(appleFirst, rows.sortChecklist(ChecklistSort.ALPHABETICAL))
        assertEquals(appleFirst, rows.sortChecklist(ChecklistSort.CHECKED_LAST))
        assertEquals(rows, appleFirst.sortChecklist(ChecklistSort.CREATED))
        assertEquals(appleFirst, appleFirst.sortChecklist(ChecklistSort.MANUAL))
    }

    @Test
    fun `old checklist JSON loads and new task metadata round trips`() {
        val legacy = Converters.jsonToItems("""[{"body":"Old task","checked":true}]""").single()
        assertEquals("Old task", legacy.body)
        assertTrue(legacy.checked)
        assertFalse(legacy.collapsed)
        assertEquals(null, legacy.taskReminder)

        val task = task("Task", 0).apply {
            collapsed = true
            taskReminder = Reminder(
                -3,
                java.util.Date(1000),
                Repetition(1, RepetitionTimeUnit.WEEKS, weekdays = setOf(2, 4)),
                nextDue = java.util.Date(2000),
                isTaskReminder = true,
            )
        }
        assertEquals(task, Converters.jsonToItems(Converters.itemsToJson(listOf(task))).single())
        val reminders = listOf(requireNotNull(task.taskReminder))
        assertEquals(reminders, Converters.jsonToReminders(Converters.remindersToJson(reminders)))
    }

    @Test
    fun `reminders still load when the repetition is stored as a string`() {
        val json = """[{"id":1,"dateTime":1000,"repetition":"{\"value\":2,\"unit\":\"DAYS\"}"}]"""
        val reminder = Converters.jsonToReminders(json).single()

        assertEquals(Repetition(2, RepetitionTimeUnit.DAYS), reminder.repetition)
    }

    private fun task(body: String, position: Int) =
        ListItem(body, false, false, position, mutableListOf(), position, createdOrder = position.toLong())
}
