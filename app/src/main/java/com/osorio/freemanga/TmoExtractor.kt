package com.osorio.freemanga

import kotlinx.coroutines.delay
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document

internal fun JSONArray.objects() = (0 until length()).mapNotNull(::optJSONObject)
private val zonaSeries = Regex("/library/([^/]+)/(\\d+)/[^/]+/?")
private val zonaUpload = Regex("/view_uploads/\\d+/?")

internal class TmoExtractor(override val source: Source, private val client: OkHttpClient) : CatalogExtractor {
    init { require(source.name=="ZonaTMO") }
    override suspend fun search(query: String) = searchPage(query, null)
    override suspend fun searchPage(query: String, cursor: String?) = libraryPage(query, cursor)
    override suspend fun metadata(work:Work):CatalogResult {
        val result=inspect(work)
        if(result.chapters.status in setOf(Status.BLOCKED,Status.ERROR))
            return CatalogResult(source,emptyList(),result.chapters.status,result.chapters.reason)
        return CatalogResult(source,listOf(result.work),Status.OK,result.chapters.reason)
    }

    override suspend fun catalog(cursor: String?) = libraryPage("", cursor)

    private suspend fun libraryPage(query: String, cursor: String?): CatalogResult {
        val page = cursor?.toIntOrNull()?.takeIf { it > 0 } ?: 1
        val url = source.root.toHttpUrl().newBuilder().addPathSegment("biblioteca")
            .addQueryParameter("page", page.toString()).apply {
                if (query.isNotBlank()) addQueryParameter("filter_by", "title").addQueryParameter("title", query)
            }.build().toString()
        val response = fetchPublic(client, url, "text/html",sameHostRedirects=true)
        if (response.status != Status.OK) return CatalogResult(source, emptyList(), response.status, response.reason)
        return try {
            val doc=Jsoup.parse(response.body,response.finalUrl?:url)
            val nextPage=CatalogNavigation.next(doc,source,response.finalUrl?:url)?.toHttpUrlOrNull()
            val next=nextPage?.takeIf{Sources.match(it.toString())==source&&it.encodedPath=="/biblioteca"}
                ?.queryParameter("page")?.toIntOrNull()?.takeIf{it>page}
            val works=zonaWorks(doc,source)
            CatalogResult(source, works, Status.OK, next = next?.toString())
        } catch (_: Exception) {
            CatalogResult(source, emptyList(), Status.ERROR, "Formato de catálogo inesperado")
        }
    }

    internal suspend fun genrePage(path: String, page: Int): CatalogResult {
        val tag = path.toHttpUrlOrNull()
        if (tag == null || Sources.match(path) != source || tag.pathSegments.firstOrNull() != "tag" ||
            tag.pathSegments.size != 2 || tag.pathSegments[1].isBlank())
            return CatalogResult(source, emptyList(), Status.ERROR)
        val url = tag.newBuilder().query(null).addQueryParameter("page", page.toString()).build()
        val result = fetchPublic(client, url.toString(), "text/html", 8_000_000L, sameHostRedirects = true)
        if (result.status != Status.OK) return CatalogResult(source, emptyList(), result.status, result.reason)
        val doc = Jsoup.parse(result.body, result.finalUrl ?: url.toString())
        val next = doc.select("a[rel=next], .pagination a[href], .page-link[href]").mapNotNull { anchor ->
            anchor.absUrl("href").toHttpUrlOrNull()?.takeIf { it.host == url.host && it.encodedPath == url.encodedPath }
                ?.queryParameter("page")?.toIntOrNull()?.takeIf { it > page }
        }.minOrNull()
        val title = doc.selectFirst("meta[property=og:title]")?.attr("content").orEmpty()
        val works = zonaWorks(doc, source)
        return CatalogResult(source, works, if (works.isEmpty() && title.isBlank()) Status.EMPTY else Status.OK,
            next = next?.toString())
    }

