package android.print

import java.io.InputStream

/** Print and WebView callbacks are handled on the main thread. */
internal class PdfRenderState {
    private enum class Phase { Loading, Printing, Writing, Finished }

    private var phase = Phase.Loading

    fun startPrinting(): Boolean = move(Phase.Loading, Phase.Printing)

    fun startWriting(): Boolean = move(Phase.Printing, Phase.Writing)

    fun finish(): Boolean {
        if (phase == Phase.Finished) return false
        phase = Phase.Finished
        return true
    }

    private fun move(previous: Phase, next: Phase): Boolean {
        if (phase != previous) return false
        phase = next
        return true
    }
}

/** Reject empty or obviously invalid output before touching the destination. */
internal fun InputStream.hasPdfHeader(): Boolean =
    "%PDF-".all { read() == it.code } && read() in '0'.code..'9'.code
