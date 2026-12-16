package com.osorio.freemanga

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject
import org.jsoup.Jsoup
import java.util.concurrent.TimeUnit

internal data class ReaderPost(val id: String, val author: String, val text: String,
    val replyId: String? = null, val replyCount: Int = 0)
private data class Discussion(val source: String, val url: String, val chapter: Boolean,
    val cursor: String? = null, val parent: String? = null) {
    val key get() = "$url|${cursor.orEmpty()}|${parent.orEmpty()}"
}
private data class DiscussionPage(val posts: List<ReaderPost>, val next: Discussion?)

private object ReaderDiscussion {
    private val client = OkHttpClient.Builder().callTimeout(10, TimeUnit.SECONDS).followRedirects(false).build()
    private val pageSuffix = Regex("/page-?\\d+/?$")

    suspend fun first(work: Work, current: ChapterLink?, editions: List<Work>): List<Pair<Discussion, DiscussionPage>> =
        withContext(Dispatchers.IO) {
            val targets = CatalogPolicy.unique(listOf(work) + editions.filter { EditionCompatibility.sameWork(work, it) })
                .take(5).map { Discussion(it.source, it.url, false) } +
                listOfNotNull(current?.let { Discussion(it.source, it.url, true) })
            targets.map { target -> async {
                val page = if (target.source == "MangaDex") dexThread(target)?.let { page(it) } else page(target)
                target to (page ?: DiscussionPage(emptyList(), null))
            } }.awaitAll()
        }

    private suspend fun dexThread(target: Discussion): Discussion? {
        val id = target.url.toHttpUrlOrNull()?.pathSegments?.getOrNull(1)
            ?.takeIf(MangaDexSupport.uuid::matches) ?: return null
        val kind = if (target.chapter) "chapter" else "manga"
        val response = fetchPublic(client, "https://api.mangadex.org/statistics/$kind/$id", "application/json",
            sameHostRedirects = true)
        if (response.status != Status.OK) return null
        val thread = runCatching { JSONObject(response.body).optJSONObject("statistics")?.optJSONObject(id)
            ?.optJSONObject("comments")?.optLong("threadId") }.getOrNull()?.takeIf { it > 0 } ?: return null
        return target.copy(url = "https://forums.mangadex.org/threads/$thread")
    }

    private fun webtoon(target: Discussion): DiscussionPage {
        val empty = DiscussionPage(emptyList(), null)
        val episodeUrl = target.url.toHttpUrlOrNull() ?: return empty
        if (!target.chapter || !episodeUrl.encodedPath.endsWith("/viewer") ||
            Sources.match(target.url)?.name != "WEBTOON") return empty
        val title = EpisodeIndex.workId(target.url) ?: return empty
        val episode = EpisodeIndex.webtoonEpisode(target.url) ?: return empty
        val series = if (episodeUrl.pathSegments.getOrNull(1) == "canvas") "c" else "w"
        val locale = when (episodeUrl.pathSegments.firstOrNull()) {
            "es" -> "SPANISH"; "fr" -> "FRENCH"; "de" -> "GERMAN"
            "id" -> "INDONESIAN"; "th" -> "THAI"; "zh-hant" -> "TRADITIONAL_CHINESE"
            else -> "ENGLISH"
        }
        val base = "https://www.webtoons.com/p/api/community/v2/".toHttpUrl().newBuilder()
        val parent = target.parent
        if (parent == null) base.addPathSegment("posts")
        else base.addPathSegment("post").addPathSegment(parent).addPathSegment("child-posts")
        val url = base.addQueryParameter("pageId", "${series}_${title}_$episode")
            .addQueryParameter("pinRepresentation", "none")
            .addQueryParameter("displayBlindCommentAsService", "false")
            .addQueryParameter("prevSize", "0").addQueryParameter("nextSize", "20")
            .addQueryParameter("withCursor", "false")
            .apply { target.cursor?.let { addQueryParameter("cursor", it) } }.build()
        val request = Request.Builder().url(url).header("Accept", "application/json")
            .header("Service-Ticket-Id", "epicom").header("Service-Type", "GW")
            .header("Platform", "WEB_PC").header("Language", locale).build()
        return runCatching { client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@use empty
            val payload = JSONObject(response.peekBody(2_000_000).string()).optJSONObject("result") ?: return@use empty
            val posts = payload.optJSONArray("posts")?.objects().orEmpty().mapNotNull { row ->
                val id = row.optString("id").takeIf { it.length in 1..180 } ?: return@mapNotNull null
                val text = Jsoup.parseBodyFragment(row.optString("body")).text().trim().take(10_000)
                if (text.isBlank()) return@mapNotNull null
                ReaderPost("WEBTOON|$id", row.optJSONObject("createdBy")?.optString("name").orEmpty().ifBlank { "WEBTOON" },
                    text, id, row.optInt("activeChildPostCount"))
            }
            val cursor = payload.optJSONObject("pagination")?.optString("next")?.takeIf { it.length in 1..240 }
            DiscussionPage(posts, cursor?.let { target.copy(cursor = it) })
        } }.getOrDefault(empty)
    }

    suspend fun page(target: Discussion): DiscussionPage = withContext(Dispatchers.IO) {
        if (target.source == "WEBTOON" && target.chapter) return@withContext webtoon(target)
        val host = Sources.host(target.url)
        val supported = if (target.source == "MangaDex") host == "forums.mangadex.org"
            else Sources.match(target.url)?.name == target.source
        if (!supported) return@withContext DiscussionPage(emptyList(), null)
        val response = fetchPublic(client, target.url, "text/html", 5_000_000L, sameHostRedirects = true)
        if (response.status != Status.OK) return@withContext DiscussionPage(emptyList(), null)
        val url = response.finalUrl ?: target.url
        val doc = Jsoup.parse(response.body, url)
        val path = url.toHttpUrlOrNull()?.encodedPath.orEmpty().replace(pageSuffix, "").trimEnd('/')
        val posts = doc.select("article.message--post,[data-comment-id],li.comment,article.comment,.comment-item,.comment-card,.wcc_comment").mapNotNull { row ->
            val body = row.selectFirst(".bbWrapper,.comment-content,.comment-body,.comment-text,.comment-message,.wcc_text")?.clone()
                ?: return@mapNotNull null
            body.select("blockquote,.bbCodeBlock--quote,.replies,[data-comment-id],script").remove()
            val text = body.text().trim().take(10_000).takeIf(String::isNotBlank) ?: return@mapNotNull null
            val name = row.selectFirst("a.username,.comment-author,.author-name,.user-name,.comment-user,.wcc_nickname")
                ?.text().orEmpty().ifBlank { target.source }
            val id = row.attr("data-comment-id").ifBlank { row.id() }.ifBlank { "$name|${text.hashCode()}" }
            ReaderPost("$host|$path|$id", name, text)
        }.distinctBy(ReaderPost::id)
        val next = doc.select("a[rel=next],a.pageNav-jump--next,.comments-pagination a.next")
            .map { it.absUrl("href") }.firstOrNull { link ->
                Sources.host(link) == host && link != url &&
                    link.toHttpUrlOrNull()?.encodedPath.orEmpty().replace(pageSuffix, "").trimEnd('/') == path
            }
        DiscussionPage(posts, next?.let { target.copy(url = it) })
    }
}

