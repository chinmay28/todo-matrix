package io.github.chinmay28.todomatrix

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.net.http.SslError
import android.view.ViewGroup
import android.webkit.MimeTypeMap
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import io.github.chinmay28.todomatrix.core.AcceptTypes
import io.github.chinmay28.todomatrix.core.Launch
import io.github.chinmay28.todomatrix.core.Navigation
import io.github.chinmay28.todomatrix.core.NavigationPolicy
import io.github.chinmay28.todomatrix.core.Reasons
import io.github.chinmay28.todomatrix.core.ServerOrigin
import org.json.JSONObject

/**
 * The server mode: a self-hosted To Do Matrix's page, in a web view locked
 * to its [origin] ([NavigationPolicy]: anything else goes to the phone).
 *
 * The page is the web app as the server serves it, and keeps its tasks in
 * this web view's localStorage for that origin — on this phone — syncing them
 * with the server when that is turned on in the page's menu (its own fetch to
 * its own origin; nothing here is in the way of it). The app adds what a web view lacks: the page bridge
 * (the backup's export and share), a file picker for its import, and the
 * #add hash for launcher shortcuts and shared text.
 */
class ServerWeb(
    private val activity: ComponentActivity,
    val origin: ServerOrigin,
    private val pickFiles: (Intent, ValueCallback<Array<Uri>>) -> Boolean,
    private val onState: (failed: String?) -> Unit,
    onOpenAbout: () -> Unit,
    /** The page itself did not load (a network error, not an HTTP answer): failover's cue to probe at once. */
    private val onLoadFailed: (reason: String) -> Unit = {},
) {
    val view: WebView = WebView(activity)
    private val bridge = PageBridge(activity, origin, onOpenAbout)
    private var loaded = false

    init {
        setUp()
    }

    /** The view, ready to be put in a layout (it leaves any earlier one). */
    fun detached(): WebView {
        (view.parent as? ViewGroup)?.removeView(view)
        return view
    }

    /**
     * Shows the matrix, or the add sheet [launch] asks for. A page already
     * showing gets the new hash in place (the page hears `hashchange`).
     */
    fun open(launch: Launch?) {
        if (loaded && launch != null) {
            view.evaluateJavascript("location.hash = ${JSONObject.quote("#" + launch.fragment())}", null)
        } else if (!loaded) {
            onState(null)
            view.loadUrl(origin.start(launch))
        }
    }

    fun reload() {
        loaded = false
        onState(null)
        view.loadUrl(origin.start())
    }

    fun back(): Boolean = if (loaded && view.canGoBack()) {
        view.goBack()
        true
    } else {
        false
    }

    fun destroy() {
        bridge.close()
        (view.parent as? ViewGroup)?.removeView(view)
        view.destroy()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setUp() {
        view.settings.apply {
            javaScriptEnabled = true
            // localStorage: where the server's page keeps its tasks.
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            builtInZoomControls = false
            loadWithOverviewMode = false
            useWideViewPort = true
        }
        view.settings.userAgentString = view.settings.userAgentString + " TodoMatrixApp/" + BuildConfig.VERSION_NAME
        bridge.install(view)

        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest): Boolean = route(request.url.toString())

            override fun onPageStarted(v: WebView, url: String, favicon: android.graphics.Bitmap?) {
                bridge.onPageStarted(v, url)
            }

            override fun onPageFinished(v: WebView, url: String) {
                if (origin.contains(url)) loaded = true
            }

            override fun onReceivedError(v: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (!request.isForMainFrame) return
                loaded = false
                onState(error.description?.toString() ?: "error ${error.errorCode}")
                onLoadFailed(Reasons.webViewError(error.errorCode))
            }

            @SuppressLint("WebViewClientOnReceivedSslError")
            override fun onReceivedSslError(v: WebView, handler: SslErrorHandler, error: SslError) {
                // Never proceed past a bad certificate; say why instead.
                handler.cancel()
                loaded = false
                onState("The server's certificate is not trusted by this phone.")
                onLoadFailed(Reasons.CERTIFICATE)
            }
        }

        view.webChromeClient = object : WebChromeClient() {
            // The backup import's <input type="file">.
            override fun onShowFileChooser(v: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
                val types = AcceptTypes.mimeTypes(params.acceptTypes.orEmpty().toList()) {
                    MimeTypeMap.getSingleton().getMimeTypeFromExtension(it)
                }
                val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = types.singleOrNull() ?: "*/*"
                    if (types.size > 1) putExtra(Intent.EXTRA_MIME_TYPES, types.toTypedArray())
                    if (params.mode == FileChooserParams.MODE_OPEN_MULTIPLE) putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                }
                return pickFiles(intent, callback)
            }
        }

        view.setDownloadListener { url, _, _, _, _ ->
            if (url.startsWith("blob:") || url.startsWith("data:")) {
                Toast.makeText(activity, R.string.bridge_unavailable, Toast.LENGTH_LONG).show()
            } else {
                openExternally(url)
            }
        }
    }

    /** Where a navigation goes; true when the web view must not follow it. */
    private fun route(url: String): Boolean = when (NavigationPolicy.decide(url, origin)) {
        Navigation.IN_APP -> false
        Navigation.EXTERNAL -> {
            openExternally(url)
            true
        }
        Navigation.INTENT -> {
            openIntent(url)
            true
        }
        Navigation.BLOCK -> true
    }

    private fun openExternally(url: String) {
        try {
            activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(activity, R.string.no_app_for_link, Toast.LENGTH_SHORT).show()
        }
    }

    /** An intent: link, limited to apps that take links from a browser. */
    private fun openIntent(url: String) {
        val intent = try {
            Intent.parseUri(url, Intent.URI_INTENT_SCHEME)
        } catch (_: Exception) {
            return
        }
        intent.component = null
        intent.selector = null
        intent.addCategory(Intent.CATEGORY_BROWSABLE)
        intent.flags = 0
        try {
            activity.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(activity, R.string.no_app_for_link, Toast.LENGTH_SHORT).show()
        }
    }
}
