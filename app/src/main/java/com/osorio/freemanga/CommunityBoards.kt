package com.osorio.freemanga

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.util.concurrent.TimeUnit

internal data class ClubReply(val id: String, val author: String, val body: String, val media: List<NewsMedia>)
internal data class ClubPost(val url: String, val title: String, val author: String, val body: String,
    val media: List<NewsMedia> = emptyList(), val works: List<Work> = emptyList(), val replies: List<ClubReply> = emptyList(),
    val nextReplies: String? = null)
internal data class ClubForum(val posts: List<ClubPost> = emptyList(), val next: String? = null, val failed: Boolean = false)
internal data class ClubBoard(val description: String, val works: List<Work>, val posts: List<ClubPost>,
    val nextProjects: String? = null)
internal data class ClubProjects(val works: List<Work>, val next: String?)

internal object CommunityBoards {
    private val client = OkHttpClient.Builder().callTimeout(12, TimeUnit.SECONDS).followRedirects(false).build()
    private val limits = kotlinx.coroutines.sync.Semaphore(3)
    private const val zona = "https://zonatmo.org/comunidad"
    private const val dex = "https://forums.mangadex.org/whats-new/posts/"
    private val releasePath = Regex("/library/(manga|manhwa|manhua)/[0-9]+/[^/]+/?")
    private val webtoonPath = Regex("/[a-z-]+/[^/]+/[^/]+/list/?")
    private val zonaTopic = Regex("/comunidad/posts/[0-9]+/?")
    private val dexThread = Regex("/threads/(?:[^/]*\\.)?[0-9]+(?:/page-[0-9]+)?/?")

    private suspend fun get(url: String) = limits.let { semaphore ->
        semaphore.acquire()
        try { fetchPublic(client, url, "text/html", 6_000_000L, sameHostRedirects = true) }
        finally { semaphore.release() }
    }

    fun canOpen(url: String): Boolean = validTopic(url) || isForum(url)

    private fun validTopic(url: String): Boolean {
        val path = url.toHttpUrlOrNull()?.encodedPath ?: return false
        return when (Sources.host(url)) {
            "zonatmo.org" -> zonaTopic.matches(path)
            "forums.mangadex.org" -> dexThread.matches(path)
            else -> false
        }
    }

    private fun isForum(url: String): Boolean {
        val path = url.toHttpUrlOrNull()?.encodedPath ?: return false
        return when (Sources.host(url)) {
            "zonatmo.org" -> path.trimEnd('/') == "/comunidad"
            "forums.mangadex.org" -> path.startsWith("/whats-new/posts")
            else -> false
        }
    }

    private fun work(url: String, label: String, cover: String? = null, adult: Boolean = false): Work? {
        val source = Sources.match(url) ?: return null
        val path = url.toHttpUrlOrNull()?.encodedPath ?: return null
        val valid = when (source.name) {
            "ZonaTMO" -> releasePath.matches(path)
            "MangaDex" -> WorkReferences.fromUrl(url)?.startsWith("md:") == true
            "WEBTOON" -> webtoonPath.matches(path) && EpisodeIndex.isSeriesLink(url, source)
            "MGeko", "Uchuujin Mangas" -> Regex("/(?:manga|manhwa|manhua|series)/[^/]+/?").matches(path)
            else -> false
        }
        if (!valid || !PublishedTitle.valid(label)) return null
        return Work(label, url.substringBefore('#'), source.name, cover?.takeIf(PublishedImages::validUrl),
            when (source.name) { "ZonaTMO", "Uchuujin Mangas" -> "es"; "MGeko" -> "en"; else -> ReadingLanguages.webtoonLanguage(url) },
            category = path.split('/').getOrNull(2).orEmpty(),
            ranks = if (adult) mapOf("publisher:adult" to 1) else emptyMap())
    }

    private fun projects(doc: Element): List<Work> = doc.select("a[href]").mapNotNull { anchor ->
        val image = anchor.selectFirst("img")
        val label = sequenceOf(anchor.selectFirst(".thumbnail-title h4, h2, h3, h4, h5, .manga-title, .project-title")?.text(),
            anchor.attr("title"), image?.attr("alt"), anchor.text())
            .filterNotNull().firstOrNull(PublishedTitle::valid) ?: return@mapNotNull null
        work(anchor.absUrl("href"), label, image?.let(PublishedImages::imageUrl),
            anchor.closest("[data-zt-adult]")?.attr("data-zt-adult") == "1")
    }.let(CatalogPolicy::unique).take(32)

