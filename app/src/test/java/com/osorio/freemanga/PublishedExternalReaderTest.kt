package com.osorio.freemanga
import org.junit.Assert.*
import org.junit.Test
class PublishedExternalReaderTest {
    @Test fun officialPublisherUsesOwnReader(){
        val c=PublishedExternalChapter("Chapter 1","1","en","https://mangaplus.shueisha.co.jp/viewer/100")
        assertTrue(PublishedExternalReader.allowed(c.url))
        assertNull(PublishedExternalReader.nativeChapter(c))
        assertEquals("MANGA Plus",PublishedExternalReader.provider(c.url))
    }
    @Test fun externalNativeRouteReusesExistingExtractor(){
        val c=PublishedExternalChapter("Chapter 2","2","en","https://www.mgeko.cc/manga/a/chapter-2/","chapter-id")
        val routed=PublishedExternalReader.nativeChapter(c)
        assertEquals("MGeko",routed?.source)
        assertEquals(c.url,routed?.url)
        assertEquals("chapter-id",routed?.id)
    }
    @Test fun publisherDomainsAndVizExclusion(){
        assertTrue(PublishedExternalReader.allowed("https://global.manga-up.com/manga/1"))
        assertTrue(PublishedExternalReader.allowed("https://www.omoi.com/series/a"))
        assertTrue(PublishedExternalReader.allowed("https://br.comikey.com/read/a"))
        assertTrue(PublishedExternalReader.permitsNavigation("https://www.azuki.co/series/a","https://www.omoi.com/series/a"))
        val viz=Work("Example","https://mangadex.org/title/example","MangaDex",
            availableLanguages=listOf("en"),ranks=PublishedExternalReader.publisherFlags("https://www.viz.com/shonenjump/a"))
        assertNull(DiscoveryLanguage.discoveryProject(viz,"en"))
        assertNotNull(DiscoveryLanguage.project(viz,"en"))
        assertFalse(PublishedExternalReader.allowed("https://www.viz.com/shonenjump/a"))
    }
    @Test fun navigationDoesNotAcceptArbitraryRedirects(){
        assertFalse(PublishedExternalReader.permitsNavigation("https://www.viz.com/shonenjump/chapters/a","https://mangaplus.shueisha.co.jp/viewer/1"))
        assertFalse(PublishedExternalReader.allowed("https://mangaplus.shueisha.co.jp.evil.org/viewer/1"))
        assertFalse(PublishedExternalReader.allowed("http://mangaplus.shueisha.co.jp/viewer/1"))
        assertFalse(PublishedExternalReader.permitsNavigation("https://mangaplus.shueisha.co.jp/viewer/1","https://example.org/a"))
    }
}