package com.philkes.notallyx.data.model

import java.text.Collator
import java.util.Date

enum class ChecklistSort {
    MANUAL,
    CREATED,
    ALPHABETICAL,
    CHECKED_LAST,
}

/** Sort whole groups, retaining the order of their subtasks. */
fun List<ListItem>.sortChecklist(sort: ChecklistSort): List<ListItem> {
    val parents = filterNot { it.isChild }
    val collator = Collator.getInstance()
    val sorted = when (sort) {
        ChecklistSort.MANUAL -> parents
        ChecklistSort.CREATED -> parents.sortedBy { it.createdOrder ?: Long.MAX_VALUE }
        ChecklistSort.ALPHABETICAL -> parents.sortedWith { a, b -> collator.compare(a.body, b.body) }
        ChecklistSort.CHECKED_LAST -> parents.sortedBy { it.checked }
    }
    return sorted.flatMap { listOf(it) + it.children }
}

/** Change one row's indentation within the two-level checklist. */
fun List<ListItem>.setSubtask(position: Int, indent: Boolean): Boolean {
    val item = getOrNull(position) ?: return false
    if (item.isChild == indent) return false
    val parent = take(position).lastOrNull { !it.isChild } ?: return false
    if (indent) {
        val nextChild = parent.children.indexOfFirst { compareValues(it.order, item.order) > 0 }
        val childIndex = if (nextChild >= 0) nextChild else parent.children.size
        parent.children.add(childIndex, item)
        parent.children.addAll(childIndex + 1, item.children)
        item.children.clear()
    } else {
        val index = parent.children.indexOfFirst { it.id == item.id }
        if (index < 0) return false
        item.children.addAll(parent.children.subList(index + 1, parent.children.size))
        parent.children.subList(index, parent.children.size).clear()
    }
    item.isChild = indent
    return true
}

fun Reminder.completeOccurrence(now: Date = Date()): Reminder {
    val firstOccurrence = nextDue ?: nextNotification(Date(dateTime.time - 1)) ?: return this
    val next = nextNotification(maxOf(now, firstOccurrence)) ?: return this
    return copy(nextDue = next, isNotificationVisible = false)
}
