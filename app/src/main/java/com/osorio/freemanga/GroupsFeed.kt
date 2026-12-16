package com.osorio.freemanga

import android.annotation.SuppressLint
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebResourceRequest
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.OkHttpClient
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.util.concurrent.TimeUnit

internal data class CommunityGroup(val name:String,val url:String,val source:String,val banner:String?=null,
    val avatar:String?=null,val description:String="",val followers:String?=null,val works:List<Work> = emptyList(),
    val detailLoaded:Boolean=false)
internal data class CommunityReply(val name:String,val avatar:String?,val body:String,val media:List<String>,val profile:String?=null)
internal data class CommunityPost(val url:String,val source:String,val author:String,val avatar:String?,
    val title:String,val body:String,val media:List<String>,val likes:String?=null,val comments:String?=null,
    val profile:String?=null,val replies:List<CommunityReply> = emptyList())
internal data class CommunityPage<T>(val items:List<T>,val next:String?,val status:Status)
internal object CommunityVisibility{
    fun verified(w:Work)=w.genres.any{GenreTags.isGenre(GenreTags.key(it))}
    fun allows(group:CommunityGroup,enabled:Set<String>):Boolean{
        if(!ContentVisibility.groupAllowed(group.name+" "+group.description,enabled))return false
        if(enabled.containsAll(ContentVisibility.categories))return true
        // Do not display unknown covers or a group with restricted projects.
        return group.detailLoaded&&group.works.isNotEmpty()&&group.works.all{
            verified(it)&&ContentVisibility.allows(it,enabled)
        }
    }
    fun allows(post:CommunityPost,enabled:Set<String>):Boolean=
        ContentVisibility.groupAllowed(post.title+" "+post.body,enabled)
}
internal class CommunitySearchState{
    var groups by mutableStateOf<List<CommunityGroup>>(emptyList())
    var posts by mutableStateOf<List<CommunityPost>>(emptyList())
    var loading by mutableStateOf(false)
    var queryGroups by mutableStateOf<List<CommunityGroup>>(emptyList())
    var allowGroup: (CommunityGroup) -> Boolean = { false }
    var hasMore by mutableStateOf(false)
    var requestMore:()->Unit={}
    var openGroup:(CommunityGroup)->Unit={}
    var openPost:(CommunityPost)->Unit={}
}

