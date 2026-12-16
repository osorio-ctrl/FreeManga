package com.osorio.freemanga
import org.junit.Assert.*
import org.junit.Test
class NewsEditorialTest {
    private val url="https://www.animenewsnetwork.com/news/test"
    @Test fun publicEditorialTextRetainsOrder(){
        val result=NewsMediaParser.parse("""<article><header>Not body</header><div class="meat"><p>First paragraph.</p><div>Second paragraph.<br>Third paragraph.</div><aside>Unrelated.</aside><img src="/test.jpg"></div></article>""",url)
        assertEquals(listOf("First paragraph.","Second paragraph.","Third paragraph."),result.paragraphs)
        assertTrue(result.editorialRecognized)
        assertEquals(1,result.media.size)
    }
    @Test fun restrictedContentIsNotParsed(){
        val result=NewsMediaParser.parse("""<article><script type="application/ld+json">{"isAccessibleForFree":false}</script><div class="meat"><p>Restricted text</p></div></article>""",url)
        assertEquals(Status.BLOCKED,result.status)
        assertTrue(result.paragraphs.isEmpty())
    }
    @Test fun noMediaDiffersFromUnknownLayout(){
        assertTrue(NewsMediaParser.parse("<article><p>Public news.</p></article>",url).editorialRecognized)
        assertEquals(Status.ERROR,NewsMediaParser.parse("<main>Unknown</main>",url).status)
    }
}
