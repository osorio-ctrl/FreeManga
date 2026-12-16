package com.osorio.freemanga

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject
import org.jsoup.nodes.Document

internal object WorkReferences {
    private val id = Regex("[A-Za-z0-9_-]{1,80}")
    private val namespaces = setOf("al", "ap", "kt", "mu", "mal", "nu")

    fun fromUrl(raw: String): String? {
        val url = raw.toHttpUrlOrNull()?.takeIf { it.isHttps && it.username.isEmpty() && it.password.isEmpty() } ?: return null
        val path = url.pathSegments
        fun ref(name: String, value: String?) = value?.takeIf(id::matches)?.let { "$name:$it" }
        return when (url.host.removePrefix("www.")) {
            "mangadex.org" -> path.getOrNull(1)?.takeIf { path.first() in setOf("title", "manga") && MangaDexSupport.uuid.matches(it) }?.let { "md:$it" }
            "manga-one.com" -> if (path.first() == "manga") ref("manga-one", path.getOrNull(1)?.takeIf { it.all(Char::isDigit) }) else null
            "myanimelist.net" -> if (path.first() == "manga") ref("mal", path.getOrNull(1)) else null
            "anilist.co" -> if (path.first() == "manga") ref("al", path.getOrNull(1)) else null
            "mangaupdates.com" -> if (path.first() == "series") ref("mu", path.getOrNull(1)) else null
            "webtoons.com" -> if (url.encodedPath.endsWith("/list")) ref("wt", EpisodeIndex.workId(raw)) else null
            "zonatmo.org" -> if (path.getOrNull(0) == "library" && path.getOrNull(1) in setOf("manga", "manhwa", "manhua")) ref("tmo", path.getOrNull(2)) else null
            else -> null
        }
    }

    internal fun webtoonSeries(url: String): String? {
        val webtoon = url.toHttpUrlOrNull()?.takeIf { Sources.match(url)?.name == "WEBTOON" } ?: return null
        val path = webtoon.pathSegments
        val valid = (path.size == 4 && path.last() == "list") || (path.size == 5 && path.last() == "viewer")
        if (!valid || path[1] in setOf("canvas", "challenge") || EpisodeIndex.workId(url) == null) return null
        return path[2].takeIf(id::matches)?.let { "wt-original:$it" }
    }

    fun of(work: Work) = (work.references + listOfNotNull(fromUrl(work.url), webtoonSeries(work.url))).toSet()

    fun fromDex(links: JSONObject?): List<String> = links?.keys()?.asSequence()?.mapNotNull { key ->
        val value = links.optString(key)
        if (key in namespaces && id.matches(value)) "$key:$value" else fromUrl(value)
    }?.distinct()?.toList().orEmpty()

    fun fromDocument(doc: Document): List<String> = doc.select("[itemprop=sameAs], a[rel=external]")
        .mapNotNull { fromUrl(it.absUrl("href").ifBlank { it.absUrl("content") }) }.distinct()

    fun aliases(doc: Document): List<String> = doc.select(
        "[itemprop=alternateName],meta[name=alternateTitle],.alternative-title,.alternate-title,.manga-alternative,.zt-hd__alternative,.zt-hd__alt-title,.post-content .alternative"
    ).flatMap { it.attr("content").ifBlank { it.text() }.split(Regex("[;|\\n]+")) }
        .map(String::trim).filter(PublishedTitle::valid).distinctBy(CatalogPolicy::titleKey).take(40)
}