internal object GroupsRepository {
    private val client=OkHttpClient.Builder().callTimeout(15,TimeUnit.SECONDS).followRedirects(false).build()
    private val permit=Semaphore(3)
    private val groupPermit=Semaphore(2)
    private val zona=Sources.all.first{it.name=="ZonaTMO"}
    private val dex=Sources.all.first{it.name=="MangaDex"}
    private val groupPath=Regex("/groups/\\d+/[^/]+/?")
    private val workPath=Regex("/library/[^/]+/\\d+/[^/]+/?")
    private val uuid=Regex("[a-fA-F0-9-]{36}")
    const val zonaForum="https://zonatmo.org/comunidad"
    const val dexForum="https://forums.mangadex.org/"
    private suspend fun get(url:String,accept:String="text/html")=permit.withPermit{
        fetchPublic(client,url,accept,6_000_000L,sameHostRedirects=true)
    }
    fun official(url:String):Boolean=Sources.host(url) in setOf("zonatmo.org","mangadex.org","forums.mangadex.org","auth.mangadex.org")
    private fun image(el:Element?)=el?.let(PublishedImages::imageUrl)
    private fun link(el:Element?,host:String)=el?.absUrl("href")?.takeIf{Sources.host(it)==host}
    private fun count(el:Element?,attribute:String):String?=el?.let{
        (it.attr(attribute).ifBlank{it.text()}).trim().takeIf{v->v.matches(Regex("[0-9][0-9., ]{0,15}"))}
    }
    private fun media(el:Element):List<String> = (el.select("img").filterNot{
        it.closest(".avatar,.user-avatar,.profile-avatar,.message-avatar,[class*=emoji]")!=null
    }.mapNotNull(PublishedImages::imageUrl)+el.select("video[src],video source[src],audio[src],audio source[src],a[href]").mapNotNull{
        val url=it.absUrl(if(it.tagName()=="a")"href" else "src")
        url.takeIf{u->PublishedImages.validUrl(u)&&(it.tagName()!="a"||u.substringBefore('?').substringAfterLast('.').lowercase() in
            setOf("png","jpg","jpeg","webp","gif","mp4","webm","mp3","ogg","pdf"))}
    }).distinct().take(16)
    private fun clean(doc:Document){doc.select("script,iframe,aside,nav,footer,[role=advertisement]").remove()}
    internal fun parseZonaGroups(html:String,url:String):List<CommunityGroup>{
        val doc=Jsoup.parse(html,url);clean(doc)
        return doc.select("a[href]").mapNotNull{a->
            val target=a.absUrl("href");val path=target.toHttpUrlOrNull()?.encodedPath.orEmpty()
            if(Sources.host(target)!="zonatmo.org"||!groupPath.matches(path))return@mapNotNull null
            val name=a.selectFirst("h2,h3,h4,h5,.group-name,.name")?.text()?.takeIf{it.isNotBlank()}
                ?:a.selectFirst("img[alt]")?.attr("alt")?.takeIf{it.isNotBlank()}
                ?:a.text().replace(Regex("\\s+\\d+\\s+(UPLOADER|SCANLATION).*",RegexOption.IGNORE_CASE),"").trim()
            if(name.isBlank())return@mapNotNull null
            CommunityGroup(name.take(160),target,"ZonaTMO",
                image(a.selectFirst("img[class*=banner],img[class*=cover]")),image(a.selectFirst("img")))
        }.distinctBy{CatalogPolicy.canonical(it.url)}
    }
    private fun zonaWorks(doc:Document):List<Work>{
        return doc.select("a[href]").mapNotNull{a->
            val url=a.absUrl("href");val path=url.toHttpUrlOrNull()?.encodedPath.orEmpty()
            if(Sources.host(url)!="zonatmo.org"||!workPath.matches(path))return@mapNotNull null
            val img=a.selectFirst("img")
            val title=a.selectFirst("h2,h3,h4,h5,.title,.manga-title,.project-title")?.text()?.takeIf(PublishedTitle::valid)
                ?:a.attr("title").takeIf(PublishedTitle::valid)
                ?:img?.attr("alt")?.takeIf(PublishedTitle::valid)
                ?:a.text().takeIf(PublishedTitle::valid)
                ?:return@mapNotNull null
            Work(title.take(240),url,"ZonaTMO",image(img),"es",category=path.split('/').getOrNull(2).orEmpty())
        }.distinctBy{CatalogPolicy.canonical(it.url)}.take(30)
    }
    suspend fun groups(language:String,cursor:String?,name:String?=null):CommunityPage<CommunityGroup>{
        if(language=="es" && name==null){
            val url=cursor?:"https://zonatmo.org/groups"
            if(Sources.host(url)!="zonatmo.org"||url.toHttpUrlOrNull()?.encodedPath?.trimEnd('/')!="/groups")return CommunityPage(emptyList(),null,Status.ERROR)
            val r=get(url)
            if(r.status!=Status.OK)return CommunityPage(emptyList(),null,r.status)
            val doc=Jsoup.parse(r.body,r.finalUrl?:url)
            val next=CatalogNavigation.next(doc,zona,url)
                ?:doc.select("a[href]").map{it.absUrl("href")}.firstOrNull{u->
                    val target=u.toHttpUrlOrNull()
                    Sources.host(u)=="zonatmo.org"&&target?.encodedPath?.trimEnd('/')=="/groups"&&
                        target.queryParameter("page")?.toIntOrNull()==(url.toHttpUrlOrNull()?.queryParameter("page")?.toIntOrNull()?:1)+1
                }
            return CommunityPage(parseZonaGroups(r.body,r.finalUrl?:url),next,Status.OK)
        }
        val offset=cursor?.toIntOrNull()?.coerceAtLeast(0)?:0
        val url="https://api.mangadex.org/group".toHttpUrl().newBuilder().addQueryParameter("limit","30")
            .addQueryParameter("offset",offset.toString()).addQueryParameter("order[createdAt]","desc")
            .apply { if (!name.isNullOrBlank()) addQueryParameter("name", name) }.build().toString()
        val r=get(url,"application/json")
        if(r.status!=Status.OK)return CommunityPage(emptyList(),null,r.status)
        return runCatching{
            val json=JSONObject(r.body);val rows=json.getJSONArray("data")
            val items=rows.objects().mapNotNull{row->
                val id=row.optString("id");val a=row.optJSONObject("attributes")?:return@mapNotNull null
                val langs=a.optJSONArray("focusedLanguages")?.let{ar->(0 until ar.length()).map{ar.optString(it)}}.orEmpty()
                if(!uuid.matches(id)||a.optString("name").isBlank()||(name==null&&langs.isNotEmpty()&&langs.none{DiscoveryLanguage.base(it)==language}))return@mapNotNull null
                CommunityGroup(a.optString("name"),"https://mangadex.org/group/$id","MangaDex",description=a.optString("description").takeIf{it!="null"}.orEmpty())
            }
            val next=(offset+rows.length()).takeIf{rows.length()>0&&it<json.optInt("total")}
            CommunityPage(items,next?.toString(),Status.OK)
        }.getOrElse{CommunityPage(emptyList(),null,Status.ERROR)}
    }
    suspend fun details(group:CommunityGroup,language:String,known:Map<String,Work> = emptyMap()):CommunityGroup=groupPermit.withPermit{
        if(group.source=="ZonaTMO"){
            val r=get(group.url)
            if(r.status!=Status.OK)return@withPermit group
            val doc=Jsoup.parse(r.body,r.finalUrl?:group.url);clean(doc)
            val banner=image(doc.selectFirst("img[class*=banner], .group-banner img, .group-cover img, img[class*=header-cover]"))
            val avatar=image(doc.selectFirst("img[class*=avatar], .group-avatar img, .group-logo img"))
                ?:doc.selectFirst("meta[property=og:image]")?.absUrl("content")?.takeIf(PublishedImages::validUrl)
            val description=doc.selectFirst("meta[property=og:description]")?.attr("content")?:doc.selectFirst("main p")?.text().orEmpty()
            val followers=doc.selectFirst("[data-followers-count], .followers-count")?.let{count(it,"data-followers-count")}
            val raw=zonaWorks(doc).take(12)
            val classified=coroutineScope{raw.map{work->async{
                val cached=known[CatalogPolicy.canonical(work.url)]
                val merged=cached?.let{CatalogPolicy.mergeMetadata(work,it)}?:work
                if(CommunityVisibility.verified(merged)&&ContentVisibility.restricted(merged.genres).isNotEmpty())merged else permit.withPermit{
                    val metadata=publicWorkMetadata(client,zona,merged)
                    metadata.works.firstOrNull()?.takeIf{metadata.reason==null}?:merged.copy(genres=emptyList())
                }
            }}.awaitAll()}
            return@withPermit group.copy(banner=banner?:group.banner,avatar=avatar?:group.avatar,description=description.take(500),
                followers=followers,works=classified,detailLoaded=true)
        }
        val id=group.url.toHttpUrlOrNull()?.pathSegments?.getOrNull(1)?.takeIf{uuid.matches(it)}?:return@withPermit group
        val url="https://api.mangadex.org/chapter".toHttpUrl().newBuilder().addQueryParameter("limit","100")
            .addQueryParameter("groups[]",id).addQueryParameter("order[publishAt]","desc")
            .addQueryParameter("contentRating[]","safe").addQueryParameter("contentRating[]","suggestive")
            .apply{(if(language=="pt")listOf("pt-br","pt")else listOf(language)).forEach{addQueryParameter("translatedLanguage[]",it)}}.build().toString()
        val r=get(url,"application/json")
        if(r.status!=Status.OK)return@withPermit group
        return@withPermit runCatching{
            val ids=JSONObject(r.body).getJSONArray("data").objects().flatMap{row->
                row.optJSONArray("relationships")?.objects().orEmpty().filter{it.optString("type")=="manga"}.map{it.optString("id")}
            }.filter{uuid.matches(it)}.distinct().take(24)
            if(ids.isEmpty())return@runCatching group.copy(detailLoaded=true)
            val known=ids.map{Work("Manga","https://mangadex.org/title/$it","MangaDex")}
            val result=permit.withPermit{MangaDexExtractor(client,language).refreshKnown(known)}
            group.copy(works=DiscoveryRanking.ordered(result.works.mapNotNull{DiscoveryLanguage.project(it,language)}),
                detailLoaded=result.status==Status.OK)
        }.getOrDefault(group)
    }
    private fun postLink(a:Element,host:String):String?{
        val url=link(a,host)?:return null
        val path=url.toHttpUrlOrNull()?.encodedPath.orEmpty()
        return url.takeIf{if(host=="zonatmo.org")path.matches(Regex("/(?:comunidad|posts|post|publicacion|publicaciones)/[^/]+/?"))
            else path.startsWith("/threads/")&&path!="/threads/"}
    }
    internal fun parsePosts(html:String,url:String,source:String):List<CommunityPost>{
        val doc=Jsoup.parse(html,url);clean(doc)
        val host=Sources.host(url)?:return emptyList()
        val rows=if(source=="ZonaTMO")doc.select("article[data-post-id], [data-post-id], .community-post, .post-card, article.post, article:has(a[href*=/comunidad/])")
            else doc.select(".structItem--thread, article.message--post, article[data-content^=post-]")
        return rows.mapNotNull{row->
            val href=row.select("a[href]").firstNotNullOfOrNull{postLink(it,host)}?:return@mapNotNull null
            val title=row.selectFirst(".structItem-title a, .post-title, h2,h3")?.text().orEmpty()
            val bodyNode=row.selectFirst(".post-content,.post-body,.post-text,.publication-content,.message-body,.bbWrapper")
            val body=bodyNode?.text().orEmpty()
            if(title.isBlank()&&body.isBlank())return@mapNotNull null
            val author=row.selectFirst("a.username,.post-author,.author-name,a[href^=/u/],a[href^=/members/]")
            val authorName=author?.text().orEmpty()
            val profile=link(author,host)
            val avatar=image(row.selectFirst("img.avatar,.avatar img,.user-avatar img,img[class*=avatar]"))
            val likes=count(row.selectFirst("[data-likes-count],.likes-count,.reaction-count"),"data-likes-count")
            val comments=count(row.selectFirst("[data-comments-count],.comments-count,.structItem-cell--meta dd"),"data-comments-count")
            CommunityPost(href,source,authorName,avatar,title,body.take(8000),bodyNode?.let(::media).orEmpty(),likes,comments,profile)
        }.distinctBy{it.url}
    }
    suspend fun posts(language:String,cursor:String?):CommunityPage<CommunityPost>{
        val source=if(language=="es")"ZonaTMO" else "MangaDex"
        val url=cursor?:if(language=="es")zonaForum else dexForum
        val host=if(language=="es")"zonatmo.org" else "forums.mangadex.org"
        if(Sources.host(url)!=host)return CommunityPage(emptyList(),null,Status.ERROR)
        val r=get(url)
        if(r.status!=Status.OK)return CommunityPage(emptyList(),null,r.status)
        val doc=Jsoup.parse(r.body,r.finalUrl?:url)
        val rows=parsePosts(r.body,r.finalUrl?:url,source)
        // For XenForo only follow a real published forum or new-posts link.
        val next=doc.select("a[rel=next],a.pageNav-jump--next").firstNotNullOfOrNull{link(it,host)}
            ?:if(source=="MangaDex"&&rows.isEmpty())doc.select("a[href]").firstNotNullOfOrNull{a->
                val u=link(a,host)?:return@firstNotNullOfOrNull null
                val name=a.text().lowercase()
                u.takeIf{it!=url&&((language=="pt"&&("portugu" in name||"brasil" in name))||
                    (language=="en"&&("new posts" in name||"manga discussion" in name||"general discussion" in name)))}
            }else null
        return CommunityPage(rows,next?.takeIf{it!=url},Status.OK)
    }
    suspend fun discussion(post:CommunityPost):CommunityPost{
        if(!official(post.url))return post
        val r=get(post.url)
        if(r.status!=Status.OK)return post
        val doc=Jsoup.parse(r.body,r.finalUrl?:post.url);clean(doc)
        val rows=doc.select(".comment-item,.comment-card,[data-comment-id],article.message--post")
        val replies=rows.mapNotNull{row->
            val author=row.selectFirst("a.username,.comment-author,.author-name,a[href^=/u/],a[href^=/members/]")
            val body=row.selectFirst(".comment-body,.comment-content,.message-body,.bbWrapper")?:return@mapNotNull null
            val text=body.text()
            if(text.isBlank()&&media(body).isEmpty())return@mapNotNull null
            CommunityReply(author?.text().orEmpty(),image(row.selectFirst("img.avatar,.avatar img,img[class*=avatar]")),
                text.take(10000),media(body),link(author,Sources.host(post.url).orEmpty()))
        }.take(100)
        return post.copy(replies=replies)
    }
}

