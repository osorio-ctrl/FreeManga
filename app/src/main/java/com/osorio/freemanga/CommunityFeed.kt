package com.osorio.freemanga

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import okhttp3.OkHttpClient
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.text.Normalizer
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

internal data class Article(val title: String, val url: String, val tags: List<String>, val summary: String, val date: Long, val image:String?=null, val media:List<NewsMedia> = emptyList(), val paragraphs:List<String> = emptyList())
internal data class Club(val title: String, val url: String, val source: String)
internal data class Clubs(val items: List<Club>, val next: List<String>, val unavailable: Set<String> = emptySet())

internal object CommunityFeed {
    private val client = OkHttpClient.Builder().callTimeout(12, TimeUnit.SECONDS).followRedirects(false).build()
    private const val newsFeed = "https://www.animenewsnetwork.com/news/rss.xml?ann-edition=w"
    val directories = listOf(Club("Grupos de LectorTMO", "https://lectortmo.online/grupos", "LectorTMO"),
        Club("Grupos de ZonaTMO", "https://zonatmo.org/groups", "ZonaTMO"))
    val forum = "https://zonatmo.org/comunidad"
    val initialClubs = listOf(
        Club("Insomnio Colectivo", "https://lectortmo.online/grupos/insomnio-colectivo", "LectorTMO"),
        Club("Shadow Scan", "https://lectortmo.online/grupos/shadow-scan", "LectorTMO"),
        Club("DARK KNIGHTS TEAM", "https://zonatmo.org/groups/43/dark-knights-team", "ZonaTMO"),
        Club("MiyagiComics", "https://zonatmo.org/groups/73/miyagi-sensei", "ZonaTMO")
    )

    fun cachedNews(context:Context)=parseNews(context.getSharedPreferences("community-cache",0).getString("rss","").orEmpty())
    suspend fun news(context: Context): List<Article> {
        val response = fetchPublic(client, newsFeed, "application/rss+xml, application/xml")
        val prefs = context.getSharedPreferences("community-cache", 0)
        if (response.status == Status.OK) {
            val articles = parseNews(response.body)
            if (articles.isNotEmpty()) {
                prefs.edit().putString("rss", response.body).apply()
                return articles
            }
        }
        return parseNews(prefs.getString("rss", "").orEmpty())
    }

    fun parseNews(body: String): List<Article> = Jsoup.parse(body, "", Parser.xmlParser()).select("item").mapNotNull { row ->
        val url = row.selectFirst("link")?.text().orEmpty()
        val title = row.selectFirst("title")?.text().orEmpty()
        if (Sources.host(url) != "animenewsnetwork.com" || title.isBlank()) return@mapNotNull null
        val date = runCatching {
            ZonedDateTime.parse(row.selectFirst("pubDate")?.text().orEmpty(), DateTimeFormatter.RFC_1123_DATE_TIME).toEpochSecond()
        }.getOrDefault(0)
        val description=Jsoup.parse(row.selectFirst("description")?.text().orEmpty(),url)
        val media=NewsMediaParser.feedMedia(row,url)
        val image=media.firstOrNull{it.kind==NewsMediaKind.IMAGE||it.kind==NewsMediaKind.GIF}?.url
            ?: description.selectFirst("img")?.absUrl("src")?.takeIf(PublishedImages::validUrl)
        Article(title,url,row.select("category").eachText(),description.text(),date,image,media,NewsMediaParser.feedParagraphs(row,url))
    }.distinctBy(Article::url).sortedByDescending(Article::date)

