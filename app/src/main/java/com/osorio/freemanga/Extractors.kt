package com.osorio.freemanga

import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONObject
import org.jsoup.Jsoup
import java.net.URI
import java.util.concurrent.TimeUnit

data class Source(val name: String, val root: String)
object Sources {
    val all = listOf(
        Source("KuManga", "https://www.kumanga.com/"),
        Source("Manga Oni", "https://manga-oni.com/"),
        Source("MangaVault", "https://mangavault.lat/"),
        Source("ManhwaWeb", "https://www.manhwaweb.com/"),
        Source("MangaDex", "https://mangadex.org/"),
        Source("Uchuujin Mangas", "https://uchuujinmangas.com/"),
        Source("MangaFire", "https://mangafire.to/"),
        Source("MANGA Plus", "https://mangaplus.shueisha.co.jp/"),
        Source("Vortex Scans", "https://vortexscans.org/"),
        Source("Comix", "https://comix.li/"),
        Source("TMO", "https://lectortmo.com/"),
        Source("WEBTOON", "https://www.webtoons.com/"),
        Source("MGeko", "https://www.mgeko.cc/"),
        Source("NovelCool", "https://www.novelcool.com/")
    )
    fun host(url: String): String? = runCatching {
        val u = URI(url)
        if (u.scheme != "https" || u.userInfo != null || u.port !in listOf(-1, 443)) null
        else u.host?.lowercase()?.removePrefix("www.")
    }.getOrNull()
    fun match(url: String): Source? {
        val h = host(url) ?: return null
        return all.firstOrNull { host(it.root) == h }
    }
}
data class Work(val title: String, val url: String, val source: String, val cover: String? = null)
enum class Status { OK, EMPTY, BLOCKED, ERROR }
data class CatalogResult(val source: Source, val works: List<Work>, val status: Status)
interface CatalogExtractor {
    val source: Source
    suspend fun search(query: String): CatalogResult
}
class PublicHtmlExtractor(override val source: Source, private val client: OkHttpClient) : CatalogExtractor {
    override suspend fun search(query: String): CatalogResult = withContext(Dispatchers.IO) {
        try {
            client.newCall(Request.Builder().url(source.root).header("User-Agent", "FreeManga/0.1 (personal catalog experiment)").build()).execute().use { r ->
                if (r.code in listOf(401,403,429,503)) return@withContext CatalogResult(source, emptyList(), Status.BLOCKED)
                if (!r.isSuccessful) return@withContext CatalogResult(source, emptyList(), Status.ERROR)
                val body = r.body?.byteStream()?.use { it.readNBytes(2_000_000) } ?: byteArrayOf()
                val html = body.toString(Charsets.UTF_8)
                if (html.contains("cf-chl-", true) || html.contains("<title>Just a moment", true)) return@withContext CatalogResult(source, emptyList(), Status.BLOCKED)
                val rows = parse(html, source, query)
                CatalogResult(source, rows, if (rows.isEmpty()) Status.EMPTY else Status.OK)
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { CatalogResult(source, emptyList(), Status.ERROR) }
    }
    companion object {
        fun parse(html: String, source: Source, query: String): List<Work> {
            val doc = Jsoup.parse(html, source.root)
            val paths = Regex("/(manga|manhwa|manhua|series|title|comic|novel|book|webtoon|list|library)/[^/?#]+", RegexOption.IGNORE_CASE)
            return doc.select("a[href]").mapNotNull { a ->
                val url = a.absUrl("href")
                if (Sources.host(url) != Sources.host(source.root)) return@mapNotNull null
                val path = runCatching { URI(url).path }.getOrNull() ?: return@mapNotNull null
                if (!paths.containsMatchIn(path) || path.contains("/chapter", true) || path.contains("/reader", true) || path.contains("/lector", true) || path.contains("/leer/", true)) return@mapNotNull null
                val img = a.selectFirst("img")
                val name = a.attr("title").ifBlank { img?.attr("alt").orEmpty() }.ifBlank { a.text() }.trim()
                if (name.length !in 2..180 || !name.contains(query.trim(), true)) return@mapNotNull null
                val cover = img?.absUrl("src")?.takeIf { Sources.host(it) != null }
                Work(name, url.substringBefore('#'), source.name, cover)
            }.distinctBy { it.url }.take(40)
        }
    }
}
class MangaDexExtractor(private val client: OkHttpClient) : CatalogExtractor {
    override val source = Sources.all.first { it.name == "MangaDex" }
    override suspend fun search(query: String): CatalogResult = withContext(Dispatchers.IO) {
        try {
            val url = "https://api.mangadex.org/manga".toHttpUrl().newBuilder()
                .addQueryParameter("limit", "20").addQueryParameter("contentRating[]", "safe")
                .addQueryParameter("contentRating[]", "suggestive").addQueryParameter("includes[]", "cover_art")
                .apply { if (query.isNotBlank()) addQueryParameter("title", query.trim()) else addQueryParameter("order[updatedAt]", "desc") }.build()
            client.newCall(Request.Builder().url(url).header("User-Agent", "FreeManga/0.1").build()).execute().use { r ->
                if (!r.isSuccessful) return@withContext CatalogResult(source, emptyList(), if(r.code in listOf(401,403,429,503)) Status.BLOCKED else Status.ERROR)
                val data = JSONObject(r.body?.string().orEmpty()).getJSONArray("data")
                val rows = (0 until data.length()).mapNotNull { i ->
                    val row = data.getJSONObject(i); val id = row.getString("id")
                    val title = row.getJSONObject("attributes").getJSONObject("title")
                    val name = title.optString("es").ifBlank { title.optString("en") }.ifBlank { title.keys().asSequence().firstOrNull()?.let { title.optString(it) }.orEmpty() }
                    val cover = row.optJSONArray("relationships")?.let { a -> (0 until a.length()).map { a.getJSONObject(it) }.firstOrNull { it.optString("type") == "cover_art" }?.optJSONObject("attributes")?.optString("fileName") }
                    if (name.isBlank()) null else Work(name, "https://mangadex.org/title/$id", source.name, cover?.takeIf { it.isNotBlank() }?.let { "https://uploads.mangadex.org/covers/$id/$it.256.jpg" })
                }
                CatalogResult(source, rows, if(rows.isEmpty()) Status.EMPTY else Status.OK)
            }
        } catch(e: CancellationException) { throw e }
        catch(_: Exception) { CatalogResult(source, emptyList(), Status.ERROR) }
    }
}
class WrapperExtractor {
    private val client = OkHttpClient.Builder().callTimeout(12, TimeUnit.SECONDS).followRedirects(false).build()
    private val adapters = Sources.all.map { if (it.name == "MangaDex") MangaDexExtractor(client) else PublicHtmlExtractor(it, client) }
    private val limit = Semaphore(3)
    suspend fun search(query: String, onResult: (CatalogResult) -> Unit) = supervisorScope {
        adapters.map { adapter -> async { limit.withPermit { adapter.search(query) }.also(onResult) } }.awaitAll()
    }
    fun homepage(url: String): String? = Sources.match(url)?.root
}
