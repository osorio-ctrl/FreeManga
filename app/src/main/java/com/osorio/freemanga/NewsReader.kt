package com.osorio.freemanga

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit

private object NewsPreview{
    private val client=OkHttpClient.Builder().callTimeout(15,TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).build()
    private val permits=Semaphore(2)
    private val cache=object:LinkedHashMap<String,Pair<Long,NewsDetails>>(32,.75f,true){
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<String,Pair<Long,NewsDetails>>?)=size>32
    }
    private data class EditorialResponse(val fetch:Fetch,val url:String)
    private suspend fun fetchEditorial(url:String):EditorialResponse=withContext(Dispatchers.IO){
        var current=url
        val visited=mutableSetOf<String>()
        try{
            repeat(4){
                if(Sources.host(current)!="animenewsnetwork.com"||!visited.add(current))
                    return@withContext EditorialResponse(Fetch(Status.ERROR,reason="Invalid publisher redirect"),current)
                val result=client.newCall(Request.Builder().url(current).header("User-Agent","FreeManga/0.2 (public news reader)")
                    .header("Accept","text/html,application/xhtml+xml").build()).execute().use{response->
                    if(response.code in setOf(301,302,303,307,308)){
                        val next=response.header("Location")?.let{current.toHttpUrlOrNull()?.resolve(it)?.toString()}
                        if(next!=null&&Sources.host(next)=="animenewsnetwork.com")return@use next to null
                        return@use null to Fetch(Status.ERROR,reason="Publisher redirect unavailable")
                    }
                    val limit=8_000_000L
                    val bytes=response.peekBody(limit+1).bytes()
                    val body=bytes.toString(Charsets.UTF_8)
                    val status=CatalogPolicy.status(response.code,body,response.header("cf-mitigated").equals("challenge",true))
                    val fetch=when{
                        status!=Status.OK->Fetch(status,reason=if(status==Status.BLOCKED&&response.code==200)"Access challenge" else "HTTP "+response.code)
                        bytes.size.toLong()>limit->Fetch(Status.ERROR,reason="Article response too large")
                        else->Fetch(Status.OK,body)
                    }
                    null to fetch
                }
                result.second?.let{return@withContext EditorialResponse(it,current)}
                current=result.first?:return@withContext EditorialResponse(Fetch(Status.ERROR,reason="Missing redirect"),current)
            }
            EditorialResponse(Fetch(Status.ERROR,reason="Too many redirects"),current)
        }catch(e:CancellationException){throw e}
        catch(_:Exception){EditorialResponse(Fetch(Status.ERROR,reason="Network or publisher response error"),current)}
    }
    suspend fun details(article:Article,force:Boolean=false):NewsDetails{
        val empty=NewsDetails(article.image,null,article.media,Status.ERROR,paragraphs=article.paragraphs)
        if(Sources.host(article.url)!="animenewsnetwork.com")return empty
        if(!force)synchronized(cache){cache[article.url]?.takeIf{System.currentTimeMillis()-it.first<30*60*1000L}?.second}?.let{return it}
        return permits.withPermit{
            val result=fetchEditorial(article.url)
            val response=result.fetch
            if(response.status!=Status.OK)return@withPermit empty.copy(status=response.status,reason=response.reason)
            val parsed=NewsMediaParser.parse(response.body,result.url)
            val combined=(article.media+parsed.media).distinctBy{it.url}.take(40)
            val details=parsed.copy(image=parsed.image?:article.image?:combined.firstOrNull{it.kind==NewsMediaKind.IMAGE||it.kind==NewsMediaKind.GIF}?.url,
                media=combined,paragraphs=parsed.paragraphs.ifEmpty{article.paragraphs})
            synchronized(cache){cache[article.url]=System.currentTimeMillis() to details}
            details
        }
    }
    suspend fun image(context:Context,article:Article):String?{
        article.image?.takeIf(PublishedImages::validUrl)?.let{return it}
        val prefs=context.getSharedPreferences("news-preview-v2",0)
        prefs.getString(article.url,null)?.takeIf(PublishedImages::validUrl)?.let{return it}
        if(System.currentTimeMillis()-prefs.getLong("attempt:"+article.url,0)<6*60*60*1000L)return null
        val value=try{details(article).image}catch(e:CancellationException){throw e}catch(_:Exception){null}
        prefs.edit().putLong("attempt:"+article.url,System.currentTimeMillis()).apply{if(value!=null)putString(article.url,value)}.apply()
        return value
    }
}
internal fun openPublished(context:Context,url:String):Boolean{
    if(!PublishedImages.validUrl(url))return false
    return runCatching{context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url)));true}.getOrDefault(false)
}

