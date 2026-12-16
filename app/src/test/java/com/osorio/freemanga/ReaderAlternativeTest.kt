package com.osorio.freemanga
import org.junit.Assert.*
import org.junit.Test
class ReaderAlternativeTest{
    private val original=ChapterLink("a","Cap 3","3",null,"es","https://mangavault.lat/manga/example/3","MangaVault")
    private val alternative=ChapterLink("b","Cap 3","3.0","1","es","https://zonatmo.org/viewer/example","ZonaTMO")
    @Test fun sameNumberAndLanguageCanUseUnambiguousVolume(){
        assertEquals(alternative,ChapterOrder.alternative(original,listOf(alternative),"es"))
        assertNull(ChapterOrder.alternative(original,listOf(alternative.copy(language="en")),"es"))
        assertNull(ChapterOrder.alternative(original,listOf(alternative.copy(number="4")),"es"))
        assertNull(ChapterOrder.alternative(original,listOf(alternative,alternative.copy(id="c",volume="2")),"es"))
    }
}