@Composable
internal fun ReaderComments(work: Work, chapter: ChapterLink?, editions: List<Work>) {
    val chapterKey = chapter?.let(CatalogPolicy::chapterKey)
    var rows by remember(work.url, chapterKey) { mutableStateOf(emptyList<Pair<Discussion, ReaderPost>>()) }
    var next by remember(work.url, chapterKey) { mutableStateOf(emptyList<Discussion>()) }
    var loading by remember(work.url, chapterKey) { mutableStateOf(true) }
    var request by remember(work.url, chapterKey) { mutableIntStateOf(0) }
    var thread by remember(work.url, chapterKey) { mutableStateOf<Discussion?>(null) }
    val activeThread = thread
    val visited = remember(work.url, chapterKey, activeThread) { mutableSetOf<String>() }
    val state = rememberLazyListState()
    LaunchedEffect(work.url, chapterKey, activeThread, request) {
        loading = true
        try {
            val pages = if (request == 0 && activeThread == null) ReaderDiscussion.first(work, chapter, editions) else {
                val targets = (if (request == 0) listOfNotNull(activeThread) else next)
                    .filter { visited.add(it.key) }.take(6)
                withContext(Dispatchers.IO) {
                    targets.map { discussion -> async { discussion to ReaderDiscussion.page(discussion) } }.awaitAll()
                }
            }
            rows = (rows + pages.flatMap { (discussion, page) ->
                page.posts.map { discussion to it }
            }).distinctBy { it.second.id }
            next = pages.mapNotNull { it.second.next }.filter { it.key !in visited }.distinct()
        } finally {
            loading = false
        }
    }
    AutoPage(true, !loading && next.isNotEmpty(), request, { state.nearEnd() }) { request++ }
    LazyColumn(Modifier.fillMaxSize(), state = state, verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(bottom = 14.dp)) {
        if (activeThread != null) item("reply-back") {
            TextButton(onClick = { rows = emptyList(); next = emptyList(); request = 0; thread = null }) {
                Text(tr("Volver"), color = Color.White)
            }
        }
        items(rows, key = { it.second.id }) { (discussion, post) ->
            Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(post.author, color = Color.White, style = MaterialTheme.typography.titleSmall)
                Text(discussion.source + " · " + tr(if (discussion.chapter) "Capítulo" else "Obra"),
                    color = Color.White.copy(alpha = .7f), style = MaterialTheme.typography.labelSmall)
                Text(post.text, color = Color.White)
                if (post.replyId != null && post.replyCount > 0 && activeThread == null) {
                    TextButton(onClick = {
                        rows = emptyList()
                        next = emptyList()
                        request = 0
                        thread = discussion.copy(cursor = null, parent = post.replyId)
                    }) { Text(tr("Respuestas") + " · " + post.replyCount, color = Color.White) }
                }
                HorizontalDivider(color = Color.White.copy(alpha = .19f))
            }
        }
        if (loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        if (rows.isEmpty() && !loading && next.isEmpty()) item { EndOfResults(Color.White) }
    }
}
