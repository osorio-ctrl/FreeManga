package com.osorio.freemanga
import org.junit.Assert.*
import org.junit.Test
class MangaOniNumberedRowTest{
    @Test fun recognizesNumberedRowsWithoutLegacyContainer(){
        val s=Sources.all.first{it.name=="Manga Oni"}
        val work=Work("Fixture",s.root+"manga/fixture/",s.name)
        val html="""<main><div data-chapter-number="2"><a href="/reader/2">Capítulo 2</a></div><div data-chapter-number="1"><a href="/reader/1">Capítulo 1</a></div><a href="/other/8">Capítulo 8</a></main>"""
        assertEquals(listOf("1","2"),EpisodeIndex.parse(html,work,s).map{it.number})
    }
    @Test fun recognizesNestedEntryTitleMarkers(){
        val s=Sources.all.first{it.name=="Manga Oni"}
        val work=Work("Fixture",s.root+"manga/fixture/",s.name)
        val html="""<main>
            <a href="/reader/982"><div class="entry-title">Capítulo 12.5 <span class="timeago" data-num="982" datetime="2026-12-16">Hoy</span></div></a>
            <a href="/reader/981"><div class="entry-title">Capítulo 12 <span class="timeago" data-num="981">Ayer</span></div></a>
            <a href="/other/8">Capítulo 8</a>
            <a href="https://example.org/reader/9"><div class="entry-title">Capítulo 9<span class="timeago" data-num="9"></span></div></a>
            <a href="/manga/other/"><div class="entry-title">Other series<span class="timeago" data-num="99"></span></div></a>
        </main>"""
        val rows=EpisodeIndex.parse(html,work,s)
        assertEquals(listOf("12","12.5"),rows.map{it.number})
        assertEquals(listOf(s.root+"reader/981",s.root+"reader/982"),rows.map{it.url})
    }
}
