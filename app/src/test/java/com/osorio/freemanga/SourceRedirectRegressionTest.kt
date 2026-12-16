package com.osorio.freemanga
import org.junit.Assert.*
import org.junit.Test
class SourceRedirectRegressionTest{
    @Test fun kuMangaOnlySeriesInCatalog(){
        val s=Sources.all.first{it.name=="KuManga"}
        val detail=Work("Example","https://www.kumanga.com/manga/2212/example",s.name)
        val chapter=Work("Example Capítulo 8","https://www.kumanga.com/manga/c/786438",s.name)
        assertTrue(Sources.isCatalogWork(detail))
        assertFalse(Sources.isCatalogWork(chapter))
        assertEquals(listOf(detail),CatalogLocalIndex(listOf(detail,chapter)).works)
        val rows=PublicHtmlExtractor.parse("""<a href="/manga/c/786438"><h3>Example Capítulo 8</h3></a><a href="/manga/2212/example"><h3>Example</h3></a>""",s,"")
        assertEquals(listOf(detail.url),rows.map{it.url})
    }
}
