package android.print

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfRenderStateTest {
    @Test
    fun pageAndLayoutCanStartOnlyOnce() {
        val render = PdfRenderState()
        assertFalse(render.startWriting())
        assertTrue(render.startPrinting())
        assertFalse(render.startPrinting())
        assertTrue(render.startWriting())
        assertFalse(render.startWriting())
        assertTrue(render.finish())
        assertFalse(render.finish())
    }

    @Test
    fun failedPageCannotStartPrintingLater() {
        val render = PdfRenderState()
        assertTrue(render.finish())
        assertFalse(render.startPrinting())
        assertFalse(render.startWriting())
    }

    @Test
    fun emptyAndTruncatedOutputFailHeaderValidation() {
        assertFalse(byteArrayOf().inputStream().hasPdfHeader())
        assertFalse("%PDF-".byteInputStream().hasPdfHeader())
        assertFalse("<html>".byteInputStream().hasPdfHeader())
        assertTrue("%PDF-1.7\n".byteInputStream().hasPdfHeader())
    }
}