    suspend fun board(club: Club): ClubBoard? {
        if (!CommunityFeed.isClubLink(club.url)) return null
        val response = get(club.url)
        if (response.status != Status.OK) return null
        return boardFromHtml(response.body, response.finalUrl ?: club.url)
    }

    fun boardFromHtml(html: String, url: String): ClubBoard {
        val doc = Jsoup.parse(html, url)
        val desc = doc.selectFirst("meta[property=og:description]")?.attr("content").orEmpty()
        val projectArea = listOf("#proyectos", ".zt-gproj", ".group-projects").firstNotNullOfOrNull(doc::selectFirst)
            ?: doc.selectFirst("main")
        val works = projectArea?.let(::projects).orEmpty()
        val nextProjects = projectArea?.select("a[href]")?.map { it.absUrl("href") }
            ?.firstOrNull { isGroupCatalog(it, url) }
        val rows = doc.select(".comments-list, .group-comments, .community-post")
        val replies = rows.flatMap(::htmlReplies).distinctBy(ClubReply::id)
        val posts = if (replies.isEmpty()) emptyList() else listOf(
            ClubPost(url, "Comentarios", "", "", replies = replies)
        )
        return ClubBoard(desc.take(560), works, posts, nextProjects)
    }

    private fun isGroupCatalog(url: String, group: String): Boolean {
        val target = url.toHttpUrlOrNull() ?: return false
        val series = group.toHttpUrlOrNull() ?: return false
        val id = series.pathSegments.getOrNull(1)?.takeIf { it.isNotBlank() && it.all(Char::isDigit) } ?: return false
        return Sources.host(url) == "zonatmo.org" && Sources.host(group) == "zonatmo.org" &&
            series.pathSegments.firstOrNull() == "groups" && target.encodedPath.trimEnd('/') == "/biblioteca" &&
            target.queryParameter("group") == id
    }

    suspend fun moreProjects(group: Club, cursor: String): ClubProjects {
        if (!isGroupCatalog(cursor, group.url)) return ClubProjects(emptyList(), null)
        val response = get(cursor)
        val page = response.finalUrl ?: cursor
        if (response.status != Status.OK || !isGroupCatalog(page, group.url)) return ClubProjects(emptyList(), null)
        val doc = Jsoup.parse(response.body, page)
        val current = page.toHttpUrlOrNull()?.queryParameter("page")?.toIntOrNull() ?: 1
        val next = doc.select("a[rel=next], .pagination a[href], .pager a[href]").map { it.absUrl("href") }
            .filter { isGroupCatalog(it, group.url) }
            .mapNotNull { link -> link.toHttpUrlOrNull()?.queryParameter("page")?.toIntOrNull()
                ?.takeIf { it > current }?.let { it to link } }.minByOrNull { it.first }?.second
        return ClubProjects(doc.selectFirst("main")?.let(::projects).orEmpty(), next)
    }

    private fun props(doc: Document): JSONObject? = doc.selectFirst("#app[data-page]")?.attr("data-page")
        ?.let { runCatching { JSONObject(it).optJSONObject("props") }.getOrNull() }

    private fun publicText(raw: String, base: String): Pair<String, List<NewsMedia>> {
        val body = Jsoup.parseBodyFragment(raw, base).body()
        body.select("script, style, blockquote, [hidden], [aria-hidden=true]").remove()
        val refs = NewsMediaParser.refs(body)
        return body.wholeText().trim().take(10_000) to refs
    }

    private fun zonaReplies(rows: List<JSONObject>): List<ClubReply> {
        fun row(node: JSONObject, depth: Int): List<ClubReply> {
            if (depth > 5) return emptyList()
            val uid = node.optLong("id").takeIf { it > 0 } ?: return emptyList()
            val (text, media) = publicText(node.optString("content"), zona)
            val author = node.optJSONObject("user")?.optString("name").orEmpty()
            val post = ClubReply("zt:$uid", author, text, media)
            return listOf(post) + node.optJSONArray("replies")?.objects().orEmpty().flatMap { row(it, depth + 1) }
        }
        return rows.flatMap { row(it, 0) }.distinctBy(ClubReply::id)
    }

