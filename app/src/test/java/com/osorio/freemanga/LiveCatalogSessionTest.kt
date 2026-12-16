package com.osorio.freemanga
import kotlinx.coroutines.runBlocking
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
