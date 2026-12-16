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

        assertEquals(120, catalog.works.size)
        assertTrue(catalog.works.all { it.language == "en" })
        assertTrue(english.take(3).all { original -> catalog.works.any { it.url == original.url } })
    }
}
