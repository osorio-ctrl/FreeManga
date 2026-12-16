package com.osorio.freemanga

import org.junit.Assert.*
import org.junit.Test

class MultiSourceReadingTest {
    private val zona = "ZonaTMO"
    private val dex = "MangaDex"
    private fun chapter(source: String, number: String, language: String = "es", volume: String? = null) =
        ChapterLink("$number/$language/$volume", "Chapter $number", number, volume, language, "https://example.org/", source)

    @Test fun mergesOverlappingIndicesAndKeepsTheAlternateCopies() {
        val first = (1..50).map { chapter(zona, it.toString()) }
        val longer = (35..60).map { chapter(dex, it.toString(), "es-la", "1") }
        val input = first + longer + chapter(dex, "50,00", "es-la") + chapter(dex, "51", "fr")
        val merged = ChapterTimeline.merge(input, "es", zona)
        assertEquals((1..60).map(Int::toString), merged.map(ChapterLink::number))
        assertEquals(zona, merged[49].source)
        assertEquals(dex, merged[50].source)
        assertEquals(2, ChapterTimeline.alternatives(merged[49], input).size)
        assertEquals("fr", ChapterTimeline.merge(input, "fr", zona).single().language)
        assertEquals("51", ChapterTimeline.corresponding(merged[50], ChapterTimeline.merge(input, "fr", zona))?.number)
    }

    @Test fun preservesNumberingRestartsAndTheCopyAlreadyBeingRead() {
        val first = chapter(zona, "1", volume = "1")
        val duplicate = chapter(dex, "01", volume = "1.0")
        val restart = chapter(dex, "1", volume = "2")
        val rows = listOf(first, duplicate, restart)
        assertEquals(listOf(duplicate, restart), ChapterTimeline.merge(rows, "es", zona, duplicate))
        assertEquals(listOf(duplicate), ChapterTimeline.alternatives(first, rows))
    }

    @Test fun gapsOfferOneCopyForEachOtherLanguage() {
        val first = chapter(zona, "1", "es")
        val english = chapter(dex, "2", "en")
        val french = chapter(dex, "2", "fr")
        val rows = ChapterTimeline.choices(listOf(first, chapter(dex, "1", "en"), english, french,
            chapter("MGeko", "2", "en")), "es", dex)
        assertEquals(first, rows[0].preferred)
        assertTrue(rows[0].translations.isEmpty())
        assertNull(rows[1].preferred)
        assertEquals(listOf(english, french), rows[1].translations)
        assertTrue(rows[1].contains(french))
    }

    @Test fun chapterChoicesFollowVolumeOrderWhenNumberingRestarts() {
        val first = chapter(zona, "1", volume = "1")
        val second = chapter(zona, "2", volume = "1")
        val third = chapter(dex, "1", language = "fr", volume = "2")
        val choices = ChapterTimeline.choices(listOf(first, third, second), "es", zona)
        assertEquals(listOf(first, second, third), choices.map(ChapterChoice::displayed))
        assertEquals(listOf(third), choices.last().translations)
    }

    @Test fun horizontalReaderReservesTheEmptySpaceAroundFittedArtwork() {
        val wide = horizontalReaderArtwork(1_000f, 800f, 25f, 2f)
        assertEquals(0f, wide.left, 0f)
        assertEquals(150f, wide.top, 0f)
        assertEquals(650f, wide.bottom, 0f)
        val tall = horizontalReaderArtwork(1_000f, 800f, 25f, .5f)
        assertEquals(312.5f, tall.left, 0f)
        assertEquals(25f, tall.top, 0f)
        assertEquals(775f, tall.bottom, 0f)
    }

    @Test fun historyExpiryShowsItsThreeDayAndOneDayWarningsAndMigratesOldReads() {
        val started = 60 * HistoryRetention.day
        val expires = started + HistoryRetention.duration
        assertNull(HistoryRetention.warning(1, started, expires - 4 * HistoryRetention.day))
        assertEquals(HistoryWarning.ThreeDays, HistoryRetention.warning(1, started, expires - 3 * HistoryRetention.day))
        assertEquals(HistoryWarning.OneDay, HistoryRetention.warning(1, started, expires - HistoryRetention.day))
        assertEquals(HistoryWarning.Expired, HistoryRetention.warning(1, started, expires))
        assertNull(HistoryRetention.warning(expires - 1, started, expires))
    }

    @Test fun bibliographicReferencesAndPublishedAliasesMatchAcrossCovers() {
        val a = Work("A Coroa de Cristal", "https://zonatmo.org/library/manga/1/one", zona, "https://a.test/a.jpg",
            language = "pt-br", references = listOf("al:124"))
        val b = Work("水晶の王冠", "https://mangadex.org/title/b", dex, "https://b.test/b.jpg",
            language = "ja", references = listOf("al:124"), aliases = listOf("The Crystal Crown"))
        val c = Work("The Crystal Crown", "https://www.mgeko.cc/manga/c", "MGeko", "https://c.test/c.jpg", language = "en")
        val index = WorkIdentity(listOf(a, b, c), "en")
        assertEquals(3, index.editions(index.works.single()).size)
        assertEquals(3, index.libraryEditions(listOf(a, b, c)).size)
        assertFalse(EditionCompatibility.sameWork(b, c.copy(references = listOf("al:125"))))
    }

    @Test fun catalogUsesTranslationAvailabilityAndLibraryKeysPreserveLocale() {
        val work = Work("Français", "https://mangadex.org/title/a", dex, language = "fr",
            translations = listOf("es-la", "ja", "zh-hk", "pt-br"))
        assertEquals("pt-br", ReadingLanguages.forDiscovery(work, "pt")?.language)
        assertEquals("ja", ReadingLanguages.forDiscovery(work, "ja")?.language)
        assertEquals("zh-hk", ReadingLanguages.forDiscovery(work, "zh")?.language)
        assertNull(ReadingLanguages.forDiscovery(work, "fr"))
        assertNotEquals(ReadingLanguages.editionKey(work), ReadingLanguages.editionKey(work.copy(language = "es")))
        ReadingLanguages.labels.keys.forEach { language -> assertTrue(ReadingLanguages.sources(language).any { it.name == dex }) }
    }
}
