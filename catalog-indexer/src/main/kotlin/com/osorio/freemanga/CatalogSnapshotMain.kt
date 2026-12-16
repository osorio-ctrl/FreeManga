package com.osorio.freemanga

import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

private const val ENDPOINT="https://vclpxaaxlmaienligjsb.supabase.co/functions/v1/freemanga-catalog"
private const val LIMIT=8*1024*1024
private const val FEED_LIMIT=300
private const val ARCHIVE_LIMIT=12000
private val jsonType="application/json".toMediaType()

// The same catalog adapters as Android; no reader, image download or user-specific information.
private fun encode(w:Work):JSONObject {
    fun clean(values:List<String>)=JSONArray(values.filter{it.isNotBlank()}.distinct().take(100).map{it.take(500)})
    val safeCover=w.cover?.takeIf {
        val u=it.toHttpUrlOrNull()
        u!=null&&PublishedImages.validUrl(it)&&it.length<=2000&&
            u.queryParameterNames.none { key -> key.lowercase() in setOf("token","auth","authorization","signature","sig","key","access_token","x-amz-signature") }
    }.orEmpty()
    return JSONObject().put("title",w.title.take(500)).put("url",w.url).put("source",w.source)
        .put("cover",safeCover).put("language",w.language.orEmpty().take(64))
        .put("aliases",clean(w.aliases)).put("category",w.category.take(500))
        .put("genres",clean(w.genres)).put("artists",clean(w.artists))
        .put("ranks",JSONObject(w.ranks.filterValues{it>0}.entries.take(50).associate{it.toPair()})).put("verified",false)
        .put("availableLanguages",clean(w.availableLanguages.filter{it.matches(Regex("(?i)[a-z]{2,3}(?:-[a-z0-9]{2,8}){0,2}"))}))
        .put("localizedTitles",JSONObject(w.localizedTitles.filter{(k,v)->k.matches(Regex("(?i)[a-z]{2,3}(?:-[a-z0-9]{2,8}){0,2}"))&&v.isNotBlank()}
            .entries.take(100).associate{it.key to it.value.take(500)}))
}
private fun decode(o:JSONObject):Work{
    fun strings(k:String)=o.optJSONArray(k)?.let{a->(0 until a.length()).map{a.optString(it)}}.orEmpty()
    val ranks=o.optJSONObject("ranks")?.let{r->r.keys().asSequence().associateWith{r.optInt(it)}}.orEmpty()
    return Work(o.getString("title"),o.getString("url"),o.getString("source"),o.optString("cover").ifBlank{null},
        o.optString("language").ifBlank{null},strings("aliases"),o.optString("category"),strings("genres"),strings("artists"),ranks,
        availableLanguages=strings("availableLanguages"),localizedTitles=o.optJSONObject("localizedTitles")?.let{m->m.keys().asSequence().associateWith{m.optString(it)}}.orEmpty())
}
private fun read(client:OkHttpClient,url:String):JSONObject?=
    client.newCall(Request.Builder().url(url).header("Accept","application/json").build()).execute().use{r->
        if(r.code==404)return@use null
        check(r.isSuccessful){"Snapshot read failed: "+r.code}
        val raw=r.peekBody(LIMIT.toLong()+1).bytes()
        check(raw.size<=LIMIT)
        JSONObject(raw.toString(Charsets.UTF_8))
    }
private fun write(client:OkHttpClient,url:String,token:String,body:ByteArray){
    client.newCall(Request.Builder().url(url).header("Authorization","Bearer "+token)
        .post(body.toRequestBody(jsonType)).build()).execute().use{r->
        check(r.isSuccessful){"Snapshot write failed: "+r.code}
    }
}
private fun snapshot(source:Source,cursor:String?,rows:Collection<Work>):ByteArray=
    JSONObject().put("schema",1).put("source",source.name).put("next",cursor?:JSONObject.NULL)
        .put("works",JSONArray(rows.map(::encode))).toString().toByteArray(Charsets.UTF_8)

