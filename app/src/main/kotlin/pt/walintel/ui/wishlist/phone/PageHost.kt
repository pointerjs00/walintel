package pt.walintel.ui.wishlist.phone

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlin.coroutines.resume

/**
 * Where the store's page is shown: a [WebView] on the phone ([WebViewPageHost]), a stand-in in the
 * tests (Robolectric cannot load pages).
 */
interface PageHost {
    fun load(url: String)

    /** The page on screen now: its HTML and its address, or null when there is none yet. */
    suspend fun snapshot(): Pair<String, String>?

    /** The app went to the background: the page stops too (timers, scripts), until [resume]. */
    fun pause()

    fun resume()

    /** Whether the view has a previous page to go back to (Back goes there instead of closing). */
    fun canGoBack(): Boolean

    fun goBack()

    /**
     * Where the page on screen is in the view's back list (0 for the first page), or -1 while the view
     * has no page (or does not exist yet).
     */
    fun historyIndex(): Int

    /** Draws the page; [onStarted] and [onFinished] follow each page load of the main frame. */
    @Composable
    fun Page(onStarted: () -> Unit, onFinished: () -> Unit, modifier: Modifier)
}

/** The text of a JSON string as `evaluateJavascript` hands it back; null for `null` or anything else. */
internal fun decodeJsResult(raw: String?): String? {
    if (raw == null) return null
    return try {
        (Json.parseToJsonElement(raw) as? JsonPrimitive)?.takeIf { it.isString }?.content
    } catch (e: IllegalArgumentException) {
        null
    }
}

/**
 * A plain, visible [WebView]. Nothing is disguised: the User-Agent and the other settings stay the
 * system's, apart from JavaScript and DOM storage (the stores' pages need them); cookies are kept
 * by the default `CookieManager`. A page waits for the view if it is asked for before the view exists.
 */
class WebViewPageHost : PageHost {
    private var view: WebView? = null
    private var pending: String? = null

    override fun load(url: String) {
        val v = view
        if (v == null) pending = url else v.loadUrl(url)
    }

    override suspend fun snapshot(): Pair<String, String>? {
        val v = view ?: return null
        val url = v.url ?: return null
        val raw = suspendCancellableCoroutine { cont ->
            v.evaluateJavascript("document.documentElement.outerHTML") { cont.resume(it) }
        }
        // The whole page as one JSON string: decoded away from the main thread.
        return withContext(Dispatchers.Default) { decodeJsResult(raw) }?.let { it to url }
    }

    override fun pause() {
        view?.onPause()
    }

    override fun resume() {
        view?.onResume()
    }

    override fun canGoBack(): Boolean = view?.canGoBack() == true

    override fun goBack() {
        view?.goBack()
    }

    override fun historyIndex(): Int = view?.copyBackForwardList()?.currentIndex ?: -1

    @SuppressLint("SetJavaScriptEnabled")
    @Composable
    override fun Page(onStarted: () -> Unit, onFinished: () -> Unit, modifier: Modifier) {
        val started by rememberUpdatedState(onStarted)
        val finished by rememberUpdatedState(onFinished)
        AndroidView(
            factory = { context ->
                WebView(context).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    webViewClient = object : WebViewClient() {
                        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) = started()
                        override fun onPageFinished(view: WebView?, url: String?) = finished()
                    }
                    this@WebViewPageHost.view = this
                    pending?.let {
                        pending = null
                        loadUrl(it)
                    }
                }
            },
            onRelease = { webView ->
                if (view === webView) view = null
                webView.destroy()
            },
            modifier = modifier,
        )
    }
}