@Composable internal fun NewsArticleCard(article:Article,onOpen:()->Unit){
    val context=LocalContext.current
    val preview by produceState(article.image,article.url){value=NewsPreview.image(context,article)}
    val theme=LocalReaderTheme.current
    Panel{
        Column(Modifier.fillMaxWidth().clickable(onClick=onOpen),verticalArrangement=Arrangement.spacedBy(8.dp)){
            preview?.let{AsyncImage(it,article.title,Modifier.fillMaxWidth().height(164.dp).clip(RoundedCornerShape(14.dp)),contentScale=ContentScale.Crop)}
            Text("Anime News Network",color=theme.accent,style=MaterialTheme.typography.labelMedium)
            Text(article.title,style=MaterialTheme.typography.titleMedium)
            if(article.summary.isNotBlank())Text(article.summary,style=MaterialTheme.typography.bodySmall,maxLines=3)
            Row(verticalAlignment=Alignment.CenterVertically){
                Text(tr("Leer noticia"),style=MaterialTheme.typography.labelMedium,color=theme.accent,modifier=Modifier.weight(1f))
                Icon(Icons.Outlined.ChevronRight,tr("Leer noticia"),tint=theme.accent)
            }
        }
    }
}

/** Native editorial preview from the feed plus original publisher media links. */
@Composable internal fun ArticleDialog(article:Article,onClose:()->Unit){
    val context=LocalContext.current
    val theme=LocalReaderTheme.current
    val language=LocalAppLanguage.current
    var attempt by remember(article.url){mutableIntStateOf(0)}
    var loading by remember(article.url){mutableStateOf(true)}
    var details by remember(article.url){mutableStateOf(NewsDetails(article.image,null,article.media,paragraphs=article.paragraphs))}
    var activeMedia by remember(article.url){mutableStateOf<String?>(null)}
    var zoom by remember(article.url){mutableStateOf<NewsMedia?>(null)}
    var openFailed by remember(article.url){mutableStateOf(false)}
    val date=remember(article.date,language){
        if(article.date<=0)"" else runCatching{
            DateTimeFormatter.ofPattern("d MMM yyyy",Locale.forLanguageTag(language)).withZone(ZoneId.systemDefault()).format(Instant.ofEpochSecond(article.date))
        }.getOrDefault("")
    }
    fun open(url:String){if(!openPublished(context,url))openFailed=true}
    LaunchedEffect(article.url,attempt){
        loading=true
        try{details=NewsPreview.details(article,attempt>0)}
        catch(e:CancellationException){throw e}catch(_:Exception){details=NewsDetails(article.image,null,article.media,Status.ERROR,paragraphs=article.paragraphs,reason="Unexpected editorial error")}
        finally{loading=false}
    }
    val hero=details.image?.takeIf(PublishedImages::validUrl)
    val media=details.media.filter{it.url!=hero}
    Dialog(onDismissRequest=onClose,properties=DialogProperties(usePlatformDefaultWidth=false)){
        Surface(Modifier.fillMaxWidth(.96f).fillMaxHeight(.94f),shape=RoundedCornerShape(24.dp),color=theme.paper,contentColor=theme.ink){
            Column(Modifier.fillMaxSize()){
                Row(Modifier.fillMaxWidth().padding(start=18.dp,end=8.dp,top=6.dp),verticalAlignment=Alignment.CenterVertically){
                    Icon(Icons.Outlined.Newspaper,null,tint=theme.accent)
                    Spacer(Modifier.width(8.dp))
                    Text(tr("Noticias"),style=MaterialTheme.typography.titleMedium,color=theme.accent,modifier=Modifier.weight(1f))
                    IconButton(onClick=onClose){Icon(Icons.Outlined.Close,tr("Cerrar"))}
                }
                Box(Modifier.fillMaxWidth().height(3.dp).background(theme.band(LocalThemeGradient.current)))
                LazyColumn(Modifier.weight(1f).fillMaxWidth(),contentPadding=PaddingValues(18.dp),verticalArrangement=Arrangement.spacedBy(16.dp)){
                    item("headline"){
                        Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
                            Text("Anime News Network · EN",style=MaterialTheme.typography.labelMedium,color=theme.accent)
                            Text(article.title,style=MaterialTheme.typography.headlineSmall)
                            Text(listOfNotNull(details.author,date.takeIf{it.isNotBlank()}).joinToString(" · "),style=MaterialTheme.typography.bodySmall)
                        }
                    }
                    if(hero!=null)item("hero"){
                        NewsPicture(NewsMedia(NewsMediaKind.IMAGE,hero,article.title)){zoom=NewsMedia(NewsMediaKind.IMAGE,hero,article.title)}
                    }
                    if(details.paragraphs.isEmpty()&&article.summary.isNotBlank())item("summary"){
                        Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
                            Text(tr("Resumen de la publicación"),color=theme.accent,style=MaterialTheme.typography.titleSmall)
                            Text(article.summary,style=MaterialTheme.typography.bodyLarge)
                        }
                    }
                    if(loading)item("loading"){LinearProgressIndicator(Modifier.fillMaxWidth(),color=theme.accent)}
                    items(media, key = NewsMedia::url) { entry ->
                        PublishedMediaCard(entry, activeMedia == entry.url, {
                            activeMedia = if (activeMedia == entry.url) null else entry.url
                        }, { zoom = entry }, { open(entry.url) })
                    }
                    items(details.paragraphs.size,key={"paragraph:$it"}){index->
                        Text(details.paragraphs[index],style=MaterialTheme.typography.bodyLarge,
                            lineHeight=MaterialTheme.typography.bodyLarge.fontSize*1.45f)
                    }
                    if(!loading&&details.status!=Status.OK)item("status"){
                        Column(verticalArrangement=Arrangement.spacedBy(4.dp)){
                            Text(tr("No se pudo cargar la multimedia adicional."),style=MaterialTheme.typography.bodySmall)
                            details.reason?.let{Text(it,style=MaterialTheme.typography.labelSmall)}
                            TextButton(onClick={attempt++}){Text(tr("Reintentar"))}
                        }
                    }
                    if(!loading&&details.status==Status.OK&&details.editorialRecognized&&hero==null&&media.isEmpty())item("no-media"){
                        Text(tr("No se encontraron archivos multimedia en el contenido editorial."),style=MaterialTheme.typography.bodySmall)
                    }
                    if(details.paragraphs.isEmpty())item("original"){
                        Text(tr("Texto completo disponible en la fuente original."),style=MaterialTheme.typography.bodySmall)
                    }
                }
                HorizontalDivider(color=theme.accent.copy(alpha=.2f))
                Button(onClick={open(article.url)},modifier=Modifier.fillMaxWidth().padding(16.dp)){
                    Text(tr("Leer publicación original"));Spacer(Modifier.width(8.dp));Icon(Icons.Outlined.OpenInNew,null)
                }
            }
        }
        zoom?.let{image->
            Dialog(onDismissRequest={zoom=null},properties=DialogProperties(usePlatformDefaultWidth=false)){
                Surface(Modifier.fillMaxWidth(.98f).fillMaxHeight(.9f),shape=RoundedCornerShape(18.dp),color=theme.paper){
                    Column{
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End){IconButton(onClick={zoom=null}){Icon(Icons.Outlined.Close,tr("Cerrar"))}}
                        AsyncImage(image.url,image.label,Modifier.weight(1f).fillMaxWidth(),contentScale=ContentScale.Fit)
                    }
                }
            }
        }
        if(openFailed)AlertDialog(onDismissRequest={openFailed=false},text={Text(tr("No se pudo abrir el enlace."))},confirmButton={TextButton(onClick={openFailed=false}){Text(tr("Cerrar"))}})
    }
}

