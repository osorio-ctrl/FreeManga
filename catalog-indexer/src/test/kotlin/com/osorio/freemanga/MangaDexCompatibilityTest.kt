package com.osorio.freemanga

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class MangaDexCompatibilityTest {
    private val id = "12345678-1234-1234-1234-123456789abc"
    private val alternate = "12345678-1234-1234-1234-123456789abd"
    private val work = Work("Saved title", "https://mangadex.org/title/$id/saved-title", "MangaDex")
    private val hash = "1234567890abcdef"

    private fun reply(request: Request, json: String = "", code: Int = 200, location: String? = null) =
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("fixture")
            .body(json.toResponseBody()).apply { location?.let { header("Location", it) } }.build()

    private fun client(reply: (Request) -> Response) =
        OkHttpClient.Builder().addInterceptor { reply(it.request()) }.build()

    private fun metadata(id: String, name: String, link: String) = """
        {"id":"$id","attributes":{"title":{"en":"$name"},"altTitles":[{"es":"Alias"}],
         "links":{"engtl":"$link"},"tags":[{"attributes":{"group":"genre","name":{"en":"Fantasy"}}}]},
         "relationships":[{"type":"author","attributes":{"name":"Author"}},
         {"type":"cover_art","attributes":{"fileName":"cover.jpg"}}]}
    """.trimIndent()

    @Test fun catalogSkipsUnavailablePublishersAndKeepsOriginalPagination() = runBlocking {
        val adapter = MangaDexExtractor(client { req ->
            if (req.url.encodedPath == "/manga") reply(req, code = 301, location = "/redirected")
            else {
                assertEquals("api.mangadex.org", req.url.host)
                reply(req, """{"total":201,"data":[
                    ${metadata(id, "Viz title", "https://www.viz.com/shonenjump/test")},
                    ${metadata(id, "K Manga title", "https://kmanga.kodansha.com/title/1")},
                    ${metadata(alternate, "Readable title", "https://www.webtoons.com/en/test")}
                ]}""")
            }
        })
        val result = adapter.catalog(null)
        assertEquals(Status.OK, result.status)
        assertEquals("3", result.next)
        val retained = result.works.single()
        assertEquals("Readable title", retained.title)
        assertEquals("https://uploads.mangadex.org/covers/$alternate/cover.jpg", retained.cover)
        assertEquals(listOf("Author"), retained.artists)
        assertEquals(listOf("Fantasy"), retained.genres)
        assertTrue(retained.aliases.contains("Alias"))
    }

    @Test fun acceptsPublicTitleAliasesAndMarksAnEntirelyExternalIndexUnavailable() = runBlocking {
        val adapter = MangaDexExtractor(client { req ->
            when (req.url.encodedPath) {
                "/manga/$id" -> reply(req, """{"data":${metadata(id, "Current title", "https://reader.example.org/title")}}""")
                "/manga/$id/feed" -> reply(req, """{"total":1,"data":[
                    {"id":"$alternate","attributes":{"chapter":"1","pages":0,"externalUrl":"https://reader.example.org/chapter"}}
                ]}""")
                else -> error("External reader must not receive a request")
            }
        })
        val result = adapter.inspect(work)
        assertEquals("Current title", result.work.title)
        assertEquals(work.url, result.work.url)
        assertTrue(MangaDexSupport.hidden(result.work))
        assertTrue(result.chapters.complete)
        assertTrue(result.chapters.chapters.isEmpty())
    }

    @Test fun mixedChapterListsKeepNativeChaptersOnly() = runBlocking {
        val adapter = MangaDexExtractor(client { req ->
            assertNull(req.url.queryParameter("includeExternalUrl"))
            reply(req, """{"total":2,"data":[
                {"id":"$id","attributes":{"chapter":"1","pages":3,"externalUrl":"https://reader.example.org/chapter"}},
                {"id":"$alternate","attributes":{"chapter":"2","pages":2,"translatedLanguage":"es","externalUrl":null}}
            ]}""")
        })
        val previouslyHidden = work.copy(ranks = mapOf("publisher:external-only" to 1))
        assertFalse(MangaDexSupport.hidden(previouslyHidden))
        assertEquals(listOf("2"), adapter.chapters(previouslyHidden).chapters.map { it.number })
    }

    @Test fun anExternalEpisodeCanUseAnExistingReader() = runBlocking {
        val adapter = MangaDexExtractor(client { req ->
            assertNull(req.url.queryParameter("includeExternalUrl"))
            reply(req, """{"total":1,"data":[{"id":"$id","attributes":{"chapter":"1","pages":0,
                    "externalUrl":"https://www.webtoons.com/en/fantasy/test/episode-1/viewer?title_no=42&episode_no=1"}}]}""")
        })
        assertEquals("WEBTOON", adapter.chapters(work).chapters.single().source)
        assertNull(MangaDexSupport.externalChapter("https://www.webtoons.com/en/fantasy/test/list?title_no=42",
            "Chapter 1", "1", null, "en"))
    }

    @Test fun followsOfficialApiRedirectAndReadsDataSaverWhenOnlyItsManifestIsComplete() = runBlocking {
        val reader = ChapterReader(client { req ->
            when (req.url.encodedPath) {
                "/chapter/$id" -> reply(req, code = 307, location = "/chapter/current")
                "/chapter/current" -> reply(req, """{"data":{"attributes":{"pages":2,"externalUrl":null}}}""")
                "/at-home/server/$id" -> reply(req, """{"baseUrl":"https://cdn.mangadex.network/public-token",
                    "chapter":{"hash":"$hash","data":["partial.png"],"dataSaver":["1.jpg","2.jpg"]}}""")
                else -> error("Unexpected URL")
            }
        })
        val result = reader.load(ChapterLink(id, "Chapter 1", "1", null, "es", "https://mangadex.org/chapter/$id", "MangaDex", 9))
        assertEquals(Status.OK, result.status)
        assertEquals(listOf("https://cdn.mangadex.network/public-token/data-saver/$hash/1.jpg",
            "https://cdn.mangadex.network/public-token/data-saver/$hash/2.jpg"), result.chapter?.pages)
    }

    @Test fun imageRedirectsStayOnOfficialHttpsDeliveryHosts() {
        var hits = 0
        val transport = MangaDexSupport.imageClient().newBuilder().addInterceptor { chain ->
            val req = chain.request()
            hits++
            when (req.url.encodedPath) {
                "/page" -> reply(req, code = 302, location = "https://cdn.mangadex.network/panel")
                "/panel" -> reply(req, "image")
                "/foreign" -> reply(req, code = 302, location = "https://cdn.mangadex.network.example.org/panel")
                "/http" -> reply(req, code = 302, location = "http://cdn.mangadex.network/panel")
                else -> error("Unexpected URL")
            }
        }.build()
        fun request(path: String) = Request.Builder().url("https://uploads.mangadex.org/$path").build()
        transport.newCall(request("page")).execute().use { assertEquals("image", it.body?.string()) }
        for (path in listOf("foreign", "http")) {
            assertThrows(IOException::class.java) { transport.newCall(request(path)).execute().close() }
        }
        assertEquals(4, hits)
    }
}
