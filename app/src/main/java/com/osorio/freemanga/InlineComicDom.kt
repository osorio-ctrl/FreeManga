package com.osorio.freemanga

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import org.json.JSONTokener
import org.jsoup.Jsoup
import java.io.ByteArrayInputStream

/** Render inline reader markup in an opaque, offline document with no native bridge. */
internal class InlineComicDom(private val context: Context) {
    private val slots = Semaphore(1)

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun render(html: String): String? = slots.withPermit {
        if (html.length > 1_000_000) return@withPermit null
        val sandbox = withContext(Dispatchers.Default) {
            Jsoup.parse(html).apply {
                select("iframe,frame,base,object,embed,link,form,meta[http-equiv=refresh],script[src]").remove()
                head().prependElement("meta").attr("http-equiv","Content-Security-Policy")
                    .attr("content","default-src 'none'; script-src 'unsafe-inline'; base-uri 'none'; form-action 'none'")
            }.outerHtml()
        }
        withContext(Dispatchers.Main) {
            val web = try { WebView(context) } catch (_: RuntimeException) { return@withContext null }
            try {
                withTimeoutOrNull(2500) {
                    suspendCancellableCoroutine { continuation ->
                        web.settings.apply {
                            javaScriptEnabled = true
                            blockNetworkLoads = true
                            allowFileAccess = false
                            allowContentAccess = false
                            domStorageEnabled = false
                        }
                        web.webViewClient = object : WebViewClient() {
                            override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                                if (continuation.isActive) continuation.resume(null)
                                return true
                            }
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
                            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest) =
                                WebResourceResponse("text/plain","utf-8",ByteArrayInputStream(ByteArray(0)))
                            override fun onPageFinished(view: WebView, url: String) {
                                if (!continuation.isActive) return
                                fun snapshot(attempt: Int) {
                                    if (!continuation.isActive) return
                                    // Allow timers and deferred framework updates to populate the empty reader.
                                    val script = if (attempt >= 6) "document.documentElement.outerHTML" else
                                        """document.querySelector('#readerarea img,.reader-area img,.reading-content img,
                                        img#cc-comic,.webcomic-page img,img.manga-page,#pages img')
                                        ? document.documentElement.outerHTML : null""".trimIndent().replace("\n"," ")
                                    view.evaluateJavascript("($script || '').slice(0,1500000)") { raw ->
                                        if (!continuation.isActive) return@evaluateJavascript
                                        val html = runCatching { JSONTokener(raw).nextValue() as? String }.getOrNull()
                                        if (html.isNullOrEmpty() && attempt < 6)
                                            view.postDelayed({ snapshot(attempt + 1) },150)
                                        else continuation.resume(html)
                                    }
                                }
                                snapshot(0)
                            }
                        }
                        web.loadDataWithBaseURL(null,sandbox,"text/html","UTF-8",null)
                    }
                }
            } finally {
                web.destroy()
            }
        }
    }
}
