package com.osorio.freemanga

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class ReadableChapter(val pages:List<String>,val credit:String,val referer:String?=null)
data class ReaderResult(val chapter:ReadableChapter?=null,val reason:String?=null,val status:Status=Status.ERROR)

/** Native extraction wins whenever usable data exists, even for a partial index. */
internal object ReaderFallbackPolicy{
    fun needsIndex(index:ChapterResult?)=index!=null&&index.status!=Status.BLOCKED&&
        index.chapters.isEmpty()&&index.externalChapters.isEmpty()
    fun needsPages(result:ReaderResult?)=result!=null&&result.status!=Status.BLOCKED&&
        result.chapter?.pages.isNullOrEmpty()
}

/** Use the provider's documented public reading API only. Never infer page URLs or access paid chapters. */
class ChapterReader internal constructor(private val client:OkHttpClient) {
    constructor():this(OkHttpClient.Builder().callTimeout(20,TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).build())
    private fun json(url:String):JSONObject=client.newCall(Request.Builder().url(url)
        .header("User-Agent","FreeManga/0.1 (Android public reader)").header("Accept","application/json").build()).execute().use{r->
        if(!r.isSuccessful)throw ReaderHttpException(r.code)
        JSONObject(r.peekBody(2_000_000L).string())
    }
    private class ReaderHttpException(val code:Int):Exception("HTTP "+code)
    internal suspend fun loadCached(chapter: ChapterLink, force:Boolean=false): ReaderResult {
        val key = chapter.url
        val now = TimeUnit.NANOSECONDS.toMillis(System.nanoTime())
        synchronized(manifests) {
            manifests[key]?.takeIf { !force && now - it.first < 180_000L }?.let { return it.second }
        }
        val result = load(chapter)
        if (!result.chapter?.pages.isNullOrEmpty()) synchronized(manifests) { manifests[key] = TimeUnit.NANOSECONDS.toMillis(System.nanoTime()) to result }
        return result
    }

    companion object {
        private val manifests = object : LinkedHashMap<String, Pair<Long, ReaderResult>>(64, .75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, ReaderResult>>?) = size > 64
        }
    }

    suspend fun load(chapter:ChapterLink):ReaderResult=withContext(Dispatchers.IO){
        if(Sources.match(chapter.url)?.name!=chapter.source)
            return@withContext ReaderResult(reason="El enlace no pertenece a esta fuente.")
        if (chapter.source != "MangaDex") {
            val response = fetchPublic(client, chapter.url, "text/html", 8_000_000L,sameHostRedirects=true)
            if (response.status != Status.OK) return@withContext ReaderResult(reason =
                if (response.status == Status.BLOCKED) "La fuente restringe este episodio. "+response.reason.orEmpty()
                else chapter.source+": "+(response.reason?:"No se pudo cargar el episodio."),status=response.status)
            val manifest=PublishedImages.manifest(response.body,chapter.copy(url=response.finalUrl?:chapter.url))
            return@withContext if(manifest.reason!=null)
                ReaderResult(reason=chapter.source+": "+manifest.reason,status=manifest.status)
            else ReaderResult(ReadableChapter(manifest.urls,chapter.source,response.finalUrl?:chapter.url),status=Status.OK)
        }
        val id=chapter.id
        if(!id.matches(Regex("[a-fA-F0-9]{8}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{12}")))
            return@withContext ReaderResult(reason="Identificador de capítulo inválido.")
        try{
            val metadata=json("https://api.mangadex.org/chapter/$id?includes%5B%5D=scanlation_group").getJSONObject("data")
            val attrs=metadata.getJSONObject("attributes")
            if(!attrs.isNull("externalUrl")&&attrs.optString("externalUrl").isNotBlank())
                return@withContext ReaderResult(reason="El capítulo pertenece a un lector externo.",status=Status.BLOCKED)
            if(attrs.optInt("pages",0)<=0)return@withContext ReaderResult(reason="No hay páginas disponibles.")
            val relationships=metadata.optJSONArray("relationships")
            val groups=mutableListOf<String>()
            if(relationships!=null)for(i in 0 until relationships.length()){
                val r=relationships.getJSONObject(i)
                if(r.optString("type")=="scanlation_group"){
                    val name=r.optJSONObject("attributes")?.optString("name").orEmpty()
                    if(name.isNotBlank())groups.add(name) else groups.add("Grupo "+r.optString("id"))
                }
            }
            val data=json("https://api.mangadex.org/at-home/server/$id?forcePort443=true")
            val root=data.getString("baseUrl").toHttpUrlOrNull()?:error("Invalid server")
            // At-Home assigns HTTPS delivery nodes under mangadex.network as well as mangadex.org.
            val node = root.host.substringBefore(".mangadex.network")
            val isNetworkNode = root.host.endsWith(".mangadex.network") &&
                node.matches(Regex("[a-z0-9][a-z0-9-]{0,62}"))
            require(root.isHttps && root.port == 443 && root.username.isEmpty() && root.password.isEmpty() &&
                (root.host == "mangadex.org" || root.host.endsWith(".mangadex.org") || isNetworkNode)
            ) { "Servidor de lectura no compatible" }
            require(root.query==null&&root.fragment==null)
            val payload=data.getJSONObject("chapter")
            val hash=payload.getString("hash");require(hash.matches(Regex("[a-fA-F0-9]{16,128}")))
            val list=payload.getJSONArray("data")
            require(list.length() in 1..1000)
            require(list.length()==attrs.optInt("pages") && (chapter.expectedPages==null||chapter.expectedPages==list.length())){"Page count mismatch"}
            val pages=(0 until list.length()).map{i->
                val name=list.getString(i);require(name.matches(Regex("[A-Za-z0-9_.-]{1,255}"))&&name!="."&&name!="..")
                root.newBuilder().addPathSegment("data").addPathSegment(hash).addPathSegment(name).build().toString()
            }
            ReaderResult(ReadableChapter(pages,("MangaDex"+if(groups.isEmpty())"" else " · "+groups.joinToString(", "))),status=Status.OK)
        }catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(e:ReaderHttpException){ReaderResult(reason="MangaDex: HTTP "+e.code,status=CatalogPolicy.status(e.code))}
        catch(e:Exception){ReaderResult(reason="MangaDex: "+(e.message?.takeIf{it in setOf("Servidor de lectura no compatible","Page count mismatch")}?: "No se pudo validar el manifiesto de páginas."))}
    }
}
