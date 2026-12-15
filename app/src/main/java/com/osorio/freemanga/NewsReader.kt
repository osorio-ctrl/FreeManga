package com.osorio.freemanga

import android.content.Context
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceError
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.OkHttpClient
import org.jsoup.Jsoup
import java.util.concurrent.TimeUnit

/** Publisher-provided preview images only. Do not copy article bodies into the catalog. */
private object NewsPreview{
    private val client=OkHttpClient.Builder().callTimeout(10,TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).build()
    private val permits=Semaphore(2)
    suspend fun image(context:Context,article:Article):String?{
        article.image?.takeIf(PublishedImages::validUrl)?.let{return it}
        if(Sources.host(article.url)!="animenewsnetwork.com")return null
        val prefs=context.getSharedPreferences("news-preview-v1",0)
        prefs.getString(article.url,null)?.takeIf(PublishedImages::validUrl)?.let{return it}
        if(System.currentTimeMillis()-prefs.getLong("attempt:"+article.url,0)<6L*60*60*1000)return null
        return permits.withPermit{
            val result=fetchPublic(client,article.url,"text/html",1_000_000L)
            val url=if(result.status==Status.OK)Jsoup.parse(result.body,article.url)
                .selectFirst("meta[property=og:image],meta[name=twitter:image]")?.absUrl("content")
                ?.takeIf(PublishedImages::validUrl) else null
            prefs.edit().putLong("attempt:"+article.url,System.currentTimeMillis()).apply{if(url!=null)putString(article.url,url)}.apply()
            url
        }
    }
}

@Composable internal fun NewsArticleCard(article:Article,onOpen:()->Unit){
    val context=LocalContext.current
    val preview by produceState(article.image,article.url){value=NewsPreview.image(context,article)}
    Panel{
        Column(Modifier.fillMaxWidth().clickable(onClick=onOpen),verticalArrangement=Arrangement.spacedBy(7.dp)){
            preview?.let{AsyncImage(it,article.title,Modifier.fillMaxWidth().height(156.dp),contentScale=ContentScale.Crop)}
            Text(article.title,style=MaterialTheme.typography.titleMedium)
            if(article.summary.isNotBlank())Text(article.summary,style=MaterialTheme.typography.bodySmall,maxLines=3)
            Text("Anime News Network · EN",style=MaterialTheme.typography.labelSmall)
        }
    }
}

/** Official publisher page displayed directly in an in-app dialog, with its original text/images.
 * No paywall bypass, proxy, copied body, injected script or external navigation. */
@Composable internal fun ArticleDialog(article:Article,onClose:()->Unit){
    val context=LocalContext.current
    var failed by remember(article.url){mutableStateOf(false)}
    var loading by remember(article.url){mutableStateOf(true)}
    var attempt by remember(article.url){mutableIntStateOf(0)}
    Dialog(onDismissRequest=onClose,properties=DialogProperties(usePlatformDefaultWidth=false)){
        Surface(Modifier.fillMaxWidth(.96f).fillMaxHeight(.90f),shape=MaterialTheme.shapes.large){
            Column(Modifier.fillMaxSize()){
                Row(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically){
                    Text(article.title,style=MaterialTheme.typography.titleMedium,maxLines=2,modifier=Modifier.weight(1f))
                    IconButton(onClick=onClose){Icon(Icons.Outlined.Close,tr("Cerrar"))}
                }
                if(loading&&!failed)LinearProgressIndicator(Modifier.fillMaxWidth())
                if(failed){
                    Column(Modifier.weight(1f).padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                        NewsArticleCard(article){}
                        Text(tr("La publicación completa no está disponible en el visor."))
                        TextButton(onClick={failed=false;loading=true;attempt++}){Text(tr("Reintentar"))}
                    }
                }else key(article.url,attempt){
                    AndroidView(
                        modifier=Modifier.weight(1f).fillMaxWidth(),
                        factory={
                            WebView(context).apply{
                                settings.javaScriptEnabled=false
                                settings.domStorageEnabled=false
                                settings.allowFileAccess=false
                                settings.allowContentAccess=false
                                settings.mixedContentMode=WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                settings.safeBrowsingEnabled=true
                                settings.setSupportMultipleWindows(false)
                                webViewClient=object:WebViewClient(){
                                    override fun shouldOverrideUrlLoading(view:WebView?,request:WebResourceRequest):Boolean =
                                        !request.isForMainFrame||Sources.host(request.url.toString())!="animenewsnetwork.com"
                                    override fun onPageFinished(view:WebView?,url:String?){loading=false}
                                    override fun onReceivedError(view:WebView?,request:WebResourceRequest,error:WebResourceError){
                                        if(request.isForMainFrame){failed=true;loading=false}
                                    }
                                    override fun onReceivedHttpError(view:WebView?,request:WebResourceRequest,errorResponse:WebResourceResponse){
                                        if(request.isForMainFrame&&errorResponse.statusCode>=400){failed=true;loading=false}
                                    }
                                }
                                if(Sources.host(article.url)=="animenewsnetwork.com")loadUrl(article.url)
                                else{failed=true;loading=false}
                            }
                        },
                        onReset=null,
                        onRelease={view->view.stopLoading();view.destroy()}
                    )
                }
            }
        }
    }
}
