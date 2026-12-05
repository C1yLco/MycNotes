package com.philkes.notallyx.data.model

/** Keep paragraph markers in the body so old readers and plain text exports retain their meaning. */
internal enum class NoteParagraph(val marker: String) {
    HEADING_1("# "),
    HEADING_2("## "),
    HEADING_3("### "),
    BULLET("- "),
    NUMBERED("1. "),
    QUOTE("> "),
    CHECKLIST("- [ ] "),
    CHECKED("- [x] ");

    fun prefix(index: Int) = if (this == NUMBERED) "${index + 1}. " else marker

    companion object {
        private val numbering = Regex("^[0-9]{1,9}\\. ")

        fun parse(line: String): Pair<NoteParagraph, Int>? {
            for (style in entries.asReversed()) {
                if (line.startsWith(style.marker)) return style to style.marker.length
            }
            return numbering.find(line)?.let { NUMBERED to it.value.length }
        }
    }
}
