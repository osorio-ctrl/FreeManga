package com.osorio.freemanga

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.parser.Parser

internal class RegionalCatalog(override val source: Source, private val client: OkHttpClient) : CatalogExtractor {
    private val language = when (source.name) {
        "Fliptru" -> "pt"
        "NAVER WEBTOON" -> "ko"
        else -> "ja"
    }
    private val root = source.root.toHttpUrl()
    private val category = if (language == "ja") "Manga" else "Webtoon"
    private val basePath = when (language) {
        "pt" -> "/type/series"
        "ko" -> "/webtoon/finish"
        else -> "/series"
    }

    override suspend fun search(query: String) = searchPage(query, null)

    override suspend fun searchPage(query: String, cursor: String?): CatalogResult {
        if (query.isBlank()) return catalog(cursor)
        if (cursor != null) return CatalogResult(source, emptyList(), Status.EMPTY)
        if (language == "ja") return catalog(null).let { page -> result(page.works.filter { CatalogPolicy.titleMatches(it, query) }, page.status) }
        val url = if (language == "pt") root.resolve("/search/")!!.newBuilder().addQueryParameter("term", query).build()
            else root.resolve("/search/result")!!.newBuilder().addQueryParameter("keyword", query).build()
        val reply = fetch(url.toString(), if (language == "pt") "application/json" else "text/html")
        if (reply.status != Status.OK) return result(emptyList(), reply.status, reply.reason)
        val works = if (language == "pt") {
            runCatching {
                JSONArray(reply.body).objects().mapNotNull { row ->
                    work(row.optString("label").substringBeforeLast(" - @"), root.resolve(row.optString("url")), null)
                }
            }.getOrElse { return result(emptyList(), Status.ERROR, "Invalid search response") }
        } else cards(Jsoup.parse(reply.body, url.toString()))
        return result(works.filter { CatalogPolicy.titleMatches(it, query) })
    }

    override suspend fun catalog(cursor: String?): CatalogResult {
        val url = cursor ?: root.resolve(basePath).toString()
        val parsed = url.toHttpUrlOrNull()
        if (parsed?.encodedPath != basePath || Sources.match(url) != source) return result(emptyList())
        val reply = fetch(url)
        if (reply.status != Status.OK) return result(emptyList(), reply.status, reply.reason)
        val doc = Jsoup.parse(reply.body, reply.finalUrl ?: url)
        return result(cards(doc), next = CatalogNavigation.next(doc, source, url))
    }

    private fun cards(doc: Document): List<Work> = when (language) {
        "pt" -> doc.select("a.comic-card[data-title][href]").mapNotNull { a ->
            val cover = Regex("""background\s*:\s*url\(['"]?([^\s'")]+)""").find(a.attr("style"))?.groupValues?.get(1)
            work(a.attr("data-title"), a.absUrl("href").toHttpUrlOrNull(), cover)
        }
        "ko" -> doc.select("a[href*=/webtoon/list]").mapNotNull { a ->
            val image = a.selectFirst("img[alt]") ?: return@mapNotNull null
            work(image.attr("alt"), a.absUrl("href").toHttpUrlOrNull(), PublishedImages.imageUrl(image))
        }
        else -> doc.select("a[href*=/episode/] img.js-lazyload[alt]").mapNotNull { img ->
            work(img.attr("alt"), img.closest("a")?.absUrl("href")?.toHttpUrlOrNull(), PublishedImages.imageUrl(img))
        }
    }

    private fun work(title: String, url: HttpUrl?, cover: String?): Work? {
        if (url == null || Sources.match(url.toString()) != source || !PublishedTitle.valid(title)) return null
        val clean = url.newBuilder().query(null).fragment(null)
        when (language) {
            "pt" -> {
                val path = url.encodedPath.trimEnd('/').removeSuffix("/info")
                if (!path.matches(Regex("/comic/[a-zA-Z0-9_-]+"))) return null
                clean.encodedPath(path)
            }
            "ko" -> {
                val id = url.queryParameter("titleId")?.toIntOrNull()?.takeIf { it > 0 } ?: return null
                if (url.encodedPath != "/webtoon/list") return null
                clean.addQueryParameter("titleId", id.toString())
            }
            else -> if (!url.encodedPath.matches(jumpEpisode)) return null
        }
        return Work(title.trim(), clean.build().toString(), source.name, cover?.takeIf(PublishedImages::validUrl), language,
            category = category)
    }

