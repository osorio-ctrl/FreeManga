package com.osorio.freemanga

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.Jsoup
import org.jsoup.nodes.Element

internal object PublishedImages {
    fun imageUrl(element: Element): String? =
        listOf("data-url", "data-original", "data-lazy-src", "data-src", "src").asSequence()
            .map { element.absUrl(it).trim() }
            .firstOrNull { value ->
                val url = value.toHttpUrlOrNull()
                url != null && url.isHttps && url.port == 443 && url.username.isEmpty() &&
                    url.password.isEmpty() && url.host.contains('.') &&
                    url.host.last().isLetter() && !url.host.endsWith(".local") &&
                    !url.host.endsWith(".localhost") && !url.host.endsWith(".internal")
            }

    fun pages(html: String, chapter: ChapterLink): List<String> {
        val doc = Jsoup.parse(html, chapter.url)
        doc.select("aside,nav,footer,script,iframe,[role=advertisement],.ads,.advertisement").remove()
        val selector = when (chapter.source) {
            "WEBTOON" -> "#_imageList img._images"
            "Naver Webtoon" -> "#sectionContWide img, .wt_viewer img"
            else -> ".reading-content img, .reading_content img, #readerarea img, " +
                ".chapter-content img, .chapter-images img, .reader-images img, " +
                "#chapter-reader img, .page-break img, img.chapter-img, img.manga-page"
        }
        return doc.select(selector).mapNotNull(::imageUrl).distinct()
    }
}