fun main()=runBlocking{
    val token=System.getenv("FREEMANGA_CATALOG_TOKEN")?.takeIf{it.isNotBlank()}?:error("OIDC credential missing")
    val http=OkHttpClient.Builder().callTimeout(25,TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).build()
    val wrapper=WrapperExtractor()
    var total=0
    // Sequential batches of sources cap parallelism. Normal public endpoints only.
    for(group in wrapper.adapters.withIndex().toList().chunked(3)){
        val results=supervisorScope{group.map{(index,adapter)->async(Dispatchers.IO){
            try{
                val url="$ENDPOINT?source=${Sources.snapshotId(adapter.source)}"
                val prior=read(http,url)
                if(prior!=null)check(prior.optInt("schema")==1&&prior.optString("source")==adapter.source.name)
                val all=linkedMapOf<String,Work>()
                // Backfill already indexed MangaDex works, oldest missing language metadata first.
                if(adapter is MangaDexExtractor){
                    val old=prior?.optJSONArray("works")
                    val missing=if(old==null)emptyList() else (0 until old.length()).mapNotNull{i->
                        runCatching{decode(old.getJSONObject(i))}.getOrNull()
                    }.filter{it.source==adapter.source.name}
                    val lacking=missing.filter{it.availableLanguages.isEmpty()||PublishedExternalReader.needsPublisherCheck(it)}
                    val pool=lacking.ifEmpty{missing}
                    if(pool.isNotEmpty()){
                        val rotation=System.getenv("GITHUB_RUN_NUMBER")?.toLongOrNull()?:0L
                        val start=Math.floorMod(rotation*100,pool.size.toLong()).toInt()
                        val batch=List(minOf(100,pool.size)){pool[(start+it)%pool.size]}
                        val refreshed=adapter.refreshKnown(batch)
                        refreshed.works.forEach{w->all[CatalogPolicy.canonical(w.url)]=w}
                        val both=refreshed.works.count{DiscoveryLanguage.project(it,"en")!=null&&DiscoveryLanguage.project(it,"pt")!=null}
                        println("MangaDex existing-title language backfill: "+refreshed.works.size+"/"+batch.size+" "+refreshed.status+" EN/PT overlap="+both)
                        delay(650)
                    }
                    // Revisit pre-existing titles from all other active snapshots as well.
                    // Small rotating batches use the publisher API, not guessed translated names.
                    val known=mutableListOf<Work>()
                    for(source in Sources.preferred.filter{it.name!="MangaDex"}){
                        val existing=runCatching{read(http,"$ENDPOINT?source=${Sources.snapshotId(source)}")}.getOrNull()
                            ?.optJSONArray("works")?:continue
                        for(i in 0 until existing.length()){
                            val oldWork=runCatching{decode(existing.getJSONObject(i))}.getOrNull()?:continue
                            if(oldWork.source==source.name&&Sources.isCatalogWork(oldWork)&&CatalogPolicy.titleKey(oldWork.title).length>=9)known+=oldWork
                        }
                    }
                    val crossSourcePool=known.distinctBy{CatalogPolicy.titleKey(it.title)}.sortedBy{it.url}
                    val rotation=System.getenv("GITHUB_RUN_NUMBER")?.toLongOrNull()?:0L
                    var checked=0;var matched=0;var both=0
                    if(crossSourcePool.isNotEmpty()){
                        val start=Math.floorMod(rotation*12,crossSourcePool.size.toLong()).toInt()
                        scan@for(i in 0 until minOf(12,crossSourcePool.size)){
                            val oldWork=crossSourcePool[(start+i)%crossSourcePool.size];checked++
                            val queries=(oldWork.aliases+oldWork.title).filter{CatalogPolicy.titleKey(it).length>=9}.distinct().take(2)
                            for(query in queries){
                                val result=adapter.search(query)
                                if(result.status==Status.BLOCKED)break@scan
                                val candidates=result.works.filter{DiscoveryLanguage.samePublishedTitle(oldWork,it)&&
                                    it.availableLanguages.any{lang->DiscoveryLanguage.base(lang) in setOf("en","pt")}}
                                if(candidates.isNotEmpty()){
                                    matched++
                                    if(candidates.any{DiscoveryLanguage.project(it,"en")!=null&&DiscoveryLanguage.project(it,"pt")!=null})both++
                                    for(w in candidates){
                                        val updated=w.copy(aliases=(w.aliases+oldWork.title+oldWork.aliases).distinct())
                                        val key=CatalogPolicy.canonical(w.url)
                                        all[key]=all[key]?.let{CatalogPolicy.mergeMetadata(it,updated)}?:updated
                                    }
                                    break
                                }
                                delay(650)
                            }
                            delay(650)
                        }
                    }
                    println("Previously indexed cross-source titles checked=$checked matched EN/PT=$matched both=$both")
                }
                // Each run produces a new small window; retain the previous snapshot on failure.
                var cursor=prior?.takeUnless{it.isNull("next")}?.optString("next")?.ifBlank{null}
                val visited=mutableSetOf<String?>()
                var fetched=false
                var outcome="page budget reached"
                var pageCount=0
                var enriched=0
                var blocked=false
                // Fresh ranked lists are revisited every run. The separate directory cursor keeps discovery moving.
                val featuredResult=adapter.featured()
                val featured=featuredResult.works.filter{it.source==adapter.source.name&&Sources.isCatalogWork(it)&&PublishedTitle.valid(it.title)}
                delay(650)
                for(pageNumber in 0 until 8){
                    if(!visited.add(cursor)){outcome="repeated cursor";break}
                    if(featuredResult.status==Status.BLOCKED){blocked=true;outcome="Featured endpoint restricted";break}
                    val page=adapter.catalog(cursor)
                    if(page.status!=Status.OK&&page.status!=Status.EMPTY){
                        blocked=page.status==Status.BLOCKED
                        outcome="${page.status}: ${page.reason.orEmpty()}"
                        break
                    }
                    pageCount++
                    println("${adapter.source.name}: page $pageCount records=${page.works.size} continuation=${page.next!=null} ${page.reason.orEmpty()}")
                    val candidate=LinkedHashMap(all)
                    for(w in page.works){
                        if(w.source!=adapter.source.name||Sources.match(w.url)!=adapter.source||
                            w.title.isBlank()||w.url.length>2000||!Sources.isCatalogWork(w))continue
                        val key=CatalogPolicy.canonical(w.url)
                        candidate[key]=candidate[key]?.let{CatalogPolicy.mergeMetadata(it,w)}?:w
                    }
                    val next=page.next
                    if(snapshot(adapter.source,next,candidate.values).size>LIMIT){
                        outcome="snapshot size limit reached; cursor retained"
                        println("${adapter.source.name}: $outcome")
                        break
                    }
                    all.clear()
                    candidate.entries.forEach{all[it.key]=it.value}
                    cursor=next;fetched=true
                    if(all.size>=FEED_LIMIT){outcome="rotating feed window full";break}
                    if(cursor==null){outcome="end of discovered directory (not proof of complete site)";break}
                    delay(1500)
                }
                if(!blocked&&pageCount>0&&adapter.source.name!="MangaDex"){
                    val missing=DiscoveryRanking.ordered(DiscoveryRanking.combine(featured+all.values)).filter{it.genres.isEmpty()||it.artists.isEmpty()}.sortedBy{it.url}
                    val rotation=System.getenv("GITHUB_RUN_NUMBER")?.toLongOrNull()?:0L
                    val start=if(missing.isEmpty())0 else ((rotation*12)%missing.size).toInt()
                    for(i in 0 until minOf(12,missing.size)){
                        val work=missing[(start+i)%missing.size]
                        delay(1800)
                        val result=adapter.metadata(work)
                        if(result.status==Status.BLOCKED){println("${adapter.source.name}: metadata restricted: ${result.reason}");break}
                        val updated=result.works.firstOrNull()?:continue
                        if(updated.genres.isNotEmpty()||updated.artists.isNotEmpty()){
                            val key=CatalogPolicy.canonical(work.url)
                            val previous=all[key]?:work
                            all[key]=CatalogPolicy.mergeMetadata(previous,updated)
                            if(snapshot(adapter.source,cursor,all.values).size>LIMIT){all[key]=previous;break}
                            enriched++
                        }
                    }
                }
                println("${adapter.source.name}: pages=$pageCount total=${all.size} withGenres=${all.values.count{it.genres.isNotEmpty()}} enriched=$enriched status=$outcome")
                if((fetched&&all.isNotEmpty())||featured.isNotEmpty()){
                    // Preserve past discovery windows, with the latest feed first.
                    val archive=linkedMapOf<String,Work>()
                    val cycle=System.getenv("GITHUB_RUN_NUMBER")?.toLongOrNull()?:0L
                    val fresh=DiscoveryRanking.combine(featured+all.values.filter(Sources::isCatalogWork))
                    val priorRows=prior?.optJSONArray("works")
                    val previousWorks=if(priorRows==null)emptyList() else (0 until priorRows.length()).mapNotNull{i->
                        runCatching{decode(priorRows.getJSONObject(i))}.getOrNull()
                            ?.takeIf{it.source==adapter.source.name&&Sources.isCatalogWork(it)&&PublishedTitle.valid(it.title)}
                    }
                    val rankedPool=DiscoveryRanking.combine(previousWorks.filter{DiscoveryRanking.score(it)>0}+fresh)
                    val window=DiscoveryRanking.window(rankedPool,all.values.toList(),cycle,limit=FEED_LIMIT,previous=previousWorks.take(FEED_LIMIT))
                    window.forEach{archive[CatalogPolicy.canonical(it.url)]=it}
                    fresh.forEach{w->val key=CatalogPolicy.canonical(w.url);archive[key]=archive[key]?.let{CatalogPolicy.mergeMetadata(it,w)}?:w}
                    val previous=prior?.optJSONArray("works")
                    if(previous!=null)for(i in 0 until previous.length()){
                        val w=runCatching{decode(previous.getJSONObject(i))}.getOrNull()?:continue
                        if(w.source!=adapter.source.name||!Sources.isCatalogWork(w)||w.title.isBlank())continue
                        val key=CatalogPolicy.canonical(w.url)
                        archive[key]?.let{archive[key]=CatalogPolicy.mergeMetadata(w,it)}?:run{if(archive.size<ARCHIVE_LIMIT)archive[key]=w}
                    }
                    val rows=archive.values.take(ARCHIVE_LIMIT).toMutableList()
                    val counts=listOf("es","en","pt").joinToString(" "){lang->
                        "$lang="+rows.count{DiscoveryLanguage.project(it,lang)!=null}
                    }
                    val bilingual=rows.count{DiscoveryLanguage.project(it,"en")!=null&&DiscoveryLanguage.project(it,"pt")!=null}
                    println("${adapter.source.name}: edition language metadata $counts; same-ID EN/PT=$bilingual")
                    var bytes=snapshot(adapter.source,cursor,rows)
                    while(bytes.size>LIMIT&&rows.size>FEED_LIMIT){
                        repeat(minOf(250,rows.size-FEED_LIMIT)){rows.removeAt(rows.lastIndex)}
                        bytes=snapshot(adapter.source,cursor,rows)
                    }
                    write(http,url,token,bytes)
                    println("${adapter.source.name}: ${window.size} priority/rotating feed records; ${featured.size} published ranked candidates; ${rows.size} searchable records")
                    window.size
                }else{
                    println("${adapter.source.name}: no new accessible catalog batch")
                    0
                }
            }catch(e:CancellationException){throw e}
            catch(e:Exception){println("${adapter.source.name}: snapshot sync failed (${e.javaClass.simpleName}): ${e.message.orEmpty().take(180)}");0}
        }}.awaitAll()}
        total+=results.sum()
    }
    println("Metadata records in successfully published snapshots: $total")
    check(total>0){"No snapshot was published; previous snapshots were not erased"}
    Unit
}