@Composable private fun NewsPicture(media:NewsMedia,onOpen:()->Unit){
    val theme=LocalReaderTheme.current
    var ratio by remember(media.url){mutableFloatStateOf(1.6f)}
    var failed by remember(media.url){mutableStateOf(false)}
    var loading by remember(media.url){mutableStateOf(true)}
    var attempt by remember(media.url){mutableIntStateOf(0)}
    Column(verticalArrangement=Arrangement.spacedBy(5.dp)){
        Box(Modifier.fillMaxWidth().aspectRatio(ratio).clip(RoundedCornerShape(16.dp)).background(theme.accent.copy(alpha=.08f)),contentAlignment=Alignment.Center){
            key(attempt){
                AsyncImage(media.url,media.label,Modifier.fillMaxSize().clickable(onClick=onOpen),contentScale=ContentScale.Fit,
                    onLoading={loading=true;failed=false},onError={failed=true;loading=false},onSuccess={
                        loading=false;failed=false
                        val d=it.result.drawable
                        if(d.intrinsicWidth>0&&d.intrinsicHeight>0)ratio=(d.intrinsicWidth.toFloat()/d.intrinsicHeight).coerceIn(.5f,3f)
                    })
            }
            if(loading&&!failed)CircularProgressIndicator(Modifier.size(25.dp),strokeWidth=2.dp)
            if(failed)TextButton(onClick={attempt++}){Text(tr("Reintentar"))}
        }
        if(media.label.isNotBlank())Text(media.label,style=MaterialTheme.typography.labelSmall,maxLines=3)
    }
}
@Composable
internal fun PublishedMediaCard(media: NewsMedia, playing: Boolean, onToggle: () -> Unit, onPicture: () -> Unit,
    onExternal: () -> Unit) {
    when (media.kind) {
        NewsMediaKind.IMAGE, NewsMediaKind.GIF -> NewsPicture(media, onPicture)
        NewsMediaKind.VIDEO, NewsMediaKind.AUDIO -> MediaCard(media, playing, onToggle, onExternal)
        NewsMediaKind.YOUTUBE, NewsMediaKind.EMBED -> EmbeddedMediaCard(media, playing, onToggle, onExternal)
        NewsMediaKind.FILE -> OutlinedButton(onClick = onExternal, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Outlined.InsertDriveFile, null)
            Spacer(Modifier.width(8.dp))
            Text(media.label.ifBlank { tr("Abrir archivo") }, modifier = Modifier.weight(1f), maxLines = 2)
            Icon(Icons.Outlined.OpenInNew, null)
        }
    }
}

