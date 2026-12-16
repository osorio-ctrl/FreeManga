package com.osorio.freemanga
import kotlinx.coroutines.runBlocking
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

/** Synthetic fixtures only; no publisher network requests. */
class RetainedContentTest{
    private fun client(reply:(Request)->Pair<Int,String>)=OkHttpClient.Builder().addInterceptor{chain->
        val req=chain.request()
        val (status,body)=reply(req)
        Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(status).message("fixture").body(body.toResponseBody()).build()
    }.build()
    @Test fun allRetainedHtmlContentProfiles()=runBlocking{
        val fixtures=mapOf(
            "Uchuujin Mangas" to """<div id="readerarea"><img src="/loading.svg"></div>
              <script>ts_reader.run({"protected":false,"defaultSource":"Servidor 1","sources":[{"source":"Servidor 1","images":["https://uchuujinmangas.com/p1.png","https://uchuujinmangas.com/p2.png"]}]});</script>""",
            "ZonaTMO" to """<img class="reader-image" src="/p1.png"><img class="reader-image" data-src="/p2.png">""",
            "WEBTOON" to """<div id="_imageList"><img class="_images" data-url="/p1.png"><img class="_images" data-url="/p2.png"></div>""",
            "MGeko" to """<img class="mgr-page" src="/p1.png"><img class="mgr-page" data-src="/p2.png">"""
        )
        val retained = Sources.all.filter { it.name !in setOf("MangaDex", "AnimeBbg") && it.name !in RegionalCatalog.names }
        assertEquals(retained.map { it.name }.toSet(), fixtures.keys)
        for (s in retained) {
            val path=when(s.name){"ZonaTMO"->"library/manga/42/fixture";"WEBTOON"->"en/fantasy/fixture/list?title_no=42";else->"manga/fixture"}
            val chapterPath=when(s.name){"ZonaTMO"->"view_uploads/1";"WEBTOON"->"en/fantasy/fixture/episode-1/viewer?title_no=42&episode_no=1";"MGeko"->"reader/en/fixture-chapter-1-eng-li/";else->"manga/fixture/chapter-1"}
            val link=s.root+chapterPath
            val work=Work("Fixture",s.root+path,s.name)
            val series="""<main data-total-chapters="1"><h1 class="zt-hd__title">Fixture</h1><h2>Capítulos 1</h2><div class="chapter-list"><li data-chapter-number="1"><a href="$link">Capítulo 1</a></li></div></main>"""
            val imageHtml="""<div data-page-count="2">"""+fixtures.getValue(s.name)+"</div>"
            val c=client{req->200 to if(req.url.toString()==link)imageHtml else series}
            val adapter=if(s.name=="ZonaTMO")TmoExtractor(s,c) else PublicHtmlExtractor(s,c)
            val index=adapter.inspect(work)
            assertEquals(s.name,Status.OK,index.chapters.status)
            assertEquals(s.name,1,index.chapters.chapters.size)
            val result=ChapterReader(c).load(index.chapters.chapters.single())
            assertEquals(s.name,Status.OK,result.status)
            assertEquals(s.name,listOf(s.root+"p1.png",s.root+"p2.png"),result.chapter?.pages)
            println(s.name+": fixture chapter and two ordered image references PASS")
        }
    }
    @Test fun zonaReaderKeepsPublishedStorageForEachNumberedPage() = runBlocking {
        val chapter = ChapterLink("7", "Capítulo 1", "1", null, "es", "https://zonatmo.org/view_uploads/7", "ZonaTMO")
        val first = "https://storage2.zonatmo.org/chapters/7/1.webp"
        val second = "https://storage.zonatmo.org/chapters/7/2.webp"
        val html = """<img class="reader-image" src="$first" data-src="/thumb.webp" alt="Página 1">
            <img class="reader-image" src="$second" alt="Página 2">"""
        assertEquals(listOf(first, second), ChapterReader(client { 200 to html }).load(chapter).chapter?.pages)
        val incomplete = PublishedImages.manifest(html.replace("Página 2", "Página 3"), chapter)
        assertNotNull(incomplete.reason)
    }

