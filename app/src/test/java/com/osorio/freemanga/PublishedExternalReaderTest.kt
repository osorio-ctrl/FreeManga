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
    @Test fun navigationDoesNotAcceptArbitraryRedirects(){
        assertTrue(PublishedExternalReader.permitsNavigation("https://www.viz.com/shonenjump/chapters/a","https://mangaplus.shueisha.co.jp/viewer/1"))
        assertFalse(PublishedExternalReader.allowed("https://mangaplus.shueisha.co.jp.evil.org/viewer/1"))
        assertFalse(PublishedExternalReader.allowed("http://mangaplus.shueisha.co.jp/viewer/1"))
        assertFalse(PublishedExternalReader.permitsNavigation("https://mangaplus.shueisha.co.jp/viewer/1","https://example.org/a"))
    }
}