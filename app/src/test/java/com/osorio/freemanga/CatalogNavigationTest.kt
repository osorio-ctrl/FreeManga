package com.osorio.freemanga
import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test
class CatalogNavigationTest{
    @Test fun followsPublishedNext(){
        val source=Sources.all.first { it.name == "Uchuujin Mangas" }
        val url=source.root+"catalog?page=1"
        val doc=Jsoup.parse("""<nav class="pagination"><a rel="next" href="https://example.com/catalog?page=2">Next</a><a href="/catalog?page=2">Siguiente</a></nav>""",url)
        assertEquals(source.root+"catalog?page=2",CatalogNavigation.next(doc,source,url))
    }
    @Test fun preservesOriginalTitleAndGenre(){
        val source=Sources.all.first{it.name=="WEBTOON"}
        val html="""<html lang="es"><a href="/es/fantasy/test/list?title_no=42"><p class="subj">Dragón de prueba</p><p class="genre">Fantasía</p></a></html>"""
        val work=PublicHtmlExtractor.parse(html,source,"").single()
        assertEquals("Dragón de prueba",work.title)
        assertEquals(listOf("Fantasía"),work.genres)
    }
}
