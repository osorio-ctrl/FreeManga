package com.osorio.freemanga

import org.junit.Assert.assertEquals
import org.junit.Test

class PublishedImagesTest {
    private fun chapter(source: String, url: String) =
        ChapterLink("1", "Uno", "1", null, "es", url, source)

    @Test fun webtoonReadsLazyPanelsInOrderAndSkipsEpisodeThumbnails() {
        val chapter = chapter("WEBTOON", "https://www.webtoons.com/es/test/viewer")
        val html = """<img data-url="/thumb.jpg"><div id="_imageList">
            <img class="_images" src="/blank.png" data-url="https://cdn.example.org/first.jpg">
            <img class="_images" data-url="/second.jpg"></div>"""
        assertEquals(listOf("https://cdn.example.org/first.jpg", "https://www.webtoons.com/second.jpg"),
            PublishedImages.pages(html, chapter))
    }

    @Test fun genericReaderExcludesAdsAndEmptyDocuments() {
        val chapter = chapter("Uchuujin Mangas", "https://uchuujinmangas.com/chapter/1")
        assertEquals(listOf("https://uchuujinmangas.com/p1.jpg"), PublishedImages.pages(
            """<div class="reading-content"><aside><img src="/ad.jpg"></aside><img data-src="/p1.jpg"></div>""", chapter))
        assertEquals(emptyList<String>(), PublishedImages.pages("<img src='/logo.png'>", chapter))
    }
}
