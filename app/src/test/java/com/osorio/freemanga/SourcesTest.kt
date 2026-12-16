package com.osorio.freemanga
import org.junit.Assert.*
import org.junit.Test
class SourcesTest {
    @Test fun retainedSourcesKeepTheirSnapshotIds() {
        assertEquals(mapOf("MangaDex" to 4, "Uchuujin Mangas" to 5, "ZonaTMO" to 11,
            "WEBTOON" to 12, "MGeko" to 13, "Fliptru" to 14, "NAVER WEBTOON" to 15, "Shōnen Jump+" to 16), Sources.all.associate { it.name to Sources.snapshotId(it) })
        assertEquals("ZonaTMO", Sources.preferred.first().name)
    }
    @Test fun rootsOnly() {
        assertEquals("https://zonatmo.org/", Sources.match("https://zonatmo.org/viewer/example")?.root)
        assertNull(Sources.match("https://zonatmo.org.evil.test/"))
    }
    @Test fun publicHtml() {
        val s = Sources.all.first { it.name == "Uchuujin Mangas" }
        val html = """<a href="/manga/forest" title="Forest"><img src="/cover.png"></a><a href="/manga/forest/chapter-1">Chapter</a><a href="https://other.test/manga/forest">Forest</a>"""
        assertEquals(1, PublicHtmlExtractor.parse(html,s,"forest").size)
        assertTrue(PublicHtmlExtractor.parse(html,s,"ocean").isEmpty())
    }
}