    suspend fun clubs(pages: List<String>): Clubs = coroutineScope {
        val replies = pages.map { page -> async {
            val directory = directories.firstOrNull { allowedDirectory(page, it) } ?: return@async Clubs(emptyList(), emptyList())
            val response = fetchPublic(client, page, "text/html", 5_000_000L)
            if (response.status != Status.OK) return@async Clubs(emptyList(), emptyList(), setOf(directory.source))
            val doc = Jsoup.parse(response.body, page)
            val path = if (directory.source == "ZonaTMO") Regex("/groups/\\d+/[^/]+/?") else Regex("/grupos/[^/]+/?")
            val items = doc.select("main a[href], a[href]").mapNotNull { link ->
                val url = link.absUrl("href")
                val target = url.toHttpUrlOrNull() ?: return@mapNotNull null
                if (target.host != page.toHttpUrlOrNull()?.host || !path.matches(target.encodedPath)) return@mapNotNull null
                val title = link.selectFirst("h2,h3,h4,h5,[title]")?.let { it.text().ifBlank { it.attr("title") } }
                    ?.takeIf(String::isNotBlank) ?: link.selectFirst("img[alt]")?.attr("alt")?.takeIf(String::isNotBlank)
                    ?: link.text().substringBefore(" Grupo ").take(100)
                title.takeIf(String::isNotBlank)?.let { Club(it, url, directory.source) }
            }.distinctBy(Club::url)
            val current = page.toHttpUrlOrNull()?.queryParameter("page")?.toIntOrNull() ?: 1
            val next = doc.select("a[rel=next], .pagination a[href], .pager a[href], a.page-link[href]")
                .map { it.absUrl("href") }.filter { it != page && allowedDirectory(it, directory) }
                .mapNotNull { link -> link.toHttpUrlOrNull()?.queryParameter("page")?.toIntOrNull()
                    ?.takeIf { it > current }?.let { it to link } }
                .minByOrNull { it.first }?.second
            Clubs(items, listOfNotNull(next), if (items.isEmpty()) setOf(directory.source) else emptySet())
        } }.map { it.await() }
        Clubs(replies.flatMap(Clubs::items), replies.flatMap(Clubs::next), replies.flatMap(Clubs::unavailable).toSet())
    }

    fun isClubLink(raw: String): Boolean {
        val url = raw.toHttpUrlOrNull() ?: return false
        return directories.any { directory ->
            val directoryUrl = directory.url.toHttpUrlOrNull() ?: return@any false
            Sources.host(raw) != null && Sources.host(raw) == Sources.host(directory.url) &&
                url.encodedPath.trimEnd('/').startsWith(directoryUrl.encodedPath.trimEnd('/') + "/")
        }
    }

    private fun allowedDirectory(page: String, directory: Club): Boolean {
        val url = page.toHttpUrlOrNull() ?: return false
        val root = directory.url.toHttpUrlOrNull() ?: return false
        return Sources.host(page) == Sources.host(directory.url) && url.encodedPath.trimEnd('/') == root.encodedPath.trimEnd('/')
    }

    private fun words(text: String) = " " + Normalizer.normalize(text, Normalizer.Form.NFD).lowercase()
        .replace(Regex("\\p{M}+"), "").replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim() + " "

    fun matchesNews(article: Article, anime: Boolean, manga: Boolean): Boolean {
        if (anime && manga) return true
        val text = words(article.tags.joinToString(" ") + " " + article.title + " " + article.summary)
        return (anime && listOf(" anime ", " animated ", " animation ").any { it in text }) ||
            (manga && listOf(" manga ", " manhwa ", " manhua ", " webtoon ", " comics ").any { it in text })
    }

    fun about(article: Article, works: List<Work>): Boolean {
        val text = words(article.title + " " + article.summary)
        return works.any { work ->
            (listOf(work.title) + work.aliases).map(::words).any { title -> title.trim().length >= 4 && title in text }
        }
    }
}

