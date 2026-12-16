package com.osorio.freemanga

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document

internal fun JSONArray.objects() = (0 until length()).mapNotNull(::optJSONObject)
private fun JSONObject.string(key: String) = optString(key, "").trim().takeUnless { it == "null" }.orEmpty()
private val slugPattern = Regex("[a-zA-Z0-9][a-zA-Z0-9-]*")
private val zonaSeries = Regex("/library/([^/]+)/(\\d+)/[^/]+/?")
private val zonaUpload = Regex("/view_uploads/\\d+/?")

internal class TmoExtractor(override val source: Source, private val client: OkHttpClient) : CatalogExtractor {
    private val lector = source.name == "LectorTMO"
    override suspend fun search(query: String) = searchPublishedCatalog(query)
    override suspend fun metadata(work:Work):CatalogResult {
        val result=inspect(work)
        if(result.chapters.status in setOf(Status.BLOCKED,Status.ERROR))
            return CatalogResult(source,emptyList(),result.chapters.status,result.chapters.reason)
        return CatalogResult(source,listOf(result.work),Status.OK,result.chapters.reason)
    }

    override suspend fun catalog(cursor: String?): CatalogResult {
        val page = cursor?.toIntOrNull()?.takeIf { it > 0 } ?: 1
        val url = if (lector) "${source.root}api/mangas?page=$page" else "${source.root}biblioteca?page=$page"
        val response = fetchPublic(client, url, if (lector) "application/json" else "text/html",sameHostRedirects=true)
        if (response.status != Status.OK) return CatalogResult(source, emptyList(), response.status, response.reason)
        return try {
            val (works, next) = if (lector) {
                val payload = JSONObject(response.body)
                val meta = payload.getJSONObject("meta")
                check(meta.optInt("current_page") == page)
                val rows = payload.getJSONArray("data").objects().mapNotNull { lectorWork(it, source) }
                rows to (page + 1).takeIf { page < meta.getInt("last_page") }
            } else {
                val doc = Jsoup.parse(response.body, url)
                val nextPage = CatalogNavigation.next(doc,source,url)?.toHttpUrlOrNull()
                val nextNumber = nextPage?.takeIf { Sources.match(it.toString()) == source && it.encodedPath == "/biblioteca" }
                    ?.queryParameter("page")?.toIntOrNull()?.takeIf { it > page }
                zonaWorks(doc, source) to nextNumber
            }
            CatalogResult(source, works, Status.OK, next = next?.toString())
        } catch (_: Exception) {
            CatalogResult(source, emptyList(), Status.ERROR, "Formato de catálogo inesperado")
        }
    }

    override suspend fun popular(): CatalogResult {
        val response = fetchPublic(client, source.root, "text/html", 12_000_000L,sameHostRedirects=true)
        if (response.status != Status.OK) return CatalogResult(source, emptyList(), response.status, response.reason)
        val doc = Jsoup.parse(response.body, source.root)
        val rankings = if (lector) lectorRankings(doc, source) else listOf("Populares", "En tendencia")
            .zip(listOf("#pills-populars", "#pills-trending")).flatMap { (label, selector) ->
                zonaWorks(doc, source, selector).mapIndexed { index, work -> work.copy(ranks = mapOf(label to index + 1)) }
            }
        val merged = rankings.groupBy { CatalogPolicy.canonical(it.url) }.values.map { editions ->
            editions.first().copy(ranks = editions.flatMap { it.ranks.entries }.associate { it.toPair() })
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
            doc.selectFirst(if(lector)"main h1, h1" else "h1.zt-hd__title")?.text(),
            doc.selectFirst("meta[property=og:title]")?.attr("content")
        ).filterNotNull().map{it.trim()}.firstOrNull(PublishedTitle::valid)?:work.title
        val tags=doc.select(if(lector)".genre-chip, [itemprop=genre]" else ".zt-hd__genre").eachText().distinct()
        val meta=work.copy(title=pageTitle,
            cover=doc.selectFirst("meta[property=og:image],meta[name=twitter:image]")?.absUrl("content")
                ?.takeIf(PublishedImages::validUrl)?:work.cover,
            genres=tags.ifEmpty{work.genres},
            aliases=(work.aliases+work.title).filter{it!=pageTitle}.distinct())
        val declared=declaredChapterCount(doc,lector)
        if (lector) {
            val slug = work.url.toHttpUrl().pathSegments.lastOrNull{it.isNotBlank()}
            val nuxt = NuxtData.read(doc)
            val series = nuxt?.keys()?.asSequence()?.filter { it.startsWith("$") }
                ?.mapNotNull { nuxt.objectAt(nuxt.entry(it), "data") }
                ?.firstOrNull { nuxt.stringAt(it, "slug") == slug && it.has("chapters") }
            if (nuxt != null && series != null) {
                val chapters = nuxt.listAt(series, "chapters").mapNotNull { row ->
                    val path = nuxt.stringAt(row, "slug").takeIf(slugPattern::matches) ?: return@mapNotNull null
                    val pages = nuxt.intAt(row, "page_count").takeIf { it > 0 }
                    ChapterLink(path, nuxt.stringAt(row, "title"), nuxt.stringAt(row, "number").ifBlank { null },
                        nuxt.stringAt(row, "volume").ifBlank { null }, nuxt.stringAt(row, "lang").ifBlank { "es" },
                        source.root + path, source.name, pages)
                }
                val result = meta.copy(
                    title = nuxt.stringAt(series, "title").takeIf(PublishedTitle::valid) ?: meta.title,
                    cover = nuxt.stringAt(series, "cover").takeIf(PublishedImages::validUrl) ?: meta.cover,
                    artists = listOf(nuxt.stringAt(series, "author"), nuxt.stringAt(series, "artist")).filter(String::isNotBlank).distinct().ifEmpty{meta.artists}
                )
                val expected=declared?:nuxt.intAt(series,"total_chapters").takeIf{it>0}
                return inspection(result,chapters,expected,uniqueNumbers=false)
            }
            // Only published chapter links, never guessed episode URLs.
            return inspection(meta, EpisodeIndex.parse(html,meta,source),declared,uniqueNumbers=false)
        }

        val chapters = doc.select("li[data-chapter-number] a[href]").mapNotNull { link ->
            val url = link.absUrl("href")
            val path = url.toHttpUrlOrNull()?.encodedPath ?: return@mapNotNull null
            if (Sources.match(url) != source || !zonaUpload.matches(path)) return@mapNotNull null
            val number = link.closest("[data-chapter-number]")?.attr("data-chapter-number")
                ?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            ChapterLink(path.trimEnd('/').substringAfterLast('/'), "Capítulo $number", number, null, "es", url, source.name)
        }
        val result=meta.copy(artists=doc.select(".zt-hd__main a[href*=filter_by]").eachText().distinct().ifEmpty{meta.artists})
        return inspection(result,chapters,declared,uniqueNumbers=true)
    }

