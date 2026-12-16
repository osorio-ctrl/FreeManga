package com.osorio.freemanga
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.launch
import org.junit.Assert.*
import org.junit.Test
class LiveCatalogSessionTest{
    @Test fun emptyFilteredPageKeepsCursorAndDeduplicates()=runBlocking{
        val s=Sources.all.first()
        val w=Work("Dragón de prueba",s.root+"manga/test",s.name)
        val calls=mutableListOf<String?>()
        val session=LiveCatalogSession(listOf(s),"dragon",{source,_,cursor->
            calls.add(cursor)
            if(cursor==null)CatalogResult(source,emptyList(),Status.EMPTY,next="2")
            else CatalogResult(source,listOf(w,w),Status.OK,next=null)
        },pauseMs=0)
        val first=session.next()
        assertTrue(first.hasMore)
        assertTrue(first.works.isEmpty())
        val second=session.next()
        assertEquals(listOf(w),second.works)
        assertFalse(second.hasMore)
        assertEquals(listOf(null,"2"),calls)
    }
    @Test fun fastFeedResponseIsPublishedBeforeSlowSourceFinishes()=runBlocking{
        val fast=Sources.all[0]
        val slow=Sources.all[1]
        val w=Work("Example",fast.root+"manga/test",fast.name)
        val gate=kotlinx.coroutines.CompletableDeferred<Unit>()
        val session=LiveCatalogSession(listOf(fast,slow),null,{source,_,_->
            if(source==slow)gate.await()
            CatalogResult(source,if(source==fast)listOf(w)else emptyList(),Status.OK)
        },pauseMs=0)
        val first=kotlinx.coroutines.CompletableDeferred<LiveCatalogSession.Batch>()
        val job=launch{
            session.next{batch->if(batch.works.isNotEmpty())first.complete(batch)}
        }
        try{
            val partial=kotlinx.coroutines.withTimeout(3000){first.await()}
            assertEquals(listOf(w),partial.works)
            assertFalse(job.isCompleted)
        }finally{gate.complete(Unit);job.join()}
    }
    @Test fun vaultIsSkippedWhenARegularSourceFindsTheTitle() = runBlocking {
        val primary = Sources.all.first { it.name == "ZonaTMO" }
        val vault = Sources.all.first { it.name == "MangaVault" }
        val calls = mutableListOf<String>()
        val session = LiveCatalogSession(listOf(vault, primary), "Dragon", { source, _, _ ->
            synchronized(calls) { calls.add(source.name) }
            CatalogResult(source, listOf(Work("Dragon Tale", source.root + "library/manhua/1/dragon", source.name)), Status.OK)
        })
        assertEquals(listOf("ZonaTMO"), session.next().works.map(Work::source))
        assertFalse(session.next().hasMore)
        assertEquals(listOf("ZonaTMO"), calls)
    }
    @Test fun blockedSourceIsNotRetried()=runBlocking{
        val s=Sources.all.first()
        var calls=0
        val session=LiveCatalogSession(listOf(s),null,{source,_,_->calls++;CatalogResult(source,emptyList(),Status.BLOCKED)},pauseMs=0)
        assertEquals(1,session.next().unavailable)
        assertFalse(session.next().hasMore)
        assertEquals(1,calls)
    }
    @Test fun titlesDoNotMatchOnlyGenre(){
        val s=Sources.all.first()
        val w=Work("Forest",s.root+"manga/test",s.name,genres=listOf("Dragon"))
        assertFalse(CatalogPolicy.titleMatches(w,"dragon"))
    }
}
