package com.osorio.freemanga

import kotlinx.coroutines.runBlocking
import okhttp3.Request
import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class WebComicsTest {
    private val root = "https://comic.example.org/archive"
    private val work = Work("Glass Moon",root,WebPublic.source(root)!!.name,language="en")
    @Test fun publishedSectionsKeepTheirPageDocumentsInOrder() {
        val html = """<select name=comic><option value="comic/a">A</option><option value="comic/b">B</option><option value="comic/c">C</option></select>
            <div class=cc-storyline-header><a href="/comic/a">Chapter 1</a></div>
            <div class=cc-storyline-header><a href="/comic/c">Chapter 2</a></div>"""
        val (rows,groups) = WebComics.index(Jsoup.parse(html,root),work)
        assertEquals(listOf("1","2"),rows.map { it.number })
        assertEquals(listOf(2,1),rows.map { it.expectedPages })
        assertEquals(listOf("a","b"),groups.getValue(rows[0].url).map { it.substringAfterLast('/') })
    }
    @Test fun aRetroactiveBonusCollectionDoesNotSwallowLaterChapters() {
        val pages = ('a'..'f').joinToString("") { "<option value='/comic/$it'>$it</option>" }
        val starts = listOf("a" to "Chapter 1","d" to "Chapter 2","b" to "Guest Art","f" to "Chapter 3")
            .joinToString("") { (path,name) -> "<div class=cc-storyline-header><a href='/comic/$path'>$name</a></div>" }
        val (_, groups) = WebComics.index(Jsoup.parse("<select name=comic>$pages</select>$starts",root),work)
        assertEquals(listOf("d","e"),groups.getValue("https://comic.example.org/comic/d").map { it.substringAfterLast('/') })
        assertEquals(1,groups.getValue("https://comic.example.org/comic/b").size)
    }
    @Test fun extractsPublishedScriptImagesAndRejectsRestrictedDocuments() {
        val script = """<script>ts_reader.run({"sources":[{"images":["https://cdn.example.org/01.png","https://cdn.example.org/02.png"]}]});</script>"""
        assertEquals(2,WebComics.pageImages(Jsoup.parse(script,root)).size)
        assertTrue(WebComics.pageImages(Jsoup.parse("<div data-paywall=true></div>$script",root)).isEmpty())
        assertNull(WebPublic.owner("https://another.example.org/episode",work.source))
        assertNull(WebPublic.source("https://127.0.0.1/index"))
    }
    @Test fun genericIndexDoesNotMixNavigationOrAnotherPublisher() {
        val html = """<main><a href="/c/1">Capítulo 1</a><a href="/c/2">Capítulo 2</a>
            <a href="https://another.example.org/c">Capítulo 3</a></main><aside><a href="/x">Capítulo 77</a></aside>"""
        assertEquals(listOf("1","2"),WebComics.index(Jsoup.parse(html,root),work).first.map { it.number })
    }
    @Test fun liveIndependentPublishersFromDiscoveryToImage() {
        assumeTrue(System.getenv("FREEMANGA_LIVE_WEB") == "1")
        runBlocking {
            val proxy = System.getenv("FREEMANGA_TEST_PROXY")?.let { address ->
                val uri = java.net.URI(address)
                java.net.Proxy(java.net.Proxy.Type.HTTP, java.net.InetSocketAddress(uri.host,uri.port))
            }
            val client = WebPublic.client.newBuilder().apply { if (proxy != null) proxy(proxy) }.build()
            val extractor = WebComicExtractor(client)
            val direct = "https://www.peppercarrot.com/en/webcomics/index.html"
            for (title in listOf("Devil's Candy","Sleepless Domain",direct)) {
                val edition = extractor.search(title,false).first { (title == direct || it.title == title) && Sources.match(it.url) == null }
                val rows = extractor.inspect(edition).chapters.chapters
                assertTrue(rows.size > 5)
                val numbered = rows.filter { it.number != null }
                for (row in listOf(numbered.first(),numbered.last())) {
                    val chapter = extractor.chapter(row).chapter!!
                    assertTrue(chapter.pages.isNotEmpty())
                    for (position in listOf(0,chapter.pages.lastIndex).distinct()) {
                        val url = chapter.pages[position]!!
                        val image = if (chapter.pageDocuments) extractor.pageImage(url)!! else url
                        client.newCall(Request.Builder().url(image).header("Referer",url).build()).execute().use { response ->
                            assertTrue(response.isSuccessful && response.header("Content-Type").orEmpty().startsWith("image/"))
                            assertTrue(response.peekBody(32).bytes().size == 32)
                        }
                    }
                    println("Verified ${edition.title}: ${rows.size} archive entries; ${row.title}, ${chapter.pages.size} published pages")
                }
            }
            for (topic in listOf("magical girls", "Egyptian mythology")) {
                assertFalse(GenreTags.recognized(topic))
                val hits = extractor.search(topic, false)
                val work = hits.first { found -> found.genres.any { GenreTags.key(it) == GenreTags.key(topic) } }
                assertTrue(extractor.inspect(work).chapters.chapters.size > 1)
                println("Verified topic '$topic': ${work.title} on ${work.source}")
            }
        }
    }
}
