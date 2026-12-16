package com.osorio.freemanga

import org.junit.Assert.*
import org.junit.Test

class GrandChangesTest {
    @Test fun documentedAliasUnifiesDifferentTitlesAndCovers() {
        val rival = Work("Villano Sin Rival", "https://zonatmo.org/library/manhwa/41/rival", "ZonaTMO",
            cover = "https://cover.example/rival.jpg")
        val equal = Work("Villano Sin Igual", "https://uchuujinmangas.com/manga/igual", "Uchuujin Mangas",
            cover = "https://cover.example/igual.jpg")
        val index = WorkIdentity(listOf(rival, equal))
        assertEquals(1, index.works.size)
        assertEquals(2, index.editions(rival).size)
        assertTrue(EditionCompatibility.sameWork(rival, equal))
        assertTrue(CatalogPolicy.titleMatches(rival, "Villano sin igual"))
    }

    @Test fun onlyVerifiedPublisherLinksBecomeReaderFallbacks() {
        val raw = "https://comic-walker.com/detail/KC_019476_S"
        val work = Work("Baka Deka", "https://mangadex.org/title/a", "MangaDex",
            references = listOf(MangaDexSupport.officialReference(raw)!!))
        assertEquals(raw, MangaDexSupport.officialReader(work))
        assertNull(MangaDexSupport.officialReference("https://comic-walker.com.example.org/detail/fake"))
    }

    @Test fun onlyCompletedPullsChangeChapters() {
        val pull = ChapterPull(100f)
        pull.push(-150f, previous = true, next = false)
        assertEquals(0, pull.release())
        pull.push(-70f, previous = true, next = true)
        assertEquals(.7f, pull.fraction, .001f)
        assertEquals(0, pull.release())
        pull.push(-120f, previous = true, next = true)
        assertEquals(1, pull.release())
        pull.push(130f, previous = true, next = true)
        pull.push(-70f, previous = true, next = true)
        assertEquals(0, pull.release())
        pull.push(110f, previous = true, next = true)
        assertEquals(-1, pull.release())
    }
}
