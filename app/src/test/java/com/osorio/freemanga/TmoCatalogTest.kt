package com.osorio.freemanga

import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Test

class TmoCatalogTest {
    @Test fun zonaKeepsTitledCandidatesForCoverRecovery() {
        val source = Sources.all.first { it.name == "ZonaTMO" }
        val html = """
            <main>
              <a href="/library/manga/1/uno"><h4>Uno</h4><img class="cover-bg-img" src="/tc/uno.webp"></a>
              <a href="/library/manhwa/2/dos"><h4>Dos</h4></a>
              <a href="/library/manga/3/tres"><img src="/tc/tres.webp"></a>
            </main>
        """.trimIndent()
        val rows = TmoExtractor.zonaWorks(Jsoup.parse(html, source.root), source)
        assertEquals(listOf("Uno", "Dos"), rows.map(Work::title))
        assertEquals("manga", rows.first().category)
    }

    @Test fun zonaAndLectorUseChapterImagesInOrder() {
        val zona = ChapterLink("1", "Capítulo 1", "1", null, "es", "https://zonatmo.org/view_uploads/1", "ZonaTMO")
        val lector = zona.copy(url = "https://lectortmo.online/uno-capitulo-1", source = "LectorTMO")
        assertEquals(listOf("https://zonatmo.org/chapters/1.webp", "https://zonatmo.org/chapters/2.webp"),
            PublishedImages.pages("""<img class="reader-image" src="/chapters/1.webp"><img class="reader-image" data-src="/chapters/2.webp">""", zona))
        assertEquals(listOf("https://lectortmo.online/leercapitulo/001.webp"),
            PublishedImages.pages("""<main><img src="/cover.webp"><img src="/leercapitulo/001.webp"></main>""", lector))
    }
}
