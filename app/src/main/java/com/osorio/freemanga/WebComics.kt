package com.osorio.freemanga

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.Collections

/** A page collection is either a strip of published images or an archive of individual reader documents. */
internal object WebComics {
    private val number = Regex("""(?i)(?:chapter|cap[ií]tulo|chapitre|episode|episodio|ch\.?)\s*[-:#.]?\s*(\d+(?:[.,]\d+)?)\b""")
    private val seriesSuffix = Regex("""(?i)\s*[-|–:]\s*(archive|chapters?|webcomic|manga|comic|capítulos)\s*$""")
    private val limit = Semaphore(3)
    @Volatile var renderInline: (suspend (String) -> String?)? = null
    private fun <T> cache(max: Int) = Collections.synchronizedMap(object : LinkedHashMap<String,T>(16,.75f,true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String,T>?) = size > max
    })
    private data class Cached<T>(val time: Long, val data: T) {
        fun fresh() = System.nanoTime() - time < 180_000_000_000L
    }
    private val archives = cache<Cached<Map<String,List<String>>>>(16)
    private val images = cache<Cached<String>>(120)
    private val results = cache<Cached<List<Work>>>(32)
    private var directory: Cached<Document>? = null
    private fun pub(el: Element, attr: String) = el.absUrl(attr).takeIf(PublishedImages::validUrl)
    private fun gated(doc: Document) = doc.selectFirst("input[type=password], .chapter-locked, [data-paywall=true], [itemprop=isAccessibleForFree][content=false], .cf-turnstile, #challenge-form") != null

    private suspend fun document(url: String): Document? {
        if (!PublishedImages.validUrl(url)) return null
        val reply = fetchPublic(WebPublic.client, url, "text/html", 4_000_000, publicRedirects = true)
        if (reply.status != Status.OK) return null
        return Jsoup.parse(reply.body, reply.finalUrl ?: url).takeUnless(::gated)
    }

    private suspend fun rendered(doc: Document): Document? {
        if (doc.select("script:not([src])").none { it.data().isNotBlank() } || gated(doc)) return null
        return renderInline?.invoke(doc.outerHtml())?.let { Jsoup.parse(it, doc.location()) }?.takeUnless(::gated)
    }

    internal fun pageImages(doc: Document): List<String?> {
        if (gated(doc)) return emptyList()
        PublishedImages.uchuPages(doc.select("script"), null)?.let { return it.urls }
        val nodes = doc.select("#cc-comic, #comic img, .reading-content img, #readerarea img, .reader-area img, .chapter-pages img, [itemprop=comicPanel] img, img.wp-manga-chapter-img, #pages img, img.manga-page")
        return nodes.map { PublishedImages.imageUrl(it) }.takeIf { it.any { url -> url != null } }.orEmpty()
    }

    internal fun index(doc: Document, work: Work): Pair<List<ChapterLink>, Map<String,List<String>>> {
        if (gated(doc)) return emptyList<ChapterLink>() to emptyMap()
        val sections = doc.select(".cc-storyline-header a[href]")
        val pageLists = linkedMapOf<String,List<String>>()
        val chapters = mutableListOf<ChapterLink>()
        val lang = work.language ?: doc.selectFirst("html[lang]")?.attr("lang")?.takeIf(String::isNotBlank)
        fun add(label: String, url: String, pages: List<String> = emptyList()) {
            if (WebPublic.owner(url,work.source) == null || chapters.any { it.url == url }) return
            val n = number.find(label)?.groupValues?.get(1)?.takeUnless { label.contains("guest",true) }
            // Archive address survives process death, so single-page document groups can be rebuilt.
            val id = if (pages.isEmpty()) url else work.url + "\n" + url
            chapters += ChapterLink(id,label,n,null,lang,url,work.source,pages.size.takeIf { it > 0 })
            if (pages.isNotEmpty()) pageLists[url] = pages
        }
        if (sections.isNotEmpty()) {
            val origin = doc.location().toHttpUrlOrNull() ?: return emptyList<ChapterLink>() to emptyMap()
            val choices = doc.select("select[name=comic] option[value]").mapNotNull {
                val value = it.attr("value").trim()
                if (value.isEmpty()) null else origin.resolve(if (value.startsWith("comic/")) "/$value" else value)
                    ?.toString()?.takeIf { u -> WebPublic.owner(u, work.source) != null }
            }
            val positions = choices.withIndex().associate { it.value to it.index }
            sections.forEachIndexed { i, el ->
                val first = pub(el,"href") ?: return@forEachIndexed
                val start = positions[first]
                val next = sections.getOrNull(i+1)?.let { positions[it.absUrl("href")] }
                val explicit = el.closest(".cc-storyline-contain")?.select(".cc-pagerow a[href]").orEmpty()
                    .mapNotNull { pub(it,"href") }.filter { WebPublic.owner(it,work.source) != null }
                val pages = explicit.ifEmpty {
                    if (start != null && (next != null || i == sections.lastIndex) && start < (next ?: choices.size))
                        choices.subList(start,next ?: choices.size) else emptyList()
                }
                if (pages.isNotEmpty()) add(el.text(),first,pages)
            }
        } else {
            for (el in doc.select("a[href]")) {
                val label = el.text().trim().ifBlank { el.attr("title") }
                if (label.length !in 2..180 || !number.containsMatchIn(label) ||
                    el.closest("nav, aside, footer, .related, .recommended") != null) continue
                val url = pub(el,"href") ?: continue
                if (url.substringBefore('#') == doc.location().substringBefore('#')) continue
                add(label,url)
            }
        }
        return ChapterOrder.sorted(chapters) to pageLists
    }

    private fun title(doc: Document): String? = sequenceOf(
        doc.selectFirst("h1.entry-title, .post-title h1, [itemprop=name].series-title")?.text(),
        doc.selectFirst("meta[property=og:site_name]")?.attr("content")?.takeIf { doc.selectFirst(".cc-storyline-header") != null },
        doc.selectFirst("meta[property=og:title]")?.attr("content"),doc.title(),doc.selectFirst("h1")?.text()
    ).filterNotNull().map { it.replace(seriesSuffix,"").trim() }.firstOrNull { PublishedTitle.valid(it) && it.lowercase() !in setOf("archive","chapters","home") }

    internal suspend fun inspect(work: Work): WorkInspection {
        val doc = document(work.url) ?: return WorkInspection(work,ChapterResult(emptyList(),Status.ERROR,false))
        var (chapters, pageLists) = index(doc,work)
        if (chapters.isEmpty()) rendered(doc)?.let { val parsed = index(it,work); chapters = parsed.first; pageLists = parsed.second }
        if (pageLists.isNotEmpty()) archives[work.url] = Cached(System.nanoTime(),pageLists)
        return WorkInspection(work,ChapterResult(chapters,if (chapters.isEmpty()) Status.EMPTY else Status.OK,false))
    }

    suspend fun chapter(link: ChapterLink): ReaderResult {
        if (WebPublic.owner(link.url,link.source) == null) return ReaderResult(reason="Enlace no disponible.")
        if ('\n' in link.id) {
            val archive = link.id.substringBefore('\n')
            if (WebPublic.owner(archive,link.source) == null) return ReaderResult(reason="Índice no disponible.")
            val pages = archives[archive]?.takeIf { it.fresh() }?.data?.get(link.url) ?: run {
                inspect(Work(link.title,archive,link.source,language=link.language))
                archives[archive]?.takeIf { it.fresh() }?.data?.get(link.url)
            }
            if (!pages.isNullOrEmpty()) return ReaderResult(ReadableChapter(pages,link.source,link.url,pageDocuments=true),status=Status.OK)
            return ReaderResult(reason="No se pudo recuperar el índice de páginas.")
        }
        val doc = document(link.url) ?: return ReaderResult(reason="El sitio no entregó el capítulo.")
        val pages = pageImages(doc).ifEmpty { rendered(doc)?.let(::pageImages).orEmpty() }
        return if (pages.isEmpty()) ReaderResult(reason="El sitio no publicó imágenes de lectura compatibles.")
            else ReaderResult(ReadableChapter(pages,link.source,doc.location()),status=Status.OK)
    }

    suspend fun pageImage(url: String): String? = withContext(Dispatchers.IO) {
        images[url]?.takeIf { it.fresh() }?.let { return@withContext it.data }
        val doc = document(url) ?: return@withContext null
        pageImages(doc).ifEmpty { rendered(doc)?.let(::pageImages).orEmpty() }.singleOrNull()?.also {
            images[url] = Cached(System.nanoTime(),it)
        }
    }

    private data class Candidate(val url: String, val name: String? = null, val artists: List<String> = emptyList(),
        val tags: List<String> = emptyList(), val cover: String? = null)

    private suspend fun fromDirectory(query: String, genre: Boolean): List<Candidate> {
        val doc = synchronized(this) { directory?.takeIf { it.fresh() }?.data } ?: document("https://hiveworkscomics.com/")?.also {
            synchronized(this) { directory = Cached(System.nanoTime(),it) }
        } ?: return emptyList()
        val words = GenreTags.searchAliases(query).map(CatalogPolicy::searchKey)
        return doc.select(".comicblock").mapNotNull { el ->
            val link = el.selectFirst("a.comiclink") ?: return@mapNotNull null
            val name = link.selectFirst("h1")?.text() ?: return@mapNotNull null
            val desc = CatalogPolicy.searchKey(link.select(".description").text())
            val tags = mutableListOf<String>()
            if (el.select(".comicrating").text().contains("mature",true)) tags += "Adult"
            if (genre && words.any { it.length >= 3 && Regex("\\b"+Regex.escape(it)+"\\b").containsMatchIn(desc) }) tags += query
            if (if (genre) query !in tags else CatalogPolicy.titleScore(CatalogPolicy.titleKey(name),CatalogPolicy.titleKey(query)) == 0) return@mapNotNull null
            Candidate(pub(link,"href")?.substringBefore('?') ?: return@mapNotNull null,name,
                link.select("h2").text().removePrefix("by ").split(",").map(String::trim).filter(String::isNotBlank),tags,
                el.selectFirst(".comicimage img")?.let(PublishedImages::imageUrl))
        }
    }

    private suspend fun fromSearch(query: String): List<Candidate> {
        val url = "https://html.duckduckgo.com/html/".toHttpUrlOrNull()!!.newBuilder()
            .addQueryParameter("q","$query manga comic chapters archive").build()
        val doc = document(url.toString()) ?: return emptyList()
        return doc.select("a.result__a[href]").mapNotNull { el ->
            val link = pub(el,"href")?.toHttpUrlOrNull() ?: return@mapNotNull null
            val target = if (link.host.endsWith("duckduckgo.com")) link.queryParameter("uddg") else link.toString()
            target?.takeIf { WebPublic.source(it) != null }?.let { Candidate(it) }
        }
    }

    private suspend fun probe(candidate: Candidate, query: String, genre: Boolean): Work? {
        val landing = document(candidate.url) ?: return null
        if (WebPublic.source(landing.location()) == null) return null
        val archive = landing.select("a[href]").firstOrNull { it.text().trim().lowercase() in
            setOf("archive","archives","chapter list","lista de capítulos","chapters","capítulos","archivo") &&
            Sources.host(it.absUrl("href")) == Sources.host(landing.location()) && it.absUrl("href") != landing.location() }
        suspend fun check(doc: Document): Work? {
            val source = WebPublic.source(doc.location()) ?: return null
            val name = candidate.name ?: title(doc) ?: return null
            val tags = candidate.tags + doc.select("[rel=tag], .genres a, .genres-content a").eachText()
            if (genre && tags.none { GenreTags.key(it) == GenreTags.key(query) }) return null
            val artists = candidate.artists + doc.select("[itemprop=author], .author-content a, .artist-content a").eachText()
            val work = Work(name,doc.location(),source.name,candidate.cover ?: doc.selectFirst("meta[property=og:image]")?.let { pub(it,"content") },
                doc.select("html").attr("lang").ifBlank { if (candidate.name != null) "en" else "" }.takeIf(String::isNotBlank),
                genres=tags.distinct(),artists=artists.distinct())
            if (!genre && !CatalogPolicy.titleMatches(work,query)) return null
            val (rows,groups) = index(doc,work)
            if (rows.isEmpty()) return null
            if (groups.isNotEmpty()) archives[work.url] = Cached(System.nanoTime(),groups)
            return work
        }
        val doc = archive?.let { document(it.absUrl("href")) }
        return doc?.let { check(it) } ?: check(landing) ?: rendered(doc ?: landing)?.let { check(it) }
    }

    suspend fun search(query: String, genre: Boolean): List<Work> = withContext(Dispatchers.IO) {
        val key = "$genre|${CatalogPolicy.titleKey(query)}"
        if (query.trim().length < 2) return@withContext emptyList()
        results[key]?.takeIf { it.fresh() }?.let { return@withContext it.data }
        val internet = async { fromSearch(query) }
        val candidates = (fromDirectory(query,genre).take(6) + internet.await().take(9)).distinctBy { CatalogPolicy.canonical(it.url) }
        val found = candidates.map { candidate -> async {
            limit.withPermit { withTimeoutOrNull(12_000) { probe(candidate,query,genre) } }
        } }.awaitAll().filterNotNull().distinctBy { CatalogPolicy.canonical(it.url) }
        if (found.isNotEmpty()) results[key] = Cached(System.nanoTime(),found)
        found
    }
}
