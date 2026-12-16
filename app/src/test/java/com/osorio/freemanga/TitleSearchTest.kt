package com.osorio.freemanga
import org.junit.Assert.*
import org.junit.Test
class TitleSearchTest{
    private val queen=Work("I’m the Queen in This Life","https://www.webtoons.com/en/fantasy/im-the-queen-in-this-life/list?title_no=4886","WEBTOON",genres=listOf("Fantasy"))
    private val other=Work("The Otherworldly Family Man","https://www.webtoons.com/en/fantasy/the-otherworldly-family-man/list?title_no=10750","WEBTOON")
    @Test fun punctuationAndTypos(){
        for(q in listOf("I'm the Queen in This Life","IM THE QUEEN IN THIS LIFE","I’m the Queen in this life!!!","im the quuen in this life","queen this life","queen in thsi life")){
            assertTrue(q,CatalogPolicy.titleMatches(queen,q))
        }
        assertTrue(CatalogPolicy.titleMatches(other,"the otherworldy"))
        assertFalse(CatalogPolicy.titleMatches(queen,"Fantasy"))
        assertFalse(CatalogPolicy.titleMatches(queen,"otherworldly"))
    }
    @Test fun prioritizesTitleOverFuzzyMatch(){
        val index=CatalogLocalIndex(listOf(other,queen))
        assertEquals(queen.url,index.findTitles("im the queen in this life").first().url)
        assertEquals(other.url,index.findTitles("the otherworldly").first().url)
    }
    @Test fun discoveryRanksExactTitleBeforeArtistAndGenre(){
        val exact=queen.copy(title="Fantasy",aliases=emptyList(),genres=emptyList())
        val popular=other.copy(genres=listOf("Fantasy"),artists=listOf("Test Artist"))
        val ranked=DiscoveryRanking.stamp(listOf(popular),"popular").single()
        val index=CatalogLocalIndex(listOf(queen.copy(url=queen.url.replace("4886","9999")),ranked,exact))
        assertEquals(exact.url,index.findDiscovery("fantasy").first().url)
        assertEquals(ranked.url,index.findDiscovery("fantasy")[1].url)
        assertEquals(ranked.url,index.findDiscovery("Test Artist").single().url)
    }
    @Test fun parsesPublishedWebtoonDirectoryFixture(){
        val s=Sources.all.first{it.name=="WEBTOON"}
        val html="""<a href="/en/fantasy/im-the-queen-in-this-life/list?title_no=4886"><p class="subj">I’m the Queen in This Life</p><p class="genre">Fantasy</p></a>"""
        assertEquals(1,PublicHtmlExtractor.parse(html,s,"im the quuen in this life").size)
        assertTrue(PublicHtmlExtractor.parse(html,s,"fantasy").isEmpty())
    }
}
