package com.osorio.freemanga

import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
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
    @Test fun searchSurvivesBlockedOriginsAndFindsChapterCopiesThroughARedirect() = runBlocking {
        val sites = listOf("press-a.example.org","press-b.example.org")
        val client = okhttp3.OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val url = request.url
            var code = 200
            val response = okhttp3.Response.Builder().request(request).protocol(okhttp3.Protocol.HTTP_1_1)
            val body = when {
                url.host == "html.duckduckgo.com" -> "<a class=result__a href='https://blocked.example.org/'>Result</a>"
                url.host == "blocked.example.org" -> { code = 403; "Forbidden" }
                url.host == "www.bing.com" -> "<rss><channel>" + sites.joinToString("") {
                    "<item><link>https://$it/genre</link></item>"
                } + "</channel></rss>"
                url.host !in sites -> ""
                url.encodedPath == "/genre" -> "<h1>Genre: Astral folklore</h1><article><h2><a href='/old'>Star Garden</a></h2></article>"
                url.encodedPath == "/old" -> { code = 302; response.header("Location","/series"); "" }
                url.encodedPath == "/series" -> """<html lang="en"><title>Star Garden</title><span itemprop="author">N. Luna</span>
                    <a href="/one">Chapter 1</a><a href="/two">Chapter 2</a></html>"""
                else -> "<div id='readerarea'><img src='/pages/one.png'><img src='/pages/two.png'></div>"
            }
            response.code(code).message("fixture").body(body.toResponseBody("text/html".toMediaType())).build()
        }.build()
        val extractor = WebComicExtractor(client)
        val editions = extractor.search("Astral folklore", false)
        assertEquals(sites.toSet(), editions.map { Sources.host(it.url) }.toSet())
        assertTrue(EditionCompatibility.sameWork(editions.first(),editions.last()))
        for (edition in editions) {
            val chapters = extractor.inspect(edition).chapters.chapters
            assertEquals(listOf("1","2"),chapters.map { it.number })
            for (chapter in chapters) assertEquals(2,extractor.chapter(chapter).chapter!!.pages.size)
        }
    }
    private fun liveClient(): okhttp3.OkHttpClient {
        val proxy = System.getenv("FREEMANGA_TEST_PROXY")?.let { address ->
            val uri = java.net.URI(address)
            java.net.Proxy(java.net.Proxy.Type.HTTP, java.net.InetSocketAddress(uri.host,uri.port))
        }
        val client = WebPublic.client.newBuilder().apply { if (proxy != null) proxy(proxy) }.build()
        return client
    }

    @Test fun findsAnUncataloguedPublisherGenre() {
        assumeTrue(System.getenv("FREEMANGA_LIVE_WEB") == "1")
        runBlocking {
            val extractor = WebComicExtractor(liveClient())
            val topic = "Fairytale"
            assertFalse(GenreTags.recognized(topic))
            val matches = extractor.search(topic,false)
            println("Publisher genre results: " + matches.joinToString { it.title })
            val edition = matches.first { topic in it.genres && it.title.equals("Godslave",ignoreCase=true) }
            val rows = extractor.inspect(edition).chapters.chapters
            assertTrue("Expected a multi-chapter archive at ${edition.url}; got ${rows.size}", rows.size > 1)
            assertNotNull(extractor.chapter(rows.first()).chapter)
            println("Publisher genre '$topic': ${edition.title}, ${rows.size} entries")
        }
    }

    @Test fun openWebTitleOutsideTheDirectory() {
        assumeTrue(System.getenv("FREEMANGA_LIVE_WEB") == "1")
        runBlocking {
            val extractor = WebComicExtractor(liveClient())
            val works = extractor.search("Pepper&Carrot", false)
            val selected = works.first { Sources.host(it.url) == "peppercarrot.com" && it.language == "en" }
            val chapters = extractor.inspect(selected).chapters.chapters
            assertTrue(chapters.size >= 39)
            assertTrue(extractor.chapter(chapters.first()).chapter!!.pages.size >= 4)
            println("Web title search: ${selected.title}, ${chapters.size} entries on ${selected.url}")
        }
    }

    @Test fun liveIndependentPublishersFromDiscoveryToImage() {
        assumeTrue(System.getenv("FREEMANGA_LIVE_WEB") == "1")
        runBlocking {
            val client = liveClient()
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
