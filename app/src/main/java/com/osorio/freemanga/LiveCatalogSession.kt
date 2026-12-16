package com.osorio.freemanga

import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** In-memory cursor per source. Empty filtered pages are not end-of-catalog. */
internal class LiveCatalogSession(
    private val sources:List<Source>,
    private val query:String?,
    private val fetch:suspend (Source,String?,String?)->CatalogResult,
    private val pauseMs:Long=1500L,
    private val maxRecords:Int=12000,
    private val parallelSources:Int=3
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
        val groups=pending.chunked(parallelSources)
        for((groupIndex,group) in groups.withIndex()){
            coroutineScope {
                val ready = Channel<Pair<Source, CatalogResult>>(group.size)
                group.forEach { source ->
                    launch(Dispatchers.IO) {
                        val cursor = positions.getValue(source).next
                        val result = try { fetch(source, query, cursor) }
                        catch (e: CancellationException) { throw e }
                        catch (_: Exception) { CatalogResult(source, emptyList(), Status.ERROR, "Source unavailable") }
                        ready.send(source to result)
                    }
                }
                repeat(group.size) {
                    val (source, page) = ready.receive()
                    val cursor = positions.getValue(source)
                    if (page.status != Status.OK && page.status != Status.EMPTY) {
                        cursor.failed = true
                        onPartial(snapshot())
                        return@repeat
                    }
                    cursor.visited.add(cursor.next)
                    for (work in page.works) {
                        if (work.source != source.name || Sources.match(work.url) != source || work.title.isBlank()) continue
                        if (query != null && !CatalogPolicy.titleMatches(work, query)) continue
                        val key = CatalogPolicy.canonical(work.url)
                        val old = records[key]
                        if (old != null) records[key] = CatalogPolicy.mergeMetadata(old, work)
                        else if (records.size < maxRecords) records[key] = work
                    }
                    cursor.next = page.next
                    if (page.next == null || page.next in cursor.visited) cursor.ended = true
                    onPartial(snapshot())
                }
            }
            if(records.size>=maxRecords)break
            if(groupIndex<groups.lastIndex)delay(pauseMs)
        }
        snapshot()
    }
    private fun snapshot()=Batch(records.values.toList(),
        records.size<maxRecords&&positions.values.any{!it.ended&&!it.failed},
        positions.values.count{it.failed},records.size>=maxRecords)
}