@Composable internal fun ClubsScreen(
    open: (String) -> Unit, queries: List<String>, topSpace: Dp, bottomSpace: Dp,
    onOpenWork: (Work) -> Unit, isSaved: (Work) -> Boolean, onSave: (Work) -> Unit, enabledContent: Set<String>,
    known: WorkIdentity,
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("followed-clubs", 0) }
    fun decode(raw: String) = runCatching { JSONArray(raw).objects().map {
        Club(it.getString("title"), it.getString("url"), it.getString("source"))
    } }.getOrDefault(emptyList())
    fun encode(entries: List<Club>) = JSONArray(entries.map {
        JSONObject().put("title", it.title).put("url", it.url).put("source", it.source)
    }).toString()
    var followed by remember { mutableStateOf(decode(prefs.getString("groups", "[]").orEmpty())) }
    val cache = remember { context.getSharedPreferences("community-cache", 0) }
    var clubs by remember { mutableStateOf(decode(cache.getString("clubs", "[]").orEmpty())
        .ifEmpty { CommunityFeed.initialClubs }) }
    val boards = remember { mutableStateMapOf<String, ClubBoard?>() }
    fun showBoard(raw: ClubBoard?): ClubBoard? = raw?.copy(works = raw.works.map { candidate ->
        known.editions(candidate).firstOrNull { CatalogStore.workKey(it) == CatalogStore.workKey(candidate) }
            ?.let { CatalogPolicy.mergeMetadata(candidate, it) } ?: candidate
    })
    var selected by remember { mutableStateOf<Club?>(null) }
    var discussion by remember { mutableStateOf<ClubPost?>(null) }
    var filter by remember { mutableStateOf("Todos") }
    var loadPages by remember { mutableStateOf(CommunityFeed.directories.map(Club::url)) }
    var next by remember { mutableStateOf(emptyList<String>()) }
    var failed by remember { mutableStateOf(emptySet<String>()) }
    val visited = remember { mutableSetOf<String>() }
    val list = rememberLazyListState()
    val forumState = rememberLazyListState()
    var forum by remember { mutableStateOf(ClubForum()) }
    var forumRequest by remember { mutableIntStateOf(0) }
    var forumLoading by remember { mutableStateOf(false) }
    val forumActive = filter == "Foro"
    val initialForumLoaded = remember { mutableStateOf(false) }
    val forumPages = remember { mutableSetOf<String>() }
    LaunchedEffect(queries) { list.scrollToItem(0); forumState.scrollToItem(0) }
    LaunchedEffect(loadPages) {
        if (loadPages.isEmpty()) return@LaunchedEffect
        val result = CommunityFeed.clubs(loadPages)
        visited += loadPages
        clubs = (clubs + result.items).distinctBy(Club::url)
        if (result.items.isNotEmpty()) cache.edit().putString("clubs", encode(clubs.take(300))).apply()
        next = result.next.filterNot { it in visited }
        failed = result.unavailable
        loadPages = emptyList()
    }
    LaunchedEffect(forumActive, forumRequest) {
        if (!forumActive || (forumRequest == 0 && initialForumLoaded.value)) return@LaunchedEffect
        val cursor = forum.next
        forumLoading = true
        try {
            val page = CommunityBoards.forum(cursor)
            if (cursor != null) forumPages.add(cursor)
            forum = page.copy(posts = (forum.posts + page.posts).distinctBy(ClubPost::url),
                next = page.next?.takeUnless { it in forumPages })
            initialForumLoaded.value = true
        } finally { forumLoading = false }
    }
    val zona = LocalZonaCatalog.current
    val zonaMetadata = zona?.metadata?.collectAsState()?.value.orEmpty()
    val visible = (if (filter == "Seguidos") followed else clubs).filter { club ->
        val board = showBoard(boards[club.url])
        (queries.isEmpty() || queries.any { SearchQueries.groupMatches(club.title, it) }) &&
            ContentPreferences.allowsCommunity(club.title + " " + board?.description.orEmpty(),
                board?.works.orEmpty().map { mergeZonaMetadata(it, zonaMetadata) }, enabledContent)
    }
    val posts = forum.posts.filter { post ->
        (queries.isEmpty() || queries.any { SearchQueries.groupMatches("${post.title} ${post.author} ${post.body}", it) }) &&
            ContentPreferences.allowsCommunity("${post.title} ${post.author} ${post.body}",
                post.works.map { mergeZonaMetadata(it, zonaMetadata) }, enabledContent)
    }
    val state = if (forumActive) forumState else list
    AutoPage(forumActive, !forumLoading && forum.next != null, forum.next, { forumState.nearEnd() }) { forumRequest++ }
    AutoPage(!forumActive, filter == "Todos" && loadPages.isEmpty() && next.isNotEmpty(), next,
        { list.nearEnd() }) { loadPages = next }

    LazyColumn(Modifier.fillMaxSize(), state = state,
        contentPadding = PaddingValues(top = topSpace, bottom = bottomSpace), verticalArrangement = Arrangement.spacedBy(13.dp)) {
        item("filters") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                listOf("Todos", "Seguidos", "Foro").forEach { name ->
                    FilterChip(filter == name, { filter = name }, label = { Text(tr(name)) })
                }
            }
        }
        if (forumActive) {
            items(posts, key = ClubPost::url) { post ->
                CommunityPostCard(post, enabledContent, onOpenWork, isSaved, onSave, { discussion = post }, open)
            }
            if (forumLoading) item("loading") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            if (posts.isEmpty() && initialForumLoaded.value && !forumLoading && forum.next == null) item("end") {
                if (forum.failed) TextButton(onClick = { forumRequest++ }) { Text(tr("Reintentar")) }
                else EndOfResults()
            }
        } else {
            items(visible, key = Club::url) { club ->
                LaunchedEffect(club.url) {
                    if (!boards.containsKey(club.url)) boards[club.url] = CommunityBoards.board(club)
                }
                Panel(horizontalPadding = 0.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).clickable { selected = club }.padding(6.dp)) {
                                Text(club.title, style = MaterialTheme.typography.titleSmall)
                                Text(club.source, style = MaterialTheme.typography.labelSmall)
                            }
                            val saved = followed.any { it.url == club.url }
                            IconButton(onClick = {
                                followed = if (saved) followed.filterNot { it.url == club.url } else followed + club
                                prefs.edit().putString("groups", encode(followed)).apply()
                            }) {
                                Icon(if (saved) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder,
                                    tr(if (saved) "Dejar de seguir" else "Seguir grupo"))
                            }
                        }
                        ClubWorks(showBoard(boards[club.url])?.works.orEmpty(), enabledContent, onOpenWork, isSaved, onSave)
                    }
                }
            }
            if (loadPages.isNotEmpty()) item("loading") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            if (visible.isEmpty() && loadPages.isEmpty() && (next.isEmpty() || filter == "Seguidos")) item("end") {
                if (filter == "Todos" && failed.isNotEmpty()) TextButton(onClick = {
                    visited.clear()
                    loadPages = CommunityFeed.directories.map(Club::url)
                }) { Text(tr("Reintentar")) } else EndOfResults()
            }
        }
    }
    selected?.let { club ->
        LaunchedEffect(club.url) {
            if (boards[club.url] == null) boards[club.url] = CommunityBoards.board(club)
        }
        ClubDetailDialog(club, showBoard(boards[club.url]), boards.containsKey(club.url), enabledContent,
            onOpenWork = { selected = null; onOpenWork(it) }, isSaved, onSave, onDiscussion = { discussion = it },
            open = open, onClose = { selected = null })
    }
    discussion?.let { post ->
        ClubDiscussionDialog(post, enabledContent, onOpenWork = { discussion = null; selected = null; onOpenWork(it) },
            isSaved, onSave, open) { discussion = null }
    }
}

@Composable internal fun NewsScreen(
    articles: List<Article>, loading: Boolean, anime: Boolean, manga: Boolean,
    onAnime: () -> Unit, onManga: () -> Unit, onArticle: (Article) -> Unit,
    topSpace: Dp, bottomSpace: Dp,
) {
    val list = rememberLazyListState()
    var window by remember(anime, manga) { mutableIntStateOf(18) }
    AutoPage(true, !loading && window < articles.size, window, { list.nearEnd() }) { window += 18 }
    LazyColumn(Modifier.fillMaxSize(), state = list,
        verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(top = topSpace, bottom = bottomSpace)) {
        item("filters") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                FilterChip(anime, onAnime, label = { Text(tr("Anime")) })
                FilterChip(manga, onManga, label = { Text(tr("Manga")) })
            }
        }
        if (loading && articles.isEmpty()) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        if (!loading && articles.isEmpty()) item { EndOfResults() }
        items(articles.take(window), key = Article::url) { article -> NewsArticleCard(article) { onArticle(article) } }
    }
}
