package com.osorio.freemanga

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class SearchInputTest {
    @Test fun extractsMultipleTitlesFromIndependentBlocksWithoutDuplicatingVariants() {
        val names = listOf("Omniscient Reader", "The Greatest Estate Developer")
            .associateBy(CatalogPolicy::titleKey)
        val scan = SearchQueries.imageTitles(listOf(
            listOf("Omniscient", "Reader"),
            listOf("The Greatest Estate Developer", "Chapter 33"),
            listOf("OMNISCIENT READER"),
            listOf("https://example.com"),
            listOf("La boticaria imperial"),
        ), names)
        assertEquals(listOf("Omniscient Reader", "The Greatest Estate Developer", "La boticaria imperial"), scan)
        assertEquals(8, SearchQueries.entries((1..15).map { "Title $it" }).size)
        assertTrue(SearchQueries.groupMatches("Traducción Nocturna Scan", "nocturna traduccion"))
    }

    @Test fun eachTitleKeepsItsOwnLiveCursor() = runBlocking {
        val source = Sources.all.first()
        val catalog = CatalogSearchBatch(listOf("Blue Garden", "Amber Hills")) { title ->
            LiveCatalogSession(listOf(source), title, { provider, query, page ->
                val work = Work(query.orEmpty(), provider.root + "title/" + query.orEmpty().replace(" ", "-"), provider.name)
                CatalogResult(provider, listOf(work), Status.OK, next = "p2".takeIf { page == null })
            }, pauseMs = 0)
        }
        var batch: LiveCatalogSession.Batch? = null
        catalog.next { batch = it }
        assertTrue(batch!!.hasMore)
        assertEquals(listOf("Blue Garden", "Amber Hills"), batch!!.works.map(Work::title))
        catalog.next { batch = it }
        assertFalse(batch!!.hasMore)
        assertEquals(2, batch!!.works.size)
    }

    @Test fun exactTitlesRankAheadOfGenreAndPartialTitleMatches() {
        val series = listOf(
            Work("Castle Keep", "https://zonatmo.org/library/manga/101/castle", "ZonaTMO", genres = listOf("Fantasy")),
            Work("Fantasy Writer", "https://zonatmo.org/library/manga/102/writer", "ZonaTMO"),
            Work("Fantasy!", "https://zonatmo.org/library/manga/103/fantasy", "ZonaTMO")
        )
        assertEquals(listOf("Fantasy!", "Fantasy Writer", "Castle Keep"),
            CatalogLocalIndex(series).findRanked(listOf("Fántasy")).map(Work::title))
    }
}
