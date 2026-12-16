package com.osorio.freemanga
import org.junit.Assert.*
import org.junit.Test
class NextPublishedChapterTest{
    private fun ch(n:String,lang:String="es",source:String="Manga Oni",suffix:String="")=
        ChapterLink(n+suffix,"Chapter "+n,n,null,lang,"https://manga-oni.com/reader/"+n+suffix,source)
    @Test fun continuesInPublishedNumericOrder(){
        val first=ch("1");val next=ch("1.5");val last=ch("2")
        val rows=listOf(last,ch("1",suffix="-duplicate"),ch("1.1","en"),next,first)
        assertEquals(next,ChapterOrder.nextPublished(first,rows))
        assertEquals(last,ChapterOrder.nextPublished(next,rows))
        assertNull(ChapterOrder.nextPublished(last,rows))
        assertNull(ChapterOrder.nextPublished(ch("9"),rows))
    }
    @Test fun neverSwitchesSourceOrLanguage(){
        val first=ch("1")
        assertNull(ChapterOrder.nextPublished(first,listOf(first,ch("2","en"),ch("2",source="ZonaTMO"))))
    }
}
