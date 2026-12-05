package com.philkes.notallyx.utils.changehistory

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class ChangeHistory(
    /** Maximum number of changes to keep in memory. Oldest entries are evicted when full. */
    private val maxSize: Int = 1000,
) {
    private var mayMerge = false
    private val changeStack = ArrayList<Change>()
    val stackPointer: StateFlow<Int>
        field = MutableStateFlow(-1)

    val canUndo: StateFlow<Boolean>
        field = MutableStateFlow(false)

    val canRedo: StateFlow<Boolean>
        field = MutableStateFlow(false)

    init {
        require(maxSize > 0)
        updateStackPointer(-1)
    }

    fun push(change: Change) {
        val previous = changeStack.lastOrNull()
        if (
            mayMerge && previous is EditTextWithHistoryChange && change is EditTextWithHistoryChange
        ) {
            previous.mergeWith(change)?.let {
                changeStack[changeStack.lastIndex] = it
                return
            }
        }
        mayMerge = true
        // Drop all redo entries after current pointer
        popRedos()
        // If full, evict the oldest entry and shift the pointer accordingly
        var newStackPointer = stackPointer.value
        if (changeStack.size >= maxSize) {
            changeStack.removeAt(0)
            newStackPointer--
        }
        changeStack.add(change)
        updateStackPointer(newStackPointer + 1)
    }

    fun redo() {
        val newPointer = stackPointer.value + 1
        if (newPointer >= changeStack.size) {
            throw ChangeHistoryException("There is no Change to redo!")
        }
        breakTypingGroup()
        changeStack[newPointer].redo()
        updateStackPointer(newPointer)
    }

    fun redoAll() {
        while (stackPointer.value < changeStack.lastIndex) {
            redo()
        }
    }

    fun undo() {
        if (stackPointer.value < 0) {
            throw ChangeHistoryException("There is no Change to undo!")
        }
        val makeListAction = changeStack[stackPointer.value]
        breakTypingGroup()
        makeListAction.undo()
        updateStackPointer(stackPointer.value - 1)
    }

    fun undoAll() {
        while (stackPointer.value >= 0) {
            undo()
        }
    }

    fun breakTypingGroup() {
        mayMerge = false
    }

    fun reset() {
        breakTypingGroup()
        changeStack.clear()
        updateStackPointer(-1)
    }

    internal fun lookUp(position: Int = 0): Change {
        if (stackPointer.value - position < 0) {
            throw ChangeHistoryException("ChangeHistory only has ${stackPointer.value + 1} changes!")
        }
        return changeStack[stackPointer.value - position]
    }

    private fun popRedos() {
        while (changeStack.size > stackPointer.value + 1) {
            changeStack.removeAt(stackPointer.value + 1)
        }
        updateStackPointer(stackPointer.value)
    }

    private fun updateStackPointer(value: Int) {
        stackPointer.value = value
        canUndo.value = value > -1
        canRedo.value = value >= -1 && value < changeStack.size - 1
    }

    inner class ChangeHistoryException(message: String) :
        IllegalStateException(
            "$message\nstackPointer: ${stackPointer.value}"
        )
}