    @Test fun zonaUsesTheReadersTotalAndKeepsGapsInTheirPublishedPositions() = runBlocking {
        val chapter = ChapterLink("7", "Capítulo 1", "1", null, "es", "https://zonatmo.org/view_uploads/7", "ZonaTMO")
        val html = """
            <div id="page-counter">1 / 5</div>
            <div id="reader-wrap">
              <div class="reader-img-wrap" data-page="3"><img class="reader-image" alt="Página 3"
                src="/chapters/7/3.webp" data-original="https://storage2.zonatmo.org/chapters/7/3.webp"></div>
              <div class="reader-img-wrap" data-page="1"><img class="reader-image"
                src="/preview.webp" data-src="/chapters/7/1.webp"></div>
              <div class="reader-img-wrap" data-page="2"><img class="reader-image" src="/loading.svg"></div>
              <div class="reader-img-wrap" data-page="4"></div>
            </div>
        """.trimIndent()
        val manifest = PublishedImages.manifest(html, chapter)
        assertEquals(5, manifest.expected)
        assertEquals(3, manifest.rejected)
        val book = ChapterReader(client { 200 to html }).load(chapter).chapter!!
        assertEquals(listOf("https://zonatmo.org/chapters/7/1.webp", null,
            "https://storage2.zonatmo.org/chapters/7/3.webp", null, null), book.pages)
        assertEquals(listOf(null, null, "https://zonatmo.org/chapters/7/3.webp", null, null), book.fallbackPages)
    }

    @Test fun mangaDexPublicApiFixture()=runBlocking{
        val id="12345678-1234-1234-1234-123456789abc"
        val c=client{req->200 to if(req.url.encodedPath.startsWith("/at-home/"))
            """{"baseUrl":"https://uploads.mangadex.org","chapter":{"hash":"1234567890abcdef","data":["1.png","2.png"]}}"""
            else """{"data":{"attributes":{"pages":2,"externalUrl":null},"relationships":[]}}"""}
        val result=ChapterReader(c).load(ChapterLink(id,"Chapter 1","1",null,"es","https://mangadex.org/chapter/$id","MangaDex",2))
        assertEquals(Status.OK,result.status)
        assertEquals(listOf("https://uploads.mangadex.org/data/1234567890abcdef/1.png","https://uploads.mangadex.org/data/1234567890abcdef/2.png"),result.chapter?.pages)
        println("MangaDex: fixture manifest PASS")
    }
    @Test fun mangaDexAtHomeCommunityNode() = runBlocking {
        val id = "12345678-1234-1234-1234-123456789abc"
        suspend fun read(host: String) = ChapterReader(client { request ->
            200 to if (request.url.encodedPath.startsWith("/at-home/"))
                """{"baseUrl":"https://$host","chapter":{"hash":"1234567890abcdef","data":["1.png"]}}"""
            else """{"data":{"attributes":{"pages":1,"externalUrl":null},"relationships":[]}}"""
        }).load(ChapterLink(id, "Chapter 1", "1", null, "es", "https://mangadex.org/chapter/$id", "MangaDex", 1))
        assertEquals(listOf("https://node-123.mangadex.network/data/1234567890abcdef/1.png"),
            read("node-123.mangadex.network").chapter?.pages)
        assertNull(read("node-123.mangadex.network.example.org").chapter)
    }

    @Test fun uchuProtectedReaderDoesNotUseHtmlFallback() = runBlocking {
        val source = Sources.all.first { it.name == "Uchuujin Mangas" }
        val html = """<script>ts_reader.run({"protected":true,"sources":[]});</script>
            <div class="reading-content"><img src="/p1.png"><img src="/p2.png"></div>"""
        val result = ChapterReader(client { 200 to html }).load(
            ChapterLink("1", "Chapter 1", "1", null, "es", source.root + "chapter-1/", source.name))
        assertEquals(Status.BLOCKED, result.status)
        assertNull(result.chapter)
    }

    @Test fun retiredSourcesNeverReachTheReaderNetwork() = runBlocking {
        val retired = mapOf(
            "KuManga" to "www.kumanga.com",
            "Manga Oni" to "manga-oni.com",
            "MangaVault" to "mangavault.lat",
            "NovelCool" to "www.novelcool.com",
            "K MANGA" to "kmanga.kodansha.com",
        )
        val reader = ChapterReader(client { error("Retired chapter was requested from the network") })
        for ((name, host) in retired) {
            val url = "https://$host/chapter/1"
            assertNull(Sources.match(url))
            assertNull(ContentProfiles.get(name))
            assertNull(reader.load(ChapterLink("1", "Chapter 1", "1", null, "es", url, name)).chapter)
        }
    }

    @Test fun accessDenialNeverReturnsImages()=runBlocking{
        val s=Sources.preferred.first()
        val result=ChapterReader(client{403 to "Denied"}).load(ChapterLink("1","Chapter 1","1",null,"es",s.root+"view_uploads/1",s.name))
        assertEquals(Status.BLOCKED,result.status)
        assertNull(result.chapter)
    }
}
