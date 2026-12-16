package com.osorio.freemanga

import android.content.Context
import androidx.work.*
import kotlinx.coroutines.*
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** Durable, bounded search: a successful source page is saved before its cursor.
 * WorkManager can resume after the activity or process is destroyed. */
class BackgroundTitleSearch(context:Context,params:WorkerParameters):CoroutineWorker(context,params){
    override suspend fun doWork():Result=withContext(Dispatchers.IO){
        val query=inputData.getString("query")?.trim().orEmpty()
        val language=inputData.getString("language")?:return@withContext Result.failure()
        if(query.length<3||query.length>180)return@withContext Result.failure()
        val key=key(query,language)
        val prefs=applicationContext.getSharedPreferences("durable-title-search-v1",0)
        val wrapper=WrapperExtractor()
        val store=CatalogStore(applicationContext)
        var changed=false
        var failed=false
        var remaining=false
        try{
            for(source in Sources.preferred.filter{DiscoveryLanguage.sourceAllowed(it,language)}){
                val prefix=key+":"+source.name
                if(prefs.getBoolean(prefix+":done",false)){
                    if(System.currentTimeMillis()-prefs.getLong(prefix+":finished",0L)<TimeUnit.HOURS.toMillis(24))continue
                    prefs.edit().remove(prefix+":done").remove(prefix+":next").remove(prefix+":pages").commit()
                }
                if(System.currentTimeMillis()<prefs.getLong(prefix+":retry",0L))continue
                var cursor=prefs.getString(prefix+":next",null)
                var pages=prefs.getInt(prefix+":pages",0)
                for(round in 0 until 3){
                    if(prefs.getBoolean(prefix+":done",false))break
                    val page=wrapper.discoveryPage(source,query,cursor)
                    when(page.status){
                        Status.OK,Status.EMPTY->{
                            store.save(page.copy(status=Status.OK))
                            changed=changed||page.works.isNotEmpty()
                            val next=page.next
                            pages++
                            val end=next==null||next==cursor||pages>=18
                            prefs.edit().putString(prefix+":next",next)
                                .putBoolean(prefix+":done",end).putInt(prefix+":pages",pages)
                                .apply{if(end)putLong(prefix+":finished",System.currentTimeMillis())}.commit()
                            cursor=next
                        }
                        Status.BLOCKED->{
                            prefs.edit().putLong(prefix+":retry",System.currentTimeMillis()+TimeUnit.HOURS.toMillis(6)).commit()
                            break
                        }
                        Status.ERROR->{failed=true;break}
                    }
                    delay(1000)
                }
                if(!prefs.getBoolean(prefix+":done",false)&&System.currentTimeMillis()>=prefs.getLong(prefix+":retry",0L))remaining=true
                delay(650)
            }
            if((remaining&&runAttemptCount<5)||(failed&&runAttemptCount<2))Result.retry() else Result.success()
        }finally{
            store.close()
            if(changed)CatalogSyncWorker.notifyCatalogChanged()
        }
    }
    companion object{
        private fun key(query:String,language:String)=MessageDigest.getInstance("SHA-256")
            .digest((language+"|"+CatalogPolicy.titleKey(query)).toByteArray()).joinToString(""){"%02x".format(it)}
        fun enqueue(context:Context,query:String,language:String){
            val q=query.trim().take(180)
            if(CatalogPolicy.titleKey(q).length<3)return
            val request=OneTimeWorkRequestBuilder<BackgroundTitleSearch>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setInputData(workDataOf("query" to q,"language" to language))
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL,30,TimeUnit.MINUTES).build()
            WorkManager.getInstance(context).enqueueUniqueWork("title-search-"+key(q,language),ExistingWorkPolicy.KEEP,request)
        }
    }
}