    private fun declaredChapterCount(doc:Document,lector:Boolean):Int?{
        if(lector){
            val heading=doc.select("h2,h3,h4").firstOrNull{it.text().contains("Capítulos Disponibles",true)}
            return heading?.text()?.let{Regex("\\((\\d+)\\)").find(it)?.groupValues?.get(1)?.toIntOrNull()}
        }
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

        internal fun lectorWork(row: JSONObject, source: Source): Work? {
            val slug = row.string("slug").takeIf(slugPattern::matches) ?: return null
            val title = row.string("title").takeIf(String::isNotBlank) ?: return null
            val cover = row.string("cover").takeIf(PublishedImages::validUrl)
            // Catalog discovery is independent of episode availability.
            return Work(title, "${source.root}manga/$slug", source.name, cover, row.string("lang"), category = row.string("type"), genres = row.optJSONArray("genres")?.let { a -> (0 until a.length()).mapNotNull { i -> when(val v=a.opt(i)){ is String -> v; is JSONObject -> v.optString("name").ifBlank{v.optString("title")}; else -> null } }.filter{it.isNotBlank()} }.orEmpty())
        }

        private fun lectorRankings(doc: Document, source: Source): List<Work> {
            val nuxt = NuxtData.read(doc) ?: return emptyList()
            return mapOf("Hoy" to "h-top-day", "Semana" to "h-top-week", "Mes" to "h-top-month").flatMap { (label, key) ->
                nuxt.entry(key)?.let { nuxt.listAt(it, "data") }.orEmpty().mapIndexedNotNull { index, row ->
                    val fields = JSONObject()
                    listOf("slug", "title", "cover", "lang", "type").forEach { fields.put(it, nuxt.stringAt(row, it)) }
                    fields.put("total_chapters", nuxt.intAt(row, "total_chapters"))
                    lectorWork(fields, source)?.copy(ranks = mapOf(label to index + 1))
                }
            }
        }
    }
}

/** Nuxt publishes a devalue table of index references in the page's initial data. */
private class NuxtData(private val table: JSONArray, private val entries: JSONObject) {
    private fun value(node: JSONObject, key: String): Any? = table.opt(node.optInt(key, -1))
    fun keys() = entries.keys()
    fun entry(key: String) = objectAt(entries, key)
    fun objectAt(node: JSONObject?, key: String) = node?.let { value(it, key) as? JSONObject }
    fun stringAt(node: JSONObject, key: String) = when (val item = value(node, key)) {
        is String -> item.trim()
        is Number -> item.toString()
        else -> ""
    }
    fun intAt(node: JSONObject, key: String) = stringAt(node, key).toIntOrNull() ?: 0
    fun listAt(node: JSONObject, key: String): List<JSONObject> {
        val refs = value(node, key) as? JSONArray ?: return emptyList()
        return (0 until refs.length()).mapNotNull { table.optJSONObject(refs.optInt(it, -1)) }
    }
    companion object {
        fun read(doc: Document): NuxtData? = runCatching {
            val data = JSONArray(doc.selectFirst("#__NUXT_DATA__")?.data() ?: return null)
            val root = data.getJSONObject(data.getJSONArray(0).getInt(1))
            val refs = data.getJSONArray(root.getInt("data"))
            NuxtData(data, data.getJSONObject(refs.getInt(1)))
        }.getOrNull()
    }
}