    override suspend fun inspect(work: Work) = inspect(work) {}

    override suspend fun inspect(work: Work, preview: suspend (WorkInspection) -> Unit): WorkInspection {
        if (Sources.match(work.url) != source) return inspection(work, emptyList(), Status.ERROR, false, "Invalid source")
        val reply = fetch(work.url)
        if (reply.status != Status.OK) return inspection(work, emptyList(), reply.status, false, reply.reason)
        val doc = Jsoup.parse(reply.body, reply.finalUrl ?: work.url)
        if (language == "ja") return jumpIndex(work, doc, preview)
        val root = work.url.toHttpUrl()
        val seriesId = root.queryParameter("titleId")
        val title = doc.selectFirst(if (language == "pt") "meta[property=og:title]" else ".title_bx h2, .title_bx h1")
            ?.let { it.attr("content").ifBlank(it::text) }?.takeIf(PublishedTitle::valid) ?: work.title
        val cover = doc.selectFirst("meta[property=og:image]")?.absUrl("content")?.takeIf(PublishedImages::validUrl)
        val updated = work.copy(title = title, cover = cover ?: work.cover, language = language)
        fun rows(page: Document): List<ChapterLink> {
            val selector = if (language == "pt") ".chapter-list-item a[href]" else "a[href*=/webtoon/detail]"
            return page.select(selector).mapNotNull { a ->
                val url = a.absUrl("href").toHttpUrlOrNull() ?: return@mapNotNull null
                if (Sources.match(url.toString()) != source) return@mapNotNull null
                if (language == "ko") {
                    val number = url.queryParameter("no")?.toIntOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
                    if (url.encodedPath != "/webtoon/detail" || seriesId == null || url.queryParameter("titleId") != seriesId)
                        return@mapNotNull null
                    val clean = url.newBuilder().query(null).addQueryParameter("titleId", seriesId)
                        .addQueryParameter("no", number.toString()).build().toString()
                    chapter(clean, a.selectFirst(".tit, .title")?.text() ?: a.text(), number.toString())
                } else {
                    val path = url.encodedPath.removePrefix(root.encodedPath + "/")
                    if (path == url.encodedPath || !path.matches(Regex("[a-zA-Z0-9._-]+")) ||
                        path in setOf("chapters", "info", "about", ".", "..")) return@mapNotNull null
                    chapter(url.newBuilder().query(null).fragment(null).build().toString(), a.text(), episodeNumber(a.text(), path))
                }
            }
        }
        val found = rows(doc).toMutableList()
        val visited = mutableSetOf<String>()
        fun next(page: Document, after: Int) = page.select("a[href*='page=']").mapNotNull { a ->
            val url = a.absUrl("href").toHttpUrlOrNull() ?: return@mapNotNull null
            if (Sources.match(url.toString()) != source) return@mapNotNull null
            val sameSeries = if (language == "pt") url.encodedPath == root.encodedPath + "/chapters" &&
                url.queryParameter("order") == "asc" else url.encodedPath == root.encodedPath &&
                url.queryParameter("titleId") == seriesId
            val number = url.queryParameter("page")?.toIntOrNull()?.takeIf { it > after }
            if (sameSeries && number != null) number to url.toString() else null
        }.minByOrNull { it.first }
        var next = next(doc, 1)
        if (next != null && found.isNotEmpty()) preview(inspection(updated, found, Status.OK, false))
        var failure: String? = null
        while (next != null && visited.size < 20 && visited.add(next.second)) {
            val (number, url) = next
            val page = fetch(url)
            if (page.status != Status.OK) { failure = page.reason; break }
            val parsed = Jsoup.parse(page.body, page.finalUrl ?: url)
            val more = rows(parsed)
            if (language == "ko" && more.isEmpty()) { next = null; break }
            found += more
            next = next(parsed, number)
        }
        return inspection(updated, found, Status.OK, next == null && failure == null, failure)
    }

