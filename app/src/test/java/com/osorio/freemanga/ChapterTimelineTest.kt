package com.osorio.freemanga

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChapterTimelineTest {
    private fun chapter(number: String, source: String, language: String = "es", volume: String? = null) =
        ChapterLink("$number/$volume/$language", "Capítulo $number", number, volume, language, "", source)

    @Test fun mergesMissingChaptersAndContinuesAcrossSources() {
        val first = chapter("1", "ZonaTMO", volume = "1")
        val second = chapter("2", "Uchuujin Mangas")
        val third = chapter("3", "ZonaTMO", volume = "1")
        val duplicate = chapter("2.0", "MangaVault")
        val otherLanguage = chapter("4", "MGeko", "en")

        val timeline = ChapterTimeline.merge(listOf(third, duplicate, otherLanguage, second, first), "es", "ZonaTMO")

        assertEquals(listOf(first, second, third), timeline)
        assertEquals(second, ChapterTimeline.next(first, timeline))
        assertEquals(third, ChapterTimeline.next(second, timeline))
        assertNull(ChapterTimeline.next(third, timeline))
    }

    @Test fun keepsTheOpenCopyAndSeparatesChaptersWhenVolumeNumberingRestarts() {
        val open = chapter("1", "Uchuujin Mangas", volume = "1")
        val first = chapter("1.0", "ZonaTMO", volume = "1")
        val secondVolume = chapter("1", "ZonaTMO", volume = "2")

        val timeline = ChapterTimeline.merge(listOf(first, secondVolume), "es", "ZonaTMO", open)

        assertEquals(listOf(open, secondVolume), timeline)
        assertEquals(secondVolume, ChapterTimeline.next(open, timeline))
    }
}
