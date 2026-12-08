package com.philkes.notallyx.presentation.view.main

import android.text.Spanned
import android.text.style.StyleSpan
import com.philkes.notallyx.data.model.SpanRepresentation
import com.philkes.notallyx.presentation.INLINE_FILE_TEXT
import com.philkes.notallyx.presentation.INLINE_IMAGE_TEXT
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NoteCardTextTest {
    @Test
    fun attachmentOnlyNoteHasNoBodyPreview() {
        val body = "$INLINE_FILE_TEXT\n$INLINE_IMAGE_TEXT"
        val spans = listOf(
            SpanRepresentation(0, INLINE_FILE_TEXT.length, inlineImage = "files/a.pdf"),
            SpanRepresentation(INLINE_FILE_TEXT.length + 1, body.length, inlineImage = "b.png"),
        )

        assertEquals("", noteCardText(body, spans).toString())
    }

    @Test
    fun keepsSurroundingTextStylesAndUserTypedEmoji() {
        val body = "$INLINE_FILE_TEXT\nKeep $INLINE_FILE_TEXT"
        val start = INLINE_FILE_TEXT.length + 1
        val spans = listOf(
            SpanRepresentation(0, INLINE_FILE_TEXT.length, inlineImage = "files/a.pdf"),
            SpanRepresentation(start, start + 4, bold = true),
        )

        val preview = noteCardText(body, spans) as Spanned

        assertEquals("Keep $INLINE_FILE_TEXT", preview.toString())
        val bold = preview.getSpans(0, preview.length, StyleSpan::class.java).single()
        assertEquals(0, preview.getSpanStart(bold))
        assertEquals(4, preview.getSpanEnd(bold))
    }

    @Test
    fun invalidMarkerDoesNotHideWrittenText() {
        val body = "Keep this"
        val spans = listOf(SpanRepresentation(0, 4, inlineImage = "files/a.pdf"))

        assertEquals(body, noteCardText(body, spans).toString())
    }
}
