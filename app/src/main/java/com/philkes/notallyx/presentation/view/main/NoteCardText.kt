package com.philkes.notallyx.presentation.view.main

import com.philkes.notallyx.data.model.SpanRepresentation
import com.philkes.notallyx.presentation.applySpans
import com.philkes.notallyx.presentation.inlineAttachmentText

/** List cards already show attachments above their body preview. Keep editor markers out of it. */
internal fun noteCardText(body: String, spans: List<SpanRepresentation>): CharSequence {
    val text = body.applySpans(spans)
    val markers = spans.mapNotNull { span ->
        val name = span.inlineImage ?: return@mapNotNull null
        val start = span.start
        val end = span.end
        if (start < 0 || end > body.length || start >= end ||
            body.substring(start, end) != name.inlineAttachmentText()
        ) return@mapNotNull null

        val lineStart = body.lastIndexOf('\n', start - 1) + 1
        val nextBreak = body.indexOf('\n', end)
        val lineEnd = if (nextBreak < 0) body.length else nextBreak
        if (body.substring(lineStart, start).isBlank() && body.substring(end, lineEnd).isBlank()) {
            lineStart until if (nextBreak < 0) lineEnd else nextBreak + 1
        } else {
            start until end
        }
    }.distinct().sortedByDescending { it.first }

    if (markers.isEmpty()) return text
    markers.forEach { text.delete(it.first, it.last + 1) }
    return text.trimEnd()
}
