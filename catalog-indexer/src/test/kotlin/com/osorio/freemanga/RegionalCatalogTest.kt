package com.osorio.freemanga

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class RegionalCatalogTest {
    @Test fun publicEpisodeLinksOmitLockedEntries() = runBlocking {
        val naver = Sources.all.single { it.name == "NAVER WEBTOON" }
        val work = Work("정년이", naver.root + "webtoon/list?titleId=726214", naver.name)
        val adapter = RegionalCatalog(naver, client("""
            <a href="/webtoon/detail?titleId=726214&no=1">1화</a>
            <a href="/webtoon/detail?titleId=900&no=2">Unrelated</a>
            <a href="#" class="locked">유료 회차</a>
        """))
        val chapter = adapter.inspect(work).chapters.chapters.single()
        assertEquals("1", chapter.number)
        assertEquals("ko", chapter.language)
        val pages = PublishedImages.manifest("""<img class="toon_image" data-src="https://image-comic.pstatic.net/1.jpg">
            <img class="toon_image" data-src="https://image-comic.pstatic.net/2.jpg">""", chapter)
        assertEquals(2, pages.urls.size)
        assertNull(pages.reason)
    }

    @Test fun jumpManifestChecksPublicFlagAndRejectsProtectedArt() {
        val chapter = ChapterLink("1", "第1話", "1", null, "ja", "https://shonenjumpplus.com/episode/1", "Shōnen Jump+")
        fun manifest(public: Boolean, protection: String) = PublishedImages.manifest(
            """<script id="episode-json" data-value='{"readableProduct":{"isPublic":$public,
              "pageStructure":{"pages":[{"type":"main","src":"https://cdn-ak-img.shonenjumpplus.com/1.jpg"$protection},
              {"type":"ad","src":"https://cdn-ak-img.shonenjumpplus.com/ad.jpg"}]}}}'></script>""", chapter)
        assertEquals(listOf("https://cdn-ak-img.shonenjumpplus.com/1.jpg"), manifest(true, "").urls)
        assertEquals(Status.BLOCKED, manifest(false, "").status)
        assertEquals(Status.BLOCKED, manifest(true, ""","drmHash":"restricted"""").status)
    }

    @Test fun localizedPublishedAliasesComeFirst() {
        val names = PublishedTitleLookup.namesFromDex(JSONObject(
            """{"title":{"en":"Frieren: Beyond Journey’s End"},"altTitles":[{"ja":"葬送のフリーレン"},{"es":"Frieren: más allá del final del viaje"}]}"""))
        assertEquals("葬送のフリーレン", names.forLanguage("ja").first())
        assertTrue(names.forLanguage("pt").any { "Beyond" in it })
        assertEquals("zh", ReadingLanguages.searchWebtoonLanguages("奇幻漫畫", "es").first())
    }

    private fun client(html: String) = OkHttpClient.Builder().addInterceptor { chain ->
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200)
            .message("OK").body(html.toResponseBody()).build()
    }.build()
}
