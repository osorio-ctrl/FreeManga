package com.osorio.freemanga
import org.junit.Assert.*
import org.junit.Test
class ContentValidationTest{
    private fun row(n:String,lang:String="es",volume:String?=null)=ChapterLink(n,"",n,volume,lang,"https://uchuujinmangas.com/chapter/$n","Uchuujin Mangas")
    @Test fun profileForEveryConfiguredSource(){
        assertTrue(Sources.all.all{ContentProfiles.get(it.name)!=null})
    }
    @Test fun rejectsSummaryAndPlaceholderTitles(){
        assertFalse(PublishedTitle.valid("5.0 Summary N/A More details"))
        assertTrue(PublishedTitle.valid("Cómo criar villanos correctamente"))
    }
    @Test fun chapterOrderAndMatching(){
        assertEquals(listOf("1","2.5","10"),ChapterOrder.sorted(listOf(row("10"),row("2.5"),row("1"))).map{it.number})
        assertTrue(ChapterOrder.sameChapter(row("2.50"),row("2,5")))
        assertFalse(ChapterOrder.sameChapter(row("2","es"),row("2","en")))
        assertFalse(ChapterOrder.sameChapter(row("2",volume="1"),row("2",volume="2")))
    }
    @Test fun incompleteManifestNotAccepted(){
        val c=row("1").copy(expectedPages=3)
        val html="""<div class="reading-content"><img src="/p1.jpg"><img src="/blank.png"><img src="/p3.jpg"></div>"""
        val manifest=PublishedImages.manifest(html,c)
        assertEquals(2,manifest.urls.size)
        assertEquals(1,manifest.rejected)
        assertNotNull(manifest.reason)
        assertNotNull(PublishedImages.manifest("""<div class="reading-content"><img src="/p1.jpg"></div>""",c.copy(expectedPages=null)).reason)
    }
    @Test fun refusesAmbiguousAutomaticEdition(){
        val a=Work("Long work title","https://uchuujinmangas.com/manga/a","Uchuujin Mangas")
        val b=Work(a.title,"https://www.mgeko.cc/manga/a","MGeko")
        assertFalse(EditionCompatibility.sameWork(a,b))
        assertTrue(EditionCompatibility.sameWork(a.copy(artists=listOf("Author")),b.copy(artists=listOf("Author"))))
    }
}
