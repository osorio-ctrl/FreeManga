package com.osorio.freemanga

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

internal class AnimeBbgExtractor(override val source: Source, private val client: OkHttpClient) : CatalogExtractor {
    override suspend fun catalog(cursor: String?) = searchPage("", cursor)
    override suspend fun search(query: String) = searchPage(query, null)

    override suspend fun searchPage(query: String, cursor: String?): CatalogResult {
        val route = if (query.isBlank()) "/obras/" else "/obras/buscar/"
        val url = cursor?.toHttpUrlOrNull() ?: source.root.toHttpUrl().resolve(route)!!.newBuilder().apply {
            if (query.isNotBlank()) addQueryParameter("q", query)
        }.build()
        if (Sources.match(url.toString()) != source || url.encodedPath != route)
            return CatalogResult(source, emptyList(), Status.ERROR, "Invalid catalog continuation")
        val reply = fetchPublic(client, url.toString(), "text/html", 8_000_000L, sameHostRedirects = true)
        if (reply.status != Status.OK) return CatalogResult(source, emptyList(), reply.status, reply.reason)
        val doc = Jsoup.parse(reply.body, reply.finalUrl ?: url.toString())
        val works = CatalogPolicy.unique(doc.select("main a[href^=/obras/], .p-body-main a[href^=/obras/]").mapNotNull { link ->
            val href = link.absUrl("href").toHttpUrlOrNull() ?: return@mapNotNull null
            if (Sources.match(href.toString()) != source || !workPath.matches(href.encodedPath)) return@mapNotNull null
            val card = link.closest(".abbgBib-row, .search-comic, .abbgWorkCard, article")
            val img = (card ?: link).selectFirst("picture img, img[alt]")
            val title = card?.selectFirst(".abbgBib-row-title, h2, h3")?.text()
                ?: link.text().ifBlank { img?.attr("alt").orEmpty() }
            if (!PublishedTitle.valid(title)) return@mapNotNull null
            val canonical = href.newBuilder().query(null).fragment(null).build().toString()
            val tags = card?.select("a[href*=/genero/]")?.eachText().orEmpty()
            Work(title, canonical, source.name, img?.let(PublishedImages::imageUrl), "es",
                category = card?.selectFirst(".abbgBib-row-pill-origin")?.attr("title").orEmpty().ifBlank { "Manga" },
                genres = tags, ranks = audience(card))
        }).filter { query.isBlank() || CatalogPolicy.titleMatches(it, query) }
        val page = url.queryParameter("page")?.toIntOrNull() ?: 1
        val next = next(doc.select("link[rel=next], a[rel=next], .pageNav a[href]"), page, setOf(route))
        return CatalogResult(source, works, if (works.isEmpty()) Status.EMPTY else Status.OK, next = next?.second)
    }

    override suspend fun inspect(work: Work) = inspect(work) {}

    override suspend fun inspect(work: Work, preview: suspend (WorkInspection) -> Unit): WorkInspection {
        val path = work.url.toHttpUrlOrNull()?.encodedPath.orEmpty()
        if (Sources.match(work.url) != source || !workPath.matches(path)) return outcome(work, emptyList(), false, Status.ERROR)
        val reply = fetchPublic(client, work.url, "text/html", 8_000_000L, sameHostRedirects = true)
        if (reply.status != Status.OK) return outcome(work, emptyList(), false, reply.status, reply.reason)
        val doc = Jsoup.parse(reply.body, reply.finalUrl ?: work.url)
        val updated = work.copy(title = doc.selectFirst("h1")?.text()?.takeIf(PublishedTitle::valid) ?: work.title,
            cover = doc.selectFirst("meta[property=og:image]")?.absUrl("content")?.takeIf(PublishedImages::validUrl) ?: work.cover,
            aliases = (work.aliases + doc.select(".abbgDl-altTx").eachText().filter(PublishedTitle::valid)).distinct(),
            artists = (work.artists + doc.select(".abbgCredit-name").eachText()).distinct(),
            genres = (work.genres + doc.select("a[href*=/genero/]").eachText()).distinct(),
            references = (work.references + doc.select(".abbgLinks-a[href]").mapNotNull { WorkReferences.fromUrl(it.absUrl("href")) }).distinct(),
            ranks = work.ranks + audience(doc))
        val target = doc.selectFirst("#tab-capitulos .abbgTab-count")?.text()?.toIntOrNull()
        val rows = chapters(doc, path).toMutableList()
        val locked = lockedRows(doc).toMutableSet()
        val paths = setOf(path, path.trimEnd('/') + "/capitulos", path.trimEnd('/') + "/capitulos/")
        fun nextChapterPage(page: Document, number: Int) = next(
            page.select(".abbgChPanel a[href*=page], a[rel=next], link[rel=next]"), number, paths)
        var more = nextChapterPage(doc, 1)
        val visited = hashSetOf<String>()
        var error: String? = null
        if (more != null && rows.isNotEmpty()) preview(outcome(updated, rows, false))
        while (more != null && visited.size < 40 && visited.add(more.second)) {
            val (number, url) = more
            val page = fetchPublic(client, url, "text/html", 8_000_000L, sameHostRedirects = true)
            if (page.status != Status.OK) { error = page.reason; break }
            val html = Jsoup.parse(page.body, page.finalUrl ?: url)
            rows += chapters(html, path)
            locked += lockedRows(html)
            more = nextChapterPage(html, number)
        }
        val unique = ChapterOrder.sorted(rows)
        val complete = more == null && error == null && (target == null || unique.size + locked.size == target)
        val status = if (unique.isEmpty() && locked.isNotEmpty()) Status.BLOCKED else Status.OK
        return outcome(updated, unique, complete, status, error ?: when {
            status == Status.BLOCKED -> "La fuente restringe los capítulos de esta edición."
            !complete -> "Public index incomplete"
            else -> null
        })
    }

