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
    private val prefs=context.getSharedPreferences("catalog-cloud-archive-v3",0)
    private fun parseSnapshot(source: Source, body: String): List<Work> {
        val data = JSONObject(body)
        if (data.optInt("schema") != 1 || data.optString("source") != source.name) return emptyList()
        val rows = data.getJSONArray("works")
        if (rows.length() > 30_000) return emptyList()
        return (0 until rows.length()).mapNotNull { i ->
            runCatching { CatalogStore.decodeWork(rows.getJSONObject(i)) }.getOrNull()?.takeIf {
                CatalogStore.valid(it) && it.source == source.name && it.title.isNotBlank()
            }?.copy(verified = false)
        }
    }

    private fun bundledSnapshot(source: Source): List<Work> =
        runCatching {
            context.assets.open("catalog-seed/${Sources.snapshotId(source)}.json").bufferedReader()
                .use { parseSnapshot(source, it.readText()) }
        }.getOrDefault(emptyList())

    /** Open the catalog even when the database is busy importing this same seed. */
    fun bundledFeed(language: String): List<Work> = Sources.primary
        .filter { DiscoveryLanguage.sourceAllowed(it, language) }
        .flatMap { source ->
            DiscoveryRanking.ordered(bundledSnapshot(source)
                .filter { DiscoveryLanguage.discoveryProject(it, language) != null }).take(100)
        }

    private fun import(source: Source, body: String): Boolean =
        saveSnapshot(source, parseSnapshot(source, body))

    private fun saveSnapshot(source: Source, works: List<Work>, seed: Boolean = false): Boolean {
        if (works.isEmpty()) return false
        // Keep the whole searchable archive, but rotate only the visible window.
        val previous=store.feedWorks().filter{it.source==source.name}
        val cycle=System.currentTimeMillis()/TimeUnit.HOURS.toMillis(2)
        // Build a reserve for every language, not just the first global window.
        val window=DiscoveryRanking.combine(listOf("es","en","pt").flatMap{lang->
            val pool=works.filter{DiscoveryLanguage.discoveryProject(it,lang)!=null}
            val priority=DiscoveryRanking.window(pool,emptyList(),cycle,limit=300,previous=previous)
            // The ranking rotation intentionally reserves some popular records. The
            // local preload can still retain enough of them to fill its language quota.
            val keys=priority.map(CatalogStore::workKey).toHashSet()
            priority+DiscoveryRanking.ordered(pool.filter{CatalogStore.workKey(it) !in keys}).take((300-priority.size).coerceAtLeast(0))
        })
        store.save(CatalogResult(source,works,Status.OK))
        if(seed&&store.hasFeed(source))return true
        return store.replaceFeed(source,window.ifEmpty{DiscoveryRanking.window(works,emptyList(),cycle,limit=300,previous=previous)})
    }
    fun seedBundled() {
        @Suppress("DEPRECATION")
        val info=context.packageManager.getPackageInfo(context.packageName,0)
        @Suppress("DEPRECATION")
        val build=if(android.os.Build.VERSION.SDK_INT>=28)info.longVersionCode else info.versionCode.toLong()
        if(prefs.getLong("seeded-build",0)==build)return
        Sources.preferred.forEach { source ->
            runCatching { saveSnapshot(source, bundledSnapshot(source), seed = true) }
        }
        prefs.edit().putLong("seeded-build",build).apply()
    }
    suspend fun sync():Set<String> = withContext(Dispatchers.IO){
        val synced=mutableSetOf<String>()
        Sources.preferred.forEach{source->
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
