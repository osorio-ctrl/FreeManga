package com.osorio.freemanga
import org.junit.Assert.*
import org.junit.Test
class CatalogPolicyTest {
    @Test fun accessRestrictionsAreNotSuccess() {
        listOf(401,402,403,407,429,451).forEach { assertEquals(Status.BLOCKED,CatalogPolicy.status(it)) }
        assertEquals(Status.BLOCKED,CatalogPolicy.status(200,"<title>Just a moment</title>"))
        assertEquals(Status.BLOCKED,CatalogPolicy.status(503,challenge=true))
        assertEquals(Status.ERROR,CatalogPolicy.status(502))
        assertEquals(Status.OK,CatalogPolicy.status(200))
    }
    @Test fun canonicalUrlsKeepMeaningfulParameters() {
        assertEquals("https://example.com/manga/a?id=4",CatalogPolicy.canonical("https://www.example.com/manga/a/?id=4&utm_source=test#top"))
        assertNotEquals(CatalogPolicy.canonical("https://example.com/manga/a?id=4"),CatalogPolicy.canonical("https://example.com/manga/a?id=5"))
    }
    @Test fun unicodeAliasesPreserved() {
        val w=Work("Forest","https://example.com/manga/a","test",aliases=listOf("森", "Ｆｏｒｅｓｔ", "Лес"))
        assertTrue(CatalogPolicy.matches(w,"森"))
        assertTrue(CatalogPolicy.matches(w,"forest"))
        assertTrue(CatalogPolicy.matches(w,"ЛЕС"))
    }
    @Test fun searchesWithoutChangingPublishedTitle() {
        val title = "Cómo criar Villanos correctamente"
        val work = Work(title, "https://example.com/manga/villanos", "test")
        assertTrue(CatalogPolicy.matches(work, "como criar villanos correctamente"))
        assertEquals(title, work.title)
    }
    @Test fun retainsVerifiedMetadataAndSourceTitle() {
        val verified = Work("Título publicado", "https://example.com/manga/a", "test", genres=listOf("Fantasía"), verified=true)
        val merged = CatalogPolicy.mergeMetadata(verified, verified.copy(title="Alias de catálogo", genres=emptyList(), verified=false))
        assertEquals("Título publicado", merged.title)
        assertEquals(listOf("Fantasía"), merged.genres)
        assertTrue(merged.verified)
        assertTrue(CatalogPolicy.matches(merged,"Alias de catálogo"))
    }
    @Test fun noCrossSourceFalseMerges() {
        val a=Work("Forest","https://example.com/manga/a","test")
        assertEquals(1,CatalogPolicy.unique(listOf(a,a.copy(url=a.url+"?utm_source=x"))).size)
        assertEquals(2,CatalogPolicy.unique(listOf(a,a.copy(url="https://other.example/manga/a"))).size)
    }
    @Test fun ignoreAdvertiserLinks() {
        val source=Sources.all.first { it.name == "Uchuujin Mangas" }
        val html="""<html lang="ja"><body><a href="/manga/forest" title="森">森</a><aside><a href="/manga/ad">森</a></aside><a href="https://ads.example/manga/a">森</a></body></html>"""
        val rows=PublicHtmlExtractor.parse(html,source,"森")
        assertEquals(1,rows.size)
        assertEquals("ja",rows.single().language)
    }
}