    override suspend fun popular(): CatalogResult {
        val response = fetchPublic(client, source.root, "text/html", 12_000_000L,sameHostRedirects=true)
        if (response.status != Status.OK) return CatalogResult(source, emptyList(), response.status, response.reason)
        val doc = Jsoup.parse(response.body, source.root)
        val rankings = listOf("Populares", "En tendencia")
            .zip(listOf("#pills-populars", "#pills-trending")).flatMap { (label, selector) ->
                zonaWorks(doc, source, selector).mapIndexed { index, work -> work.copy(ranks = work.ranks + (label to index + 1)) }
            }
        val merged = rankings.groupBy { CatalogPolicy.canonical(it.url) }.values.map { editions ->
            editions.first().copy(ranks = editions.flatMap { it.ranks.entries }.groupBy({ it.key }, { it.value })
                .mapValues { (key, values) -> if (key.startsWith("publisher:")) values.max() else values.min() })
        }
        return CatalogResult(source, merged, if (merged.isEmpty()) Status.EMPTY else Status.OK)
    }

    override suspend fun chapters(work: Work): ChapterResult = inspect(work).chapters

    override suspend fun inspect(work: Work) = inspect(work) {}

    override suspend fun inspect(work: Work, preview: suspend (WorkInspection) -> Unit): WorkInspection {
        if (Sources.match(work.url) != source || work.source != source.name)
            return WorkInspection(work, ChapterResult(emptyList(), Status.ERROR, false, "Work/source identity mismatch"))
        val response = fetchPublic(client, work.url, "text/html", 12_000_000L, sameHostRedirects = true)
        if (response.status != Status.OK)
            return WorkInspection(work, ChapterResult(emptyList(), response.status, false, response.reason))
        val url = response.finalUrl ?: work.url
        val doc = Jsoup.parse(response.body, url)
        val first = inspectDocument(work, doc)
        if (first.chapters.complete) return first
        var next = CatalogNavigation.next(doc, source, url)
        if (next == null) return first
        if (first.chapters.chapters.isNotEmpty()) preview(first)
        val rows = first.chapters.chapters.toMutableList()
        val path = url.toHttpUrlOrNull()?.encodedPath
        val visited = hashSetOf(url)
        var warning = first.chapters.reason
        while (next != null && next.toHttpUrlOrNull()?.encodedPath == path && visited.size < 35 && visited.add(next)) {
            val responsePage = fetchPublic(client, next, "text/html", 12_000_000L, sameHostRedirects = true)
            if (responsePage.status != Status.OK) { warning = responsePage.reason; break }
            val page = Jsoup.parse(responsePage.body, responsePage.finalUrl ?: next)
            rows += publishedChapters(page)
            next = CatalogNavigation.next(page, source, next)
            if (next != null) delay(300)
        }
        val combined = inspection(first.work, rows, declaredChapterCount(doc), uniqueNumbers = true)
        return if (combined.chapters.complete) combined else combined.copy(chapters = combined.chapters.copy(
            reason = warning ?: combined.chapters.reason))
    }

    /** One public series document yields both metadata and an index under the same work URL. */
    internal fun inspectPublished(work:Work,html:String,baseUrl:String=work.url):WorkInspection {
        if(Sources.match(work.url)!=source||work.source!=source.name)
            return WorkInspection(work,ChapterResult(emptyList(),Status.ERROR,false,"Work/source identity mismatch"))
        return inspectDocument(work, Jsoup.parse(html,baseUrl))
    }

    private fun inspectDocument(work: Work, doc: Document): WorkInspection {
        val pageTitle=sequenceOf(
            doc.selectFirst("h1.zt-hd__title")?.text(),
            doc.selectFirst("meta[property=og:title]")?.attr("content")
        ).filterNotNull().map{it.trim()}.firstOrNull(PublishedTitle::valid)?:work.title
        val header = doc.selectFirst("h1.zt-hd__title")
        val tags = doc.select(".zt-hd__genre, header a[href*=/tag/], .zt-hd a[href*=/tag/]")
            .eachText().filter(String::isNotBlank).distinct()
        val age = doc.selectFirst(".zt-hd [data-zt-adult], header [data-zt-adult]")?.attr("data-zt-adult")
        val explicitAdult = age == "1" || doc.select(".zt-hd__badges *, .zt-hd__badge, header .badge")
            .any { it.ownText().trim() in setOf("+18", "+19", "18+", "19+") }
        val meta=work.copy(title=pageTitle,
            cover=doc.selectFirst("meta[property=og:image],meta[name=twitter:image]")?.absUrl("content")
                ?.takeIf(PublishedImages::validUrl)?:work.cover,
            genres=if (header != null) tags else (work.genres + tags).distinct(),
            ranks=work.ranks + (if (header != null) mapOf("publisher:zona-genres" to 1) else emptyMap()) +
                (if (explicitAdult) mapOf("publisher:adult" to 1) else emptyMap()),
            artists=(work.artists+doc.select("[itemprop=author], [itemprop=illustrator], .zt-hd__author a, .zt-hd__artist a").eachText()).distinct(),
            aliases=(work.aliases+work.title+WorkReferences.aliases(doc)).filter{it!=pageTitle}.distinct(),
            references=(work.references+WorkReferences.fromDocument(doc)).distinct())
        val declared=declaredChapterCount(doc)
        val result=meta.copy(artists=doc.select(".zt-hd__main a[href*=filter_by]").eachText().distinct().ifEmpty{meta.artists})
        return inspection(result, publishedChapters(doc), declared, uniqueNumbers = true)
    }

