package com.osorio.freemanga

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import com.google.mlkit.common.model.DownloadConditions
import kotlinx.coroutines.*
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.OkHttpClient
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.util.concurrent.TimeUnit

internal data class WorkComment(val key:String,val source:String,val author:String,val body:String,
    val avatar:String?,val likes:Long?,val media:List<String>,val discussion:String,val profile:String?=null,
    val replyTo:String?=null)
internal data class WorkDiscussion(val source:String,val url:String,val comments:List<WorkComment>,
    val status:Status,val next:String?=null,val reportedCount:Int?=null)
internal object WorkCommentsRepository{
    private val client=OkHttpClient.Builder().callTimeout(15,TimeUnit.SECONDS).followRedirects(false).build()
    private val permits=Semaphore(3)
    private val wrapper=WrapperExtractor()
    private suspend fun get(url:String,accept:String="text/html")=permits.withPermit{
        fetchPublic(client,url,accept,5_000_000L,sameHostRedirects=true)
    }
    fun totalLikes(rows:List<WorkComment>):Long?{
        val known=rows.distinctBy{it.key}.mapNotNull{it.likes}
        return if(known.isEmpty())null else known.fold(0L){sum,n->if(Long.MAX_VALUE-sum<n)Long.MAX_VALUE else sum+n}
    }
    internal fun parse(html:String,url:String,source:String):List<WorkComment>{
        val doc=Jsoup.parse(html,url)
        doc.select("script,iframe,aside,nav,footer,[role=advertisement]").remove()
        val selector=if(source=="MangaDex")"article.message--post"
            else "[data-comment-id],li.comment,article.comment,.comment-item,.comment-card,.comment-entry,.comment-list > .comment,.comment-list > li.comment"
        return doc.select(selector).mapNotNull{row->
            val body=row.selectFirst(".comment-content,.comment-body,.comment-text,.comment-message,.message-body .bbWrapper,.bbWrapper,.comment-description,.comment_text")
                ?:return@mapNotNull null
            // Exclude quoted text and nested reply bodies from the current comment.
            val clean=body.clone()
            clean.select("blockquote,.bbCodeBlock--quote,.comment-replies,.replies,[data-comment-id],.comment-item,.comment-card").remove()
            val text=clean.text().trim().take(10000)
            val media=clean.select("img,video[src],video source[src],audio[src],audio source[src]").mapNotNull{
                if(it.tagName()=="img")PublishedImages.imageUrl(it) else it.absUrl("src").takeIf(PublishedImages::validUrl)
            }.distinct().take(12)
            if(text.isBlank()&&media.isEmpty())return@mapNotNull null
            val author=row.selectFirst("a.username,.comment-author a,.comment-author,.author-name,.user-name,.comment-user,a[href^=/u/],a[href^=/members/]")
            val name=author?.text()?.trim().orEmpty()
            val avatar=row.selectFirst("img.avatar,.avatar img,.comment-avatar img,.user-avatar img,img[class*=avatar]")?.let(PublishedImages::imageUrl)
            val reaction=row.selectFirst("[data-likes-count],[data-like-count],.likes-count,.like-count,.reaction-count,.comment-likes .count")
            val raw=reaction?.let{it.attr("data-likes-count").ifBlank{it.attr("data-like-count")}.ifBlank{it.text()}}.orEmpty().trim()
            val likes=raw.takeIf{it.matches(Regex("[0-9]{1,12}"))}?.toLongOrNull()
            val id=row.attr("data-comment-id").ifBlank{row.id()}.ifBlank{row.attr("data-content")}
            val key=source+"|"+(if(id.isNotBlank())url.substringBefore('?').substringBefore('#')+"|"+id else url.substringBefore('#')+"|"+name+"|"+text+"|"+media.joinToString())
            val anchor=row.id().takeIf{it.matches(Regex("[a-zA-Z0-9_-]{1,100}"))}
            val target=if(anchor!=null)url.substringBefore('#')+"#"+anchor else url
            val profile=author?.absUrl("href")?.takeIf{Sources.host(it)==Sources.host(url)}
            val parent=row.parents().firstOrNull{it.hasAttr("data-comment-id")||it.hasClass("comment")}
            WorkComment(key,source,name,text,avatar,likes,media,target,profile,parent?.id()?.ifBlank{parent.attr("data-comment-id")})
        }.distinctBy{it.key}
    }
    private suspend fun page(source:String,url:String,count:Int?=null):WorkDiscussion{
        val host=Sources.host(url)
        if(host==null||(source=="MangaDex"&&host!="forums.mangadex.org")||
            (source!="MangaDex"&&Sources.match(url)?.name!=source))return WorkDiscussion(source,url,emptyList(),Status.ERROR)
        val r=get(url)
        if(r.status!=Status.OK)return WorkDiscussion(source,url,emptyList(),r.status,reportedCount=count)
        val base=r.finalUrl?:url
        val doc=Jsoup.parse(r.body,base)
        val rows=parse(r.body,base,source)
        val path=base.toHttpUrlOrNull()?.encodedPath.orEmpty().replace(Regex("/page-?\\d+/?$"),"").trimEnd('/')
        val next=doc.select("a[rel=next],a.pageNav-jump--next,.comments-pagination a.next").map{it.absUrl("href")}.firstOrNull{
            Sources.host(it)==host&&it!=base&&it.toHttpUrlOrNull()?.encodedPath.orEmpty().replace(Regex("/page-?\\d+/?$"),"").trimEnd('/')==path
        }
        return WorkDiscussion(source,base,rows,if(rows.isEmpty())Status.EMPTY else Status.OK,next,count)
    }
    private suspend fun forEdition(w:Work):WorkDiscussion{
        if(w.source=="MangaDex"){
            val id=w.url.toHttpUrlOrNull()?.pathSegments?.getOrNull(1)?.takeIf{it.matches(Regex("[a-fA-F0-9-]{36}"))}
                ?:return WorkDiscussion(w.source,w.url,emptyList(),Status.ERROR)
            val response=get("https://api.mangadex.org/statistics/manga/$id","application/json")
            if(response.status!=Status.OK)return WorkDiscussion(w.source,w.url,emptyList(),response.status)
            val stats=runCatching{JSONObject(response.body).optJSONObject("statistics")?.optJSONObject(id)?.optJSONObject("comments")}.getOrNull()
            val thread=stats?.optLong("threadId",0L)?:0L
            val count=stats?.optInt("repliesCount",-1)?.takeIf{it>=0}
            if(thread<=0)return WorkDiscussion(w.source,w.url,emptyList(),Status.EMPTY,reportedCount=count)
            return page(w.source,"https://forums.mangadex.org/threads/$thread",count)
        }
        return page(w.source,w.url)
    }
    suspend fun load(work:Work,known:List<Work>,onResult:(WorkDiscussion)->Unit)=supervisorScope{
        val initial=CatalogPolicy.unique(listOf(work)+known.filter{EditionCompatibility.sameWork(work,it)||DiscoveryLanguage.samePublishedTitle(work,it)})
        // Read existing editions immediately, then search every source independently.
        val visited=mutableSetOf<String>()
        suspend fun read(rows:List<Work>){
            val fresh=rows.filter{visited.add(CatalogPolicy.canonical(it.url))}
            fresh.map{w->async{forEdition(w)}}.awaitAll().forEach(onResult)
        }
        read(initial)
        val more=withTimeoutOrNull(45_000){wrapper.matchingEditions(work,known)}.orEmpty()
        read(more)
    }
    suspend fun more(discussion:WorkDiscussion):WorkDiscussion?=
        discussion.next?.let{page(discussion.source,it,discussion.reportedCount)}
}