@Composable internal fun ClubsScreen(enabledContent:Set<String> = emptySet(),communitySearch:CommunitySearchState?=null,knownWorks:List<Work> = emptyList(),active:Boolean,isSaved:(Work)->Boolean,onWork:(Work)->Unit,onSave:(Work)->Unit,onSettings:()->Unit){
    val context=LocalContext.current
    val language=LocalAppLanguage.current
    val prefs=remember{context.getSharedPreferences("followed-clubs",0)}
    val followed=remember{mutableStateListOf<CommunityGroup>().apply{
        runCatching{JSONArray(prefs.getString("groups","[]")).objects().forEach{
            if(it.optString("source") in setOf("ZonaTMO","MangaDex"))add(CommunityGroup(it.getString("title"),it.getString("url"),it.getString("source")))
        }}
    }}
    fun toggle(g:CommunityGroup){
        val old=followed.firstOrNull{it.url==g.url}
        if(old!=null)followed.remove(old)else followed.add(g)
        val json=JSONArray();followed.forEach{json.put(JSONObject().put("title",it.name).put("url",it.url).put("source",it.source))}
        prefs.edit().putString("groups",json.toString()).apply()
    }
    val groups=remember(language){mutableStateListOf<CommunityGroup>().apply{
        runCatching{JSONArray(context.getSharedPreferences("groups-cache-v3",0).getString(language,"[]")).objects().forEach{
            val url=it.getString("url");val source=it.getString("source")
            if(GroupsRepository.official(url)&&source in setOf("ZonaTMO","MangaDex")){
                val works=it.optJSONArray("works")?.objects().orEmpty().mapNotNull{w->runCatching{CatalogStore.decodeWork(w)}.getOrNull()}
                add(CommunityGroup(it.getString("name"),url,source,it.optString("banner").ifBlank{null},
                    it.optString("avatar").ifBlank{null},it.optString("description"),it.optString("followers").ifBlank{null},works,it.optBoolean("classified")))
            }
        }}
    }}
    val posts=remember(language){mutableStateListOf<CommunityPost>()}
    var groupCursor by remember(language){mutableStateOf<String?>(null)}
    var postCursor by remember(language){mutableStateOf<String?>(null)}
    var moreGroups by remember(language){mutableStateOf(true)}
    var morePosts by remember(language){mutableStateOf(true)}
    var groupError by remember(language){mutableStateOf(false)}
    var postError by remember(language){mutableStateOf(false)}
    var loading by remember(language){mutableStateOf(false)}
    var filter by remember{mutableStateOf("Todos")}
    var officialPage by remember{mutableStateOf<String?>(null)}
    var selected by remember{mutableStateOf<CommunityPost?>(null)}
    val list=rememberLazyListState()
    val scope=rememberCoroutineScope()
    val hydrated=remember(language){mutableStateMapOf<String,CommunityGroup>().apply{groups.filter{it.detailLoaded}.forEach{put(it.url,it)}}}
    val known=remember(knownWorks){knownWorks.associateBy{CatalogPolicy.canonical(it.url)}}
    val pending=remember(language){mutableStateMapOf<String,Boolean>()}
    val visitedGroups=remember(language){mutableSetOf<String>()}
    val visitedPosts=remember(language){mutableSetOf<String>()}
    fun persistGroups(){
        val json=JSONArray()
        groups.take(100).forEach{raw->
            val g=hydrated[raw.url]?:raw
            val works=JSONArray();g.works.take(20).forEach{works.put(CatalogStore.encodeWork(it))}
            json.put(JSONObject().put("name",g.name).put("url",g.url).put("source",g.source)
                .put("banner",g.banner.orEmpty()).put("avatar",g.avatar.orEmpty()).put("description",g.description)
                .put("followers",g.followers.orEmpty()).put("classified",g.detailLoaded).put("works",works))
        }
        context.getSharedPreferences("groups-cache-v3",0).edit().putString(language,json.toString()).apply()
    }
    fun hydrate(rows:List<CommunityGroup>){
        rows.filter{it.url !in hydrated&&pending.put(it.url,true)==null}.forEach{g->scope.launch{
            try{val result=GroupsRepository.details(g,language,known);hydrated[g.url]=result;if(result.detailLoaded)persistGroups()}
            finally{pending.remove(g.url)}
        }}
    }
    fun load(){if(loading||!active)return
        loading=true
        scope.launch{
            try{
                coroutineScope{
                    if(moreGroups)launch{
                        val cursor=groupCursor
                        if(!visitedGroups.add(cursor.orEmpty())){moreGroups=false;return@launch}
                        val result=GroupsRepository.groups(language,cursor)
                        groupError=result.status!=Status.OK
                        if(groupError){visitedGroups.remove(cursor.orEmpty());moreGroups=false}
                        else{
                            groups.addAll(result.items.filter{g->groups.none{it.url==g.url}})
                            groupCursor=result.next;moreGroups=result.next!=null
                            hydrate(groups.filter{it.url !in hydrated}.take(6));persistGroups()
                        }
                    }
                    if(morePosts)launch{
                        // Follow at most two real empty directory pages to reach a forum list.
                        repeat(2){
                            if(!morePosts)return@launch
                            val cursor=postCursor
                            if(!visitedPosts.add(cursor.orEmpty())){morePosts=false;return@launch}
                            val result=GroupsRepository.posts(language,cursor)
                            postError=result.status!=Status.OK
                            if(postError){visitedPosts.remove(cursor.orEmpty());morePosts=false;return@launch}
                            posts.addAll(result.items.filter{p->posts.none{it.url==p.url}})
                            postCursor=result.next;morePosts=result.next!=null
                            if(result.items.isNotEmpty())return@launch
                        }
                    }
                }
            }finally{loading=false}
        }
    }
    LaunchedEffect(active,language){if(active&&visitedGroups.isEmpty())load()}
    val verifiedGroups=(groups+followed).distinctBy{it.url}.map{hydrated[it.url]?:it}
        .filter{CommunityVisibility.allows(it,enabledContent)}
    val verifiedPosts=posts.filter{CommunityVisibility.allows(it,enabledContent)}
    val visibleGroups=if(filter=="Seguidos")verifiedGroups.filter{g->followed.any{it.url==g.url}} else verifiedGroups
    val visiblePosts=if(filter=="Seguidos")emptyList() else verifiedPosts
    val entries=buildList<Any>{
        val count=maxOf(visibleGroups.size,visiblePosts.size)
        for(i in 0 until count){visibleGroups.getOrNull(i)?.let{add(it)};visiblePosts.getOrNull(i)?.let{add(it)}}
    }
    SideEffect{
        communitySearch?.let{state->
            state.allowGroup = { ContentVisibility.groupAllowed(it.name + " " + it.description, enabledContent) }
            state.groups = (groups + followed).distinctBy { it.url }
                .filter { ContentVisibility.groupAllowed(it.name + " " + it.description, enabledContent) }
                .map { group -> if (CommunityVisibility.allows(hydrated[group.url] ?: group, enabledContent)) group
                    else group.copy(banner = null, avatar = null, works = emptyList()) }
            state.posts=verifiedPosts
            state.loading=loading||pending.isNotEmpty()
            state.hasMore=moreGroups||morePosts
            state.requestMore={load()}
            state.openGroup={officialPage=it.url}
            state.openPost={selected=it}
        }
    }
    LaunchedEffect(active,list,filter,entries.size,loading,moreGroups,morePosts,hydrated.size,groups.size){
        if(!active)return@LaunchedEffect
        snapshotFlow{list.layoutInfo.visibleItemsInfo.lastOrNull()?.index?:0}.collect{last->
            if(last>=entries.size-10){
                val waiting=(if(filter=="Seguidos")followed else groups).filter{it.url !in hydrated&&it.url !in pending}
                if(pending.size<4&&waiting.isNotEmpty())hydrate(waiting.take(6-pending.size))
                else if(!loading&&pending.isEmpty()&&waiting.isEmpty()&&filter=="Todos"&&(moreGroups||morePosts))load()
            }
        }
    }
    LazyColumn(Modifier.fillMaxSize(),state=list,contentPadding=PaddingValues(start=16.dp,end=16.dp,top=56.dp+WindowInsets.statusBars.asPaddingValues().calculateTopPadding(),bottom=84.dp),
        verticalArrangement=Arrangement.spacedBy(16.dp)){
        item("controls"){
            Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                    listOf("Todos","Seguidos").forEach{name->FilterChip(filter==name,{filter=name},label={Text(tr(name))});Spacer(Modifier.width(6.dp))}
                    Spacer(Modifier.weight(1f));IconButton(onClick=onSettings){Icon(Icons.Outlined.Settings,tr("Ajustes"))}
                }
            }
        }
        items(entries,key={if(it is CommunityGroup)"group:"+it.url else "post:"+(it as CommunityPost).url}){item->
            if(item is CommunityGroup){
                val group=hydrated[item.url]?:item
                Panel{
                    group.banner?.let{AsyncImage(it,null,Modifier.fillMaxWidth().height(112.dp).clip(RoundedCornerShape(12.dp)),contentScale=ContentScale.Crop)}
                    Row(verticalAlignment=Alignment.CenterVertically){
                        group.avatar?.let{AsyncImage(it,null,Modifier.size(44.dp).clip(RoundedCornerShape(22.dp)),contentScale=ContentScale.Crop);Spacer(Modifier.width(8.dp))}
                        Column(Modifier.weight(1f).clickable{officialPage=group.url}){
                            Text(group.name,style=MaterialTheme.typography.titleMedium)
                            Text(group.source+(group.followers?.let{" · "+it}?: ""),style=MaterialTheme.typography.labelSmall)
                        }
                        val saved=followed.any{it.url==group.url}
                        IconButton(onClick={toggle(group)}){Icon(if(saved)Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder,tr(if(saved)"Dejar de seguir" else "Seguir grupo"))}
                    }
                    if(group.description.isNotBlank())Text(group.description,style=MaterialTheme.typography.bodySmall,maxLines=3)
                    val allowedWorks=group.works.filter{CommunityVisibility.verified(it)&&ContentVisibility.allows(it,enabledContent)}
                    if(allowedWorks.isNotEmpty())LazyRow(horizontalArrangement=Arrangement.spacedBy(9.dp)){
                        items(allowedWorks,key=CatalogStore::workKey){w->WorkCover(w,Modifier.width(104.dp).height(148.dp),isSaved(w),{onWork(w)},{onSave(w)})}
                    }else if(!group.detailLoaded&&item.url !in hydrated){
                        Row(horizontalArrangement=Arrangement.spacedBy(9.dp)){
                            repeat(3){Box(Modifier.weight(1f).height(112.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant))}
                        }
                    }
                }
            }else{
                val post=item as CommunityPost
                CommunityPostCard(post,onOpen={selected=post},onOfficial={officialPage=it})
            }
        }
        if(filter=="Todos"&&visiblePosts.isEmpty())item("community"){
            Panel{
                Text(if(language=="es")"ZonaTMO · Comunidad" else "MangaDex · Forum",style=MaterialTheme.typography.titleMedium)
                Text(tr("Abrir comunidad en la app"),style=MaterialTheme.typography.bodySmall)
                TextButton(onClick={officialPage=if(language=="es")GroupsRepository.zonaForum else GroupsRepository.dexForum}){Text(tr("Ver publicaciones"))}
            }
        }
        if(entries.isEmpty()&&!loading)item("empty"){Text(tr(if(filter=="Seguidos")"Aún no sigues grupos." else "Sin grupos para esta búsqueda."))}
        if(groupError||postError)item("retry"){
            TextButton(onClick={if(groupError)moreGroups=true;if(postError)morePosts=true;load()}){Text(tr("Reintentar"))}
        }
    }
    selected?.let{post->
        var detail by remember(post.url){mutableStateOf(post)}
        LaunchedEffect(post.url){detail=GroupsRepository.discussion(post)}
        Dialog(onDismissRequest={selected=null},properties=DialogProperties(usePlatformDefaultWidth=false)){
            Surface(Modifier.fillMaxSize().safeDrawingPadding()){
                LazyColumn(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(14.dp)){
                    item{Row(verticalAlignment=Alignment.CenterVertically){IconButton(onClick={selected=null}){Icon(Icons.Outlined.Close,tr("Cerrar"))};Text(post.source)}}
                    item{CommunityPostCard(detail,onOpen={officialPage=post.url},onOfficial={officialPage=it})}
                    items(detail.replies){reply->
                        Panel{
                            Row(verticalAlignment=Alignment.CenterVertically){
                                reply.avatar?.let{AsyncImage(it,null,Modifier.size(34.dp).clip(RoundedCornerShape(17.dp)));Spacer(Modifier.width(8.dp))}
                                Text(reply.name,Modifier.clickable{reply.profile?.let{officialPage=it}},style=MaterialTheme.typography.titleSmall)
                            }
                            Text(reply.body);CommunityMedia(reply.media){officialPage=post.url}
                        }
                    }
                    item{Button(onClick={officialPage=post.url}){Text(tr("Comentar o reaccionar"))}}
                }
            }
        }
    }
    officialPage?.let{url->OfficialCommunityDialog(url){officialPage=null}}
}

