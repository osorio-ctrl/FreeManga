package com.osorio.freemanga

import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.json.JSONObject
import org.json.JSONTokener

internal object PublishedImages {
    private val client = OkHttpClient.Builder().callTimeout(10, TimeUnit.SECONDS)
        .followRedirects(false).build()
    private val limit = Semaphore(3)
    private val covers = java.util.Collections.synchronizedMap(object : LinkedHashMap<String, String>(150, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > 150
    })

    suspend fun publishedCover(work: Work): String? {
        if (Sources.match(work.url)?.name != work.source) return null
        covers.get(work.url)?.let { return it }
        return limit.withPermit {
            val page = fetchPublic(client, work.url, "text/html")
            if (page.status != Status.OK) return@withPermit null
            val doc = Jsoup.parse(page.body, work.url)
            doc.selectFirst("meta[property=og:image], meta[name=twitter:image]")
                ?.absUrl("content")?.takeIf { Sources.host(it) != null }
                ?.also { covers.put(work.url, it) }
        }
    }

    fun validUrl(value: String): Boolean {
        val url = value.toHttpUrlOrNull() ?: return false
        return url.isHttps && url.port == 443 && url.username.isEmpty() &&
            url.password.isEmpty() && url.host.contains('.') && url.host.last().isLetter() &&
            !url.host.endsWith(".local") && !url.host.endsWith(".localhost") &&
            !url.host.endsWith(".internal") && !url.host.endsWith(".test") &&
            !url.host.endsWith(".invalid") && !url.encodedPath.contains("placeholder", true) &&
            !url.encodedPath.contains("no-cover", true)
    }

    fun imageUrl(element: Element): String? =
        listOf("data-url", "data-original", "data-lazy-src", "data-src", "src").asSequence()
            .map { element.absUrl(it).trim() }.firstOrNull(::validUrl)

    internal data class Manifest(
        val urls: List<String>, val rejected: Int, val expected: Int?, val reason: String?,
        val status: Status = Status.EMPTY,
        val fallback: List<String?> = emptyList(),
        val indexedPages: List<String?>? = null,
    )
    fun pages(html: String, chapter: ChapterLink): List<String> = manifest(html, chapter).urls

    private val uchuReaderCall = Regex("""(?:^|[;\s])ts_reader\.run\s*\(""")

    internal fun uchuPages(scripts: List<Element>, expected: Int?): Manifest? {
        val payload = scripts.firstNotNullOfOrNull { script ->
            val data = script.data()
            val call = uchuReaderCall.find(data) ?: return@firstNotNullOfOrNull null
            runCatching { JSONTokener(data.substring(call.range.last + 1)).nextValue() as? JSONObject }.getOrNull()
        } ?: return null
        if (payload.optBoolean("protected") || payload.optString("unlock_token").let { it.isNotBlank() && it != "null" })
            return Manifest(emptyList(), 0, expected, "El capítulo tiene acceso restringido.", Status.BLOCKED)
        val sources = payload.optJSONArray("sources")?.objects().orEmpty()
        val preferred = payload.optString("defaultSource")
        val options = sources.sortedByDescending { it.optString("source") == preferred }
            .mapNotNull { it.optJSONArray("images")?.takeIf { pages -> pages.length() in 1..1000 } }
        val count = expected ?: options.firstOrNull()?.length() ?: return null
        val complete = options.mapNotNull { images ->
            if (images.length() != count) return@mapNotNull null
            val urls = (0 until images.length()).mapNotNull { i -> (images.opt(i) as? String)?.takeIf(::validUrl) }
            urls.takeIf { it.size == count }
        }
        val chosen = complete.firstOrNull()
            ?: return Manifest(emptyList(), count, count, "Reader contains unresolved page images")
        val fallback = complete.drop(1).firstOrNull { it != chosen }.orEmpty()
        return Manifest(chosen, 0, count, null, fallback = fallback)
    }

