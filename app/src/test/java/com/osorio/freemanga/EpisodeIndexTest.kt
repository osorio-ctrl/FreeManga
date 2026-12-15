package com.osorio.freemanga
import org.junit.Assert.*
import org.junit.Test
class EpisodeIndexTest {
    @Test fun naverOnlyPublishedSameSeries(){
        val s=Sources.all.first{it.name=="Naver Webtoon"}
        val w=Work("Test","https://comic.naver.com/webtoon/list?titleId=42",s.name)
        val html="""<html lang="ko"><a href="/webtoon/detail?titleId=42&no=2">둘</a><a href="/webtoon/detail?titleId=42&no=1">하나</a><a href="/webtoon/detail?titleId=77&no=3">other</a><a href="/webtoon/detail?titleId=42&no=1">duplicate</a></html>"""
        val rows=EpisodeIndex.parse(html,w,s)
        assertEquals(listOf("1","2"),rows.map{it.number})
        assertEquals("ko",rows.first().language)
    }
    @Test fun genericOnlyVisibleLinks(){
        val s=Sources.all.first()
        val w=Work("Test",s.root+"manga/forest",s.name)
        val html="""<a href="/manga/forest/chapter-2.5">Chapter 2.5</a><a href="/manga/forest/chapter-1">Capítulo 1</a><a href="/manga/other/chapter-9">Chapter 9</a>"""
        assertEquals(listOf("1","2.5"),EpisodeIndex.parse(html,w,s).map{it.number})
    }
    @Test fun internationalOnlySameSeries(){
        val s=Sources.all.first{it.name=="WEBTOON"}
        val w=Work("Test",s.root+"en/fantasy/test/list?titleId=42",s.name)
        val html="""<a href="/en/fantasy/test/episode-1/viewer?titleId=42&episode_no=1">Episode 1</a><a href="/en/fantasy/other/episode-1/viewer?title_no=2&episode_no=1">other</a>"""
        assertEquals(1,EpisodeIndex.parse(html,w,s).size)
    }
}
