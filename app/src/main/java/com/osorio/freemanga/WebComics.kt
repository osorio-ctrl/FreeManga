package com.osorio.freemanga

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.Collections

/** A page collection is either a strip of published images or an archive of individual reader documents. */
internal object WebComics : WebComicExtractor(WebPublic.client)

internal open class WebComicExtractor(private val client: okhttp3.OkHttpClient) {
    private val volume = Regex("""(?i)\b(?:volume|volumen|vol\.?)\s*(\d+)""")
    private val number = Regex("""(?i)(?<![\p{L}\p{N}])(?:chapter|cap[ií]tulo|chapitre|[ée]pisode|epis[oó]dio|ch\.?)\s*[-:#.]?\s*(\d+(?:[.,]\d+)?)\b""")
    private val eastAsianNumber = Regex("""(?:第\s*)?(\d+(?:[.,]\d+)?)\s*[話话回章화회]""")
    private fun chapterNumber(label: String): String? {
        val normalized = java.text.Normalizer.normalize(label,java.text.Normalizer.Form.NFKC)
        return (number.find(normalized) ?: eastAsianNumber.find(normalized))?.groupValues?.get(1)
    }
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
        val reply = fetchPublic(client, url, "text/html", 4_000_000, publicRedirects = true)
        if (reply.status != Status.OK) return null
        return Jsoup.parse(reply.body, reply.finalUrl ?: url).takeUnless(::gated)
    }

    private suspend fun rendered(doc: Document): Document? {
        val renderer = renderInline ?: return null
        if (gated(doc)) return null
        val copy = doc.clone()
        val localScripts = copy.select("script[src]").mapNotNull { script ->
            val url = pub(script,"src") ?: return@mapNotNull null
            if (Sources.host(url) != Sources.host(doc.location())) return@mapNotNull null
            script to url.toHttpUrlOrNull()?.encodedPath.orEmpty()
        }.sortedByDescending { (_,path) -> listOf("reader","chapter","comic").any { path.contains(it,true) } }
            .take(4).map { it.first }
        coroutineScope {
            localScripts.map { script -> async {
                script to fetchPublic(client,script.absUrl("src"),"application/javascript",250_000,sameHostRedirects=true)
            } }.awaitAll().forEach { (script,reply) ->
                if (reply.status == Status.OK && !reply.body.trimStart().startsWith("<")) {
                    script.removeAttr("src").empty().appendChild(org.jsoup.nodes.DataNode(reply.body))
                }
            }
        }
        if (copy.select("script:not([src])").none { it.data().isNotBlank() }) return null
        return renderer(copy.outerHtml())?.let { Jsoup.parse(it, doc.location()) }?.takeUnless(::gated)
    }

    internal fun pageImages(doc: Document): List<String?> {
        if (gated(doc)) return emptyList()
        PublishedImages.uchuPages(doc.select("script"), null)?.let { return it.urls }
        val nodes = doc.select("img#cc-comic, #comic img, .reading-content img, #readerarea img, .reader-area img, .chapter-pages img, [itemprop=comicPanel] img, img.wp-manga-chapter-img, .webcomic-page img, #pages img, img.manga-page, .comic-page img, img.comic-page, img[data-page-number]")
        return nodes.map { PublishedImages.imageUrl(it) }.takeIf { it.any { url -> url != null } }.orEmpty()
    }

    internal fun index(doc: Document, work: Work): Pair<List<ChapterLink>, Map<String,List<String>>> {
        if (gated(doc)) return emptyList<ChapterLink>() to emptyMap()
        val sections = doc.select(".cc-storyline-header a[href]")
        val pageLists = linkedMapOf<String,List<String>>()
        val chapters = mutableListOf<ChapterLink>()
        val seen = hashSetOf<String>()
        val lang = work.language ?: doc.selectFirst("html[lang]")?.attr("lang")?.takeIf(String::isNotBlank)
        fun add(label: String, url: String, pages: List<String> = emptyList()) {
            if (WebPublic.owner(url,work.source) == null || !seen.add(url)) return
            val n = chapterNumber(label)?.takeUnless { label.contains("guest",true) }
            // Archive address survives process death, so single-page document groups can be rebuilt.
            val id = if (pages.isEmpty()) url else work.url + "\n" + url
            chapters += ChapterLink(id,label,n,volume.find(label)?.groupValues?.get(1),lang,url,work.source,pages.size.takeIf { it > 0 })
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
            // Bonus collections can be listed after chapter 20 but point back into chapter 9.
            // Only chronological starts delimit consecutive ranges in the publisher's page selector.
            val starts = sections.map { positions[it.absUrl("href")] }
            val ordered = mutableListOf<Int>()
            for (start in starts.filterNotNull()) {
                if (ordered.isEmpty() || start > ordered.last()) ordered.add(start)
            }
            val standalone = starts.filterNotNull().toSet() - ordered.toSet()
            sections.forEachIndexed { i, el ->
                val first = pub(el,"href") ?: return@forEachIndexed
                val start = starts[i]
                val explicit = el.closest(".cc-storyline-contain")?.select(".cc-pagerow a[href]").orEmpty()
                    .mapNotNull { pub(it,"href") }.filter { WebPublic.owner(it,work.source) != null }
                val pages = explicit.ifEmpty {
                    if (start == null || start in standalone) listOf(first)
                    else {
                        val end = ordered.firstOrNull { it > start } ?: choices.size
                        (start until end).filterNot(standalone::contains).map(choices::get)
                    }
                }
                if (pages.isNotEmpty()) add(el.text(),first,pages)
            }
        } else {
            for (el in doc.select("a[href]")) {
                val label = el.text().trim().ifBlank { el.attr("title") }
                if (label.length !in 2..180 || chapterNumber(label) == null ||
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
    ).filterNotNull().map { it.replace(seriesSuffix,"").trim() }.map { name ->
        val halves = name.split(" - ",limit=2); if (halves.size == 2 && halves.first().equals(halves.last(),true)) halves.first() else name
    }.firstOrNull { PublishedTitle.valid(it) && it.lowercase() !in setOf("archive","chapters","home") }

    internal suspend fun inspect(work: Work): WorkInspection {
        val doc = document(work.url) ?: return WorkInspection(work,ChapterResult(emptyList(),Status.ERROR,false))
        val chapters = linkedMapOf<String,ChapterLink>()
        val pageLists = linkedMapOf<String,List<String>>()
        val visited = mutableSetOf<String>()
        var current = doc
        var partial: String? = null
        while (visited.add(current.location())) {
            var parsed = index(current,work)
            if (parsed.first.isEmpty()) rendered(current)?.let { parsed = index(it,work) }
            parsed.first.forEach { chapters[it.url] = it }
            pageLists.putAll(parsed.second)
            val next = current.select(".pagination a[rel=next], .wp-pagenavi a.nextpostslink, a.next.page-numbers, link[rel=next]")
                .mapNotNull { pub(it,"href") }.firstOrNull { WebPublic.owner(it,work.source) != null } ?: break
            val nextDoc = if (next in visited || visited.size >= 20) null else document(next)
            if (nextDoc == null || nextDoc.location() in visited) { partial = "Chapter index continuation remains"; break }
            current = nextDoc
        }
        if (pageLists.isNotEmpty()) archives[work.url] = Cached(System.nanoTime(),pageLists)
        return WorkInspection(work,ChapterResult(ChapterOrder.sorted(chapters.values.toList()),
            if (chapters.isEmpty()) Status.EMPTY else Status.OK,false,partial))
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
        val home = synchronized(this) { directory?.takeIf { it.fresh() }?.data } ?: document("https://hiveworkscomics.com/")?.also {
            synchronized(this) { directory = Cached(System.nanoTime(),it) }
        } ?: return emptyList()
        val words = GenreTags.searchAliases(query).map(CatalogPolicy::titleKey)
        val shelf = home.select("a[href*=/home/genre/]").firstOrNull {
            GenreTags.key(it.text()) == GenreTags.key(query)
        }?.let { pub(it,"href") }
        val shelfPage = shelf?.let { document(it) }
        val doc = shelfPage ?: home
        return doc.select(".comicblock").mapNotNull { el ->
            val link = el.selectFirst("a.comiclink") ?: return@mapNotNull null
            val name = link.selectFirst("h1")?.text() ?: return@mapNotNull null
            val desc = CatalogPolicy.titleKey(link.select(".description").text())
            val tags = mutableListOf<String>()
            if (el.select(".comicrating").text().contains("mature",true)) tags += "Adult"
            tags += Regex("""[\p{L}]+""").findAll(desc).map { it.value }
                .filter(GenreTags::recognized).map(GenreTags::key).distinct().toList()
            val topic = shelfPage != null || words.any { word ->
                word.length >= 3 && (" " + desc + " ").contains(" " + word + " ")
            }
            if (topic) tags += query
            val titleMatch = CatalogPolicy.titleScore(CatalogPolicy.titleKey(name), CatalogPolicy.titleKey(query)) > 0
            if (!topic && (genre || !titleMatch)) return@mapNotNull null
            Candidate(pub(link,"href")?.substringBefore('?') ?: return@mapNotNull null,name,
                link.select("h2").text().removePrefix("by ").split(",").map(String::trim).filter(String::isNotBlank),tags,
                el.selectFirst(".comicimage img")?.let(PublishedImages::imageUrl))
        }
    }

    private enum class SearchEngine { BRAVE, DUCKDUCKGO, BING }

    private suspend fun fromSearch(query: String, engine: SearchEngine): List<Candidate> {
        if (engine == SearchEngine.BRAVE) {
            val url = "https://search.brave.com/search".toHttpUrlOrNull()!!.newBuilder()
                .addQueryParameter("q","\"$query\" webcomic").build()
            return document(url.toString())?.select(".snippet > a[href], a.result-header[href]")
                .orEmpty().mapNotNull { anchor ->
                    pub(anchor,"href")?.takeIf { WebPublic.source(it) != null }?.let { Candidate(it) }
                }.distinctBy { it.url }
        }
        if (engine == SearchEngine.DUCKDUCKGO) {
            val url = "https://html.duckduckgo.com/html/".toHttpUrlOrNull()!!.newBuilder()
                .addQueryParameter("q","$query manga comic chapters archive").build()
            val doc = document(url.toString())
            val found = doc?.select("a.result__a[href]").orEmpty().mapNotNull { el ->
                val link = pub(el,"href")?.toHttpUrlOrNull() ?: return@mapNotNull null
                val target = if (link.host.endsWith("duckduckgo.com")) link.queryParameter("uddg") else link.toString()
                target?.takeIf { WebPublic.source(it) != null }?.let { Candidate(it) }
            }
            return found
        }
        val rss = "https://www.bing.com/search".toHttpUrlOrNull()!!.newBuilder()
            .addQueryParameter("format","rss").addQueryParameter("q","$query manga comic chapters archive").build()
        val response = fetchPublic(client,rss.toString(),"application/rss+xml, application/xml",publicRedirects=true)
        if (response.status != Status.OK) return emptyList()
        return Jsoup.parse(response.body,rss.toString(),org.jsoup.parser.Parser.xmlParser())
            .select("item > link").map { it.text().trim() }.filter { WebPublic.source(it) != null }.map { Candidate(it) }
    }

    private suspend fun probe(candidate: Candidate, query: String, genre: Boolean, direct: Boolean = false,
        page: Document? = null): Work? {
        val landing = page ?: document(candidate.url) ?: return null
        if (WebPublic.source(landing.location()) == null) return null
        val archive = landing.select("a[href]").firstOrNull { it.text().trim().lowercase() in
            setOf("archive","archives","chapter list","lista de capítulos","chapters","capítulos","archivo","webcomics","all episodes") &&
            Sources.host(it.absUrl("href")) == Sources.host(landing.location()) && it.absUrl("href") != landing.location() }
        suspend fun check(doc: Document): Work? {
            val source = WebPublic.source(doc.location()) ?: return null
            val name = candidate.name ?: title(doc) ?: return null
            val tags = candidate.tags + listOf(landing,doc).distinct().flatMap {
                it.select("[rel=tag], [itemprop=genre], .genres a, .genres-content a").map { tag ->
                    tag.attr("content").ifBlank { tag.text() }
                }
            }
            val tagMatch = tags.any { GenreTags.key(it) == GenreTags.key(query) }
            if (genre && !tagMatch) return null
            val artists = candidate.artists + doc.select("[itemprop=author], .author-content a, .artist-content a").eachText()
            val work = Work(name,doc.location(),source.name,candidate.cover ?: doc.selectFirst("meta[property=og:image]")?.let { pub(it,"content") },
                doc.select("html").attr("lang").ifBlank { if (candidate.name != null) "en" else "" }.takeIf(String::isNotBlank),
                aliases=WorkReferences.aliases(doc), genres=tags.distinct(),artists=artists.distinct(),
                references=WorkReferences.fromDocument(doc) + if (direct) listOf("web-index:" + CatalogPolicy.canonical(candidate.url)) else emptyList())
            if (!direct && !tagMatch && !CatalogPolicy.titleMatches(work,query)) return null
            val (rows,groups) = index(doc,work)
            if (rows.isEmpty()) return null
            for (sample in rows.take(2)) {
                val docs = groups[sample.url]
                val readable = if (!docs.isNullOrEmpty()) pageImage(docs.first()) != null
                    else chapter(sample).chapter?.pages?.any { it != null } == true
                if (readable) {
                    if (groups.isNotEmpty()) archives[work.url] = Cached(System.nanoTime(),groups)
                    return work
                }
            }
            return null
        }
        val doc = archive?.let { document(it.absUrl("href")) }
        return doc?.let { check(it) } ?: check(landing) ?: rendered(doc ?: landing)?.let { check(it) }
    }

    private fun shelfCandidates(page: Document, query: String): List<Candidate> {
        val heading = page.selectFirst("h1")?.text() ?: return emptyList()
        val label = heading.replace(Regex("""(?i)^(?:genre|category|tag|género|gênero)\s*[:–-]\s*"""), "")
        if (GenreTags.key(label) != GenreTags.key(query)) return emptyList()
        return page.select(".page-item-detail h3 a[href], .series-card a[href], .listupd .bs a[href], article h2 a[href], [itemtype$=ComicSeries] a[href]")
            .mapNotNull { anchor ->
                val url = pub(anchor,"href") ?: return@mapNotNull null
                if (WebPublic.source(url) == null) return@mapNotNull null
                Candidate(url,tags=listOf(query))
            }.distinctBy { it.url }.take(5)
    }

    suspend fun search(query: String, genre: Boolean, onWork: suspend (Work) -> Unit = {}): List<Work> = coroutineScope {
        val key = "$genre|${if (WebPublic.source(query) != null) CatalogPolicy.canonical(query) else CatalogPolicy.titleKey(query)}"
        if (query.trim().length < 2) return@coroutineScope emptyList()
        results[key]?.takeIf { it.fresh() }?.let { cached ->
            cached.data.forEach { onWork(it) }
            return@coroutineScope cached.data
        }
        if (WebPublic.source(query) != null) {
            val work = withContext(Dispatchers.IO) { withTimeoutOrNull(18_000) { probe(Candidate(query),query,false,direct=true) } }
            if (work != null) onWork(work)
            return@coroutineScope listOfNotNull(work)
        }
        val ready = Channel<Work>(capacity = 16)
        val seen = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
        val producer = launch(Dispatchers.IO) {
            suspend fun probeAll(candidates: List<Candidate>): Boolean = coroutineScope {
                val matched = java.util.concurrent.atomic.AtomicBoolean(false)
                candidates.mapNotNull { candidate ->
                    if (seen.add(CatalogPolicy.canonical(candidate.url) + "|" + candidate.tags + "|" + candidate.name)) launch {
                        try {
                            limit.withPermit {
                                withTimeoutOrNull(24_000) {
                                    val page = document(candidate.url) ?: return@withTimeoutOrNull
                                    suspend fun emit(work: Work?) {
                                        if (work != null) {
                                            matched.set(true)
                                            ready.send(work)
                                        }
                                    }
                                    val shelf = if (candidate.name == null) shelfCandidates(page,query) else emptyList()
                                    if (shelf.isEmpty()) emit(probe(candidate,query,genre,page=page))
                                    else for (entry in shelf) emit(probe(entry,query,true))
                                }
                            }
                        } catch (e: CancellationException) { throw e } catch (_: Exception) {
                            // A malformed origin must not cancel sibling publisher checks.
                        }
                    } else null
                }.joinAll()
                matched.get()
            }
            try {
                coroutineScope {
                    launch { probeAll(fromDirectory(query,genre).take(6)) }
                    launch {
                        for (engine in SearchEngine.entries) {
                            if (probeAll(fromSearch(query,engine).take(6))) break
                        }
                    }
                }
            } finally { ready.close() }
        }
        val works = linkedMapOf<String,Work>()
        for (work in ready) {
            if (works.putIfAbsent(CatalogPolicy.canonical(work.url),work) == null) onWork(work)
        }
        producer.join()
        works.values.toList().also { if (it.isNotEmpty()) results[key] = Cached(System.nanoTime(),it) }
    }
}