    private fun publishedChapters(doc: Document): List<ChapterLink> =
        doc.select("li[data-chapter-number] a[href], a.zt-hd__btn--primary[href]").mapNotNull { link ->
            val url = link.absUrl("href")
            val path = url.toHttpUrlOrNull()?.encodedPath ?: return@mapNotNull null
            if (Sources.match(url) != source || !zonaUpload.matches(path)) return@mapNotNull null
            val number = link.closest("[data-chapter-number]")?.attr("data-chapter-number")?.takeIf(String::isNotBlank)
                ?: Regex("""(?i)cap(?:ítulo|itulo|\.)?\s*(\d+(?:[.,]\d+)?)""").find(link.text())?.groupValues?.get(1)
                ?: return@mapNotNull null
            ChapterLink(path.trimEnd('/').substringAfterLast('/'), "Capítulo $number", number, null, "es", url, source.name)
        }.distinctBy(CatalogPolicy::chapterKey)

    private fun declaredChapterCount(doc:Document):Int?{
        return doc.select(".zt-hd__stats li").firstOrNull{it.select("span").text().contains("Capítulo",true)}
            ?.select("b")?.text()?.trim()?.toIntOrNull()
            ?:doc.select("h2,h3").firstNotNullOfOrNull{Regex("(?i)^capítulos\\s+(\\d+)$").find(it.text())?.groupValues?.get(1)?.toIntOrNull()}
    }

    private fun inspection(work: Work, chapters: List<ChapterLink>, expected:Int?,uniqueNumbers:Boolean): WorkInspection {
        val ordered=ChapterOrder.sorted(chapters.filter{it.source==source.name&&Sources.match(it.url)==source})
        val observed=if(uniqueNumbers)ordered.mapNotNull{ChapterOrder.numeric(it.number)}.distinct().size else ordered.size
        val complete=expected!=null&&expected>0&&observed==expected
        val reason=when{
            ordered.isEmpty()->"No chapter index recognized; declared="+(expected?.toString()?:"unknown")
            expected==null->"Chapter count unverified; extracted=$observed"
            !complete->"Incomplete or inconsistent index: extracted=$observed, declared=$expected"
            else->null
        }
        val status = when {
            ordered.isNotEmpty() -> Status.OK
            expected != null && expected > 0 -> Status.ERROR
            else -> Status.EMPTY
        }
        return WorkInspection(work, ChapterResult(ordered, status, complete, reason))
    }

    companion object {
        internal fun audienceFlags(value: String?): Map<String, Int> = when (value) {
            "1" -> mapOf("publisher:zona-audience" to 1, "publisher:adult" to 1)
            "0" -> mapOf("publisher:zona-audience" to 1)
            else -> emptyMap()
        }

        internal fun zonaWorks(doc: Document, source: Source, selector: String = "main"): List<Work> =
            CatalogPolicy.unique(doc.select("$selector a[href]").mapNotNull { link ->
                val url = link.absUrl("href")
                val match = zonaSeries.matchEntire(url.toHttpUrlOrNull()?.encodedPath.orEmpty()) ?: return@mapNotNull null
                val title = link.selectFirst("h4")?.text().orEmpty()
                val cover = link.selectFirst("img.cover-bg-img, img")?.let(PublishedImages::imageUrl)
                if (Sources.match(url) != source || title.isBlank()) return@mapNotNull null
                Work(title, url, source.name, cover, "es", category = match.groupValues[1],
                    ranks = audienceFlags(link.closest("[data-zt-adult]")?.attr("data-zt-adult")))
            })

    }
}
