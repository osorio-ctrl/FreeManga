package com.osorio.freemanga
import org.junit.Assert.*
import org.junit.Test
class SourcesTest {
    @Test fun allSources() { assertEquals(16, Sources.all.size); assertEquals(16, Sources.all.map { it.root }.distinct().size) }
    @Test fun rootsOnly() { assertEquals("https://www.kumanga.com/", Sources.match("https://www.kumanga.com/manga/leer/123?token=x")?.root); assertNull(Sources.match("https://www.kumanga.com.evil.test/")) }
    @Test fun publicHtml() {
        val s = Sources.all.first()
        val html = """<a href="/manga/forest" title="Forest"><img src="/cover.png"></a><a href="/manga/forest/chapter-1">Chapter</a><a href="https://other.test/manga/forest">Forest</a>"""
        assertEquals(1, PublicHtmlExtractor.parse(html,s,"forest").size)
        assertTrue(PublicHtmlExtractor.parse(html,s,"ocean").isEmpty())
    }
}
