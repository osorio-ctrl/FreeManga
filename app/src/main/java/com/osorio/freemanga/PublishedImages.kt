package com.osorio.freemanga

import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.Jsoup
import org.jsoup.nodes.Element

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

    fun pages(html: String, chapter: ChapterLink): List<String> {
        val doc = Jsoup.parse(html, chapter.url)
        doc.select("aside,nav,footer,script,iframe,[role=advertisement],.ads,.advertisement").remove()
        val selector = when (chapter.source) {
            "LectorTMO" -> "main img[src*=leercapitulo], main img[alt*=página]"
            "ZonaTMO" -> "img.reader-image"
            "WEBTOON" -> "#_imageList img._images"
            "MGeko" -> "img.mgr-page"
            "NovelCool" -> "#viewer img.mangaread-manga-pic"
            "Naver Webtoon" -> "#sectionContWide img, .wt_viewer img"
            else -> ".reading-content img, .reading_content img, #readerarea img, " +
                ".chapter-content img, .chapter-images img, .reader-images img, " +
                "#chapter-reader img, .page-break img, img.chapter-img, img.manga-page"
        }
        return doc.select(selector).mapNotNull(::imageUrl).distinct()
    }
}
