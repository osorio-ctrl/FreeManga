package com.osorio.freemanga

import android.net.http.SslError
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import java.io.ByteArrayInputStream
import kotlin.coroutines.resume

internal fun isMangaVaultChapter(chapter: ChapterLink): Boolean =
    chapter.source == "MangaVault" && Sources.match(chapter.url)?.name == "MangaVault" &&
        chapter.url.toHttpUrlOrNull()?.pathSegments?.let { path ->
            path.dropLastWhile(String::isEmpty).let { it.size == 3 && it[0] == "manga" && it[1].isNotBlank() && it[2].isNotBlank() }
        } == true

/** Reads only the published image elements from the official viewer after it has rendered. */
private const val publishedPageScript = """
    (() => {
        const reader = Array.from(document.querySelectorAll('astro-island[component-url]'))
            .find(el => /\/ReaderViewer\.[^/]+\.js(?:\?|$)/.test(el.getAttribute('component-url')));
        if (!reader || reader.hasAttribute('ssr')) return [];
        return Array.from(reader.querySelectorAll('img[alt]'))
            .map(img => [img.alt.trim(), img.getAttribute('src') || ''])
            .filter(([alt]) => /^(?:página|page) [1-9][0-9]*$/i.test(alt));
    })()
"""

@Composable
internal fun MangaVaultPageResolver(chapter: ChapterLink, onResult: (ReaderResult) -> Unit) {
    var view by remember { mutableStateOf<WebView?>(null) }
    var pageReady by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<ReaderResult?>(null) }
    val finish by rememberUpdatedState(onResult)

    LaunchedEffect(failure) {
        failure?.let { finish(it) }
    }

    LaunchedEffect(view, pageReady) {
        val web = view ?: return@LaunchedEffect
        var previous: List<String>? = null
        var stableSamples = 0
        val result = withTimeoutOrNull(18_000L) {
            while (failure == null) {
                if (!pageReady && web.progress < 85) {
                    delay(250)
                    continue
                }
                val raw = suspendCancellableCoroutine<String> { continuation ->
                    web.evaluateJavascript(publishedPageScript) { payload ->
                        if (continuation.isActive) continuation.resume(payload.orEmpty())
                    }
                }
                val pages = PublishedImages.mangaVaultRenderedPages(raw, chapter.expectedPages)
                stableSamples = if (pages != null && pages == previous) stableSamples + 1 else 0
                if (stableSamples >= 2 && pages != null) return@withTimeoutOrNull ReaderResult(
                    chapter = ReadableChapter(pages, chapter.source, "https://mangavault.lat/"), status = Status.OK
                )
                previous = pages
                delay(350)
            }
            failure
        }
        if (failure == null) finish(result ?: ReaderResult(
            reason = "MangaVault no publicó un índice completo de imágenes en su visor.",
            status = Status.EMPTY
        ))
    }

    AndroidView(factory = { context ->
        WebView(context).apply {
            isFocusable = false
            importantForAccessibility = WebView.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.javaScriptCanOpenWindowsAutomatically = false
            settings.setSupportMultipleWindows(false)
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)

            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                    !request.isForMainFrame || CatalogPolicy.canonical(request.url.toString()) != CatalogPolicy.canonical(chapter.url)

                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                    val url = request.url.toString().toHttpUrlOrNull()
                    val allowed = url != null && url.isHttps && url.port == 443 &&
                        url.username.isEmpty() && url.password.isEmpty() &&
                        url.host in setOf("mangavault.lat", "www.mangavault.lat", "media.mangavault.lat")
                    return if (allowed) null else WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))
                }

                override fun onPageFinished(view: WebView, url: String) {
                    pageReady = CatalogPolicy.canonical(url) == CatalogPolicy.canonical(chapter.url)
                }

                override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                    if (!request.isForMainFrame) return
                    val status = CatalogPolicy.status(response.statusCode)
                    failure = ReaderResult(reason = "MangaVault · HTTP ${response.statusCode}", status = status)
                }

                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (request.isForMainFrame)
                        failure = ReaderResult(reason = "No se pudo abrir el visor de MangaVault.")
                }

                override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
                    handler.cancel()
                    if (error.url == view.url || error.url == chapter.url)
                        failure = ReaderResult(reason = "No se pudo verificar la conexión con MangaVault.")
                }
            }
            setOnTouchListener { _, _ -> true }
            view = this
            loadUrl(chapter.url)
        }
    }, modifier = Modifier.fillMaxSize(), onRelease = {
        it.stopLoading()
        it.destroy()
    })
}