    private fun zonaPost(node: JSONObject): ClubPost? {
        val id = node.optLong("id").takeIf { it > 0 } ?: return null
        val url = "$zona/posts/$id"
        val (body, media) = publicText(node.optString("content"), url)
        val cards = node.optJSONArray("link_cards")?.objects().orEmpty()
        val works = cards.mapNotNull { work(it.optString("url"), it.optString("title"), it.optString("image")) }
        val images = listOfNotNull(NewsMediaParser.reference(node.optString("image_path"), hint = NewsMediaKind.IMAGE))
        val links = cards.mapNotNull { NewsMediaParser.reference(it.optString("url"), it.optString("title"), poster = it.optString("image")) }
        if (body.isBlank() && media.isEmpty() && images.isEmpty() && links.isEmpty() && works.isEmpty()) return null
        return ClubPost(url, "", node.optJSONObject("user")?.optString("name").orEmpty(), body,
            (media + images + links).distinctBy(NewsMedia::url).take(16), works,
            zonaReplies(node.optJSONArray("comments")?.objects().orEmpty()))
    }

    private fun htmlReplies(root: Element) = root.select("article.message--post, .comment-item, .comment-card, [data-comment-id], .comment-row")
        .mapNotNull { row ->
            val body = row.selectFirst(".bbWrapper, .comment-body, .comment-content, .comment-text") ?: return@mapNotNull null
            val text = body.text().take(10_000)
            val media = NewsMediaParser.refs(body)
            if (text.isBlank() && media.isEmpty()) return@mapNotNull null
            val author = row.selectFirst("a.username, .comment-author, .author-name")?.text().orEmpty()
            val id = row.id().ifBlank { row.attr("data-comment-id") }.ifBlank { "$author:${text.hashCode()}" }
            ClubReply(id, author, text, media)
        }

    private fun next(doc: Document, predicate: (String) -> Boolean) =
        doc.select("a[rel=next], a.pageNav-jump--next").map { it.absUrl("href") }.firstOrNull(predicate)

    fun parseForum(html: String, url: String): ClubForum {
        val doc = Jsoup.parse(html, url)
        if (Sources.host(url) == "zonatmo.org") {
            val pages = props(doc)?.optJSONObject("posts") ?: return ClubForum(failed = true)
            val next = pages.optString("next_page_url").takeIf { it != url && isForum(it) }
            return ClubForum(pages.optJSONArray("data")?.objects().orEmpty().mapNotNull(::zonaPost), next)
        }
        if (Sources.host(url) != "forums.mangadex.org") return ClubForum(failed = true)
        val posts = doc.select(".structItem--thread").mapNotNull { row ->
            val title = row.selectFirst(".structItem-title a[href]") ?: return@mapNotNull null
            val target = title.absUrl("href").takeIf(::validTopic) ?: return@mapNotNull null
            ClubPost(target, title.text(), row.selectFirst(".structItem-minor a.username")?.text().orEmpty(), "")
        }
        return ClubForum(posts.distinctBy(ClubPost::url), next(doc) { it != url && isForum(it) })
    }

    suspend fun forum(cursor: String? = null): ClubForum {
        val url = cursor ?: zona
        if (!isForum(url)) return ClubForum(failed = true)
        val response = get(url)
        val items = if (response.status == Status.OK) parseForum(response.body, response.finalUrl ?: url) else ClubForum(failed = true)
        if (cursor != null || !items.failed) return items
        val fallback = get(dex)
        return if (fallback.status == Status.OK) parseForum(fallback.body, fallback.finalUrl ?: dex) else items
    }

    suspend fun discussion(post: ClubPost, cursor: String? = null): ClubPost {
        val url = cursor ?: post.url
        if (!validTopic(url) || Sources.host(url) != Sources.host(post.url)) return post
        val response = get(url)
        if (response.status != Status.OK) return post.copy(nextReplies = null)
        val page = response.finalUrl ?: url
        val doc = Jsoup.parse(response.body, page)
        if (Sources.host(url) == "zonatmo.org") {
            return props(doc)?.optJSONObject("post")?.let(::zonaPost)?.let {
                it.copy(replies = (post.replies + it.replies).distinctBy(ClubReply::id))
            } ?: post
        }
        val replies = htmlReplies(doc)
        val later = next(doc) { it != url && validTopic(it) && Sources.host(it) == Sources.host(post.url) }
        return post.copy(replies = (post.replies + replies).distinctBy(ClubReply::id), nextReplies = later)
    }
}
