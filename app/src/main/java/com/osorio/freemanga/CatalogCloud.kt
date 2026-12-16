package com.osorio.freemanga

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Read-only public metadata snapshots. No credentials, user data, chapters or image bytes. */
internal class CatalogCloud(private val context:Context,private val store:CatalogStore){
    private val client=OkHttpClient.Builder().callTimeout(15,TimeUnit.SECONDS)
        .followRedirects(false).followSslRedirects(false).build()
    private val prefs=context.getSharedPreferences("catalog-cloud-rotating-v2",0)
    private fun import(source:Source,body:String):Boolean {
        val data=JSONObject(body)
        if(data.optInt("schema")!=1||data.optString("source")!=source.name)return false
        val rows=data.getJSONArray("works")
        if(rows.length()>30000)return false
        val works=(0 until rows.length()).mapNotNull { i->
            runCatching{CatalogStore.decodeWork(rows.getJSONObject(i))}.getOrNull()?.takeIf{
                CatalogStore.valid(it)&&it.source==source.name&&it.title.isNotBlank()&&!MangaDexSupport.hidden(it)
            }?.copy(verified=false)
        }
        if(works.isEmpty())return false
        return store.replaceFeed(source,works)
    }
    fun regionalSeed(): List<Work> = runCatching {
        context.assets.open("regional-catalog.json").bufferedReader().use { reader ->
            org.json.JSONArray(reader.readText()).objects().mapNotNull { row ->
                runCatching { CatalogStore.decodeWork(row) }.getOrNull()?.takeIf(CatalogStore::valid)
            }
        }
    }.getOrDefault(emptyList())

    fun seedBundled() {
        @Suppress("DEPRECATION")
        val info=context.packageManager.getPackageInfo(context.packageName,0)
        @Suppress("DEPRECATION")
        val build=if(android.os.Build.VERSION.SDK_INT>=28)info.longVersionCode else info.versionCode.toLong()
        if(prefs.getLong("seeded-build",0)==build)return
        Sources.snapshotSources.forEach{source->
            val i=Sources.snapshotId(source)
            if(store.hasFeed(source))return@forEach
            runCatching{
                context.assets.open("catalog-seed/$i.json").bufferedReader().use{import(source,it.readText())}
            }
        }
        prefs.edit().putLong("seeded-build",build).apply()
    }
    suspend fun sync():Set<String> = withContext(Dispatchers.IO){
        val synced=mutableSetOf<String>()
        Sources.snapshotSources.forEach{source->
            val i=Sources.snapshotId(source)
            try{
                val request=Request.Builder().url("$ENDPOINT?source=$i").apply{
                    prefs.getString("etag:$i",null)?.let{header("If-None-Match",it)}
                }.build()
                client.newCall(request).execute().use{response->
                    if(response.code==304){synced.add(source.name);return@use}
                    if(!response.isSuccessful)return@use
                    val limit=8L*1024*1024
                    val body=response.body?:return@use
                    if(body.contentLength()>limit)return@use
                    val raw=response.peekBody(limit+1).bytes()
                    if(raw.size>limit)return@use
                    if(import(source,raw.toString(Charsets.UTF_8))){
                        synced.add(source.name)
                        prefs.edit().putString("etag:$i",response.header("ETag")).apply()
                    }
                }
            }catch(e:CancellationException){throw e}catch(_:Exception){}
        }
        synced
    }
    companion object{
        const val ENDPOINT="https://vclpxaaxlmaienligjsb.supabase.co/functions/v1/freemanga-catalog"
    }
}
