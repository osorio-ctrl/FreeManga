package com.osorio.freemanga

import android.content.Context
import androidx.work.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.delay
import org.json.JSONArray
import java.io.File
import java.util.concurrent.TimeUnit

class CatalogSyncWorker(context:Context,params:WorkerParameters):CoroutineWorker(context,params){
    override suspend fun doWork():Result=withContext(Dispatchers.IO){
        val wrapper=WrapperExtractor()
        val store=CatalogStore(applicationContext)
        try{
            val importer = CatalogImport(applicationContext, store, wrapper)
            var ok = false
            withTimeoutOrNull(TimeUnit.MINUTES.toMillis(6)) {
                do {
                    val progress = importer.advance()
                    ok = ok || progress.succeeded
                    if (progress.hasMore) delay(15_000)
                } while (progress.hasMore)
            }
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
    }
    companion object{
        private val network=Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        fun schedule(context:Context){
            val manager=WorkManager.getInstance(context)
            val periodic=PeriodicWorkRequestBuilder<CatalogSyncWorker>(6,TimeUnit.HOURS)
                .setConstraints(network).setBackoffCriteria(BackoffPolicy.EXPONENTIAL,30,TimeUnit.MINUTES).build()
            manager.enqueueUniquePeriodicWork("catalog-periodic",ExistingPeriodicWorkPolicy.KEEP,periodic)
        }
    }
}
