package com.osorio.freemanga
import org.junit.Assert.*
import org.junit.Test
class NumberedChapterLinkTest {
    @Test fun recognizesBareNumbersInsidePublishedChapterListOnly(){
        val source=Sources.all.first { it.name == "Uchuujin Mangas" }
        val work=Work("Test title",source.root+"manga/test",source.name)
        val html="""<div class="chapter-list"><a href="/read/a">10</a><a href="/read/b">2.5</a><a href="/read/c">1</a></div><nav><a href="/unrelated">99</a></nav>"""
        assertEquals(listOf("1","2.5","10"),EpisodeIndex.parse(html,work,source).map{it.number})
    }
}
