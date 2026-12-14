package android.print

import android.content.Context
import android.os.Build
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.util.Log
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.documentfile.provider.DocumentFile
import com.philkes.notallyx.R
import com.philkes.notallyx.utils.nameWithoutExtension

private const val TAG = "PdfExtensions"
private const val RENDER_TIMEOUT_MILLIS = 180_000L

/**
 * Needs to be in android.print package to access the package private methods of
 * [PrintDocumentAdapter]
 */
fun Context.printPdf(
    file: DocumentFile,
    content: String,
    pdfPrintListener: PdfPrintListener,
    loadImage: (WebResourceRequest) -> WebResourceResponse?,
): () -> Unit {
    val webView = WebView(this)
    val handler = Handler(Looper.getMainLooper())
    val render = PdfRenderState()
    val cancellation = CancellationSignal()
    val fallbackError = getString(R.string.pdf_export_failed)
    var adapter: PrintDocumentAdapter? = null
    var descriptor: ParcelFileDescriptor? = null
    lateinit var timeout: Runnable

    fun finish(success: Boolean, error: CharSequence? = null, notify: Boolean = true) {
        if (!render.finish()) return
        handler.removeCallbacks(timeout)
        if (!success) runCatching { cancellation.cancel() }
        runCatching { descriptor?.close() }
        runCatching { adapter?.onFinish() }
        runCatching { webView.destroy() }
        if (notify) {
            if (success) pdfPrintListener.onSuccess(file)
            else pdfPrintListener.onFailure(error ?: fallbackError)
        }
    }

    timeout = Runnable { finish(false) }
    webView.settings.apply {
        blockNetworkLoads = true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) safeBrowsingEnabled = false
    }
    webView.webViewClient =
        object : WebViewClient() {

            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest,
            ): WebResourceResponse? {
                val scheme = request.url.scheme
                if (scheme != "http" && scheme != "https") return null
                return loadImage(request)
                    ?: WebResourceResponse("text/plain", "UTF-8", ByteArray(0).inputStream())
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true

            override fun onPageFinished(view: WebView?, url: String?) {
                if (!render.startPrinting()) return
                try {
                    val name = file.nameWithoutExtension?.ifBlank { getString(R.string.note) }
                        ?: getString(R.string.note)
                    val printer = webView.createPrintDocumentAdapter(name)
                    adapter = printer
                    printer.onStart()
                    val layoutCallback = object : PrintDocumentAdapter.LayoutResultCallback() {
                        override fun onLayoutFailed(error: CharSequence?) = finish(false, error)

                        override fun onLayoutCancelled() = finish(false)

                        override fun onLayoutFinished(info: PrintDocumentInfo?, changed: Boolean) {
                            if (!render.startWriting()) return
                            try {
                                // The caller renders to a private, newly-created staging file.
                                val output = requireNotNull(contentResolver.openFileDescriptor(file.uri, "rwt"))
                                descriptor = output
                                printer.onWrite(
                                    arrayOf(PageRange.ALL_PAGES),
                                    output,
                                    cancellation,
                                    object : PrintDocumentAdapter.WriteResultCallback() {
                                        override fun onWriteFailed(error: CharSequence?) =
                                            finish(false, error)

                                        override fun onWriteCancelled() = finish(false)

                                        override fun onWriteFinished(pages: Array<out PageRange>?) =
                                            finish(true)
                                    },
                                )
                            } catch (e: Exception) {
                                finish(false, e.message)
                            }
                        }
                    }
                    printer.onLayout(null, createPrintAttributes(), cancellation, layoutCallback, null)
                } catch (e: Exception) {
                    finish(false, e.message)
                }
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError,
            ) {
                if (!request.isForMainFrame) return
                Log.w(TAG, "PDF document load failed: ${error.errorCode}")
                finish(false)
            }
        }
    handler.postDelayed(timeout, RENDER_TIMEOUT_MILLIS)
    try {
        webView.loadDataWithBaseURL(null, content, "text/html", "utf-8", null)
    } catch (e: Exception) {
        finish(false, e.message)
    }
    return {
        if (Looper.myLooper() == Looper.getMainLooper()) finish(false, notify = false)
        else handler.post { finish(false, notify = false) }
    }
}

private fun createPrintAttributes(): PrintAttributes {
    return with(PrintAttributes.Builder()) {
        setMediaSize(PrintAttributes.MediaSize.ISO_A4)
        setMinMargins(PrintAttributes.Margins.NO_MARGINS)
        setResolution(PrintAttributes.Resolution("Standard", "Standard", 100, 100))
        build()
    }
}

interface PdfPrintListener {

    fun onSuccess(file: DocumentFile)

    fun onFailure(message: CharSequence?)
}
