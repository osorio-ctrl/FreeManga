package com.osorio.freemanga

import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebResourceError
import android.webkit.WebSettings
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.net.http.SslError
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

// The original page remains visible and interactive; no hidden requests, API probing,
// access challenge solving, private state, or synthetic chapter URLs.
private const val visibleChapterLinksScript="""
(() => {
  const island=[...document.querySelectorAll('astro-island[component-url]')]
    .find(e=>/\/SeriesChapters\.[^/]+\.js(?:\?|$)/.test(e.getAttribute('component-url')||''));
  if(!island || island.hasAttribute('ssr'))return [];
  return [...island.querySelectorAll('a[href]')]
    .filter(a=>a.getClientRects().length>0 && getComputedStyle(a).visibility==='visible' &&
      !a.closest('[hidden],[aria-hidden="true"],[aria-disabled="true"],[data-locked="true"],[data-protected="true"]'))
    .map(a=>[a.href,(a.innerText||a.getAttribute('aria-label')||a.title||'').trim()])
    .slice(0,2000);
})()
"""

@Composable internal fun MangaVaultIndexDialog(work:Work,onClose:()->Unit,onImport:(List<ChapterLink>)->Unit){
    var web by remember(work.url){mutableStateOf<WebView?>(null)}
    var ready by remember(work.url){mutableStateOf(false)}
    var failed by remember(work.url){mutableStateOf(false)}
    var checking by remember(work.url){mutableStateOf(false)}
    var empty by remember(work.url){mutableStateOf(false)}
    val callback by rememberUpdatedState(onImport)
    Dialog(onDismissRequest=onClose,properties=DialogProperties(usePlatformDefaultWidth=false)){
        Surface(Modifier.fillMaxWidth(.96f).fillMaxHeight(.92f),shape=MaterialTheme.shapes.large){
            Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                Text(tr("Lista original de capítulos"),style=MaterialTheme.typography.titleLarge)
                Text(tr("Abre o despliega el listado en la ficha original. Solo se importan enlaces visibles de esta obra."),style=MaterialTheme.typography.bodySmall)
                AndroidView(factory={context->
                    WebView(context).apply{
                        settings.javaScriptEnabled=true
                        settings.domStorageEnabled=true
                        settings.allowFileAccess=false
                        settings.allowContentAccess=false
                        settings.javaScriptCanOpenWindowsAutomatically=false
                        settings.setSupportMultipleWindows(false)
                        settings.mixedContentMode=WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this,false)
                        webViewClient=object:WebViewClient(){
                            override fun shouldOverrideUrlLoading(view:WebView,request:WebResourceRequest):Boolean =
                                request.isForMainFrame&&CatalogPolicy.canonical(request.url.toString())!=CatalogPolicy.canonical(work.url)
                            override fun shouldInterceptRequest(view:WebView,request:WebResourceRequest):WebResourceResponse?{
                                val u=request.url.toString().toHttpUrlOrNull()
                                val allowed=u!=null&&u.isHttps&&u.port==443&&u.username.isEmpty()&&u.password.isEmpty()&&
                                    u.host in setOf("mangavault.lat","www.mangavault.lat","media.mangavault.lat")
                                return if(allowed)null else WebResourceResponse("text/plain","UTF-8",java.io.ByteArrayInputStream(ByteArray(0)))
                            }
                            override fun onPageFinished(view:WebView,url:String){
                                ready=!failed&&CatalogPolicy.canonical(url)==CatalogPolicy.canonical(work.url)
                            }
                            override fun onReceivedHttpError(view:WebView,request:WebResourceRequest,response:WebResourceResponse){
                                if(request.isForMainFrame){failed=true;ready=false}
                            }
                            override fun onReceivedError(view:WebView,request:WebResourceRequest,error:WebResourceError){
                                if(request.isForMainFrame){failed=true;ready=false}
                            }
                            override fun onReceivedSslError(view:WebView,handler:SslErrorHandler,error:SslError){
                                handler.cancel()
                                if(error.url==view.url||error.url==work.url){failed=true;ready=false}
                            }
                        }
                        web=this
                        loadUrl(work.url)
                    }
                },modifier=Modifier.weight(1f).fillMaxWidth(),onRelease={it.stopLoading();it.destroy()})
                if(failed)Text(tr("La ficha no está disponible."))
                if(empty)Text(tr("No se reconocieron enlaces visibles. Despliega la lista y vuelve a intentarlo."))
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End){
                    TextButton(onClick=onClose){Text(tr("Cerrar"))}
                    Button(enabled=ready&&!failed&&!checking,onClick={
                        val view=web
                        if(view!=null&&CatalogPolicy.canonical(view.url.orEmpty())==CatalogPolicy.canonical(work.url)){
                            checking=true
                            view.evaluateJavascript(visibleChapterLinksScript){raw->
                                checking=false
                                val rows=EpisodeIndex.mangaVaultVisibleIndex(raw.orEmpty(),work)
                                if(rows.isEmpty())empty=true else callback(rows)
                            }
                        }
                    }){Text(tr("Importar enlaces visibles"))}
                }
            }
        }
    }
}
