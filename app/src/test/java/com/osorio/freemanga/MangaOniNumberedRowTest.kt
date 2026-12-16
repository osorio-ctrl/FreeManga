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
}