internal object CommentTranslation{
    private val cache=object:LinkedHashMap<String,String>(128,.75f,true){
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<String,String>?)=size>400
    }
    private val permits=Semaphore(2)
    suspend fun translate(text:String,target:String):String?=permits.withPermit{
        if(text.isBlank())return@withPermit null
        val key=target+"|"+text
        synchronized(cache){cache[key]}?.let{return@withPermit it}
        val identifier=LanguageIdentification.getClient()
        try{
            val detected=identifier.identifyLanguage(text).await()
            val from=TranslateLanguage.fromLanguageTag(detected)?:return@withPermit null
            val to=TranslateLanguage.fromLanguageTag(target)?:return@withPermit null
            if(from==to){synchronized(cache){cache[key]=text};return@withPermit text}
            val translator=Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(from).setTargetLanguage(to).build())
            try{
                translator.downloadModelIfNeeded(DownloadConditions.Builder().build()).await()
                val value=translator.translate(text).await()
                synchronized(cache){cache[key]=value}
                value
            }finally{translator.close()}
        }catch(e:CancellationException){throw e}catch(_:Exception){null}
        finally{identifier.close()}
    }
}
/** State belongs to the details screen, not to a recyclable lazy-list cell. */
internal class WorkCommentState{
    val discussions=mutableStateMapOf<String,WorkDiscussion>()
    val translations=mutableStateMapOf<String,String>()
    val pending=mutableSetOf<String>()
    var loading by mutableStateOf(true)
    var moreLoading by mutableStateOf(false)
    var visible by mutableIntStateOf(12)
    var official by mutableStateOf<String?>(null)
    val rows:List<WorkComment> by derivedStateOf{discussions.values.flatMap{it.comments}.distinctBy{it.key}}
}
@Composable internal fun rememberWorkComments(work:Work,known:List<Work>):WorkCommentState{
    val state=remember(work.url){WorkCommentState()}
    LaunchedEffect(work.url){
        state.loading=true
        try{
            WorkCommentsRepository.load(work,known){d->state.discussions[d.url]=d}
        }finally{state.loading=false}
    }
    state.official?.let{url->OfficialCommunityDialog(url,extraHost=Sources.host(url)){state.official=null}}
    return state
}
@Composable internal fun WorkCommentsDialog(work:Work,known:List<Work>,onClose:()->Unit){
    Dialog(onDismissRequest=onClose,properties=DialogProperties(usePlatformDefaultWidth=false)){
        Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.surface){
            val state=rememberWorkComments(work,known)
            val scope=rememberCoroutineScope()
            val language=LocalAppLanguage.current
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal=16.dp,vertical=8.dp)){
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                    Text(tr("Comentarios"),Modifier.weight(1f),style=MaterialTheme.typography.titleLarge)
                    IconButton(onClick=onClose){Icon(Icons.Outlined.Close,tr("Cerrar"))}
                }
                LazyColumn(Modifier.weight(1f).fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(10.dp)){
                    workComments(state,scope,language,work)
                }
            }
        }
    }
}
internal fun LazyListScope.workComments(state:WorkCommentState,scope:CoroutineScope,language:String,work:Work){
    // Individual lazy items: only visible comments and their media are measured.
    val rows=state.rows
    items(rows.take(state.visible),key={"comment:"+it.key}){comment->
        val key=language+"|"+comment.key
        LaunchedEffect(key){
            if(key !in state.translations&&state.pending.add(key)){
                // Keep the work alive for the details screen even when the cell scrolls away.
                scope.launch{
                    try{
                        val translated=withContext(Dispatchers.Default){CommentTranslation.translate(comment.body,language)}
                        state.translations[key]=translated?:comment.body
                    }finally{state.pending.remove(key)}
                }
            }
        }
        CommentCard(comment,state.translations[key]){state.official=it}
    }
    if(rows.size>state.visible||state.discussions.values.any{it.next!=null})item("comments-more"){
        TextButton(enabled=!state.moreLoading,onClick={
            state.visible+=12
            if(state.visible>rows.size&&!state.moreLoading){
                state.moreLoading=true
                scope.launch{
                    try{
                        val snapshot=state.discussions.values.filter{it.next!=null}.toList()
                        for(d in snapshot){
                            val next=WorkCommentsRepository.more(d)?:continue
                            if(next.status in setOf(Status.OK,Status.EMPTY)){
                                state.discussions[d.url]=d.copy(comments=(d.comments+next.comments).distinctBy{it.key},
                                    next=next.next?.takeIf{it!=d.next})
                            }
                        }
                    }finally{state.moreLoading=false}
                }
            }
        }){Text(tr("Más comentarios"))}
    }
    if(!state.loading&&rows.isNotEmpty())item("comment-write"){
        TextButton(onClick={state.official=state.discussions.values.firstOrNull{it.comments.isNotEmpty()}?.url?:work.url}){
            Text(tr("Comentar en la fuente"))
        }
    }
}
@Composable private fun CommentCard(c:WorkComment,translated:String?,onOfficial:(String)->Unit){
    var original by remember(c.key){mutableStateOf(false)}
    Surface(color=MaterialTheme.colorScheme.surface.copy(alpha=.6f),shape=MaterialTheme.shapes.medium){
        Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(7.dp)){
            Row(verticalAlignment=Alignment.CenterVertically){
                c.avatar?.let{AsyncImage(it,null,Modifier.size(34.dp).clip(CircleShape),contentScale=ContentScale.Crop);Spacer(Modifier.width(8.dp))}
                Column(Modifier.weight(1f).clickable{c.profile?.let(onOfficial)}){
                    Text(c.author.ifBlank{c.source},style=MaterialTheme.typography.titleSmall)
                    Text(c.source,style=MaterialTheme.typography.labelSmall)
                }
            }
            Text(if(!original)translated?:c.body else c.body)
            if(translated!=null&&translated!=c.body){
                TextButton(onClick={original=!original}){Text(tr(if(original)"Mostrar traducción" else "Mostrar original"))}
            }
            if(c.media.isNotEmpty())LazyRow(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                items(c.media){url->
                    if(url.substringBefore('?').substringAfterLast('.').lowercase() in setOf("mp4","webm","mp3","ogg"))
                        TextButton(onClick={onOfficial(c.discussion)}){Text("▶")}
                    else AsyncImage(url,null,Modifier.width(160.dp).height(110.dp).clickable{onOfficial(c.discussion)},contentScale=ContentScale.Fit)
                }
            }
            Row(verticalAlignment=Alignment.CenterVertically){
                TextButton(onClick={onOfficial(c.discussion)}){Icon(Icons.Outlined.FavoriteBorder,null);c.likes?.let{Text(" "+it)}}
                TextButton(onClick={onOfficial(c.discussion)}){Text(tr("Responder en la fuente"))}
            }
        }
    }
}
