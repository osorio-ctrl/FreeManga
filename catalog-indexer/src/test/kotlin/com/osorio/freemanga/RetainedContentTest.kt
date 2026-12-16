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
    @Test fun allEightHtmlContentProfiles()=runBlocking{
        val fixtures=mapOf(
            "KuManga" to """<div class="reading-content"><img src="/p1.png"><img data-src="/p2.png"></div>""",
            "Manga Oni" to """<div class="page-break"><img src="/p1.png"><img data-src="/p2.png"></div>""",
            "MangaVault" to """<div class="chapter-content"><img src="/p1.png"><img data-src="/p2.png"></div>""",
            "Uchuujin Mangas" to """<div id="readerarea"><img src="/loading.svg"></div>
              <script>ts_reader.run({"protected":false,"defaultSource":"Servidor 1","sources":[{"source":"Servidor 1","images":["https://uchuujinmangas.com/p1.png","https://uchuujinmangas.com/p2.png"]}]});</script>""",
            "ZonaTMO" to """<img class="reader-image" src="/p1.png"><img class="reader-image" data-src="/p2.png">""",
            "WEBTOON" to """<div id="_imageList"><img class="_images" data-url="/p1.png"><img class="_images" data-url="/p2.png"></div>""",
            "MGeko" to """<img class="mgr-page" src="/p1.png"><img class="mgr-page" data-src="/p2.png">""",
            "NovelCool" to """<div id="viewer"><img class="mangaread-manga-pic" src="/p1.png"><img class="mangaread-manga-pic" data-src="/p2.png"></div>"""
        )
        assertEquals(Sources.all.filter{it.name!="MangaDex"}.map{it.name}.toSet(),fixtures.keys)
        for(s in Sources.all.filter{it.name!="MangaDex"}){
            val path=when(s.name){"ZonaTMO"->"library/manga/42/fixture";"WEBTOON"->"en/fantasy/fixture/list?title_no=42";else->"manga/fixture"}
            val chapterPath=when(s.name){"ZonaTMO"->"view_uploads/1";"WEBTOON"->"en/fantasy/fixture/episode-1/viewer?title_no=42&episode_no=1";else->"manga/fixture/chapter-1"}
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

    @Test fun mangaVaultUsesOnlyReaderMediaWhenPresent() = runBlocking {
        val source = Sources.all.first { it.name == "MangaVault" }
        val chapter = ChapterLink("1", "Chapter 1", "1", null, "es", source.root + "manga/fixture/1", source.name, 2)
        val base = "https://media.mangavault.lat/manga/aabbcc/ch-1"
        val html = """<astro-island component-url="/_astro/ReaderViewer.sample.js">
            <img alt="Página 1" src="$base/0000.jpg"><img alt="Página 2" src="$base/0001.jpg">
            <img alt="Volver" src="/logo.jpg"></astro-island>"""
        assertEquals(listOf("$base/0000.jpg", "$base/0001.jpg"),
            ChapterReader(client { 200 to html }).load(chapter).chapter?.pages)
        val shell = """<astro-island component-url="/_astro/ReaderViewer.sample.js">Cargando páginas…</astro-island>"""
        val result = ChapterReader(client { 200 to shell }).load(chapter)
        assertEquals(Status.EMPTY, result.status)
        assertNull(result.chapter)
    }

    @Test fun mangaVaultRenderedPagesRequireOrderedFirstPartyMedia() {
        val base = "https://media.mangavault.lat/manga/aabbcc/ch-120"
        val good = """[["Página 1","$base/0000.jpg"],["Página 2","$base/0001.jpg"]]"""
        assertEquals(listOf("$base/0000.jpg", "$base/0001.jpg"), PublishedImages.mangaVaultRenderedPages(good, 2))
        assertNull(PublishedImages.mangaVaultRenderedPages(good, 3))
        assertNull(PublishedImages.mangaVaultRenderedPages(good.replace("Página 2", "Página 3"), null))
        assertNull(PublishedImages.mangaVaultRenderedPages(good.replace("media.mangavault.lat", "other.org"), null))
        assertNull(PublishedImages.mangaVaultRenderedPages(good.replace("0001.jpg", "0000.jpg"), null))
    }

    @Test fun accessDenialNeverReturnsImages()=runBlocking{
        val s=Sources.preferred.first()
        val result=ChapterReader(client{403 to "Denied"}).load(ChapterLink("1","Chapter 1","1",null,"es",s.root+"view_uploads/1",s.name))
        assertEquals(Status.BLOCKED,result.status)
        assertNull(result.chapter)
    }
    @Test fun mangaOniRedirectResolvesFinalBaseAndReferer()=runBlocking{
        val source=Sources.all.first{it.name=="Manga Oni"}
        val first=source.root+"lector/fixture/1/"
        val target=source.root+"lector/fixture/1/reader/"
        val transport=OkHttpClient.Builder().addInterceptor{chain->
            val req=chain.request()
            val response=Response.Builder().request(req).protocol(Protocol.HTTP_1_1).message("fixture")
            if(req.url.toString()==first)response.code(302).header("Location",target).body("".toResponseBody()).build()
            else response.code(200).body("""<div class="reading-content" data-page-count="2"><img src="p1.png"><img src="p2.png"></div>""".toResponseBody()).build()
        }.build()
        val result=ChapterReader(transport).load(ChapterLink("1","Chapter 1","1",null,"es",first,source.name))
        assertEquals(Status.OK,result.status)
        assertEquals(listOf(target+"p1.png",target+"p2.png"),result.chapter?.pages)
        assertEquals(target,result.chapter?.referer)
    }
    @Test fun mangaVaultDeclaredChapterCount(){
        val doc=org.jsoup.Jsoup.parse("<h2>Capítulos (124)</h2>")
        assertEquals(124,publishedChapterCount(doc,"MangaVault"))
    }
}
