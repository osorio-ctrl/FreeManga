package com.osorio.freemanga
import org.junit.Assert.*
import org.junit.Test
class DiscoveryLanguageTest {
    private val dex=Work("English title","https://mangadex.org/title/12345678-1234-1234-1234-123456789012","MangaDex",
        language="en",availableLanguages=listOf("en","pt-br","es"),localizedTitles=mapOf("en" to "English title","pt-br" to "Título brasileiro","es" to "Título español"))
    @Test fun featuredFallsBackToRankedArchiveInSelectedLanguage(){
        val recent=DiscoveryRanking.stamp(listOf(dex),"recent").single()
        val spanish=DiscoveryRanking.stamp(listOf(Work("Spanish work","https://zonatmo.org/library/manga/12/title","ZonaTMO",language="es")),"popular").single()
        val rows=DiscoveryRanking.featuredForLanguage(listOf(spanish),listOf(recent),"en")
        assertEquals(listOf(recent.url),rows.map{it.url})
        assertNull(DiscoveryRanking.popularity(rows.single()))
        val popular=DiscoveryRanking.stamp(listOf(dex),"popular").single()
        assertNotNull(DiscoveryRanking.popularity(DiscoveryRanking.featuredForLanguage(listOf(spanish),listOf(popular),"pt").single()))
    }
    @Test fun readerIncludesBothPortugueseEditions(){
        val variants=dex.copy(availableLanguages=listOf("en","pt-br","pt","es"))
        assertEquals(setOf("pt-br","pt"),DiscoveryLanguage.readerEditions(variants,"pt").map{it.language}.toSet())
        assertEquals(listOf("en"),DiscoveryLanguage.readerEditions(variants,"en").map{it.language})
        assertTrue(DiscoveryLanguage.readerEditions(dex,"fr").isEmpty())
    }
    @Test fun existingWorkProjectsToAllPublishedTranslations(){
        assertEquals("Título brasileiro",DiscoveryLanguage.project(dex,"pt")?.title)
        assertEquals("English title",DiscoveryLanguage.project(dex,"en")?.title)
        assertEquals(dex.url,DiscoveryLanguage.project(dex,"pt")?.url)
        assertNull(DiscoveryLanguage.project(dex.copy(availableLanguages=emptyList()),"en"))
    }
    @Test fun spanishSourceDoesNotLeakIntoEnglishSearch(){
        val spanish=Work("English title","https://zonatmo.org/library/manga/12/title","ZonaTMO",language="es")
        val english=CatalogLocalIndex(listOf(spanish,dex),"en",true)
        assertEquals("MangaDex",english.findDiscovery("English title").single().source)
        assertEquals(2,CatalogLocalIndex(listOf(spanish,dex),"en").identity.editions(dex).size)
    }
    @Test fun matchesExistingAliasesWithoutInventingTitles(){
        val old=Work("Título español","https://zonatmo.org/library/manga/12/title","ZonaTMO",aliases=listOf("English title"))
        assertTrue(DiscoveryLanguage.samePublishedTitle(old,dex))
        assertFalse(DiscoveryLanguage.samePublishedTitle(old.copy(artists=listOf("Author A")),dex.copy(artists=listOf("Author B"))))
        assertNotNull(DiscoveryLanguage.project(dex,"pt"))
    }
    @Test fun webtoonLanguageComesFromActualEdition(){
        val en=Work("Example","https://www.webtoons.com/en/fantasy/example/list?title_no=1","WEBTOON",language="es")
        assertNotNull(DiscoveryLanguage.project(en,"en"))
        assertNull(DiscoveryLanguage.project(en,"pt"))
    }
}