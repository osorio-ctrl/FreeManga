package com.osorio.freemanga

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class ReaderIndexRegressionTest {
    @Test fun sourcePublishesTheSecondSpanishChapterAndItsOrderedPages() = runBlocking {
        val source = Sources.all.single { it.name == "AnimeBbg" }
        val url = source.root + "obras/quiero-matar-a-mi-esposa-en-la-mazmorra.5057/"
        val series = """<h1>Quiero matar a mi esposa en la mazmorra</h1>
            <a class="abbgLinks-a" href="https://manga-one.com/manga/28639/chapter/359935">Sitio oficial</a>
            <a id="tab-capitulos"><span class="abbgTab-count">3</span></a>
            <ol class="abbgChList">${row(31048, 2)}${row(31047, 1)}
            ${row(31049, 3).replace("abbgChRow-link\"", "abbgChRow-link\" data-abbg-unlock=\"/access\"")}</ol>"""
        val reader = (1..3).joinToString("") { number -> """
            <div class="abbgReader-page" data-page-num="$number">
                <img class="abbgReader-img" src="https://russia-b.animebbg.net/pub/31048/p$number.webp">
                <span class="abbgReader-pageNum">$number / 3</span>
            </div>"""
        }
        val http = client { request -> if (request.url.encodedPath.contains("/leer/")) reader else series }
        val work = Work("Quiero matar a mi esposa en la mazmorra", url, source.name)
        val index = AnimeBbgExtractor(source, http).inspect(work)
        assertTrue(index.chapters.complete)
        assertEquals(listOf("1", "2"), index.chapters.chapters.map(ChapterLink::number))
        val mangaDex = work.copy(url = "https://mangadex.org/title/89e6b134-786f-468f-af3c-7e6961363950", source = "MangaDex",
            references = listOf("manga-one:28639"))
        assertTrue(EditionCompatibility.sameWork(mangaDex, index.work))
        val result = ChapterReader(http).load(index.chapters.chapters.last())
        assertEquals(Status.OK, result.status)
        assertEquals(3, result.chapter?.pages?.size)
        assertEquals(source.root, result.chapter?.referer)
        assertTrue(result.chapter?.pages?.last()?.endsWith("/p3.webp") == true)
    }

    @Test fun spanishWebtoonResultsKeepOriginalsReturnedUnderALocalizedTitle() = runBlocking {
        val source = Sources.all.single { it.name == "WEBTOON" }
        val http = client { request ->
            assertEquals("/es/search", request.url.encodedPath)
            assertEquals("lookism", request.url.queryParameter("keyword"))
            """
                <a href="/es/drama/lookism/list?title_no=1930"><p class="subj">APARI3NCIAS</p></a>
                <a href="/es/canvas/unrelated/list?title_no=1234"><p class="subj">Apariencias de la vida</p></a>
            """
        }
        val result = PublicHtmlExtractor(source, http).localizedPage("lookism", null, "es")
        val spanish = result.works.single()
        assertEquals("APARI3NCIAS", spanish.title)
        assertEquals("es", spanish.language)
        val english = Work("Lookism", source.root + "en/drama/lookism/list?title_no=1049", source.name, language = "en")
        assertTrue(EditionCompatibility.sameWork(english, spanish))
    }

    @Test fun selectedIndexFollowsPublishedContinuationAfterFirstChapters() = runBlocking {
        val source = Sources.preferred.first()
        val url = source.root + "library/manga/42/example"
        val http = client { request ->
            if (request.url.queryParameter("page") == "2") """<li data-chapter-number="2"><a href="/view_uploads/2">2</a></li>"""
            else """<h1 class="zt-hd__title">Fixture</h1><h2>Capítulos 2</h2>
                <li data-chapter-number="1"><a href="/view_uploads/1">1</a></li><a rel="next" href="?page=2">Siguiente</a>"""
        }
        val preview = mutableListOf<WorkInspection>()
        val result = TmoExtractor(source, http).inspect(Work("Fixture", url, source.name), { preview.add(it) })
        assertEquals(listOf("1"), preview.single().chapters.chapters.map(ChapterLink::number))
        assertEquals(listOf("1", "2"), result.chapters.chapters.map(ChapterLink::number))
        assertTrue(result.chapters.complete)
    }

    @Test fun mgekoFollowsTheWholeIndexAndPreservesDecimalChapterNumbers() = runBlocking {
        val source = Sources.all.single { it.name == "MGeko" }
        val url = source.root + "manga/fixture/"
        fun row(chapter: String, label: String) = """
            <li data-chapterno="1"><a href="/reader/en/fixture-chapter-$chapter-eng-li/">
            <span class="chapter-number">$label-eng-li<span>published date</span></span></a></li>"""
        val preview = """<a href="/manga/fixture/all-chapters/">All chapters</a>
            <ul class="chapter-list">${row("200-5", "200.5")}</ul>"""
        val expanded = """<ul class="chapter-list">${row("200-5", "200.5")}${row("200", "200")}${row("1", "1")}${row("side-story", "")}</ul>"""
        val http = client { request -> if (request.url.encodedPath.endsWith("/all-chapters/")) expanded else preview }
        val result = PublicHtmlExtractor(source, http).inspect(Work("Fixture", url, source.name))
        assertEquals(listOf("1", "200", "200.5", null), result.chapters.chapters.map(ChapterLink::number))
        assertEquals("side story", result.chapters.chapters.last().title)
        assertTrue(result.chapters.complete)
    }

    @Test fun fliptruSupportsThePaginatedReaderAndSkipsPlaceholders() {
        val chapter = ChapterLink("1", "Fora de lugar", "1", null, "pt", "https://fliptru.com.br/comic/outcast/001", "Fliptru")
        val html = """<div id="comicPages"><div class="comic_page_image"></div>
            <div class="comic-page-image"><img src="https://media.fliptru.com.br/media/comic/outcast/page1.png"></div></div>"""
        val manifest = PublishedImages.manifest(html, chapter)
        assertNull(manifest.reason)
        assertEquals(1, manifest.urls.size)
    }

    @Test fun cancelingAnOldSearchCancelsItsNetworkCall() = runBlocking {
        val sent = CompletableDeferred<okhttp3.Call>()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val call = chain.call()
            sent.complete(call)
            while (!call.isCanceled()) Thread.sleep(10)
            throw java.io.IOException("canceled")
        }.build()
        val search = async { fetchPublic(http, "https://example.org/series", "text/html") }
        val call = withTimeout(2_000) { sent.await() }
        search.cancelAndJoin()
        assertTrue(call.isCanceled())
    }

    private fun row(id: Int, number: Int) = """
        <li class="abbgChRow"><a class="abbgChRow-link" href="/obras/quiero-matar-a-mi-esposa-en-la-mazmorra.5057/leer/$id/">
        <span class="abbgChRow-num">Cap. $number</span><span class="abbgChRow-flag">es</span></a></li>
    """

    private fun client(body: (Request) -> String) = OkHttpClient.Builder().addInterceptor { chain ->
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200)
            .message("OK").body(body(chain.request()).toResponseBody()).build()
    }.build()
}
