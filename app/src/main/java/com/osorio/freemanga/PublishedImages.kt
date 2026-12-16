package com.osorio.freemanga

import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.json.JSONObject
import org.json.JSONTokener

internal object PublishedImages {
    private val client = OkHttpClient.Builder().callTimeout(10, TimeUnit.SECONDS)
        .followRedirects(false).build()
    private val limit = Semaphore(3)
    private val covers = java.util.Collections.synchronizedMap(object : LinkedHashMap<String, String>(150, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > 150
    })

    suspend fun publishedCover(work: Work): String? {
        if (Sources.match(work.url)?.name != work.source) return null
        covers.get(work.url)?.let { return it }
        return limit.withPermit {
            val page = fetchPublic(client, work.url, "text/html",sameHostRedirects=true)
            if (page.status != Status.OK) return@withPermit null
            val doc = Jsoup.parse(page.body, page.finalUrl?:work.url)
            doc.selectFirst("meta[property=og:image], meta[name=twitter:image]")
                ?.absUrl("content")?.takeIf { Sources.host(it) != null }
                ?.also { covers.put(work.url, it) }
        }
    }

    fun validUrl(value: String): Boolean {
        val url = value.toHttpUrlOrNull() ?: return false
        return url.isHttps && url.port == 443 && url.username.isEmpty() &&
            url.password.isEmpty() && url.host.contains('.') && url.host.last().isLetter() &&
            !url.host.endsWith(".local") && !url.host.endsWith(".localhost") &&
            !url.host.endsWith(".internal") && !url.host.endsWith(".test") &&
            !url.host.endsWith(".invalid") && !url.encodedPath.contains("placeholder", true) &&
            !url.encodedPath.contains("no-cover", true)
    }

    fun imageUrl(element: Element): String? =
        listOf("data-url", "data-original", "data-lazy-src", "data-src", "src").asSequence()
            .map { element.absUrl(it).trim() }.firstOrNull(::validUrl)

    internal data class Manifest(
        val urls: List<String>, val rejected: Int, val expected: Int?, val reason: String?,
        val status: Status = Status.EMPTY
    )
    fun pages(html: String, chapter: ChapterLink): List<String> = manifest(html, chapter).urls

    private val uchuReaderCall = Regex("""(?:^|[;\s])ts_reader\.run\s*\(""")
    private val vaultPage = Regex("""(?i)(?:página|page) [1-9][0-9]*""")
    private val vaultMedia = Regex("""/manga/[a-fA-F0-9]+/ch-[^/]+/[^/]+""")

    internal fun mangaVaultRenderedPages(raw: String, expected: Int?): List<String>? = runCatching {
        val entries = org.json.JSONArray(raw)
        val count = entries.length()
        if (count !in 1..1000 || (expected != null && count != expected)) return null
        val pages = (0 until count).map { index ->
            val row = entries.getJSONArray(index)
            val alt = row.getString(0)
            if (!vaultPage.matches(alt) || alt.substringAfterLast(' ').toIntOrNull() != index + 1) return null
            val value = row.getString(1)
            val url = value.toHttpUrlOrNull() ?: return null
            if (!validUrl(value) || url.host != "media.mangavault.lat" || !vaultMedia.matches(url.encodedPath)) return null
            value
        }
        pages.takeIf { it.distinct().size == count }
    }.getOrNull()

