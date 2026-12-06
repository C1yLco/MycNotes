package com.philkes.notallyx.presentation

import android.text.TextPaint
import android.text.style.CharacterStyle

// An old reader can still show and edit this marker and see the image in its attachment gallery.
internal const val INLINE_IMAGE_TEXT = "[🖼]"
internal const val INLINE_FILE_TEXT = "[📎]"
internal const val INLINE_FILE_PREFIX = "files/"

internal fun String.inlineAttachmentText() =
    if (startsWith(INLINE_FILE_PREFIX)) INLINE_FILE_TEXT else INLINE_IMAGE_TEXT

internal class InlineImageReference(val name: String) : CharacterStyle() {
    override fun updateDrawState(tp: TextPaint) = Unit
}
