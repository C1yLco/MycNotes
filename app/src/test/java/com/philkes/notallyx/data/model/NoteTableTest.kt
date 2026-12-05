package com.philkes.notallyx.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NoteTableTest {
    @Test
    fun roundTripsEmptyCellsAndLiteralMarkdownCharacters() {
        val table = NoteTable(
            listOf(
                listOf("名称", ""),
                listOf(" a | b \\ ", "第一行\n第二行\t<&gt;>"),
                listOf("**literal**", "[`x`]"),
            )
        )
        val encoded = table.encode()
        assertEquals(4, encoded.lines().size)
        assertTrue(encoded.startsWith("| 名称 |  |\n| --- | --- |"))
        assertEquals(table, NoteTable.findAll(encoded).single().table)
    }

    @Test
    fun recordsExactRangesWithoutConsumingSurroundingText() {
        val first = NoteTable(listOf(listOf("Header"), listOf("Data")))
        val second = NoteTable(listOf(listOf("Another")))
        val body = "Before\n\n${first.encode()}\n\n${second.encode()}\n\nAfter"
        val blocks = NoteTable.findAll(body)
        assertEquals(listOf(first, second), blocks.map { it.table })
        blocks.forEach { assertEquals(it.table.encode(), body.substring(it.start, it.end)) }
    }

    @Test
    fun leavesMalformedOrOversizedTablesAsPlainText() {
        assertTrue(NoteTable.findAll("| A | B |\n| --- | --- |\n| broken |").isEmpty())
        val oversized = List(NoteTable.MAX_ROWS + 1) { "| A |" }.toMutableList()
        oversized.add(1, "| --- |")
        assertTrue(NoteTable.findAll(oversized.joinToString("\n")).isEmpty())
    }
}