    private fun uchuPages(scripts: List<Element>, expected: Int?): Manifest? {
        val payload = scripts.firstNotNullOfOrNull { script ->
            val data = script.data()
            val call = uchuReaderCall.find(data) ?: return@firstNotNullOfOrNull null
            runCatching { JSONTokener(data.substring(call.range.last + 1)).nextValue() as? JSONObject }.getOrNull()
        } ?: return null
        if (payload.optBoolean("protected") || payload.optString("unlock_token").let { it.isNotBlank() && it != "null" })
            return Manifest(emptyList(), 0, expected, "El capítulo tiene acceso restringido.", Status.BLOCKED)
        val sources = payload.optJSONArray("sources")?.objects().orEmpty()
        val preferred = payload.optString("defaultSource")
        val reader = sources.firstOrNull { it.optString("source") == preferred } ?: sources.firstOrNull()
        val images = reader?.optJSONArray("images") ?: return null
        if (images.length() == 0) return null
        if (images.length() > 1000) return Manifest(emptyList(), 0, expected, "Reader manifest exceeds supported size")
        val urls = (0 until images.length()).mapNotNull { i ->
            (images.opt(i) as? String)?.takeIf(::validUrl)
        }
        val count = expected ?: images.length()
        val rejected = images.length() - urls.size
        val reason = when {
            rejected > 0 -> "Reader contains unresolved page images"
            urls.size != count -> "Expected $count pages; found ${urls.size}"
            else -> null
        }
        return Manifest(urls, rejected, count, reason)
    }

    /** Parse page references published by the selected reader, preserving page order. */
    fun manifest(html: String, chapter: ChapterLink): Manifest {
        val doc = Jsoup.parse(html, chapter.url)
        if (chapter.source == "Uchuujin Mangas") {
            uchuPages(doc.select("script:not([src])"), chapter.expectedPages)?.let { return it }
        }
        val dynamicVault = chapter.source == "MangaVault" &&
            doc.select("astro-island[component-url]").any { it.attr("component-url").substringAfterLast('/').startsWith("ReaderViewer.") }
        doc.select("aside,nav,footer,script,iframe,[role=advertisement],.ads,.advertisement").remove()
        val selector = ContentProfiles.get(chapter.source)?.images.orEmpty()
        if (selector.isBlank()) return Manifest(emptyList(), 0, chapter.expectedPages, "Reader layout not supported")
        val elements = if (dynamicVault) {
            doc.select("astro-island[component-url] img[alt]").filter { image ->
                if (!vaultPage.matches(image.attr("alt"))) return@filter false
                val url = imageUrl(image)?.toHttpUrlOrNull() ?: return@filter false
                url.host == "media.mangavault.lat" && vaultMedia.matches(url.encodedPath)
            }
        } else doc.select(selector)
        val expected=chapter.expectedPages?:doc.selectFirst("[data-page-count], [data-total-pages]")?.let{
            it.attr("data-page-count").ifBlank{it.attr("data-total-pages")}.toIntOrNull()?.takeIf{n->n in 1..1000}
        }
        var rejected=0
        val found=mutableListOf<String>()
        for(element in elements){
            val value=listOf("data-url","data-original","data-lazy-src","data-src","src").asSequence()
                .map{element.absUrl(it).trim()}.firstOrNull{
                    validUrl(it)&&!it.toHttpUrlOrNull()!!.encodedPath.substringAfterLast('/').matches(
                        Regex("(?i)(?:blank|spacer|loading|transparent|pixel|placeholder|no-image)(?:[-_][^.]*)?\\.[a-z0-9]+"))
                }
            if(value==null)rejected++ else found.add(value)
        }
        val reason=when{
            found.isEmpty() && dynamicVault -> "MangaVault carga estas páginas en su visor web."
            found.isEmpty() && chapter.source=="KuManga" -> "KuManga: el lector respondió, pero no publicó páginas reconocibles en el HTML inicial. Abre la fuente original para comprobar la disponibilidad."
            found.isEmpty() && chapter.source=="Manga Oni" && doc.selectFirst("#lector #slider img:not([src])")!=null -> "El visor interactivo aún no publica las páginas en el HTML inicial."
            found.isEmpty()->"No published reader pages"
            rejected>0->"Reader contains unresolved page images"
            expected!=null&&found.size!=expected->"Expected $expected pages; found "+found.size
            expected==null&&found.size==1->"Single image without published page count; chapter completeness unknown"
            found.size>1000->"Reader manifest exceeds supported size"
            else->null
        }
        return Manifest(found,rejected,expected,reason)
    }
}
