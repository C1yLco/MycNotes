package com.philkes.notallyx.changehistory

import android.content.Context
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.UnderlineSpan
import androidx.appcompat.view.ContextThemeWrapper
import androidx.test.core.app.ApplicationProvider
import com.philkes.notallyx.R
import com.philkes.notallyx.data.model.NoteTable
import com.philkes.notallyx.presentation.INLINE_IMAGE_TEXT
import com.philkes.notallyx.presentation.InlineImageReference
import com.philkes.notallyx.presentation.applySpans
import com.philkes.notallyx.presentation.extractNoteSpans
import com.philkes.notallyx.presentation.view.misc.StylableEditTextWithHistory
import com.philkes.notallyx.utils.changehistory.ChangeHistory
import com.philkes.notallyx.utils.changehistory.EditTextHistoryTarget
import com.philkes.notallyx.utils.changehistory.EditTextState
import com.philkes.notallyx.utils.changehistory.EditTextWithHistoryChange
import com.philkes.notallyx.utils.changehistory.TypingEdit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE)
class NoteEditorHistoryTest {
    private fun editor() = StylableEditTextWithHistory(
        ContextThemeWrapper(ApplicationProvider.getApplicationContext<Context>(), R.style.AppTheme),
        Robolectric.buildAttributeSet().build(),
    )

    @Test
    fun typingGroupsStopAtPauseAndNewEditsDiscardRedo() {
        val target = EditTextHistoryTarget()
        val history = ChangeHistory(maxSize = 2)
        val view = editor()
        var restored = ""
        view.initHistory(history, target) { restored = it.toString() }

        fun push(before: String, after: String, time: Long) {
            history.push(
                EditTextWithHistoryChange(
                    target,
                    EditTextState(SpannableStringBuilder(before), before.length),
                    EditTextState(SpannableStringBuilder(after), after.length),
                    TypingEdit(before.length, 0, 1, time),
                )
            )
        }

        push("", "a", 100)
        push("a", "ab", 200)
        assertEquals(0, history.stackPointer.value)
        push("ab", "abc", 1000)
        history.undo()
        assertEquals("ab", restored)
        history.undo()
        assertEquals("", restored)
        history.redo()
        assertEquals("ab", restored)
        push("ab", "abz", 1100)
        assertFalse(history.canRedo.value)
        assertEquals(1, history.stackPointer.value)
    }

    @Test
    fun recreatedEditorRestoresFormattingAndTableAsSeparateSteps() {
        val target = EditTextHistoryTarget()
        val history = ChangeHistory()
        val oldEditor = editor()
        oldEditor.initHistory(history, target) {}
        oldEditor.setText("Title")
        oldEditor.setSelection(0, 5)
        oldEditor.applySpan(UnderlineSpan())

        val table = NoteTable(listOf(listOf("Name"), listOf("Ada"))).encode()
        oldEditor.changeTextWithHistory { it.append("\n\n$table") }

        val newEditor = editor()
        newEditor.setText(oldEditor.getTextClone())
        newEditor.initHistory(history, target) {}
        history.undo()
        assertEquals("Title", newEditor.getTextClone().toString())
        assertTrue(newEditor.getTextClone().extractNoteSpans().single().underline)
        history.undo()
        assertTrue(newEditor.getTextClone().extractNoteSpans().isEmpty())
        history.redoAll()
        assertEquals("Title\n\n$table", newEditor.getTextClone().toString())
        assertTrue(newEditor.getTextClone().extractNoteSpans().single().underline)
        assertEquals("Title\n\n$table", oldEditor.getTextClone().toString())
    }

    @Test
    fun insertedAttachmentSurvivesHistoryAndBodyReload() {
        val history = ChangeHistory()
        val view = editor()
        var lastText = SpannableStringBuilder()
        view.initHistory(history, EditTextHistoryTarget()) { lastText = SpannableStringBuilder(it) }
        view.setText("before\nafter")

        val marker = SpannableStringBuilder(INLINE_IMAGE_TEXT).apply {
            setSpan(InlineImageReference("tall.png"), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            append('\n')
        }
        view.changeTextWithHistory { it.insert("before\n".length, marker) }
        assertEquals("before\n$INLINE_IMAGE_TEXT\nafter", lastText.toString())
        val loaded = lastText.toString().applySpans(lastText.extractNoteSpans())
        assertEquals("tall.png", loaded.extractNoteSpans().single().inlineImage)
        loaded.insert(0, "start\n")
        assertEquals("start\nbefore\n".length, loaded.extractNoteSpans().single().start)

        history.undo()
        assertEquals("before\nafter", lastText.toString())
        assertTrue(lastText.extractNoteSpans().isEmpty())
        history.redo()
        assertEquals("tall.png", lastText.extractNoteSpans().single().inlineImage)
    }

}
