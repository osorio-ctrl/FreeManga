package com.osorio.freemanga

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
    override suspend fun search(query: String) = if (query.isBlank()) catalog(null) else searchPage(query, null)
    override suspend fun searchPage(query: String, cursor: String?): CatalogResult {
        val url = source.root.toHttpUrl().newBuilder().addPathSegment("biblioteca")
            .addQueryParameter("filter_by", "title").addQueryParameter("title", query.trim())
            .addQueryParameter("page", cursor?.toIntOrNull()?.toString() ?: "1").build().toString()
        val response = fetchPublic(client, url, "text/html", sameHostRedirects = true)
        if (response.status != Status.OK) return CatalogResult(source, emptyList(), response.status, response.reason)
        val doc = Jsoup.parse(response.body, response.finalUrl ?: url)
        val works = zonaWorks(doc, source).filter { CatalogPolicy.titleMatches(it, query) }
        val next = CatalogNavigation.next(doc, source, response.finalUrl ?: url)
            ?.toHttpUrlOrNull()?.queryParameter("page")
        return CatalogResult(source, works, if (works.isEmpty()) Status.EMPTY else Status.OK, next = next)
    }

    override suspend fun metadata(work:Work):CatalogResult {
        val result=inspect(work)
        if(result.chapters.status in setOf(Status.BLOCKED,Status.ERROR))
            return CatalogResult(source,emptyList(),result.chapters.status,result.chapters.reason)
        return CatalogResult(source,listOf(result.work),Status.OK,result.chapters.reason)
    }

    override suspend fun catalog(cursor: String?): CatalogResult {
        val page = cursor?.toIntOrNull()?.takeIf { it > 0 } ?: 1
        val url = "${source.root}biblioteca?page=$page"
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

    override suspend fun popular(): CatalogResult {
        val response = fetchPublic(client, source.root, "text/html", 12_000_000L,sameHostRedirects=true)
        if (response.status != Status.OK) return CatalogResult(source, emptyList(), response.status, response.reason)
        val doc = Jsoup.parse(response.body, source.root)
        val rankings = listOf("Populares", "En tendencia")
            .zip(listOf("#pills-populars", "#pills-trending")).flatMap { (label, selector) ->
                DiscoveryRanking.stamp(zonaWorks(doc, source, selector),"popular")
            }
        val additional=DiscoveryRanking.fromHtml(doc,source){html->zonaWorks(Jsoup.parse("<main>"+html+"</main>",response.finalUrl?:source.root),source)}
        val merged = (rankings+additional).groupBy { CatalogPolicy.canonical(it.url) }.values.map { editions ->
            editions.reduce(CatalogPolicy::mergeMetadata)
        }
        return CatalogResult(source, merged, if (merged.isEmpty()) Status.EMPTY else Status.OK)
    }

    override suspend fun chapters(work: Work): ChapterResult = inspect(work).chapters

    override suspend fun inspect(work: Work): WorkInspection {
        if(Sources.match(work.url)!=source||work.source!=source.name)
            return WorkInspection(work,ChapterResult(emptyList(),Status.ERROR,false,"Work/source identity mismatch"))
        val response = fetchPublic(client, work.url, "text/html", 12_000_000L,sameHostRedirects=true)
        if (response.status != Status.OK)
            return WorkInspection(work, ChapterResult(emptyList(), response.status, false, response.reason))
        return inspectPublished(work,response.body,response.finalUrl?:work.url)
    }

    /** One public series document yields both metadata and an index under the same work URL. */
    internal fun inspectPublished(work:Work,html:String,baseUrl:String=work.url):WorkInspection {
        if(Sources.match(work.url)!=source||work.source!=source.name)
            return WorkInspection(work,ChapterResult(emptyList(),Status.ERROR,false,"Work/source identity mismatch"))
        val doc=Jsoup.parse(html,baseUrl)
        val pageTitle=sequenceOf(
            doc.selectFirst("h1.zt-hd__title")?.text(),
            doc.selectFirst("meta[property=og:title]")?.attr("content")
        ).filterNotNull().map{it.trim()}.firstOrNull(PublishedTitle::valid)?:work.title
        val tags=doc.select(".zt-hd__genre").eachText().distinct()
        val meta=work.copy(title=pageTitle,
            cover=doc.selectFirst("meta[property=og:image],meta[name=twitter:image]")?.absUrl("content")
                ?.takeIf(PublishedImages::validUrl)?:work.cover,
            genres=tags.ifEmpty{work.genres},
            aliases=(work.aliases+work.title+PublishedTitleAliases.fromDocument(doc)).filter{it!=pageTitle}.distinct())
        val declared=declaredChapterCount(doc)
        // Preserve the published upload link. The chapter marker can be on the
        // anchor, inside it, or on a containing row rather than only an li.
        val chapters = doc.select("a[href]").mapNotNull { link ->
            if(link.parents().any{it.tagName() in setOf("aside","nav","footer") || it.attr("role")=="advertisement"})return@mapNotNull null
            val url = link.absUrl("href")
            val path = url.toHttpUrlOrNull()?.encodedPath ?: return@mapNotNull null
            if (Sources.match(url) != source || !zonaUpload.matches(path)) return@mapNotNull null
            val markers=(listOfNotNull(link.closest("[data-chapter-number]"))+
                link.select("[data-chapter-number]")).mapNotNull{
                    it.attr("data-chapter-number").trim().takeIf{n->n.matches(Regex("[0-9]+(?:[.,][0-9]+)?"))}
                        ?.let(ChapterOrder::numeric)
                }.distinct()
            val number=markers.singleOrNull()?.toPlainString()?:return@mapNotNull null
            ChapterLink(path.trimEnd('/').substringAfterLast('/'), "Capítulo $number", number, null, "es", url, source.name)
        }
        val result=meta.copy(artists=doc.select(".zt-hd__main a[href*=filter_by]").eachText().distinct().ifEmpty{meta.artists},
            synopsis=publishedSynopsis(doc)?:meta.synopsis)
        return inspection(result,chapters,declared,uniqueNumbers=true)
    }

    private fun declaredChapterCount(doc:Document):Int?{
        return doc.select(".zt-hd__stats li").firstOrNull{it.select("span").text().contains("Capítulos",true)}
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
        return WorkInspection(work,ChapterResult(ordered,if(ordered.isEmpty())Status.EMPTY else Status.OK,complete,reason))
    }

    companion object {
        internal fun zonaWorks(doc: Document, source: Source, selector: String = "main"): List<Work> =
            CatalogPolicy.unique(doc.select("$selector a[href]").mapNotNull { link ->
                val url = link.absUrl("href")
                val match = zonaSeries.matchEntire(url.toHttpUrlOrNull()?.encodedPath.orEmpty()) ?: return@mapNotNull null
                val title = link.selectFirst("h4")?.text().orEmpty()
                val cover = link.selectFirst("img.cover-bg-img, img")?.let(PublishedImages::imageUrl)
                if (Sources.match(url) != source || title.isBlank()) return@mapNotNull null
                Work(title, url, source.name, cover, "es", category = match.groupValues[1])
            })

    }
}
