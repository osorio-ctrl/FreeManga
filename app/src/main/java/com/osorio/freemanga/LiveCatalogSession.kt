package com.osorio.freemanga

import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** In-memory cursor per source. Empty filtered pages are not end-of-catalog. */
internal class LiveCatalogSession(
    private val sources:List<Source>,
    private val query:String?,
    private val fetch:suspend (Source,String?,String?)->CatalogResult,
    private val pauseMs:Long=1500L,
    private val maxRecords:Int=12000,
    private val onPage:suspend (CatalogResult)->Unit={}
){
    private data class Cursor(var next:String?=null,var ended:Boolean=false,
        var failed:Boolean=false,val visited:MutableSet<String?> = mutableSetOf())
    private val positions=sources.associateWith{Cursor()}
    private val records=linkedMapOf<String,Work>()
    private val lock=Mutex()
    data class Batch(val works:List<Work>,val hasMore:Boolean,val unavailable:Int,val capped:Boolean)
    suspend fun next(onPartial:suspend (Batch)->Unit = {}):Batch=lock.withLock {
        if(records.size>=maxRecords)return@withLock snapshot()
        val pending=positions.filterValues{!it.ended&&!it.failed}.keys.toList()
        fun accept(source:Source,page:CatalogResult){
            val cursor=positions.getValue(source)
            if(page.status!=Status.OK&&page.status!=Status.EMPTY){cursor.failed=true;return}
            cursor.visited.add(cursor.next)
            for(work in page.works){
                if(work.source!=source.name||!Sources.isCatalogWork(work)||work.title.isBlank())continue
                if(query!=null&&!CatalogPolicy.discoveryMatches(work,query))continue
                val key=CatalogPolicy.canonical(work.url)
                val old=records[key]
                if(old!=null)records[key]=CatalogPolicy.mergeMetadata(old,work)
                else if(records.size<maxRecords)records[key]=work
            }
            cursor.next=page.next
            if(page.next==null||page.next in cursor.visited)cursor.ended=true
        }
        if(query!=null){
            // Each host has independent latency; no slow source can delay displaying a fast one.
            coroutineScope{
                val results=kotlinx.coroutines.channels.Channel<Pair<Source,CatalogResult>>(pending.size.coerceAtLeast(1))
                val ordered=pending.sortedBy{when(it.name){"WEBTOON"->0;"MangaDex"->1;else->2}}
                ordered.forEach{s->launch(Dispatchers.IO){
                    val page=fetch(s,query,positions.getValue(s).next)
                    onPage(page)
                    results.send(s to page)
                }}
                repeat(pending.size){val (source,page)=results.receive();accept(source,page);onPartial(snapshot())}
                results.close()
            }
        }else{
            val groups=pending.chunked(3)
            for((groupIndex,group) in groups.withIndex()){
                val results=supervisorScope{group.map{s->async(Dispatchers.IO){
                    val page=fetch(s,null,positions.getValue(s).next)
                    onPage(page)
                    s to page
                }}.awaitAll()}
                for((source,page) in results)accept(source,page)
                onPartial(snapshot())
                if(records.size>=maxRecords)break
                if(groupIndex<groups.lastIndex)delay(pauseMs)
            }
        }
        snapshot()
    }
    private fun snapshot()=Batch(records.values.toList(),
        records.size<maxRecords&&positions.values.any{!it.ended&&!it.failed},
        positions.values.count{it.failed},records.size>=maxRecords)
}
