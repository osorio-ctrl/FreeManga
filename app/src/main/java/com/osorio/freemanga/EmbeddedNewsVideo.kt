package com.osorio.freemanga

import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebResourceRequest
import android.webkit.WebChromeClient
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Keep publisher-authorized embeds inside the article. No external activity. */
@Composable internal fun EmbeddedNewsVideo(media:NewsMedia,playing:Boolean,onToggle:()->Unit){
    val canonical=NewsMediaParser.youtube(media.url)
    val id=canonical?.toHttpUrlOrNull()?.queryParameter("v")
    val embed=if(id!=null)"https://www.youtube.com/embed/"+id else media.url.takeIf{
        it.toHttpUrlOrNull()?.host in setOf("player.vimeo.com","www.dailymotion.com","geo.dailymotion.com")
    }
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp)){
        if(!playing)OutlinedButton(onClick=onToggle,modifier=Modifier.fillMaxWidth()){
            Text("▶ "+media.label.ifBlank{tr("Reproducir")})
        }else if(embed!=null){
            AndroidView(factory={ctx->WebView(ctx).apply{
                settings.javaScriptEnabled=true
                settings.domStorageEnabled=true
                settings.allowFileAccess=false
                settings.allowContentAccess=false
                webChromeClient=WebChromeClient()
                webViewClient=object:WebViewClient(){
                    override fun shouldOverrideUrlLoading(view:WebView,request:WebResourceRequest):Boolean=
                        request.isForMainFrame
                }
                loadDataWithBaseURL("https://freemanga.app/", "<html><meta name='viewport' content='width=device-width,initial-scale=1'><body style='margin:0;background:black'><iframe src='"+embed.replace("&","&amp;").replace("'","&#39;").replace("<","&lt;")+"' style='border:0;width:100%;height:100vh' allow='autoplay; encrypted-media; picture-in-picture' allowfullscreen></iframe></body></html>","text/html","UTF-8",null)
            }},modifier=Modifier.fillMaxWidth().aspectRatio(16f/9f),onReset=null,onRelease={it.stopLoading();it.destroy()})
            TextButton(onClick=onToggle){Text(tr("Cerrar reproductor"))}
        }else Text(tr("No se pudo reproducir este archivo."))
    }
}
