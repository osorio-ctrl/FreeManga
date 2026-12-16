package com.osorio.freemanga

import android.content.Context
import androidx.work.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import java.io.File
import java.util.concurrent.TimeUnit

class CatalogSyncWorker(context:Context,params:WorkerParameters):CoroutineWorker(context,params){
    override suspend fun doWork():Result=syncLock.withLock { withContext(Dispatchers.IO){
        val syncPrefs=applicationContext.getSharedPreferences("catalog-sync-local-first",0)
        if(!inputData.getBoolean("force",false) && System.currentTimeMillis()-syncPrefs.getLong("lastAttempt",0)<TimeUnit.MINUTES.toMillis(30))
            return@withContext Result.success()
        syncPrefs.edit().putLong("lastAttempt",System.currentTimeMillis()).apply()
        CoverCache.install(applicationContext)
        val wrapper=WrapperExtractor()
        val store=CatalogStore(applicationContext)
        try{
            val previousFeed=store.feedWorks().groupBy{it.source}
            val cloud=CatalogCloud(applicationContext,store)
            cloud.seedBundled()
            val cloudSources=cloud.sync()
            var ok=cloudSources.isNotEmpty()
            // Continue the local directory even when cloud snapshots already exist.
            // One page per source per cycle, with persistent cursors and backoff.
            val missing=Sources.primary.map{it.name}.toSet()-cloudSources
            if(wrapper.adapters.isNotEmpty()){
                val cursors=applicationContext.getSharedPreferences("rotating-feed-cursors-v1",0)
                for(adapter in wrapper.adapters){
                    val name=adapter.source.name
                    if(System.currentTimeMillis()<cursors.getLong("retry:$name",0))continue
                    val cursor=cursors.getString(name,null)
                    val page=wrapper.discoveryPage(adapter.source,null,cursor)
                    if(page.status==Status.OK||page.status==Status.EMPTY){
                        store.save(page.copy(status=Status.OK))
                        if(page.works.isNotEmpty())ok=true
                        if(name in missing){
                            val featured=adapter.featured()
                            val cycle=System.currentTimeMillis()/TimeUnit.HOURS.toMillis(2)
                            val pool=DiscoveryRanking.combine(featured.works+page.works+previousFeed[name].orEmpty())
                            val window=DiscoveryRanking.window(pool,emptyList(),cycle,limit=300,previous=previousFeed[name].orEmpty())
                            store.save(CatalogResult(adapter.source,pool,Status.OK))
                            if(store.replaceFeed(adapter.source,window))ok=true
                        }
                        // Commit after saving the page; interrupted jobs can safely repeat it.
                        cursors.edit().putString(name,page.next?.takeIf{it!=cursor}).commit()
                    }else if(page.status==Status.BLOCKED){
                        cursors.edit().putLong("retry:$name",System.currentTimeMillis()+TimeUnit.HOURS.toMillis(6)).apply()
                    }
                    delay(1500)
                }
            }
            // Revisit the installed archive, not just newly discovered titles.
            val dex=wrapper.adapters.filterIsInstance<MangaDexExtractor>().firstOrNull()
            if(dex!=null){
                val migrationPrefs=applicationContext.getSharedPreferences("catalog-language-backfill-v1",0)
                val local=store.searchWorks()
                val missingLanguages=local.filter{it.source=="MangaDex"&&(it.availableLanguages.isEmpty()||PublishedExternalReader.needsPublisherCheck(it))}.sortedBy{it.url}
                val offset=migrationPrefs.getInt("id-offset",0)
                if(missingLanguages.isNotEmpty()){
                    val start=Math.floorMod(offset,missingLanguages.size)
                    val batch=List(minOf(100,missingLanguages.size)){missingLanguages[(start+it)%missingLanguages.size]}
                    val refreshed=dex.refreshKnown(batch)
                    if(refreshed.status==Status.OK)store.save(refreshed)
                    migrationPrefs.edit().putInt("id-offset",offset+batch.size).apply()
                    delay(650)
                }
                // Search known titles/aliases from the other sources for real multilingual
                // MangaDex matches. Bounded rotation avoids hammering public endpoints.
                val known=local.filter{it.source!="MangaDex"&&CatalogPolicy.titleKey(it.title).length>=9}
                    .distinctBy{CatalogPolicy.titleKey(it.title)}.sortedBy{it.url}
                val titleOffset=migrationPrefs.getInt("title-offset",0)
                if(known.isNotEmpty()){
                    val start=Math.floorMod(titleOffset,known.size)
                    for(i in 0 until minOf(3,known.size)){
                        val old=known[(start+i)%known.size]
                        val queries=(old.aliases+old.title).filter{CatalogPolicy.titleKey(it).length>=9}.distinct().take(2)
                        for(query in queries){
                            val result=dex.search(query)
                            if(result.status==Status.BLOCKED)break
                            val match=result.works.filter{DiscoveryLanguage.samePublishedTitle(old,it)&&
                                it.availableLanguages.any{lang->DiscoveryLanguage.base(lang) in setOf("en","pt")}}
                            if(match.isNotEmpty()){
                                store.save(result.copy(works=match.map{it.copy(aliases=(it.aliases+old.title+old.aliases).distinct())}))
                                break
                            }
                            delay(650)
                        }
                        delay(650)
                    }
                    migrationPrefs.edit().putInt("title-offset",titleOffset+minOf(3,known.size)).apply()
                }
            }
            if(inputData.getBoolean("force",false)){
                // A manual refresh may return HTTP 304. Rotate from genuine recent/popular
                // listings already indexed instead of pretending they are new publications.
                val rotation=syncPrefs.getLong("priority-window",0)+1
                // A cloud 304 does not mean a publisher has no new ranked titles.
                // Sample up to three reachable sources per manual refresh, round-robin,
                // without retrying sources that are currently rate limited or restricted.
                val rotationPrefs=applicationContext.getSharedPreferences("rotating-feed-cursors-v1",0)
                val direct=wrapper.adapters.filter{it.source.name in cloudSources &&
                    System.currentTimeMillis()>=rotationPrefs.getLong("retry:"+it.source.name,0)}
                if(direct.isNotEmpty()){
                    val start=Math.floorMod(rotation*3,direct.size.toLong()).toInt()
                    for(i in 0 until minOf(3,direct.size)){
                        val adapter=direct[(start+i)%direct.size]
                        val result=adapter.featured()
                        if(result.status==Status.OK)store.save(result)
                        if(result.status==Status.BLOCKED)rotationPrefs.edit().putLong("retry:"+adapter.source.name,
                            System.currentTimeMillis()+TimeUnit.HOURS.toMillis(6)).apply()
                        if(i<minOf(3,direct.size)-1)delay(650)
                    }
                }
                val archive=store.searchWorks().groupBy{it.source}
                val current=store.feedWorks().groupBy{it.source}
                for(source in Sources.primary){
                    val ranked=archive[source.name].orEmpty().filter{DiscoveryRanking.score(it)>0}
                    if(ranked.isEmpty())continue
                    val next=DiscoveryRanking.window(ranked,current[source.name].orEmpty(),rotation,limit=300,previous=previousFeed[source.name].orEmpty())
                    if(store.replaceFeed(source,next))ok=true
                }
                syncPrefs.edit().putLong("priority-window",rotation).apply()
            }
            // Publish a coherent local snapshot once, rather than per result.
            changes.value=changes.value+1
            withTimeoutOrNull(30_000){CoverCache.warm(applicationContext,StarterCatalog.combine(store.feedWorks()).filter{it.cover!=null})}
            val prefs=applicationContext.getSharedPreferences("library",0)
            val saved=runCatching{
                val a=JSONArray(prefs.getString("remote","[]"));(0 until a.length()).mapNotNull{i->
                    runCatching{CatalogStore.decodeWork(a.getJSONObject(i))}.getOrNull()?.takeIf(CatalogStore::valid)
                }
            }.getOrDefault(emptyList())
            // Only follow saved series; bounded work, round-robin across successive refreshes.
            val offset=prefs.getInt("sync_offset",0)
            val start=if(saved.isEmpty())0 else Math.floorMod(offset,saved.size)
            val batch=if(saved.isEmpty())emptyList() else (0 until minOf(20,saved.size)).map{saved[(start+it)%saved.size]}
            for(w in batch){
                val result=wrapper.chapters(w);store.saveChapters(w,result)
                if(result.status==Status.OK)ok=true
                kotlinx.coroutines.delay(500)
            }
            if(saved.isNotEmpty())prefs.edit().putInt("sync_offset",(start+batch.size)%saved.size).apply()
            if(ok)Result.success() else Result.retry()
        }catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(_:Exception){Result.retry()}
        finally{store.close()}
    } }
    companion object{
        private val syncLock=Mutex()
        private val changes=MutableStateFlow(0L)
        internal fun notifyCatalogChanged(){changes.value=changes.value+1}
        val revision=changes.asStateFlow()
        private val network=Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        fun schedule(context:Context){
            val manager=WorkManager.getInstance(context)
            val periodic=PeriodicWorkRequestBuilder<CatalogSyncWorker>(1,TimeUnit.HOURS)
                .setConstraints(network).setBackoffCriteria(BackoffPolicy.EXPONENTIAL,30,TimeUnit.MINUTES).build()
            manager.enqueueUniquePeriodicWork("catalog-periodic",ExistingPeriodicWorkPolicy.UPDATE,periodic)
            val last=context.getSharedPreferences("catalog-sync-local-first",0).getLong("lastAttempt",0)
            if(System.currentTimeMillis()-last>=TimeUnit.HOURS.toMillis(1))refresh(context,false)
        }
        fun refresh(context:Context,force:Boolean=true){
            val work=OneTimeWorkRequestBuilder<CatalogSyncWorker>().setConstraints(network)
                .setInputData(workDataOf("force" to force))
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL,30,TimeUnit.MINUTES).build()
            WorkManager.getInstance(context).enqueueUniqueWork("catalog-once-v1",ExistingWorkPolicy.KEEP,work)
        }
    }
}
