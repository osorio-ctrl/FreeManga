package com.osorio.freemanga

import org.junit.Assert.*
import org.junit.Test
class ReaderFallbackPolicyTest{
    private val chapter=ChapterLink("1","Chapter 1","1",null,"es","https://mangavault.lat/manga/example/1","MangaVault")
    @Test fun partialIndexWithUsableChaptersDoesNotOpenWeb(){
        assertFalse(ReaderFallbackPolicy.needsIndex(ChapterResult(listOf(chapter),Status.OK,false,"Incomplete published index")))
        assertFalse(ReaderFallbackPolicy.needsIndex(ChapterResult(emptyList(),Status.OK,true,
            externalChapters=listOf(PublishedExternalChapter("1","1","en","https://mangaplus.shueisha.co.jp/viewer/1")))))
    }
    @Test fun fallbackOnlyAfterFailure(){
        assertFalse(ReaderFallbackPolicy.needsIndex(null))
        assertFalse(ReaderFallbackPolicy.needsIndex(ChapterResult(emptyList(),Status.BLOCKED,true)))
        assertTrue(ReaderFallbackPolicy.needsIndex(ChapterResult(emptyList(),Status.ERROR,false)))
        assertFalse(ReaderFallbackPolicy.needsPages(null))
        assertFalse(ReaderFallbackPolicy.needsPages(ReaderResult(ReadableChapter(listOf("https://example.org/1.jpg"),"test"),"warning",Status.OK)))
        assertFalse(ReaderFallbackPolicy.needsPages(ReaderResult(status=Status.BLOCKED)))
        assertTrue(ReaderFallbackPolicy.needsPages(ReaderResult(status=Status.EMPTY)))
    }
}
