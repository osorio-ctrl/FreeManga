package com.osorio.freemanga

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedCatalogTest {
    @Test fun rawWindowCannotHideValidCachedWorksInAnotherLanguage() {
        val spanish = List(90) { i ->
            Work("Obra $i", "https://zonatmo.org/library/manga/$i/spanish-$i", "ZonaTMO", language = "es")
        }
        val english = List(135) { i ->
            Work("Reader $i", "https://www.webtoons.com/en/action/reader-$i/list?title_no=${1000+i}",
                "WEBTOON", language = "en")
        }
        val catalog = FeedCatalog.build(spanish + english.take(3), spanish + english, "en", emptySet())

        assertEquals(120, catalog.index.works.size)
        assertTrue(catalog.index.works.all { it.language == "en" })
        assertTrue(english.take(3).all { original -> catalog.index.works.any { it.url == original.url } })
    }

    @Test fun addsCachedPagesWhenTheNetworkDoesNotDeliverMoreWorks() {
        val catalog = List(410) { i ->
            Work("Reader $i", "https://www.webtoons.com/en/action/reader-$i/list?title_no=${1000+i}",
                "WEBTOON", language = "en")
        }
        val visible = catalog.take(190)
        val first = FeedCatalog.build(visible, catalog, "en", emptySet())
        val next = FeedCatalog.build(visible, catalog, "en", emptySet(), expandedBy = FeedCatalog.pageSize)
        assertEquals(190, first.index.works.size)
        assertEquals(310, next.index.works.size)
        assertTrue(next.index.works.containsAll(first.index.works))
        assertTrue(next.hasMoreCached)
    }
}
