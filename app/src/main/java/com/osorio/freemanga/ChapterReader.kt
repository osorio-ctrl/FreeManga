package com.osorio.freemanga

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class ReadableChapter(val pages:List<String?>,val credit:String,val referer:String?=null,
    val fallbackPages: List<String?> = emptyList(), val pageDocuments: Boolean = false)
data class ReaderResult(val chapter:ReadableChapter?=null,val reason:String?=null,val status:Status=Status.ERROR,
    val redirected: ChapterLink? = null)

/** Use the provider's documented public reading API only. Never infer page URLs or access paid chapters. */
class ChapterReader internal constructor(private val client:OkHttpClient) {
    constructor():this(OkHttpClient.Builder().callTimeout(20,TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).build())
    private suspend fun json(url: String): JSONObject {
        val fetch = fetchPublic(client, url, "application/json", sameHostRedirects = true)
        if (fetch.status != Status.OK) throw MangaDexResponseException(fetch)
        return JSONObject(fetch.body)
    }

    private class MangaDexResponseException(val fetch: Fetch) : Exception(fetch.reason)
    internal suspend fun loadCached(chapter: ChapterLink, force:Boolean=false): ReaderResult {
        val key = chapter.url
        val now = TimeUnit.NANOSECONDS.toMillis(System.nanoTime())
        synchronized(manifests) {
            manifests[key]?.takeIf { !force && now - it.first < 180_000L }?.let { return it.second }
        }
        val result = load(chapter)
        if (result.chapter != null) synchronized(manifests) {
            if (result.chapter.pages.any { it == null }) manifests.remove(key)
            else manifests[key] = now to result
        }
        return result
    }

    companion object {
        private val manifests = object : LinkedHashMap<String, Pair<Long, ReaderResult>>(64, .75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, ReaderResult>>?) = size > 64
        }
    }

    suspend fun load(chapter:ChapterLink):ReaderResult=withContext(Dispatchers.IO){
        if (chapter.source.startsWith("Web · ")) return@withContext WebComics.chapter(chapter)
        if(Sources.match(chapter.url)?.name!=chapter.source)
            return@withContext ReaderResult(reason="El enlace no pertenece a esta fuente.")
        if (chapter.source != "MangaDex") {
            val response = fetchPublic(client, chapter.url, "text/html", 8_000_000L,sameHostRedirects=true)
            if (response.status != Status.OK) return@withContext ReaderResult(reason =
                if (response.status == Status.BLOCKED) "La fuente restringe este episodio. "+response.reason.orEmpty()
                else chapter.source+": "+(response.reason?:"No se pudo cargar el episodio."),status=response.status)
            val manifest=PublishedImages.manifest(response.body,chapter.copy(url=response.finalUrl?:chapter.url))
            val referer = if (chapter.source in setOf("AnimeBbg", "Uchuujin Mangas", "MGeko", "Fliptru")) Sources.match(chapter.url)?.root
                else response.finalUrl ?: chapter.url
            return@withContext if (manifest.reason != null && manifest.indexedPages == null)
                ReaderResult(reason = chapter.source + ": " + manifest.reason, status = manifest.status)
            else ReaderResult(ReadableChapter(manifest.indexedPages ?: manifest.urls, chapter.source, referer,
                manifest.fallback), status = Status.OK)
        }
        val id=chapter.id
        if (!MangaDexSupport.uuid.matches(id))
            return@withContext ReaderResult(reason="Identificador de capítulo inválido.")
        try{
            val metadataUrl = "https://api.mangadex.org/chapter/$id?includes%5B%5D=scanlation_group"
            val manifestUrl = "https://api.mangadex.org/at-home/server/$id?forcePort443=true"
            val (metadata, publishedManifest) = coroutineScope {
                val metadataRequest = async { json(metadataUrl).getJSONObject("data") }
                val publicManifest = chapter.expectedPages?.takeIf { it > 0 }?.let {
                    async {
                        try { Result.success(json(manifestUrl)) }
                        catch (e: kotlinx.coroutines.CancellationException) { throw e }
                        catch (e: MangaDexResponseException) { Result.failure(e) }
                    }
                }
                metadataRequest.await() to publicManifest?.await()
            }
            val attrs=metadata.getJSONObject("attributes")
            val external = attrs.optString("externalUrl").takeUnless { attrs.isNull("externalUrl") || it.isBlank() }
            if (external != null) {
                val target = MangaDexSupport.externalChapter(external, chapter.title, chapter.number, chapter.volume, chapter.language)
                if (target != null) return@withContext load(target).copy(redirected = target)
                return@withContext ReaderResult(reason=MangaDexSupport.externalReaderReason,status=Status.BLOCKED)
            }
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
            val data = publishedManifest?.getOrThrow() ?: json(manifestUrl)
            val root=data.getString("baseUrl").toHttpUrlOrNull()?:error("Invalid server")
            require(MangaDexSupport.delivery(root) && root.query == null && root.fragment == null) {
                "Servidor de lectura no compatible"
            }
            val payload = data.getJSONObject("chapter")
            val hash = payload.getString("hash")
            require(hash.matches(Regex("[a-fA-F0-9]{16,128}")))
            // The current chapter metadata determines the count; an old index may
            // still refer to an earlier revision of the upload.
            val expected = attrs.optInt("pages")
            fun urls(key: String, mode: String): List<String> {
                val list = payload.optJSONArray(key) ?: return emptyList()
                if (list.length() !in 1..1000 || list.length() != expected) return emptyList()
                return List(list.length()) { i ->
                    val name = list.optString(i)
                    if (!name.matches(Regex("[A-Za-z0-9_.-]{1,255}")) || name in setOf(".", "..")) return emptyList()
                    root.newBuilder().addPathSegment(mode).addPathSegment(hash).addPathSegment(name).build().toString()
                }
            }
            val full = urls("data", "data")
            val saver = urls("dataSaver", "data-saver")
            val pages = full.ifEmpty { saver }
            require(pages.isNotEmpty()) { "Page count mismatch" }
            ReaderResult(ReadableChapter(pages, ("MangaDex" + if (groups.isEmpty()) "" else " · " + groups.joinToString(", ")),
                fallbackPages = if (full.isNotEmpty()) saver else emptyList()), status = Status.OK)
        }catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(e:MangaDexResponseException){ReaderResult(reason="MangaDex: "+e.fetch.reason.orEmpty(),status=e.fetch.status)}
        catch(e:Exception){ReaderResult(reason="MangaDex: "+(e.message?.takeIf{it in setOf("Servidor de lectura no compatible","Page count mismatch")}?: "No se pudo validar el manifiesto de páginas."))}
    }
}
