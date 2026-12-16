package com.osorio.freemanga
import org.junit.Assert.*
import org.junit.Test
import okhttp3.OkHttpClient
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
class ZonaFixtureTest {
    @Test fun validatesSyntheticChapterAndImages(){
        val s=Sources.all.first{it.name=="ZonaTMO"}
        val w=Work("Fixture",s.root+"library/manga/42/fixture",s.name)
        val index=TmoExtractor(s,OkHttpClient()).inspectPublished(w,"""<h1 class="zt-hd__title">Fixture</h1><h2>Capítulos 1</h2><li data-chapter-number="1"><a href="/view_uploads/1">Read</a></li>""")
        assertTrue(index.chapters.complete)
        val c=index.chapters.chapters.single()
        val manifest=PublishedImages.manifest("""<div data-page-count="2"><img class="reader-image" src="/p1.png"><img class="reader-image" src="/p2.png"></div>""",c)
        assertNull(manifest.reason)
        assertEquals(listOf(s.root+"p1.png",s.root+"p2.png"),manifest.urls)
        // Locally generated image bytes, not images taken from the publisher.
        for(i in manifest.urls.indices){
            val image=BufferedImage(16,24,BufferedImage.TYPE_INT_RGB)
            image.setRGB(0,0,i+1)
            val bytes=ByteArrayOutputStream()
            assertTrue(ImageIO.write(image,"png",bytes))
            assertEquals(i+1,ImageIO.read(ByteArrayInputStream(bytes.toByteArray())).getRGB(0,0) and 0xffffff)
        }
    }
    @Test fun stableSourceIds(){
        assertEquals(9,Sources.all.size)
        assertEquals("ZonaTMO",Sources.preferred.first().name)
        assertEquals(11,Sources.snapshotId(Sources.preferred.first()))
        assertNull(Sources.match("https://lectortmo.online/"))
        assertNull(Sources.match("https://lectortmo.com/"))
        assertEquals(9,Sources.all.map(Sources::snapshotId).distinct().size)
    }
    @Test fun nestedChapterMarkersAndNonLiRows(){
        val s=Sources.all.first{it.name=="ZonaTMO"}
        val w=Work("Fixture",s.root+"library/manhwa/42/fixture",s.name)
        val html="""<h2>Capítulos 3</h2>
            <a href="/view_uploads/300"><span data-chapter-number="3">Read</span></a>
            <div data-chapter-number="2,5"><a href="/view_uploads/250">Read</a></div>
            <a data-chapter-number="1" href="/view_uploads/100">Read</a>
            <a href="/view_uploads/99">Unnumbered</a>
            <a href="/view_uploads/800" data-chapter-number="8"><span data-chapter-number="9">Conflict</span></a>
            <a data-chapter-number="4" href="https://example.org/view_uploads/4">External</a>
            <nav><a data-chapter-number="7" href="/view_uploads/7">Unrelated</a></nav>"""
        val result=TmoExtractor(s,OkHttpClient()).inspectPublished(w,html)
        assertEquals(listOf("1","2.5","3"),result.chapters.chapters.map{it.number})
        assertTrue(result.chapters.complete)
    }
}
