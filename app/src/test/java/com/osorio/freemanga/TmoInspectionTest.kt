package com.osorio.freemanga

import okhttp3.OkHttpClient
import org.junit.Assert.*
import org.junit.Test

/** Synthetic fixtures only: these tests do not certify live third-party sites. */
class TmoInspectionTest{
    private val zona=Sources.all.first{it.name=="ZonaTMO"}
    @Test fun zonaMetadataAndIndexShareIdentity(){
        val work=Work("Old title",zona.root+"library/manhwa/42/test",zona.name)
        val html="""<meta property="og:image" content="https://example.org/cover.jpg">
            <h1 class="zt-hd__title">Correct title</h1><h2>Capítulos 3</h2>
            <a class="zt-hd__genre">Fantasy</a>
            <li data-chapter-number="10"><a href="/view_uploads/100">Read</a></li>
            <li data-chapter-number="2.5"><a href="/view_uploads/25">Read</a></li>
            <li data-chapter-number="1"><a href="/view_uploads/1">Read</a></li>
            <li data-chapter-number="7"><a href="https://example.org/view_uploads/7">Wrong host</a></li>"""
        val result=TmoExtractor(zona,OkHttpClient()).inspectPublished(work,html)
        assertEquals(work.url,result.work.url)
        assertEquals("Correct title",result.work.title)
        assertEquals(listOf("Fantasy"),result.work.genres)
        assertEquals(listOf("1","2.5","10"),result.chapters.chapters.map{it.number})
        assertTrue(result.chapters.complete)
    }
    @Test fun partialIndexIsNotCertifiedComplete(){
        val work=Work("Test",zona.root+"library/manhwa/42/test",zona.name)
        val html="""<h2>Capítulos 152</h2><li data-chapter-number="1"><a href="/view_uploads/1">Read</a></li>"""
        val result=TmoExtractor(zona,OkHttpClient()).inspectPublished(work,html)
        assertFalse(result.chapters.complete)
        assertTrue(result.chapters.reason.orEmpty().contains("declared=152"))
    }
    @Test fun refusesWrongSeriesSource(){
        val result=TmoExtractor(zona,OkHttpClient()).inspectPublished(Work("Test","https://example.org/manga/test","Other"),"")
        assertEquals(Status.ERROR,result.chapters.status)
    }
}
