package com.philkes.notallyx.data.model

import android.text.Html
import androidx.core.text.toHtml
import com.philkes.notallyx.data.imports.markdown.createMarkdownFromBodyAndSpans
import com.philkes.notallyx.presentation.applySpans

private data class BodyBlock(
    val start: Int,
    val end: Int,
    val table: NoteTable? = null,
    val paragraph: NoteParagraph? = null,
    val prefixLength: Int = 0,
)

private fun editorBlocks(body: String): List<BodyBlock> = buildList {
    val tables = NoteTable.findAll(body).associateBy { it.start }
    var start = 0
    var proseStart = 0
    while (start < body.length) {
        val table = tables[start]
        val end = table?.end ?: (body.indexOf('\n', start).takeIf { it >= 0 } ?: body.length)
        val paragraph = if (table == null) NoteParagraph.parse(body.substring(start, end)) else null
        if (table != null || paragraph != null) {
            if (proseStart < start) add(BodyBlock(proseStart, start - 1))
            add(BodyBlock(start, end, table?.table, paragraph?.first, paragraph?.second ?: 0))
            proseStart = (end + 1).coerceAtMost(body.length)
        }
        start = end + 1
    }
    if (proseStart < body.length || isEmpty()) add(BodyBlock(proseStart, body.length))
}

private fun List<SpanRepresentation>.slice(start: Int, end: Int): List<SpanRepresentation> =
    mapNotNull { span ->
        val left = maxOf(start, span.start)
        val right = minOf(end, span.end)
        if (left < right) span.copy(start = left - start, end = right - start) else null
    }

internal fun editorBodyToMarkdown(body: String, spans: List<SpanRepresentation>): String =
    buildString {
        var previous: BodyBlock? = null
        for (block in editorBlocks(body)) {
            val textStart = block.start + block.prefixLength
            val fragment =
                if (block.table != null) block.table.encode()
                else body.substring(block.start, textStart) +
                    createMarkdownFromBodyAndSpans(
                        body.substring(textStart, block.end), spans.slice(textStart, block.end),
                    )
            if (previous != null) {
                append('\n')
                if (previous.table != null || block.table != null ||
                    (previous.paragraph == null) != (block.paragraph == null)
                ) append('\n')
            }
            append(fragment)
            previous = block
        }
    }

internal fun editorBodyToHtml(body: String, spans: List<SpanRepresentation>): String = buildString {
    var listTag: String? = null
    fun closeList() {
        listTag?.let { append("</$it>") }
        listTag = null
    }
    for (block in editorBlocks(body)) {
        val paragraph = block.paragraph
        val nextList = when (paragraph) {
            NoteParagraph.NUMBERED -> "ol"
            NoteParagraph.BULLET, NoteParagraph.CHECKLIST, NoteParagraph.CHECKED -> "ul"
            else -> null
        }
        if (nextList != listTag) {
            closeList()
            if (nextList != null) {
                val number = if (nextList == "ol") body.substring(block.start, block.start + block.prefixLength)
                    .substringBefore('.').toIntOrNull() ?: 1 else 1
                append(if (nextList == "ol") "<ol start=\"$number\">" else "<ul>")
                listTag = nextList
            }
        }
        val table = block.table
        if (table != null) {
            append("<table border=\"1\"><thead>")
            table.rows.forEachIndexed { index, row ->
                if (index == 1) append("<tbody>")
                append("<tr>")
                val cellTag = if (index == 0) "th" else "td"
                row.forEach { cell ->
                    val escaped = cell.split('\n').joinToString("<br>") { Html.escapeHtml(it) }
                    append("<$cellTag>$escaped</$cellTag>")
                }
                append("</tr>")
                if (index == 0) append("</thead>")
            }
            if (table.rows.size > 1) append("</tbody>")
            append("</table>")
            continue
        }
        val start = block.start + block.prefixLength
        val styled = body.substring(start, block.end).applySpans(spans.slice(start, block.end))
        if (paragraph == null) {
            append(styled.toHtml())
            continue
        }
        val inline = styled.toHtml(Html.TO_HTML_PARAGRAPH_LINES_INDIVIDUAL)
            .substringAfter('>', "").substringBeforeLast("</p>").trimEnd()
        val tag = when (paragraph) {
            NoteParagraph.HEADING_1 -> "h1"
            NoteParagraph.HEADING_2 -> "h2"
            NoteParagraph.HEADING_3 -> "h3"
            NoteParagraph.QUOTE -> "blockquote"
            else -> "li"
        }
        append("<$tag>")
        if (paragraph == NoteParagraph.CHECKLIST || paragraph == NoteParagraph.CHECKED) {
            val checked = if (paragraph == NoteParagraph.CHECKED) " checked" else ""
            append("<input type=\"checkbox\" disabled$checked> ")
        }
        append(inline)
        append("</$tag>")
    }
    closeList()
}
