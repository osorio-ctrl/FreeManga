package com.osorio.freemanga
import org.junit.Assert.*
import org.junit.Test
import org.jsoup.Jsoup
class TitleResolverTest{
    @Test fun verifiedAliasesBridgeDifferentPublishedTitles(){
        val seed=Work("La ventura del caballero blanco","https://zonatmo.org/library/manhwa/31352/example","ZonaTMO",
            artists=listOf("Brothers Without a Tomorrow"))
        val names=listOf(seed.title,"Blossoms of the White Night","백야의 꽃길")
        assertTrue(PublishedTitleAliases.matches(seed,names,seed.artists))
        val enriched=seed.copy(aliases=names,localizedTitles=mapOf("en" to names[1]))
        assertEquals(names[1],PublishedTitleAliases.queries(enriched,"en").first())
        val english=Work(names[1],"https://www.mgeko.cc/manga/example/","MGeko",language="en",artists=seed.artists)
        assertTrue(DiscoveryLanguage.samePublishedTitle(enriched,english))
        assertFalse(DiscoveryLanguage.samePublishedTitle(enriched,english.copy(artists=listOf("Different author"))))
    }
    @Test fun extractsExplicitAlternativesOnly(){
        val doc=Jsoup.parse("<dl><dt>Título original</dt><dd>백야의 꽃길</dd></dl><div itemprop=alternateName>Blossoms of the White Night</div><p>Unrelated novel</p>")
        assertEquals(setOf("백야의 꽃길","Blossoms of the White Night"),PublishedTitleAliases.fromDocument(doc).toSet())
    }
}