    private fun jumpPages(doc: org.jsoup.nodes.Document): Manifest {
        val episode = RegionalCatalog.jumpProduct(doc)
            ?: return Manifest(emptyList(), 0, null, "No published reader pages")
        if (!episode.optBoolean("isPublic") || episode.optBoolean("hasPurchased")) {
            return Manifest(emptyList(), 0, null, "El capítulo tiene acceso restringido.", Status.BLOCKED)
        }
        val pages = episode.optJSONObject("pageStructure")?.optJSONArray("pages")?.objects().orEmpty()
            .filter { it.optString("type") == "main" }
        if (pages.isEmpty() || pages.size > 1000) return Manifest(emptyList(), 0, null, "No published reader pages")
        if (pages.any { !it.isNull("drmHash") && it.optString("drmHash").isNotBlank() }) {
            return Manifest(emptyList(), 0, pages.size, "El capítulo tiene acceso restringido.", Status.BLOCKED)
        }
        val urls = pages.mapNotNull { it.optString("src").takeIf(::validUrl)?.takeIf { url ->
            url.toHttpUrlOrNull()?.host == "cdn-ak-img.shonenjumpplus.com"
        } }
        return Manifest(urls, pages.size - urls.size, pages.size,
            if (urls.size == pages.size) null else "Reader contains unresolved page images")
    }

    private val pageNumber = Regex("""(?i)^p[áa]gina\s+(\d+)$""")
    private val pageCounter = Regex("""^\d+\s*/\s*(\d+)$""")
    private val placeholder = Regex(
        """(?i)(?:blank|spacer|loading|transparent|pixel|placeholder|no-image)(?:[-_][^.]*)?\.[a-z0-9]+"""
    )
    private val thumbnail = Regex("""(?i)(?:thumb(?:nail)?|preview)(?:[-_][^.]*)?\.[a-z0-9]+""")
    private val imageAttributes = listOf("data-url", "data-original", "data-lazy-src", "data-src", "src")
    private val zonaImageAttributes = listOf("data-original", "src", "data-lazy-src", "data-src", "data-url")

    private fun readerImage(value: String): Boolean =
        validUrl(value) && !value.toHttpUrlOrNull()!!.encodedPath.substringAfterLast('/').matches(placeholder)

    private fun declaredPages(doc: Document): Int? =
        doc.selectFirst("[data-page-count], [data-total-pages]")?.let {
            it.attr("data-page-count").ifBlank { it.attr("data-total-pages") }.toIntOrNull()?.takeIf { n -> n in 1..1000 }
        }

    private fun zonaImages(image: Element): List<String> =
        zonaImageAttributes.map { image.absUrl(it).trim() }
            .distinct().filter(::readerImage)
            .filterNot { it.toHttpUrlOrNull()!!.encodedPath.substringAfterLast('/').matches(thumbnail) }
            .sortedByDescending { it.toHttpUrlOrNull()!!.encodedPath.startsWith("/chapters/") }

