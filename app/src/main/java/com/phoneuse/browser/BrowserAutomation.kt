package com.phoneuse.browser

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import java.util.concurrent.ConcurrentLinkedQueue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

/**
 * Real isolated browser automation backed by an off-screen Android WebView. It does not share cookies or login
 * sessions with Chrome/another browser; it automates the app's own browser context only.
 */
class BrowserAutomation(private val context: Context) {
    private val mutex = Mutex()
    private var webView: WebView? = null
    private val pageEvents = ConcurrentLinkedQueue<CompletableDeferred<String>>()

    suspend fun open(url: String, timeoutMs: Long = 20_000): String = mutex.withLock {
        requireHttpUrl(url)
        withContext(Dispatchers.Main) {
            val view = ensureWebViewLocked()
            val done = CompletableDeferred<String>()
            pageEvents.add(done)
            view.loadUrl(url)
            withTimeout(timeoutMs.coerceIn(3_000, 60_000)) { done.await() }
        }
    }

    suspend fun extractText(maxChars: Int = 8_000): String = evaluate(BrowserJs.EXTRACT_TEXT).take(maxChars.coerceIn(200, 20_000))
    suspend fun extractHtml(maxChars: Int = 12_000): String = evaluate(BrowserJs.HTML).take(maxChars.coerceIn(500, 30_000))
    suspend fun links(): String = evaluate(BrowserJs.LINKS).ifBlank { "No links found." }
    suspend fun click(selector: String): String = evaluate(BrowserJs.click(selector))
    suspend fun fill(selector: String, value: String): String = evaluate(BrowserJs.fill(selector, value))

    suspend fun close(): String = mutex.withLock {
        withContext(Dispatchers.Main) {
            webView?.stopLoading()
            webView?.destroy()
            webView = null
            while (pageEvents.isNotEmpty()) pageEvents.poll()?.complete("closed")
            "isolated browser closed"
        }
    }

    suspend fun evaluate(script: String, timeoutMs: Long = 12_000): String = mutex.withLock {
        withContext(Dispatchers.Main) {
            val view = ensureWebViewLocked()
            val out = CompletableDeferred<String>()
            view.evaluateJavascript(script) { raw -> out.complete(decodeJsString(raw)) }
            withTimeout(timeoutMs) { out.await() }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun ensureWebViewLocked(): WebView {
        webView?.let { return it }
        val view = WebView(context.applicationContext)
        view.settings.javaScriptEnabled = true
        view.settings.domStorageEnabled = true
        view.settings.allowFileAccess = false
        view.settings.allowContentAccess = false
        view.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                if (!url.isNullOrBlank() && !url.startsWith("https://") && !url.startsWith("http://")) {
                    view?.stopLoading()
                    completePages("ERROR: blocked non-http(s) navigation: ${url.take(160)}")
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                completePages("loaded: ${view?.title ?: "untitled"}\nurl: ${view?.url ?: url.orEmpty()}")
            }

            override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                if (request?.isForMainFrame == true) {
                    completePages("ERROR: browser navigation failed: ${error?.description ?: "unknown"}")
                }
            }
        }
        webView = view
        return view
    }

    private fun completePages(result: String) {
        while (pageEvents.isNotEmpty()) pageEvents.poll()?.complete(result)
    }

    private fun decodeJsString(raw: String?): String {
        if (raw == null || raw == "null") return ""
        return runCatching { JSONObject("{\"v\":$raw}").getString("v") }.getOrDefault(raw)
    }

    private fun requireHttpUrl(url: String) {
        require(url.startsWith("https://") || url.startsWith("http://")) { "URL must start with http:// or https://" }
        require(url.length <= 2048) { "URL too long" }
    }
}