    private suspend fun jumpIndex(work: Work, doc: Document, preview: suspend (WorkInspection) -> Unit): WorkInspection {
        val product = jumpProduct(doc) ?: return inspection(work, emptyList(), Status.EMPTY, false, "No public episode metadata")
        val series = product.optJSONObject("series")
        val seriesId = series?.optString("id")?.takeIf { it.matches(Regex("[0-9]+")) }
        val updated = work.copy(title = series?.optString("title")?.takeIf(PublishedTitle::valid) ?: work.title,
            cover = series?.optString("thumbnailUri")?.takeIf(PublishedImages::validUrl) ?: work.cover, language = language,
            references = (work.references + listOfNotNull(seriesId?.let { "jumpplus:$it" })).distinct())
        val title = product.optString("title")
        val known = if (product.optBoolean("isPublic") && !product.optBoolean("hasPurchased"))
            listOf(chapter(work.url, title, episodeNumber(title, product.optString("number")))) else emptyList()
        val feedUrl = doc.select("a[href*=/rss/series/], link[href*=/rss/series/]").asSequence().mapNotNull {
            it.absUrl("href").toHttpUrlOrNull()
        }.firstOrNull { Sources.match(it.toString()) == source && it.encodedPath == "/rss/series/$seriesId" &&
            it.queryParameter("free_only") == "1" }
        if (feedUrl != null && known.isNotEmpty()) preview(inspection(updated, known, Status.OK, false))
        val feed = feedUrl?.let { fetch(it.toString(), "application/rss+xml") }
        if (feed == null || feed.status != Status.OK) return inspection(updated, known, Status.OK, false, feed?.reason)
        val publicRows = Jsoup.parse(feed.body, feedUrl.toString(), Parser.xmlParser()).select("item").mapNotNull { item ->
            val url = item.selectFirst("link")?.text()?.toHttpUrlOrNull() ?: return@mapNotNull null
            if (Sources.match(url.toString()) != source || !url.encodedPath.matches(jumpEpisode)) return@mapNotNull null
            val name = item.selectFirst("title")?.text().orEmpty()
            val label = item.selectFirst("description")?.text().orEmpty()
            chapter(url.newBuilder().query(null).fragment(null).build().toString(), name,
                episodeNumber(name, "") ?: episodeNumber(label, ""))
        }
        return inspection(updated, known + publicRows, Status.OK, false)
    }

    private fun chapter(url: String, title: String, number: String?) = ChapterLink(url, title.trim().take(180),
        number, null, language, url, source.name, publishedNumber = number != null)

    private fun inspection(work: Work, rows: List<ChapterLink>, status: Status, complete: Boolean, reason: String? = null) =
        WorkInspection(work, ChapterResult(ChapterOrder.sorted(rows), if (rows.isEmpty() && status == Status.OK) Status.EMPTY else status,
            complete, reason))

    private fun result(works: List<Work>, status: Status = Status.OK, reason: String? = null, next: String? = null) =
        CatalogResult(source, CatalogPolicy.unique(works), if (works.isEmpty() && status == Status.OK) Status.EMPTY else status, reason, next = next)

    private suspend fun fetch(url: String, accept: String = "text/html") =
        fetchPublic(client, url, accept, 8_000_000L, sameHostRedirects = true)

    companion object {
        val names = setOf("Fliptru", "NAVER WEBTOON", "Shōnen Jump+")
        private val jumpEpisode = Regex("/episode/[0-9]+")
        private val numberedTitle = Regex("""(?i)(?:第\s*([0-9]+(?:\.[0-9]+)?)\s*話|(?:cap[íi]tulo|chapter|epis[óo]dio|episode)\s*([0-9]+(?:\.[0-9]+)?))""")
        fun episodeNumber(title: String, fallback: String): String? =
            numberedTitle.find(java.text.Normalizer.normalize(title, java.text.Normalizer.Form.NFKC))
                ?.groupValues?.drop(1)?.firstOrNull(String::isNotBlank)
                ?: fallback.takeIf { it.matches(Regex("[0-9]+(\\.[0-9]+)?")) }
        fun jumpProduct(doc: Document): JSONObject? = doc.selectFirst("script#episode-json[data-value]")
            ?.attr("data-value")?.let { runCatching { JSONObject(it).optJSONObject("readableProduct") }.getOrNull() }
    }
}