@Composable private fun CommunityMedia(media:List<String>,onOpen:()->Unit){
    if(media.isEmpty())return
    LazyRow(horizontalArrangement=Arrangement.spacedBy(8.dp)){
        items(media){url->
            val ext=url.substringBefore('?').substringAfterLast('.').lowercase()
            if(ext in setOf("mp4","webm","mp3","ogg","pdf")){
                OutlinedButton(onClick=onOpen){Icon(Icons.Outlined.PlayArrow,null);Text(tr("Abrir archivo"))}
            }else AsyncImage(url,null,Modifier.width(220.dp).height(145.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick=onOpen),contentScale=ContentScale.Fit)
        }
    }
}

@Composable private fun CommunityPostCard(post:CommunityPost,onOpen:()->Unit,onOfficial:(String)->Unit){
    Panel{
        Row(verticalAlignment=Alignment.CenterVertically){
            post.avatar?.let{AsyncImage(it,null,Modifier.size(40.dp).clip(RoundedCornerShape(20.dp)),contentScale=ContentScale.Crop);Spacer(Modifier.width(8.dp))}
            Column(Modifier.weight(1f).clickable{post.profile?.let(onOfficial)}){
                Text(post.author.ifBlank{post.source},style=MaterialTheme.typography.titleSmall)
                Text(post.source,style=MaterialTheme.typography.labelSmall)
            }
        }
        if(post.title.isNotBlank())Text(post.title,Modifier.clickable(onClick=onOpen),style=MaterialTheme.typography.titleMedium)
        if(post.body.isNotBlank())Text(post.body,Modifier.clickable(onClick=onOpen),maxLines=9)
        CommunityMedia(post.media){onOfficial(post.url)}
        Row(verticalAlignment=Alignment.CenterVertically){
            TextButton(onClick={onOfficial(post.url)}){Icon(Icons.Outlined.FavoriteBorder,null);Text(post.likes?.let{" "+it}?:tr("Reaccionar"))}
            TextButton(onClick=onOpen){Icon(Icons.Outlined.ChatBubbleOutline,null);Text(post.comments?.let{" "+it}?:tr("Comentarios"))}
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable internal fun OfficialCommunityDialog(url:String,extraHost:String?=null,publishedReader:Boolean=false,onClose:()->Unit){
    // The publisher's own sign-in and reaction UI remains authoritative.
    // No native credential fields, JS bridge, cookie export or fabricated write endpoints.
    if(publishedReader){if(!PublishedExternalReader.allowed(url))return}
    else if(!GroupsRepository.official(url)&&!(extraHost!=null&&Sources.host(url)==extraHost&&Sources.match(url)!=null))return
    var web by remember{mutableStateOf<WebView?>(null)}
    var title by remember{mutableStateOf(Sources.host(url).orEmpty())}
    val diagnostics=remember(url){ReaderWebDiagnostics()}
    var showDiagnostics by remember(url){mutableStateOf(false)}
    LaunchedEffect(web,publishedReader){
        val view=web?:return@LaunchedEffect
        if(!publishedReader)return@LaunchedEffect
        while(true){
            if(view.progress>=80)diagnostics.sample(view)
            delay(1800)
        }
    }
    val initial=Sources.host(url)
    fun permitted(value:String):Boolean{
        if(publishedReader)return PublishedExternalReader.permitsNavigation(url,value)
        val host=Sources.host(value)
        return if(extraHost!=null&&initial==extraHost&&extraHost !in setOf("mangadex.org","forums.mangadex.org"))host==extraHost else if(initial=="zonatmo.org")host=="zonatmo.org" else host in setOf("mangadex.org","forums.mangadex.org","auth.mangadex.org")
    }
    Dialog(onDismissRequest=onClose,properties=DialogProperties(usePlatformDefaultWidth=false)){
        BackHandler{if(web?.canGoBack()==true)web?.goBack()else onClose()}
        Surface(Modifier.fillMaxSize().safeDrawingPadding()){
            Column{
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                    IconButton(onClick={if(web?.canGoBack()==true)web?.goBack()else onClose()}){Icon(Icons.Outlined.ArrowBack,tr("Volver"))}
                    Text(title,Modifier.weight(1f),maxLines=1)
                    if(publishedReader)IconButton(onClick={showDiagnostics=!showDiagnostics}){Icon(Icons.Outlined.Info,tr("Diagnóstico del lector"))}
                    IconButton(onClick={diagnostics.clear();web?.reload()}){Icon(Icons.Outlined.Refresh,tr("Reintentar"))}
                    IconButton(onClick=onClose){Icon(Icons.Outlined.Close,tr("Cerrar"))}
                }
                if(publishedReader&&showDiagnostics)ReaderDiagnosticsPanel(diagnostics)
                AndroidView(factory={ctx->WebView(ctx).apply{
                    web=this
                    settings.javaScriptEnabled=true;settings.domStorageEnabled=true
                    settings.allowFileAccess=false;settings.allowContentAccess=false
                    settings.mixedContentMode=WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    settings.javaScriptCanOpenWindowsAutomatically=false
                    CookieManager.getInstance().setAcceptCookie(true)
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this,false)
                    webViewClient=object:WebViewClient(){
                        override fun shouldOverrideUrlLoading(view:WebView,request:WebResourceRequest):Boolean {
                            val blocked=request.isForMainFrame&&!permitted(request.url.toString())
                            if(publishedReader&&blocked)diagnostics.record("Navigation blocked",Sources.host(request.url.toString()).orEmpty())
                            return blocked
                        }
                        override fun onPageFinished(view:WebView,url:String){
                            if(publishedReader){diagnostics.record("Page finished",Sources.host(url).orEmpty());diagnostics.sample(view)}
                        }
                        override fun onReceivedHttpError(view:WebView,request:WebResourceRequest,response:android.webkit.WebResourceResponse){
                            if(publishedReader)diagnostics.record("HTTP "+response.statusCode,
                                (if(request.isForMainFrame)"Document · " else "Resource · ")+Sources.host(request.url.toString()).orEmpty())
                        }
                        override fun onReceivedError(view:WebView,request:WebResourceRequest,error:android.webkit.WebResourceError){
                            if(publishedReader)diagnostics.record("Network "+error.errorCode,
                                (if(request.isForMainFrame)"Document · " else "Resource · ")+Sources.host(request.url.toString()).orEmpty())
                        }
                        override fun onReceivedSslError(view:WebView,handler:android.webkit.SslErrorHandler,error:android.net.http.SslError){
                            handler.cancel()
                            if(publishedReader)diagnostics.record("TLS error",Sources.host(error.url).orEmpty())
                        }
                    }
                    webChromeClient=object:WebChromeClient(){
                        override fun onConsoleMessage(message:android.webkit.ConsoleMessage):Boolean{
                            if(publishedReader)diagnostics.console(message)
                            return true
                        }
                        override fun onReceivedTitle(view:WebView?,value:String?){title=Sources.host(view?.url.orEmpty()).orEmpty()+" · "+value.orEmpty()}
                    }
                    loadUrl(url)
                }},modifier=Modifier.weight(1f).fillMaxWidth())
            }
        }
    }
    DisposableEffect(Unit){onDispose{web?.stopLoading();web?.destroy();web=null;CookieManager.getInstance().flush()}}
}

internal fun LazyListScope.communitySearchResults(state:CommunitySearchState,query:String,ink:androidx.compose.ui.graphics.Color){
    val q = CatalogPolicy.titleKey(query)
    fun score(title: String) = CatalogPolicy.titleScoreKeys(listOf(CatalogPolicy.titleKey(title)), q)
    val groups = (state.groups + state.queryGroups).distinctBy { it.url }
        .map { it to score(it.name) }.filter { it.second > 0 }.sortedByDescending { it.second }.map { it.first }
    val posts = state.posts.filter { score(it.title) > 0 || score(it.author) > 0 ||
        (q.length >= 3 && CatalogPolicy.titleKey(it.body).contains(q)) }
    item("community-count"){Text(tr("Resultados")+" · "+(groups.size+posts.size),color=ink)}
    if(groups.isNotEmpty()){
        item("community-groups"){Text(tr("Grupos"),color=ink,style=MaterialTheme.typography.titleMedium)}
        val lanes=if(groups.size>3)2 else 1
        for(lane in 0 until lanes)item("community-group-lane:"+lane){
            LazyRow(horizontalArrangement=Arrangement.spacedBy(9.dp)){
                items(groups.filterIndexed{i,_->i%lanes==lane},key={it.url}){group->
                    Surface(Modifier.width(170.dp).clickable{state.openGroup(group)},shape=MaterialTheme.shapes.medium){
                        Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                            (group.banner?:group.avatar)?.let{AsyncImage(it,null,Modifier.fillMaxWidth().height(78.dp),contentScale=ContentScale.Crop)}
                            Text(group.name,maxLines=2,style=MaterialTheme.typography.titleSmall)
                            Text(group.source,style=MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }
    if(posts.isNotEmpty()){
        item("community-posts"){Text(tr("Publicaciones"),color=ink,style=MaterialTheme.typography.titleMedium)}
        val lanes=if(posts.size>3)2 else 1
        for(lane in 0 until lanes)item("community-post-lane:"+lane){
            LazyRow(horizontalArrangement=Arrangement.spacedBy(9.dp)){
                items(posts.filterIndexed{i,_->i%lanes==lane},key={it.url}){post->
                    Box(Modifier.width(248.dp)){
                        CommunityPostCard(post,onOpen={state.openPost(post)},onOfficial={state.openPost(post)})
                    }
                }
            }
        }
    }
}
