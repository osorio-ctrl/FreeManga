package com.osorio.freemanga

import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.Jsoup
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
        val fallback: List<String> = emptyList(),
    )
    fun pages(html: String, chapter: ChapterLink): List<String> = manifest(html, chapter).urls

    private val uchuReaderCall = Regex("""(?:^|[;\s])ts_reader\.run\s*\(""")

    private fun uchuPages(scripts: List<Element>, expected: Int?): Manifest? {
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
        val selector = ContentProfiles.get(chapter.source)?.images.orEmpty()
        if (selector.isBlank()) return Manifest(emptyList(), 0, chapter.expectedPages, "Reader layout not supported")
        val rawImages = doc.select(selector)
        val elements = if (chapter.source == "MGeko") rawImages.filterNot {
            it.attr("alt").equals("Mgeko credits", ignoreCase = true)
        } else rawImages
        val zona = chapter.source == "ZonaTMO"
        val animeBbg = chapter.source == "AnimeBbg"
        val numbered = if (zona) elements.map {
            Regex("""(?i)^página\s+(\d+)$""").matchEntire(it.attr("alt"))?.groupValues?.get(1)?.toIntOrNull()
        } else if (animeBbg) elements.map { it.closest("[data-page-num]")?.attr("data-page-num")?.toIntOrNull() }
        else emptyList()
        val publishedNumbers = numbered.takeIf { it.isNotEmpty() && it.all { number -> number != null && number in 1..1000 } }
        val expected = chapter.expectedPages ?: doc.selectFirst("[data-page-count], [data-total-pages]")?.let {
            it.attr("data-page-count").ifBlank { it.attr("data-total-pages") }.toIntOrNull()?.takeIf { n -> n in 1..1000 }
        } ?: if (animeBbg) doc.selectFirst(".abbgReader-pageNum")?.text()?.substringAfter('/')?.trim()
            ?.toIntOrNull()?.takeIf { it in 1..1000 } else publishedNumbers?.filterNotNull()?.maxOrNull()
        val attributes = if (zona) listOf("src", "data-src", "data-original", "data-lazy-src", "data-url")
            else listOf("data-url", "data-original", "data-lazy-src", "data-src", "src")
        var rejected=0
        val found=mutableListOf<String>()
        for(element in elements){
            val value=attributes.asSequence()
                .map{element.absUrl(it).trim()}.firstOrNull{
                    validUrl(it) && (!animeBbg || it.toHttpUrlOrNull()?.let { img ->
                        img.host.endsWith(".animebbg.net") && img.encodedPath.startsWith("/pub/")
                    } == true) && !it.toHttpUrlOrNull()!!.encodedPath.substringAfterLast('/').matches(
                        Regex("(?i)(?:blank|spacer|loading|transparent|pixel|placeholder|no-image)(?:[-_][^.]*)?\\.[a-z0-9]+"))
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
