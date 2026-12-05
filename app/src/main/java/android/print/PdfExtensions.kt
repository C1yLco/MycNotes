package android.print

import android.content.ContentResolver
import android.content.Context
import android.os.Build
import android.util.Log
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.documentfile.provider.DocumentFile
import com.philkes.notallyx.utils.nameWithoutExtension

private const val TAG = "PdfExtensions"

/**
 * Needs to be in android.print package to access the package private methods of
 * [PrintDocumentAdapter]
 */
fun Context.printPdf(
    file: DocumentFile,
    content: String,
    pdfPrintListener: PdfPrintListener,
    loadImage: (WebResourceRequest) -> WebResourceResponse?,
) {
    val webView = WebView(this)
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

            private var printing = false

            override fun onPageFinished(view: WebView?, url: String?) {
                if (printing) return
                printing = true
                try {
                    val adapter = webView.createPrintDocumentAdapter(file.nameWithoutExtension!!)
                    contentResolver.printPdf(
                        file,
                        adapter,
                        object : PdfPrintListener {
                            override fun onSuccess(file: DocumentFile) {
                                webView.destroy()
                                pdfPrintListener.onSuccess(file)
                            }

                            override fun onFailure(message: CharSequence?) {
                                webView.destroy()
                                pdfPrintListener.onFailure(message)
                            }
                        },
                    )
                } catch (e: Exception) {
                    webView.destroy()
                    pdfPrintListener.onFailure(e.message)
                }
            }

            @Suppress("DEPRECATION")
            override fun onReceivedError(
                view: WebView?,
                errorCode: Int,
                description: String?,
                failingUrl: String?,
            ) {
                Log.w(TAG, "PDF WebView load error $errorCode: $description @ $failingUrl")
            }
        }
    webView.loadDataWithBaseURL(null, content, "text/html", "utf-8", null)
}

private fun ContentResolver.printPdf(
    file: DocumentFile,
    adapter: PrintDocumentAdapter,
    pdfPrintListener: PdfPrintListener,
) {
    val onLayoutResult =
        object : PrintDocumentAdapter.LayoutResultCallback() {

            override fun onLayoutFailed(error: CharSequence?) {
                pdfPrintListener.onFailure(error)
            }

            override fun onLayoutCancelled() {
                pdfPrintListener.onFailure(null)
            }

            override fun onLayoutFinished(info: PrintDocumentInfo?, changed: Boolean) {
                try {
                    this@printPdf.writeToFile(file, adapter, pdfPrintListener)
                } catch (e: Exception) {
                    pdfPrintListener.onFailure(e.message)
                }
            }
        }

    adapter.onLayout(null, createPrintAttributes(), null, onLayoutResult, null)
}

private fun ContentResolver.writeToFile(
    file: DocumentFile,
    adapter: PrintDocumentAdapter,
    pdfPrintListener: PdfPrintListener,
) {
    val fileDescriptor = requireNotNull(openFileDescriptor(file.uri, "rw"))
    val onWriteResult =
        object : PrintDocumentAdapter.WriteResultCallback() {
            override fun onWriteFailed(error: CharSequence?) {
                runCatching { fileDescriptor.close() }
                pdfPrintListener.onFailure(error)
            }

            override fun onWriteCancelled() {
                runCatching { fileDescriptor.close() }
                pdfPrintListener.onFailure(null)
            }

            override fun onWriteFinished(pages: Array<out PageRange>?) {
                runCatching { fileDescriptor.close() }
                pdfPrintListener.onSuccess(file)
            }
        }

    try {
        adapter.onWrite(arrayOf(PageRange.ALL_PAGES), fileDescriptor, null, onWriteResult)
    } catch (e: Exception) {
        runCatching { fileDescriptor.close() }
        throw e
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
