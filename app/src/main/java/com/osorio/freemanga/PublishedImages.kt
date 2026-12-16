package com.osorio.freemanga

import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.Jsoup
import org.jsoup.nodes.Element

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
            val page = fetchPublic(client, work.url, "text/html")
            if (page.status != Status.OK) return@withPermit null
            val doc = Jsoup.parse(page.body, work.url)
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

    internal data class Manifest(val urls:List<String>,val rejected:Int,val expected:Int?,val reason:String?)
    fun pages(html:String,chapter:ChapterLink):List<String> = manifest(html,chapter).urls

    /** Parse only images explicitly published in the source reader, in DOM order.
     * Preserve real repeated panels; reject placeholders and incomplete manifests. */
    fun manifest(html:String,chapter:ChapterLink):Manifest{
        val doc=Jsoup.parse(html,chapter.url)
        doc.select("aside,nav,footer,script,iframe,[role=advertisement],.ads,.advertisement").remove()
        val selector=ContentProfiles.get(chapter.source)?.images.orEmpty()
        if(selector.isBlank())return Manifest(emptyList(),0,chapter.expectedPages,"Reader layout not supported")
        val elements=doc.select(selector)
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
