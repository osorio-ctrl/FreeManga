package com.osorio.freemanga
import org.junit.Assert.*
import org.junit.Test

class NewsMediaParserTest{
    private val url="https://www.animenewsnetwork.com/news/test"
    @Test fun extractsPublishedMediaOnly(){
        val html="""<meta property="og:image" content="/hero.jpg"><meta name="author" content="Test Author">
            <aside><img src="/advert.jpg"></aside><article><div itemprop="articleBody">
            <img data-src="/panel.gif" src="/fallback.png"><video poster="/poster.jpg"><source src="/trailer.mp4" type="video/mp4"></video>
            <iframe src="https://www.youtube.com/embed/abcdefghijk"></iframe>
            <audio src="/clip.mp3"></audio><a href="/document.pdf">PDF</a>
            <script>not media</script><a href="javascript:alert(1)">unsafe</a></div></article>"""
        val data=NewsMediaParser.parse(html,url)
        assertEquals("https://www.animenewsnetwork.com/hero.jpg",data.image)
        assertEquals("Test Author",data.author)
        assertEquals(listOf(NewsMediaKind.GIF,NewsMediaKind.VIDEO,NewsMediaKind.YOUTUBE,NewsMediaKind.AUDIO,NewsMediaKind.FILE),data.media.map{it.kind})
        assertEquals("https://www.youtube.com/watch?v=abcdefghijk",data.media[2].url)
    }
    @Test fun disallowsUnsafeLinks(){
        assertNull(NewsMediaParser.reference("http://example.org/a.mp4"))
        assertNull(NewsMediaParser.reference("https://user:pw@example.org/a.mp4"))
        assertNull(NewsMediaParser.youtube("https://youtube.com.evil.org/embed/abcdefghijk"))
    }
    @Test fun noGlobalPageImages(){
        assertTrue(NewsMediaParser.parse("<nav><img src='/logo.png'></nav>",url).media.isEmpty())
    }
}
