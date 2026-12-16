package com.osorio.freemanga

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import org.json.JSONObject
import java.io.IOException

internal object MangaDexSupport {
    private const val checked = "publisher:checked"
    private const val viz = "publisher:viz"
    private const val kmanga = "publisher:kmanga"
    private const val externalOnly = "publisher:external-only"
    private const val officialLink = "publisher:official-link"
    private const val adult = "publisher:adult"
    private const val version = 3
    private const val verifiedExternalOnly = 2
    const val externalReaderReason = "Esta edición solo está disponible en un lector externo."
    val uuid = Regex("[a-fA-F0-9]{8}(?:-[a-fA-F0-9]{4}){3}-[a-fA-F0-9]{12}")

    fun workId(work: Work): String? =
        work.url.toHttpUrlOrNull()?.takeIf { Sources.match(work.url)?.name == "MangaDex" }
            ?.pathSegments?.takeIf { it.firstOrNull() in listOf("title", "manga") }
            ?.getOrNull(1)?.takeIf(uuid::matches)

    fun hidden(work: Work): Boolean =
        work.source == "MangaDex" &&
            (work.ranks[viz] == 1 || work.ranks[kmanga] == 1 || work.ranks[externalOnly] == verifiedExternalOnly)

    fun needsCheck(work: Work): Boolean =
        work.source == "MangaDex" && (work.ranks[checked] ?: 0) < version

    fun flags(attrs: JSONObject): Map<String, Int> = buildMap {
        put(checked, version)
        if (attrs.optString("contentRating") in setOf("erotica", "pornographic")) put(adult, 1)
        val host = attrs.optJSONObject("links")?.optString("engtl")?.toHttpUrlOrNull()?.host.orEmpty()
        if (host.isNotEmpty() && host != "mangadex.org") put(officialLink, 1)
        if (host == "viz.com" || host.endsWith(".viz.com") ||
            host == "shonenjump.com" || host.endsWith(".shonenjump.com")) put(viz, 1)
        if (host == "kmanga.kodansha.com" || host.endsWith(".kmanga.kodansha.com")) put(kmanga, 1)
    }

    fun mergeFlags(incoming: Map<String, Int>, merged: Map<String, Int>): Map<String, Int> =
        if ((incoming[checked] ?: 0) < version) merged
        else (merged - viz - kmanga - officialLink - adult) + incoming.filterKeys { it in setOf(viz, kmanga, officialLink, adult) }
    fun officialReference(value: String): String? {
        val url = value.toHttpUrlOrNull()?.takeIf { it.isHttps && it.username.isEmpty() && it.password.isEmpty() } ?: return null
        if (url.host.removePrefix("www.") != "comic-walker.com" || !url.encodedPath.startsWith("/detail/")) return null
        return "official-url:" + url.newBuilder().query(null).fragment(null).build()
    }
    fun officialReader(work: Work): String? = work.references.firstNotNullOfOrNull { ref ->
        if (!ref.startsWith("official-url:")) null
        else officialReference(ref.removePrefix("official-url:"))?.removePrefix("official-url:")
    }

    fun hasExternalPublication(work: Work) = work.ranks[officialLink] == 1
    fun externalOnly(work: Work): Work = work.copy(ranks = work.ranks + (externalOnly to verifiedExternalOnly))
    fun nativeAvailable(work: Work): Work = work.copy(ranks = work.ranks + (externalOnly to 0))

    /** Route an actual published episode through an existing public reader adapter. */
    fun externalChapter(url: String, title: String, number: String?, volume: String?, language: String?): ChapterLink? {
        val parsed = url.toHttpUrlOrNull() ?: return null
        val source = Sources.match(url) ?: return null
        val supported = when (source.name) {
            "WEBTOON" -> parsed.encodedPath.endsWith("/viewer") && EpisodeIndex.workId(url) != null &&
                parsed.queryParameter("episode_no")?.toIntOrNull()?.let { it > 0 } == true
            "ZonaTMO" -> parsed.encodedPath.matches(Regex("/view_uploads/[0-9]+/?")) ||
                (parsed.pathSegments.firstOrNull() == "viewer" && parsed.pathSegments.any { it.length > 6 })
            else -> false
        }
        if (!supported) return null
        val cleanUrl = parsed.newBuilder().fragment(null).build().toString()
        return ChapterLink(CatalogPolicy.canonical(cleanUrl), title, number, volume, language, cleanUrl, source.name)
    }

    fun delivery(url: HttpUrl): Boolean =
        url.isHttps && url.port == 443 && url.username.isEmpty() && url.password.isEmpty() &&
            (url.host == "mangadex.org" || url.host.endsWith(".mangadex.org") ||
                url.host.endsWith(".mangadex.network"))

    fun imageClient() = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .addInterceptor { chain ->
            var request = chain.request()
            val seen = mutableSetOf<HttpUrl>()
            repeat(5) { hop ->
                if (!delivery(request.url) || !seen.add(request.url)) throw IOException("Invalid MangaDex image redirect")
                val response = chain.proceed(request)
                if (response.code !in setOf(301, 302, 303, 307, 308)) return@addInterceptor response
                val target = response.header("Location")?.let(request.url::resolve)
                response.close()
                if (target == null || hop == 4) throw IOException("MangaDex image redirect limit")
                request = request.newBuilder().url(target).build()
            }
            throw IOException("MangaDex image redirect limit")
        }.build()
}
