package com.osorio.freemanga

import org.junit.Assert.*
import org.junit.Test
import org.jsoup.Jsoup

class DiscoveryRankingTest{
    private fun work(n:Int)=Work("Work $n","https://manga-oni.com/manga/work-$n/","Manga Oni")
    @Test fun realRankExpiresAndDoesNotPretendImportDateIsPublication(){
        val day=java.time.LocalDate.of(2026,12,16)
        val ranked=DiscoveryRanking.stamp(listOf(work(1),work(2)),"recent",day=day)
        assertTrue(DiscoveryRanking.score(ranked[0],day)>DiscoveryRanking.score(ranked[1],day))
        assertEquals(0.0,DiscoveryRanking.score(work(3),day),0.0)
        assertEquals(0.0,DiscoveryRanking.score(ranked[0],day.plusDays(15)),0.0)
        assertNull(DiscoveryRanking.popularity(ranked[0],day))
    }
    @Test fun staleRankRemainsAvailableAsAnExplicitHistoricalFallback(){
        val old=DiscoveryRanking.today().minusDays(20)
        val ranked=DiscoveryRanking.stamp(listOf(work(1)),"popular",day=old).single()
        val merged=DiscoveryRanking.combine(listOf(ranked,work(1))).single()
        assertNull(DiscoveryRanking.popularity(merged))
        assertEquals(1,DiscoveryRanking.historicalPopularity(merged))
        assertEquals(listOf(work(1).url),DiscoveryRanking.featuredFallback(listOf(merged,work(2)),"es",emptyList(),20).map{it.url})
    }
    @Test fun rotatingSelectionKeepsDifferentActualRankedWorks(){
        val ranked=DiscoveryRanking.stamp((1..100).map(::work),"popular")
        val other=(101..220).map(::work)
        val first=DiscoveryRanking.window(ranked,other,1)
        val second=DiscoveryRanking.window(ranked,other,2)
        assertEquals(125,first.size)
        assertNotEquals(first.map{it.url},second.map{it.url})
        assertTrue(first.take(48).all{DiscoveryRanking.popularity(it)!=null})
    }
    @Test fun refreshAvoidsPreviousRankedWorksWhenEnoughAlternatives(){
        val ranked=DiscoveryRanking.stamp((1..100).map(::work),"recent")
        val first=DiscoveryRanking.window(ranked,emptyList(),1)
        val second=DiscoveryRanking.window(ranked,emptyList(),2,previous=first)
        assertTrue(first.isNotEmpty())
        assertTrue(first.map{it.url}.intersect(second.map{it.url}.toSet()).isEmpty())
        assertTrue(second.all{DiscoveryRanking.score(it)>0})
    }
    @Test fun onlyExplicitPublisherSectionGetsRank(){
        val source=Sources.all.first{it.name=="Manga Oni"}
        val doc=Jsoup.parse("""<main><section><h2>Populares</h2><a href="/manga/work-1/"><h3>Work 1</h3></a><a href="/manga/work-2/"><h3>Work 2</h3></a></section><section><h2>Other</h2><a href="/manga/work-3/"><h3>Work 3</h3></a></section></main>""",source.root)
        val rows=DiscoveryRanking.fromHtml(doc,source){PublicHtmlExtractor.parse(it,source,"")}
        assertEquals(2,rows.size)
        assertTrue(rows.all{DiscoveryRanking.popularity(it)!=null})
    }
    @Test fun duplicateListingsRetainBothSignals(){
        val w=work(1)
        val r=DiscoveryRanking.stamp(listOf(w),"recent")
        val p=DiscoveryRanking.stamp(listOf(w),"popular")
        val merged=DiscoveryRanking.combine(r+p).single()
        assertNotNull(DiscoveryRanking.popularity(merged))
        assertEquals(2,merged.ranks.size)
    }
}
