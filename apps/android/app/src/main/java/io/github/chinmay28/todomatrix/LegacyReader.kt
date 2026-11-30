package io.github.chinmay28.todomatrix

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import io.github.chinmay28.todomatrix.core.Legacy
import java.io.ByteArrayInputStream

/**
 * Reads the earlier versions' tasks out of the web view's localStorage
 * ([Legacy]): a web view nobody sees opens a blank page on the origin those
 * versions used — answered here, never from the network — and the page's
 * storage is read with one script. The old storage is only read, never
 * changed. [done] is called once, on the main thread.
 */
class LegacyReader(private val context: Context, private val done: (Legacy.Found) -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private var web: WebView? = null
    private var finished = false

    @SuppressLint("SetJavaScriptEnabled")
    fun start() {
        val w = try {
            WebView(context)
        } catch (e: Exception) {
            // No WebView on this phone (being updated, disabled): try next launch.
            finish(Legacy.Found.Failed(e.message ?: "no web view"))
            return
        }
        web = w
        w.settings.javaScriptEnabled = true
        w.settings.domStorageEnabled = true
        w.settings.allowFileAccess = false
        w.settings.allowContentAccess = false
        w.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                val ours = request.url.host == Legacy.HOST && request.url.scheme == "https"
                return if (ours) {
                    WebResourceResponse("text/html", "utf-8", ByteArrayInputStream(Legacy.PAGE.toByteArray()))
                } else {
                    WebResourceResponse("text/plain", "utf-8", 404, "Not Found", emptyMap(), ByteArrayInputStream(ByteArray(0)))
                }
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true

            override fun onPageFinished(view: WebView, url: String) {
                if (finished || !url.startsWith(Legacy.ORIGIN)) return
                view.evaluateJavascript(Legacy.READ) { result -> finish(Legacy.decode(result)) }
            }
        }
        main.postDelayed({ finish(Legacy.Found.Failed("timed out")) }, TIMEOUT_MS)
        w.loadUrl(Legacy.PAGE_URL)
    }

    private fun finish(found: Legacy.Found) {
        if (finished) return
        finished = true
        if (found is Legacy.Found.Failed) Log.w(TAG, "could not read the earlier version's tasks: ${found.why}")
        main.removeCallbacksAndMessages(null)
        web?.let { w ->
            web = null
            main.post { w.destroy() }
        }
        done(found)
    }

    private companion object {
        const val TAG = "TodoMatrixLegacy"
        const val TIMEOUT_MS = 10_000L
    }
}