@Composable
private fun EmbeddedMediaCard(media: NewsMedia, playing: Boolean, onToggle: () -> Unit, onExternal: () -> Unit) {
    val url = remember(media.url) { NewsMediaParser.embedUrl(media.url) }
    val context = LocalContext.current
    var failed by remember(url, playing) { mutableStateOf(false) }
    val label = media.label.ifBlank { if (media.kind == NewsMediaKind.YOUTUBE) "YouTube" else tr("Vídeo") }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        if (playing && url != null && !failed) {
            val host = android.net.Uri.parse(url).host
            key(url) {
                AndroidView(factory = { viewContext ->
                    android.webkit.WebView(viewContext).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        settings.mediaPlaybackRequiresUserGesture = true
                        webViewClient = object : android.webkit.WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: android.webkit.WebView, request: android.webkit.WebResourceRequest): Boolean {
                                return request.isForMainFrame && (request.url.scheme != "https" || request.url.host != host)
                            }
                            override fun onReceivedError(view: android.webkit.WebView, request: android.webkit.WebResourceRequest,
                                error: android.webkit.WebResourceError) {
                                if (request.isForMainFrame) failed = true
                            }
                            override fun onReceivedHttpError(view: android.webkit.WebView, request: android.webkit.WebResourceRequest,
                                response: android.webkit.WebResourceResponse) {
                                if (request.isForMainFrame) failed = true
                            }
                        }
                        loadUrl(url, mapOf("Referer" to "https://${context.packageName}/"))
                    }
                }, modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp)),
                    onRelease = { view -> view.stopLoading(); view.destroy() }, update = {})
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), maxLines = 2, style = MaterialTheme.typography.titleSmall)
            if (url != null) IconButton(onClick = onToggle) {
                Icon(if (playing) Icons.Outlined.StopCircle else Icons.Outlined.PlayCircleOutline,
                    tr(if (playing) "Cerrar reproductor" else "Reproducir"))
            }
            IconButton(onClick = onExternal) { Icon(Icons.Outlined.OpenInNew, tr("Abrir reproductor oficial")) }
        }
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable private fun MediaCard(media:NewsMedia,playing:Boolean,onToggle:()->Unit,onExternal:()->Unit){
    val context=LocalContext.current
    val theme=LocalReaderTheme.current
    Surface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(16.dp),color=theme.accent.copy(alpha=.08f)){
        Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text(media.label.ifBlank{tr(if(media.kind==NewsMediaKind.AUDIO)"Audio" else "Vídeo")},style=MaterialTheme.typography.titleSmall)
            if(!playing){
                Box(Modifier.fillMaxWidth().height(if(media.kind==NewsMediaKind.AUDIO)80.dp else 180.dp).clip(RoundedCornerShape(12.dp))
                    .background(theme.paper).clickable(onClick=onToggle),contentAlignment=Alignment.Center){
                    media.poster?.let{AsyncImage(it,null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)}
                    FilledTonalIconButton(onClick=onToggle){Icon(Icons.Outlined.PlayArrow,tr("Reproducir"))}
                }
            }else{
                val lifecycle=LocalLifecycleOwner.current.lifecycle
                var failed by remember(media.url){mutableStateOf(false)}
                val player=remember(media.url){
                    ExoPlayer.Builder(context).build().apply{
                        val item=MediaItem.Builder().setUri(media.url)
                        when{
                            media.url.substringBefore('?').endsWith(".m3u8",true)||media.mime in setOf("application/vnd.apple.mpegurl","application/x-mpegurl")->item.setMimeType(MimeTypes.APPLICATION_M3U8)
                            media.url.substringBefore('?').endsWith(".mpd",true)||media.mime=="application/dash+xml"->item.setMimeType(MimeTypes.APPLICATION_MPD)
                        }
                        setMediaItem(item.build());prepare();playWhenReady=true
                    }
                }
                DisposableEffect(player,lifecycle){
                    val listener=object:Player.Listener{override fun onPlayerError(error:PlaybackException){failed=true}}
                    val observer=LifecycleEventObserver{_,event->if(event==Lifecycle.Event.ON_STOP||event==Lifecycle.Event.ON_PAUSE)player.pause()}
                    player.addListener(listener);lifecycle.addObserver(observer)
                    onDispose{lifecycle.removeObserver(observer);player.removeListener(listener);player.release()}
                }
                if(failed){
                    Text(tr("No se pudo reproducir este archivo."),style=MaterialTheme.typography.bodySmall)
                    TextButton(onClick={failed=false;player.prepare();player.play()}){Text(tr("Reintentar"))}
                    TextButton(onClick=onExternal){Text(tr("Abrir reproductor oficial"))}
                }else AndroidView(factory={PlayerView(it).apply{this.player=player;useController=true}},
                    modifier=Modifier.fillMaxWidth().height(if(media.kind==NewsMediaKind.AUDIO)100.dp else 220.dp),
                    onReset=null,onRelease={it.player=null})
                TextButton(onClick=onToggle){Text(tr("Cerrar reproductor"))}
            }
        }
    }
}