    private fun zonaPages(doc: Document, chapter: ChapterLink): Manifest {
        val declared = doc.selectFirst("#page-counter")?.text()?.let { pageCounter.matchEntire(it) }
            ?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 1..1000 }
            ?: declaredPages(doc) ?: chapter.expectedPages?.takeIf { it in 1..1000 }
        val wraps = doc.select("#reader-wrap .reader-img-wrap")
        val rows = if (wraps.isNotEmpty()) wraps.map { wrap ->
            val image = wrap.selectFirst("img.reader-image")
            val number = wrap.attr("data-page").toIntOrNull()
                ?: image?.let { pageNumber.matchEntire(it.attr("alt").trim())?.groupValues?.get(1)?.toIntOrNull() }
            number to image?.let(::zonaImages).orEmpty()
        } else doc.select("img.reader-image").map { img ->
            pageNumber.matchEntire(img.attr("alt").trim())?.groupValues?.get(1)?.toIntOrNull() to zonaImages(img)
        }
        if (rows.isEmpty() || rows.none { it.second.isNotEmpty() }) {
            return Manifest(emptyList(), rows.size, declared, "No published reader pages")
        }
        if (rows.size > 1000 || rows.any { (number, _) -> number != null && number !in 1..1000 }) {
            return Manifest(emptyList(), 0, declared, "Reader manifest exceeds supported size")
        }
        val numbered = rows.all { it.first != null }
        if (!numbered && rows.any { it.first != null }) {
            return Manifest(emptyList(), 0, declared, "Reader page positions are inconsistent")
        }
        if (!numbered && declared != null && rows.size != declared) {
            return Manifest(emptyList(), 0, declared, "Expected $declared pages; found ${rows.size}")
        }
        val byPage = if (numbered) rows.groupBy({ it.first!! }, { it.second }).mapValues { (_, options) ->
            options.flatten().distinct()
        } else rows.mapIndexed { index, (_, options) -> index + 1 to options }.toMap()
        val count = maxOf(declared ?: 0, byPage.keys.maxOrNull() ?: 0)
        val indexed = (1..count).map { byPage[it]?.firstOrNull() }
        val missing = indexed.count { it == null }
        val fallback = (1..count).map { byPage[it]?.getOrNull(1) }.takeIf { it.any { url -> url != null } }.orEmpty()
        val reason = when {
            missing > 0 -> "Expected $count pages; found ${count - missing}"
            count == 1 && declared == null && wraps.isEmpty() -> "Single image without published page count; chapter completeness unknown"
            else -> null
        }
        return Manifest(indexed.filterNotNull(), missing, count, reason, fallback = fallback,
            indexedPages = indexed.takeUnless { count == 1 && declared == null && wraps.isEmpty() })
    }

    /** Parse page references published by the selected reader, preserving page order. */
    fun manifest(html: String, chapter: ChapterLink): Manifest {
        val doc = Jsoup.parse(html, chapter.url)
        if (chapter.source == "Shōnen Jump+") return jumpPages(doc)
        if (chapter.source == "AnimeBbg" && doc.selectFirst("[data-template=abbg_catalog_reader_paywall]") != null) {
            return Manifest(emptyList(), 0, chapter.expectedPages, "El capítulo tiene acceso restringido.", Status.BLOCKED)
        }
        if (chapter.source == "Uchuujin Mangas") {
            uchuPages(doc.select("script:not([src])"), chapter.expectedPages)?.let { return it }
        }
        doc.select("aside,nav,footer,script,iframe,[role=advertisement],.ads,.advertisement").remove()
        if (chapter.source == "ZonaTMO") return zonaPages(doc, chapter)
        val selector = ContentProfiles.get(chapter.source)?.images.orEmpty()
        if (selector.isBlank()) return Manifest(emptyList(), 0, chapter.expectedPages, "Reader layout not supported")
        val rawImages = doc.select(selector)
        val elements = if (chapter.source == "MGeko") rawImages.filterNot {
            it.attr("alt").equals("Mgeko credits", ignoreCase = true)
        } else rawImages
        val animeBbg = chapter.source == "AnimeBbg"
        val numbered = if (animeBbg) elements.map { it.closest("[data-page-num]")?.attr("data-page-num")?.toIntOrNull() }
            else emptyList()
        val publishedNumbers = numbered.takeIf { it.isNotEmpty() && it.all { number -> number != null && number in 1..1000 } }
        val expected = chapter.expectedPages ?: declaredPages(doc)
            ?: if (animeBbg) doc.selectFirst(".abbgReader-pageNum")?.text()?.substringAfter('/')?.trim()
                ?.toIntOrNull()?.takeIf { it in 1..1000 } else null
        var rejected=0
        val found=mutableListOf<String>()
        for(element in elements){
            val value = imageAttributes.asSequence().map { element.absUrl(it).trim() }.firstOrNull {
                readerImage(it) && (!animeBbg || it.toHttpUrlOrNull()?.let { img ->
                    img.host.endsWith(".animebbg.net") && img.encodedPath.startsWith("/pub/")
                } == true)
            }
            if(value==null)rejected++ else found.add(value)
        }
        val publicSinglePage = chapter.source in setOf("WEBTOON", "NAVER WEBTOON", "Fliptru", "MGeko") &&
            elements.size == 1 && found.size == 1
        val reason=when{
            found.isEmpty()->"No published reader pages"
            rejected>0->"Reader contains unresolved page images"
            publishedNumbers != null && publishedNumbers.withIndex().any { it.index + 1 != it.value } ->
                "Reader page numbers are missing or out of order"
            expected!=null&&found.size!=expected->"Expected $expected pages; found "+found.size
            expected==null&&found.size==1&&!publicSinglePage->"Single image without published page count; chapter completeness unknown"
            found.size>1000->"Reader manifest exceeds supported size"
            else->null
        }
        return Manifest(found,rejected,expected ?: if (publicSinglePage) 1 else null,reason)
    }
}
