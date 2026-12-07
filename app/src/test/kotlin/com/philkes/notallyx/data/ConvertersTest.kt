package com.philkes.notallyx.data

import com.philkes.notallyx.data.model.Converters
import com.philkes.notallyx.data.model.FileAttachment
import com.philkes.notallyx.data.model.SpanRepresentation
import org.junit.Assert.assertEquals
import org.junit.Test

class ConvertersTest {

    @Test
    fun spanJsonReadsOldRecordsAndRoundTripsNewStyles() {
        val old = """[{"start":0,"end":3,"bold":true}]"""
        assertEquals(listOf(SpanRepresentation(0, 3, bold = true)), Converters.jsonToSpans(old))
        val styled = listOf(SpanRepresentation(0, 3, bold = true, underline = true, highlight = true))
        assertEquals(styled, Converters.jsonToSpans(Converters.spansToJson(styled)))
    }

    @Test
    fun richTextColorsAndSizesRoundTrip() {
        val styles = listOf(SpanRepresentation(0, 4, bold = true, foregroundColor = 0xFFBD282F.toInt(), textSize = 28))
        assertEquals(styles, Converters.jsonToSpans(Converters.spansToJson(styles)))
        val malformed = """[{"start":0,"end":4,"bold":true,"foregroundColor":"red","textSize":1000}]"""
        assertEquals(listOf(SpanRepresentation(0, 4, bold = true)), Converters.jsonToSpans(malformed))
    }

    @Test
    fun inlineAttachmentReferencesRoundTripWithoutChangingOldSpans() {
        val before = listOf(
            SpanRepresentation(0, 2, bold = true),
            SpanRepresentation(3, 7, inlineImage = "example.png"),
            SpanRepresentation(8, 12, inlineImage = "files/example.pdf"),
        )
        assertEquals(before, Converters.jsonToSpans(Converters.spansToJson(before)))
        assertEquals(
            before.first(),
            Converters.jsonToSpans("""[{"start":0,"end":2,"bold":true}]""").single(),
        )
    }

    @Test
    fun `jsonToFiles input with localName and originalName fields`() {
        val json =
            """
            [
                {
                    "localName": "content://some/random/path/123435",
                    "originalName": "file1.pdf",
                    "mimeType": "application/pdf"
                },
                 {
                    "localName": "content://some/other/random/path/123435",
                    "originalName": "random.jpeg",
                    "mimeType": "image/jpeg"
                }
            ]
            """
                .trimIndent()

        val files = Converters.jsonToFiles(json)

        assertEquals(2, files.size)
        assertEquals(
            FileAttachment("content://some/random/path/123435", "file1.pdf", "application/pdf"),
            files[0],
        )
        assertEquals(
            FileAttachment("content://some/other/random/path/123435", "random.jpeg", "image/jpeg"),
            files[1],
        )
    }

    @Test
    fun `jsonToFiles input with only name field`() {
        val json =
            """
            [
                {
                    "name": "content://some/random/path/123435",
                    "mimeType": "application/pdf"
                },
                 {
                    "name": "content://some/other/random/path/123435",
                    "mimeType": "image/jpeg"
                }
            ]
            """
                .trimIndent()

        val files = Converters.jsonToFiles(json)

        assertEquals(2, files.size)
        assertEquals(
            FileAttachment("content://some/random/path/123435", "123435", "application/pdf"),
            files[0],
        )
        assertEquals(
            FileAttachment("content://some/other/random/path/123435", "123435", "image/jpeg"),
            files[1],
        )
    }
}