    private fun lockedRows(doc: Document) =
        doc.select(".abbgChList .abbgChRow-link[data-abbg-unlock][href]").map { it.absUrl("href") }

    private fun chapters(doc: Document, series: String): List<ChapterLink> =
        doc.select(".abbgChList .abbgChRow-link[href]").mapNotNull { a ->
            val row = a.closest(".abbgChRow") ?: return@mapNotNull null
            if (a.hasAttr("data-abbg-unlock") || row.hasClass("is-locked") ||
                row.hasClass("is-paid") || row.hasAttr("data-locked")) return@mapNotNull null
            val url = a.absUrl("href").toHttpUrlOrNull() ?: return@mapNotNull null
            val path = url.encodedPath
            if (Sources.match(url.toString()) != source || !path.startsWith(series.trimEnd('/') + "/leer/") ||
                !chapterPath.matches(path)) return@mapNotNull null
            val label = a.selectFirst(".abbgChRow-num")?.text().orEmpty()
            val number = label.substringAfter(' ', "").trim().replace(',', '.')
                .takeIf { it.matches(Regex("[0-9]+(?:\\.[0-9]+)?")) }
            val name = a.selectFirst(".abbgChRow-title")?.text()?.trim()?.removePrefix("—")?.trim().orEmpty()
            val id = path.trimEnd('/').substringAfterLast('/')
            ChapterLink(id, if (name.isBlank()) label else "$label · $name", number,
                row.attr("data-volume").takeIf(String::isNotBlank),
                ReadingLanguages.code(a.selectFirst(".abbgChRow-flag")?.text()) ?: "es", url.toString(), source.name,
                publishedNumber = number != null)
        }

    private fun next(elements: Iterable<Element>, current: Int, paths: Set<String>) = elements.mapNotNull { a ->
        val url = a.absUrl("href").toHttpUrlOrNull() ?: return@mapNotNull null
        val page = url.queryParameter("page")?.toIntOrNull() ?: return@mapNotNull null
        if (page > current && url.encodedPath in paths && Sources.match(url.toString()) == source) page to url.toString() else null
    }.minByOrNull { it.first }

    private fun outcome(work: Work, rows: List<ChapterLink>, complete: Boolean, status: Status = Status.OK,
        reason: String? = null) = WorkInspection(work, ChapterResult(rows.toList(), if (rows.isEmpty() && status == Status.OK)
            Status.EMPTY else status, complete, reason))

    private fun audience(element: Element?): Map<String, Int> =
        if (element?.select(".abbgBib-row-pill-warn, .abbgBadge, .abbgDl")?.any {
            it.text().contains(Regex("""(?i)\b(?:adulto|hentai)\b|(?:18\+|\+18)"""))
        } == true) mapOf("publisher:adult" to 1) else emptyMap()

    companion object {
        private val workPath = Regex("/obras/[^/.]+\\.[0-9]+/?")
        private val chapterPath = Regex("/obras/[^/.]+\\.[0-9]+/leer/[0-9]+/?")
    }
}
