package com.philkes.notallyx.data.model

/** Pipe table stored in the note body. The first row is the Markdown header. */
internal data class NoteTable(val rows: List<List<String>>) {
    val width: Int
        get() = rows.first().size

    init {
        require(rows.size in 1..MAX_ROWS)
        require(rows.first().size in 1..MAX_COLUMNS)
        require(rows.all { it.size == width })
    }

    fun encode(): String =
        (listOf(encodeRow(rows.first()), List(width) { "---" }.joinToString(" | ", "| ", " |")) +
            rows.drop(1).map(::encodeRow)).joinToString("\n")

    companion object {
        const val MAX_ROWS = 20
        const val MAX_COLUMNS = 8

        private fun encodeRow(row: List<String>) =
            row.joinToString(" | ", "| ", " |") { cell ->
                buildString {
                    val firstContent = cell.indexOfFirst { it != ' ' }
                    val lastContent = cell.indexOfLast { it != ' ' }
                    for ((index, char) in cell.withIndex()) {
                        append(
                            when (char) {
                                '\\' -> "\\\\"
                                '|' -> "\\|"
                                '&' -> "&amp;"
                                '<' -> "&lt;"
                                '>' -> "&gt;"
                                ' ' -> if (index in firstContent..lastContent) " " else "&#32;"
                                '*', '_', '~', '`', '[', ']' -> "\\$char"
                                '\t' -> "&#9;"
                                '\r' -> "&#13;"
                                '\n' -> "&#10;"
                                else -> char
                            }
                        )
                    }
                }
            }

        private val entities = mapOf(
            "&amp;" to "&", "&lt;" to "<", "&gt;" to ">", "&#32;" to " ",
            "&#9;" to "\t", "&#13;" to "\r", "&#10;" to "\n",
        )
        private val entityPattern = Regex("&(?:amp|lt|gt|#32|#9|#13|#10);")

        private fun parseRow(line: String): List<String>? {
            if (line.length < 2 || line.first() != '|' || line.last() != '|') return null
            val cells = mutableListOf<String>()
            val cell = StringBuilder()
            var index = 1
            while (index < line.length) {
                val char = line[index++]
                when {
                    char == '\\' && index < line.length && line[index] in "\\|*_~`[]" ->
                        cell.append(line[index++])
                    char == '|' -> {
                        val decoded = entityPattern.replace(cell.toString().trim()) {
                            entities.getValue(it.value)
                        }
                        cells.add(decoded)
                        cell.clear()
                    }
                    else -> cell.append(char)
                }
            }
            return cells.takeIf { cell.isEmpty() }
        }

        /** Returns the tables and their body ranges. Ordinary pipe lines stay as prose. */
        fun findAll(body: String): List<Block> {
            val result = mutableListOf<Block>()
            val lines = body.split('\n')
            var index = 0
            var offset = 0
            fun advance() {
                offset += lines[index].length + 1
                index++
            }
            while (index < lines.lastIndex) {
                val header = parseRow(lines[index])
                val divider = parseRow(lines[index + 1])
                if (header == null || header.size !in 1..MAX_COLUMNS ||
                    divider == null || divider.size != header.size || divider.any { it != "---" }
                ) {
                    advance()
                    continue
                }
                val start = offset
                val rows = mutableListOf(header)
                advance()
                advance()
                var valid = true
                while (index < lines.size && lines[index].startsWith('|')) {
                    val row = parseRow(lines[index])
                    if (row == null || row.size != header.size || rows.size >= MAX_ROWS) {
                        valid = false
                    } else {
                        rows.add(row)
                    }
                    advance()
                }
                if (valid) result.add(Block(start, offset - 1, NoteTable(rows)))
            }
            return result
        }
    }

    data class Block(val start: Int, val end: Int, val table: NoteTable)
}
