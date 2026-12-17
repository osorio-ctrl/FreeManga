package com.osorio.freemanga

import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.Cache
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject
import org.jsoup.Jsoup
import java.io.File
import java.io.IOException
import java.net.URI
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.TimeUnit

data class Source(val name: String, val root: String)
object Sources {
    val all = listOf(
        Source("MangaDex", "https://mangadex.org/"),
        Source("Uchuujin Mangas", "https://uchuujinmangas.com/"),
        Source("ZonaTMO", "https://zonatmo.org/"),
        Source("WEBTOON", "https://www.webtoons.com/"),
        Source("MGeko", "https://www.mgeko.cc/"),
        Source("AnimeBbg", "https://animebbg.net/"),
        Source("Fliptru", "https://fliptru.com.br/"),
        Source("NAVER WEBTOON", "https://m.comic.naver.com/"),
        Source("Shōnen Jump+", "https://shonenjumpplus.com/"),
    )
    // Snapshot IDs are part of the server protocol, not array offsets. Never renumber.
    private val slots=mapOf("MangaDex" to 4,"Uchuujin Mangas" to 5,
        "ZonaTMO" to 11,"WEBTOON" to 12,"MGeko" to 13)
    val snapshotSources = all.filter { it.name in slots }
    fun snapshotId(source:Source)=slots.getValue(source.name)
    val preferred=all.sortedBy{if(it.name=="ZonaTMO")0 else 1}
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

data class Work(val title: String, val url: String, val source: String, val cover: String? = null,
    val language: String? = null, val aliases: List<String> = emptyList(),
    val category: String = "", val genres: List<String> = emptyList(),
    val artists: List<String> = emptyList(), val ranks: Map<String, Int> = emptyMap(),
    val verified: Boolean = false, val references: List<String> = emptyList(),
    val translations: List<String> = emptyList())
enum class Status { OK, EMPTY, BLOCKED, ERROR }
data class CatalogResult(val source: Source, val works: List<Work>, val status: Status,
    val reason: String? = null, val cached: Boolean = false, val next: String? = null)
data class ChapterLink(val id: String, val title: String, val number: String?, val volume: String?,
    val language: String?, val url: String, val source: String, val expectedPages: Int? = null,
    val publishedNumber: Boolean = true)
data class ChapterResult(val chapters: List<ChapterLink>, val status: Status, val complete: Boolean,
    val reason: String? = null)

internal data class WorkInspection(val work: Work, val chapters: ChapterResult)

object CatalogPolicy {
    fun normalize(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFKC)
        .lowercase(Locale.ROOT).replace(Regex("\\s+"), " ").trim()
    internal fun searchKey(text: String): String = Normalizer.normalize(
        Normalizer.normalize(normalize(text), Normalizer.Form.NFD)
            .replace(Regex("(?<=\\p{IsLatin})\\p{M}+"), ""), Normalizer.Form.NFC)
    private val titlePunctuation = Regex("[^\\p{L}\\p{N}\\p{M}]+")
    private val apostrophe = Regex("['’‘ʼ]")
    internal fun titleKey(text: String) = searchKey(text).replace(apostrophe, "").replace(titlePunctuation, " ").trim()
    internal fun titleScore(title: String, needle: String): Int {
        if (needle.isEmpty()) return 0
        if (title == needle) return 7
        if (title.contains(needle)) return if (title.endsWith(needle)) 5 else 4
        if (needle.length < 5) return 0
        val queryWords = needle.split(' ')
        val titleWords = title.split(' ')
        if (queryWords.size > 1) {
            var matched = 0
            var first = -1
            for ((index, word) in titleWords.withIndex()) {
                val need = queryWords[matched]
                if (word == need || (need.length >= 5 && editWithinOne(word, need))) {
                    if (matched == 0) first = index
                    matched++
                    if (matched == queryWords.size) return if (index - first <= queryWords.size + 1) 3 else 0
                }
            }
        } else if (needle.length >= 6 && titleWords.any { editWithinOne(it, needle) }) return 2
        return 0
    }

    private fun editWithinOne(a: String, b: String): Boolean {
        if (kotlin.math.abs(a.length - b.length) > 1) return false
        val shorter = if (a.length <= b.length) a else b
        val longer = if (a.length <= b.length) b else a
        var left = 0
        var right = 0
        var edit = false
        while (left < shorter.length && right < longer.length) {
            if (shorter[left] == longer[right]) { left++; right++; continue }
            if (edit) return false
            edit = true
            if (shorter.length == longer.length) {
                if (left + 1 < shorter.length && shorter[left] == longer[right + 1] &&
                    shorter[left + 1] == longer[right]) { left++; right++ }
                left++
            }
            right++
        }
        return !edit || right == longer.length
    }

    fun titleMatches(work: Work, query: String): Boolean {
        val needle = titleKey(query)
        return (listOf(work.title) + work.aliases).any {
            titleScore(titleKey(it), needle) > 0 || EditionCompatibility.matchesDocumentedAlias(it, needle)
        }
    }
    fun matches(work: Work, query: String): Boolean {
        val needle = searchKey(query)
        return (listOf(work.title, work.category) + work.aliases + work.artists + work.genres)
            .any { searchKey(it).contains(needle) }
    }
    // Never merge metadata across different publishers or source URLs.
    fun mergeMetadata(previous: Work, incoming: Work): Work {
        if (previous.source != incoming.source || canonical(previous.url) != canonical(incoming.url)) return incoming
        val preferred = if (previous.verified && !incoming.verified) previous else incoming
        val other = if (preferred === previous) incoming else previous
        return preferred.copy(
            cover = preferred.cover ?: other.cover,
            language = preferred.language ?: other.language,
            aliases = (preferred.aliases + other.aliases + other.title).filter { it.isNotBlank() && it != preferred.title }.distinct(),
            category = preferred.category.ifBlank { other.category },
            genres = (preferred.genres + other.genres).distinct(),
            artists = (preferred.artists + other.artists).distinct(),
            ranks = MangaDexSupport.mergeFlags(incoming.ranks, previous.ranks + incoming.ranks),
            verified = previous.verified || incoming.verified,
            references = (preferred.references + other.references).distinct(),
            translations = incoming.translations.ifEmpty { previous.translations })
    }
    fun status(code: Int, body: String = "", challenge: Boolean = false): Status {
        if (challenge || code in listOf(401, 402, 403, 407, 429, 451)) return Status.BLOCKED
        if (body.contains("cf-chl-", true) || body.contains("<title>Just a moment", true) ||
            body.contains("<title>Access denied", true) || body.contains("<title>CAPTCHA", true))
            return Status.BLOCKED
        return if (code in 200..299) Status.OK else Status.ERROR
    }
    fun canonical(url: String): String = runCatching {
        val u = URI(url)
        val host = Sources.host(url) ?: return@runCatching url
        val params = u.rawQuery?.split("&")?.filterNot {
            val key = it.substringBefore('=').lowercase(Locale.ROOT)
            key.startsWith("utm_") || key in setOf("fbclid", "gclid")
        }?.joinToString("&")?.takeIf { it.isNotBlank() }
        "https://" + host + (u.rawPath.orEmpty().trimEnd('/').ifEmpty { "/" }) +
            (params?.let { "?$it" } ?: "")
    }.getOrDefault(url)
    fun unique(works: List<Work>): List<Work> = works.distinctBy { canonical(it.url) }
    fun popularityRank(work: Work): Int? =
        work.ranks.asSequence().filterNot { it.key.startsWith("publisher:") }.minOfOrNull { it.value }
    fun chapterKey(c: ChapterLink): String = c.source + "|" + c.id
    // Group only editions of a single selected work; preserve language and volume.
    fun chapterGroups(chapters: List<ChapterLink>): List<List<ChapterLink>> =
        chapters.distinctBy(::chapterKey).groupBy { c ->
            val number = c.number?.replace(',','.')?.toBigDecimalOrNull()?.stripTrailingZeros()?.toPlainString()
            if(number == null || c.language.isNullOrBlank()) "id|" + chapterKey(c)
            else listOf("number",c.volume.orEmpty(),number,c.language.lowercase(Locale.ROOT)).joinToString("|")
        }.values.toList()
}
internal data class Fetch(val status: Status, val body: String = "", val reason: String? = null,
    val finalUrl:String?=null)
internal suspend fun <T> Call.readPublic(read: (Response) -> T): T = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            continuation.resumeWith(Result.failure(e))
        }

        override fun onResponse(call: Call, response: Response) {
            if (!continuation.isActive) {
                response.close()
                return
            }
            continuation.resumeWith(runCatching { response.use(read) })
        }
    })
}

internal suspend fun fetchPublic(client:OkHttpClient,url:String,accept:String,maxBytes:Long=2_000_000L,
    sameHostRedirects:Boolean=false, publicRedirects:Boolean=false):Fetch=withContext(Dispatchers.IO){
    val origin=Sources.host(url)?:return@withContext Fetch(Status.ERROR,reason="Invalid HTTPS URL")
    // Always inspect each redirect before following it. No cookies, authorization,
    // browser impersonation, challenge solving or access-control retries.
    val transport = if (client.followRedirects || client.followSslRedirects)
        client.newBuilder().followRedirects(false).followSslRedirects(false).build() else client
    var current=url
    val visited=mutableSetOf<String>()
    for(hop in 0..4){
        if(!visited.add(current))return@withContext Fetch(Status.ERROR,reason="Redirect loop")
        try{
            var next:String?=null
            val result=transport.newCall(Request.Builder().url(current)
                .header("User-Agent","FreeManga/0.2 (public catalog client)")
                .header("Accept",accept).build()).readPublic{r->
                val challenge=r.header("cf-mitigated").equals("challenge",true)
                val code=r.code
                val server=if(r.header("server")?.contains("cloudflare",true)==true)" (Cloudflare response)" else ""
                if(challenge)return@readPublic Fetch(Status.BLOCKED,reason="HTTP $code: Cloudflare challenge",finalUrl=current)
                if(code in setOf(301,302,303,307,308)){
                    val target=r.header("Location")?.let{r.request.url.resolve(it)?.toString()}
                    if(target!=null && hop<4 && ((sameHostRedirects && Sources.host(target)==origin) ||
                        (publicRedirects && PublishedImages.validUrl(target)))){
                        next=target
                        return@readPublic Fetch(Status.ERROR,reason="Redirect pending")
                    }
                    return@readPublic Fetch(Status.ERROR,reason="HTTP $code: redirect not permitted or limit reached",finalUrl=current)
                }
                if(code in setOf(401,402,403,407,429,451))
                    return@readPublic Fetch(Status.BLOCKED,reason="HTTP $code$server",finalUrl=current)
                val bytes=r.peekBody(maxBytes+1).bytes()
                val body=bytes.toString(Charsets.UTF_8)
                val status=CatalogPolicy.status(code,body,false)
                when{
                    status==Status.BLOCKED->Fetch(status,reason="HTTP $code: access challenge$server",finalUrl=current)
                    status!=Status.OK->Fetch(status,reason="HTTP $code$server",finalUrl=current)
                    bytes.size.toLong()>maxBytes->Fetch(Status.ERROR,reason="Response too large",finalUrl=current)
                    accept=="application/json"&&r.header("Content-Type")?.contains("html",true)==true->
                        Fetch(Status.ERROR,reason="Expected JSON; received HTML",finalUrl=current)
                    else->Fetch(Status.OK,body,finalUrl=current)
                }
            }
            if(next==null)return@withContext result
            current=next!!
        }catch(ex:CancellationException){throw ex}
        catch(ex:java.net.UnknownHostException){return@withContext Fetch(Status.ERROR,reason="DNS resolution failed",finalUrl=current)}
        catch(ex:javax.net.ssl.SSLException){return@withContext Fetch(Status.ERROR,reason="TLS validation or handshake failed",finalUrl=current)}
        catch(ex:java.net.SocketTimeoutException){return@withContext Fetch(Status.ERROR,reason="Network timeout",finalUrl=current)}
        catch(ex:IOException){return@withContext Fetch(Status.ERROR,reason="Network I/O error",finalUrl=current)}
        catch(ex:Exception){return@withContext Fetch(Status.ERROR,reason="Invalid response",finalUrl=current)}
    }
    Fetch(Status.ERROR,reason="Redirect limit reached",finalUrl=current)
}
internal interface CatalogExtractor {
    val source: Source
    suspend fun search(query: String): CatalogResult
    suspend fun catalog(cursor: String?): CatalogResult = search("")
    // A source may implement native public search pagination. Otherwise follow its published catalog.
    suspend fun searchPage(query:String,cursor:String?):CatalogResult =
        catalog(cursor).let{it.copy(works=it.works.filter{w->CatalogPolicy.titleMatches(w,query)})}
    suspend fun metadata(work:Work):CatalogResult=CatalogResult(source,emptyList(),Status.EMPTY,"No metadata adapter")
    suspend fun popular(): CatalogResult = CatalogResult(source, emptyList(), Status.EMPTY)
    suspend fun inspect(work: Work): WorkInspection = WorkInspection(work, chapters(work))
    suspend fun inspect(work: Work, preview: suspend (WorkInspection) -> Unit): WorkInspection = inspect(work)
    suspend fun chapters(work: Work): ChapterResult =
        ChapterResult(emptyList(), Status.EMPTY, false, "Chapter index not supported")
}
/** Bounded discovery over catalog pages that a source itself publishes. */
internal suspend fun CatalogExtractor.searchPublishedCatalog(query: String, pageBudget: Int = 3): CatalogResult {
    val matches = mutableListOf<Work>()
    val visited = mutableSetOf<String?>()
    var cursor: String? = null
    var status = Status.EMPTY
    var reason: String? = null
    repeat(if (query.isBlank()) 1 else pageBudget) {
        if (!visited.add(cursor)) return CatalogResult(source, CatalogPolicy.unique(matches), if (matches.isEmpty()) status else Status.OK, reason)
        val page = catalog(cursor)
        if (page.status != Status.OK && page.status != Status.EMPTY) {
            return CatalogResult(source, CatalogPolicy.unique(matches), if (matches.isEmpty()) page.status else Status.OK, page.reason)
        }
        status = page.status
        matches += page.works.filter { CatalogPolicy.matches(it, query) }
        cursor = page.next
        if (cursor == null) return CatalogResult(source, CatalogPolicy.unique(matches), if (matches.isEmpty()) Status.EMPTY else Status.OK)
        delay(650)
    }
    reason = if (cursor != null) "Búsqueda parcial; el catálogo continúa importándose" else null
    return CatalogResult(source, CatalogPolicy.unique(matches), if (matches.isEmpty()) Status.EMPTY else Status.OK, reason)
}


internal data class CatalogProfile(val title:String,val tags:String,val labels:Set<String>,val entries:List<String> = emptyList())
private fun webtoonCatalogs(locale: String) = listOf("https://www.webtoons.com/$locale/originals") +
    (if (locale in setOf("fr", "zh-hant")) listOf("https://www.webtoons.com/$locale/canvas") else emptyList())

internal object CatalogProfiles{
    private fun p(title:String,tags:String,vararg labels:String)=CatalogProfile(title,tags,labels.toSet())
    private val profiles=mapOf(
        "Uchuujin Mangas" to p(".post-title, .manga-title, h3, h4",".genres a, [rel=tag]","mangas","biblioteca","catalogo"),
        "MGeko" to p(".novel-title, .manga-title, h3, h4",".genres a, .genre","manga list","novels","manga","browse"),
        "WEBTOON" to CatalogProfile(".subj, .title_name, .title, h3, h4",".genre, .genre_name, [itemprop=genre]",emptySet(),
            listOf("en","es","fr","de","id","th","zh-hant").flatMap(::webtoonCatalogs)),
    )
    fun get(source:Source)=profiles[source.name]?:p("h2, h3, h4, .title, .manga-title, .subj","[rel=tag], .genres a, .genre","biblioteca","catalogo")
}
internal object CatalogNavigation{
    fun next(doc:org.jsoup.nodes.Document,source:Source,current:String):String?{
        val base=current.toHttpUrlOrNull()?:return null
        fun path(s:String)=s.trimEnd('/').replace(Regex("/page/\\d+$"),"")
        if (source.name == "WEBTOON" && base.encodedPath.endsWith("/list")) {
            val currentPage = base.queryParameter("page")?.toIntOrNull() ?: 1
            return doc.select(".paginate a.pg_page[href],.paginate a.pg_next[href]").mapNotNull { it.absUrl("href").toHttpUrlOrNull() }
                .filter { it.encodedPath == base.encodedPath && Sources.match(it.toString()) == source &&
                    EpisodeIndex.workId(it.toString()) == EpisodeIndex.workId(current) }
                .mapNotNull { candidate -> candidate.queryParameter("page")?.toIntOrNull()
                    ?.takeIf { it > currentPage }?.let { it to candidate } }
                .minByOrNull { it.first }?.second?.toString()
        }
        return doc.select("a[rel=next], a.next.page-numbers, .pagination a[href], .paging a[href], .pager a[href]").firstOrNull{a->
            val label=CatalogPolicy.searchKey(a.text()).ifBlank{CatalogPolicy.searchKey(a.attr("aria-label"))}
            val url=a.absUrl("href");val target=url.toHttpUrlOrNull()
            val next=a.attr("rel").split(" ").contains("next")||a.hasClass("next")||label in setOf("next","siguiente","proximo","next page","pagina siguiente","›","»","→","다음")
            next&&target!=null&&Sources.match(url)==source&&CatalogPolicy.canonical(url)!=CatalogPolicy.canonical(current)&&path(target.encodedPath)==path(base.encodedPath)
        }?.absUrl("href")
    }
}
internal suspend fun publicWorkMetadata(client:OkHttpClient,source:Source,work:Work):CatalogResult{
    if(Sources.match(work.url)!=source)return CatalogResult(source,emptyList(),Status.ERROR,"Invalid source")
    val response=fetchPublic(client,work.url,"text/html",8_000_000L)
    if(response.status!=Status.OK)return CatalogResult(source,emptyList(),response.status,response.reason)
    val doc=Jsoup.parse(response.body,work.url)
    val genres=doc.select(CatalogProfiles.get(source).tags+", .zt-hd__genre, .genre-chip, .manga-genres a, [itemprop=genre], meta[property=book:genre]")
        .map{it.attr("content").ifBlank{it.text()}.trim()}.filter{it.isNotBlank()&&it.length<=120}.distinct()
    val artists=doc.select("[itemprop=author], [itemprop=illustrator], .author-content a, .artist-content a").eachText().distinct()
    return CatalogResult(source,listOf(work.copy(genres=(work.genres+genres).distinct(),artists=(work.artists+artists).distinct())),Status.OK,
        if(genres.isEmpty())"No explicit genre tags" else null)
}

internal class PublicHtmlExtractor(override val source: Source, private val client: OkHttpClient) : CatalogExtractor {
    override suspend fun search(query: String) = searchPage(query, null)
    override suspend fun searchPage(query: String, cursor: String?): CatalogResult {
        if (query.isBlank()) return catalog(cursor)
        if (source.name == "WEBTOON") return if (cursor == null) searchPublishedCatalog(query)
            else catalog(cursor).let { page -> page.copy(works = page.works.filter { CatalogPolicy.titleMatches(it, query) }) }
        val url = if (cursor != null) cursor.takeIf { Sources.match(it) == source } else {
            val base = source.root.toHttpUrl().newBuilder()
            when (source.name) {
                "Uchuujin Mangas" -> base.addQueryParameter("s", query)
                "MGeko" -> base.addPathSegment("search").addPathSegment("").addQueryParameter("search", query)
                else -> return searchPublishedCatalog(query)
            }.build().toString()
        } ?: return CatalogResult(source, emptyList(), Status.EMPTY)
        val fetched = fetchPublic(client, url, "text/html", 12_000_000L, sameHostRedirects = true)
        if (fetched.status != Status.OK) return CatalogResult(source, emptyList(), fetched.status, fetched.reason)
        val finalUrl = fetched.finalUrl ?: url
        val doc = Jsoup.parse(fetched.body, finalUrl)
        val works = parse(fetched.body, source, "", finalUrl).filter { CatalogPolicy.titleMatches(it, query) }
        return CatalogResult(source, works, if (works.isEmpty()) Status.EMPTY else Status.OK,
            next = CatalogNavigation.next(doc, source, finalUrl))
    }

    override suspend fun metadata(work:Work)=publicWorkMetadata(client,source,work)
    override suspend fun catalog(cursor: String?) = catalog(cursor, null)
    suspend fun catalog(cursor: String?, locale: String?): CatalogResult {
        val profile=CatalogProfiles.get(source)
        val entries = if (source.name == "WEBTOON" && locale != null)
            webtoonCatalogs(locale) else profile.entries.ifEmpty { listOf(source.root) }
        val pending=if(cursor==null)entries else cursor.split("|").filter{Sources.match(it)==source}.distinct()
        val url=pending.firstOrNull()?:return CatalogResult(source,emptyList(),Status.EMPTY,"Invalid cursor")
        val fetched=fetchPublic(client,url,"text/html",12_000_000L)
        if(fetched.status!=Status.OK)return CatalogResult(source,emptyList(),fetched.status,fetched.reason)
        val doc=Jsoup.parse(fetched.body,url)
        val works=parse(fetched.body,source,"",url)
        val queue=mutableListOf<String>()
        CatalogNavigation.next(doc,source,url)?.let{queue.add(it)}
        if(source.name=="WEBTOON"&&url in entries){
            val lang=url.toHttpUrlOrNull()?.pathSegments?.firstOrNull()
            doc.select("a[href]").map{it.absUrl("href")}.filter{
                val u=it.toHttpUrlOrNull()
                Sources.match(it)==source&&u?.pathSegments?.getOrNull(0)==lang&&u?.pathSegments?.getOrNull(1)=="originals"&&
                    u?.pathSegments?.getOrNull(2)=="complete"
            }.distinctBy{it.toHttpUrlOrNull()?.encodedPath}.forEach{queue.add(it)}
            doc.select("a[href]").map{it.absUrl("href")}.filter{
                val u=it.toHttpUrlOrNull()
                Sources.match(it)==source&&u?.pathSegments?.getOrNull(0)==lang&&u?.pathSegments?.getOrNull(1)=="originals"&&
                    u?.pathSegments?.getOrNull(2) in setOf("monday","tuesday","wednesday","thursday","friday","saturday","sunday")
            }.distinctBy{it.toHttpUrlOrNull()?.encodedPath}.forEach{queue.add(it)}
        }else if(url==source.root){
            doc.select("a[href]").firstOrNull{a->
                val link=a.absUrl("href")
                CatalogPolicy.searchKey(a.text()) in profile.labels&&Sources.match(link)==source&&
                    link.toHttpUrlOrNull()?.encodedPath?.trimEnd('/')?.isNotBlank()==true&&link!=url
            }?.absUrl("href")?.let{queue.add(it)}
        }
        queue.addAll(pending.drop(1))
        val next=queue.filter{it!=url&&Sources.match(it)==source}.distinct().joinToString("|").takeIf{it.isNotBlank()&&it.length<=2000}
        return CatalogResult(source,works,if(works.isEmpty())Status.EMPTY else Status.OK,if(works.isEmpty())"No recognizable series" else null,next=next)
    }
    suspend fun localizedPage(query: String?, cursor: String?, language: String): CatalogResult {
        val locale = ReadingLanguages.webtoonLocale(language)
            ?: return CatalogResult(source, emptyList(), Status.EMPTY)
        if (query.isNullOrBlank()) return catalog(cursor, locale)
        if (cursor != null) return CatalogResult(source, emptyList(), Status.EMPTY)
        val url = source.root.toHttpUrl().newBuilder().addPathSegment(locale).addPathSegment("search")
            .addQueryParameter("keyword", query).build().toString()
        val fetch = fetchPublic(client, url, "text/html", 12_000_000L)
        if (fetch.status != Status.OK) return CatalogResult(source, emptyList(), fetch.status, fetch.reason)
        val works = parse(fetch.body, source, "", url).filter {
            ReadingLanguages.same(it.language, language) && CatalogPolicy.titleMatches(it, query)
        }
        return CatalogResult(source, works, if (works.isEmpty()) Status.EMPTY else Status.OK)
    }

    override suspend fun chapters(work: Work) = inspect(work).chapters

    override suspend fun inspect(work: Work) = inspect(work) {}

    override suspend fun inspect(work: Work, preview: suspend (WorkInspection) -> Unit): WorkInspection {
        if (Sources.match(work.url) != source) return WorkInspection(work, ChapterResult(emptyList(), Status.ERROR, false, "Invalid source"))
        val response = fetchPublic(client, work.url, "text/html",12_000_000L)
        if(response.status != Status.OK) return WorkInspection(work, ChapterResult(emptyList(), response.status, false, response.reason))
        val doc = Jsoup.parse(response.body, response.finalUrl ?: work.url)
        val rows = EpisodeIndex.parse(doc, work, source).toMutableList()
        val first = ChapterOrder.sorted(rows)
        if (first.isNotEmpty()) preview(WorkInspection(work, ChapterResult(first, Status.OK, false)))
        val fullList = if (source.name == "MGeko") doc.select("a[href*=/all-chapters]").asSequence()
            .map { it.absUrl("href") }.firstOrNull { candidate ->
                Sources.match(candidate) == source && candidate.toHttpUrlOrNull()?.encodedPath?.trimEnd('/') ==
                    work.url.toHttpUrlOrNull()?.encodedPath?.trimEnd('/') + "/all-chapters"
            } else null
        val fullIndex = fullList?.let { fetchPublic(client, it, "text/html", 12_000_000L, sameHostRedirects = true) }
        val catalogDoc = if (fullIndex?.status == Status.OK) {
            Jsoup.parse(fullIndex.body, fullIndex.finalUrl ?: fullList ?: work.url).also { rows += EpisodeIndex.parse(it, work, source) }
        } else doc
        val listingUrl = if (fullIndex?.status == Status.OK) fullIndex.finalUrl ?: fullList ?: work.url else work.url
        val firstNext = CatalogNavigation.next(catalogDoc, source, listingUrl)
        val latestEpisode = if (source.name == "WEBTOON" && firstNext != null) rows.maxByOrNull {
            EpisodeIndex.webtoonEpisode(it.url) ?: 0
        } else null
        // The official viewer menu can provide the full published index in one request.
        if (latestEpisode != null) {
            val viewer = fetchPublic(client, latestEpisode.url, "text/html", 8_000_000L)
            if (viewer.status == Status.OK) rows += EpisodeIndex.parse(viewer.body, work, source)
        }
        val episodeIds = rows.mapNotNull { EpisodeIndex.webtoonEpisode(it.url) }.toSet()
        val highest = latestEpisode?.let { EpisodeIndex.webtoonEpisode(it.url) }
        val viewerComplete = highest != null && episodeIds.size == highest && episodeIds.minOrNull() == 1 &&
            episodeIds.maxOrNull() == highest
        val visited = mutableSetOf(listingUrl)
        val workPath = listingUrl.toHttpUrlOrNull()?.encodedPath
        var next = if (viewerComplete) null else firstNext
        var pagesRead=1
        var partialReason: String? = fullIndex?.takeUnless { it.status == Status.OK }?.reason
        while (next != null && workPath == next.toHttpUrlOrNull()?.encodedPath &&
            Sources.match(next) == source && visited.add(next) && pagesRead<100) {
            val page = fetchPublic(client, next, "text/html",12_000_000L)
            if (page.status != Status.OK){partialReason=page.reason;break}
            val current = next
            val pageDoc = Jsoup.parse(page.body, page.finalUrl ?: current)
            rows += EpisodeIndex.parse(pageDoc, work, source)
            next = CatalogNavigation.next(pageDoc, source, current)
            pagesRead++
            if (next != null) delay(250)
        }
        if(next!=null&&partialReason==null)partialReason="Chapter index continuation remains"
        val declaredTotal=doc.selectFirst("[data-total-chapters], [data-chapter-count]")?.let{
            it.attr("data-total-chapters").ifBlank{it.attr("data-chapter-count")}.toIntOrNull()?.takeIf{n->n>0}
        }
        val lastPageRead = viewerComplete || (next == null && partialReason == null &&
            ((fullIndex?.status == Status.OK && rows.size > first.size) ||
                (declaredTotal != null && rows.distinctBy(CatalogPolicy::chapterKey).size == declaredTotal)))
        val title = doc.selectFirst(ContentProfiles.get(source.name)?.title?.ifBlank{"main h1, h1"}?:"main h1, h1")
            ?.text()?.takeIf(PublishedTitle::valid) ?: work.title
        val cover = doc.selectFirst("meta[property=og:image]")?.absUrl("content")
            ?.takeIf(PublishedImages::validUrl) ?: work.cover
        val tags = doc.select("[rel=tag], .manga-genres a, .genres a, a[href*=/genre/]").eachText().distinct()
        val artists = doc.select("[itemprop=author], [itemprop=illustrator], .author-content a, .artist-content a").eachText().distinct()
        val type = doc.selectFirst("[itemprop=bookFormat], .book-type, .series-type")?.text().orEmpty()
        val result = work.copy(title = title, cover = cover, genres = tags.ifEmpty { work.genres },
            artists = artists.ifEmpty { work.artists }, category = type.ifBlank { work.category },
            aliases = (work.aliases + work.title + WorkReferences.aliases(doc)).filter { it != title }.distinct(),
            references = (work.references + WorkReferences.fromDocument(doc)).distinct())
        return WorkInspection(result, ChapterResult(ChapterOrder.sorted(rows),
            if (rows.isEmpty()) Status.EMPTY else Status.OK, lastPageRead,partialReason?:if(rows.isEmpty()) "No published chapter links matched this source layout" else null))
    }
    companion object {
        fun parse(html: String, source: Source, query: String, url: String = source.root): List<Work> {
            val doc = Jsoup.parse(html, url)
            // No script execution, pop-ups, ad clicks or third-party requests.
            doc.select("script,iframe,object,embed,aside,[role=advertisement]").remove()
            val lang = doc.selectFirst("html")?.attr("lang")?.takeIf { it.isNotBlank() }
            val paths = Regex("/(manga|manhwa|manhua|series|title|comic|novel|book|webtoon|list|library)/[^/?#]+", RegexOption.IGNORE_CASE)
            return CatalogPolicy.unique(doc.select("a[href]").mapNotNull { a ->
                val url = a.absUrl("href")
                if (Sources.host(url) != Sources.host(source.root)) return@mapNotNull null
                val path = runCatching { URI(url).path }.getOrNull() ?: return@mapNotNull null
                if (source.name in listOf("Naver Webtoon", "WEBTOON") && !EpisodeIndex.isSeriesLink(url, source)) return@mapNotNull null
                if ((!paths.containsMatchIn(path) && !EpisodeIndex.isSeriesLink(url, source)) || path.contains("/chapter", true) ||
                    path.contains("/reader", true) || path.contains("/lector", true) || path.contains("/leer/", true)) return@mapNotNull null
                val img = a.selectFirst("img")
                val profile=CatalogProfiles.get(source)
                val name = sequenceOf(a.selectFirst(profile.title+", h2, .subj")?.text(),
                    a.attr("title"),img?.attr("alt"),a.text()).filterNotNull().map{it.trim()}
                    .firstOrNull(PublishedTitle::valid) ?: return@mapNotNull null
                val cover = img?.let(PublishedImages::imageUrl)
                val originalSlug = WorkReferences.webtoonSeries(url)?.substringAfter(':')?.replace('-', ' ')
                val creators = if (source.name == "WEBTOON") a.select(".author, .author_name").eachText() else emptyList()
                Work(name, url.substringBefore('#'), source.name, cover, ReadingLanguages.webtoonLanguage(url) ?: lang,
                    aliases = listOfNotNull(originalSlug), genres = a.select(profile.tags).eachText().distinct(), artists = creators)
                    .takeIf { CatalogPolicy.matches(it, query) }
            })
        }
    }
}
internal class MangaDexExtractor(private val client: OkHttpClient, private val allowAdult: Boolean = false) : CatalogExtractor {
    override val source = Sources.all.first { it.name == "MangaDex" }
    override suspend fun search(query: String) = page(query, 0)
    override suspend fun searchPage(query:String,cursor:String?)=page(query,cursor?.toIntOrNull()?:0).let{
        it.copy(works=it.works.filter{w->CatalogPolicy.titleMatches(w,query)})
    }
    override suspend fun catalog(cursor: String?) = page("", cursor?.toIntOrNull() ?: 0)
    private val endpoint = "https://api.mangadex.org/manga".toHttpUrl()
    private fun HttpUrl.Builder.contentRatings() = apply {
        (listOf("safe", "suggestive") + if (allowAdult) listOf("erotica", "pornographic") else emptyList())
            .forEach { addQueryParameter("contentRating[]", it) }
    }

    private fun withMetadata(url: HttpUrl.Builder) = url.addQueryParameter("includes[]", "cover_art")
        .addQueryParameter("includes[]", "artist").addQueryParameter("includes[]", "author")

    internal fun parseWork(row: JSONObject, preferredLanguage: String? = null): Work? {
        val id = row.optString("id").takeIf(MangaDexSupport.uuid::matches) ?: return null
        val attrs = row.optJSONObject("attributes") ?: return null
        val titles = attrs.optJSONObject("title") ?: return null
        val keys = titles.keys().asSequence().toList()
        val localized = linkedMapOf<String,String>().apply {
            keys.forEach { put(it, titles.optString(it)) }
            attrs.optJSONArray("altTitles")?.objects().orEmpty().forEach { entry ->
                entry.keys().forEach { code -> if (PublishedTitle.valid(entry.optString(code))) putIfAbsent(code, entry.optString(code)) }
            }
        }
        val titleLanguage = (preferredLanguage?.let(ReadingLanguages::mangaDexLocales).orEmpty() +
            listOfNotNull(preferredLanguage) + keys + localized.keys)
            .firstOrNull { PublishedTitle.valid(localized[it].orEmpty()) } ?: return null
        val translations = attrs.optJSONArray("availableTranslatedLanguages")?.let { languages ->
            (0 until languages.length()).mapNotNull { i -> languages.optString(i).takeIf { !languages.isNull(i) && it.isNotBlank() } }
        }.orEmpty()
        val edition = translations.firstOrNull { ReadingLanguages.same(it, preferredLanguage) }
            ?: translations.firstOrNull { ReadingLanguages.same(it, titleLanguage) } ?: translations.firstOrNull()
        val relationships = row.optJSONArray("relationships")?.objects().orEmpty()
        val cover = relationships.firstOrNull { it.optString("type") == "cover_art" }
            ?.optJSONObject("attributes")?.optString("fileName")
            ?.takeIf { it.matches(Regex("[A-Za-z0-9_-]+\\.[A-Za-z0-9]+")) }
            ?.let { "https://uploads.mangadex.org/covers/$id/$it" }
        val aliases = keys.map(titles::optString) + attrs.optJSONArray("altTitles")?.objects().orEmpty()
            .flatMap { names -> names.keys().asSequence().map(names::optString).toList() }
        val artists = relationships.filter { it.optString("type") in listOf("author", "artist") }
            .mapNotNull { it.optJSONObject("attributes")?.optString("name")?.takeIf(String::isNotBlank) }
        val genres = attrs.optJSONArray("tags")?.objects().orEmpty()
            .mapNotNull { it.optJSONObject("attributes") }
            .filter { it.optString("group") in listOf("genre", "theme") }
            .mapNotNull { it.optJSONObject("name")?.let { name ->
                name.optString(titleLanguage).ifBlank { name.optString("en") }.takeIf(String::isNotBlank)
            } }
        return Work(localized.getValue(titleLanguage), "https://mangadex.org/title/$id", source.name, cover, edition,
            aliases.filter(PublishedTitle::valid).distinct(), when (attrs.optString("originalLanguage")) {
                "ko" -> "Manhwa"
                "zh", "zh-hk" -> "Manhua"
                else -> "Manga"
            }, genres.distinct(), artists.distinct(),
            ranks = MangaDexSupport.flags(attrs),
            references = WorkReferences.fromDex(attrs.optJSONObject("links")) +
                listOfNotNull(MangaDexSupport.officialReference(attrs.optJSONObject("links")?.optString("raw").orEmpty())),
            translations = translations)
    }

    suspend fun localizedPage(query: String?, cursor: String?, language: String): CatalogResult =
        page(query.orEmpty(), cursor?.toIntOrNull() ?: 0, language)

    private suspend fun page(query: String, offset: Int, language: String? = null): CatalogResult {
        val url = withMetadata(endpoint.newBuilder()).addQueryParameter("limit", "100")
            .addQueryParameter("offset", offset.toString()).contentRatings()
            .apply {
                if (query.isNotBlank()) addQueryParameter("title", query.trim())
                else addQueryParameter("order[createdAt]", if (language == null) "asc" else "desc")
                language?.let(ReadingLanguages::mangaDexLocales).orEmpty().forEach { addQueryParameter("availableTranslatedLanguage[]", it) }
            }
            .build()
        val fetched = fetchPublic(client, url.toString(), "application/json", 8_000_000L, sameHostRedirects = true)
        if (fetched.status != Status.OK) return CatalogResult(source, emptyList(), fetched.status, fetched.reason)
        return try {
            val payload = JSONObject(fetched.body)
            val data = payload.getJSONArray("data")
            val rows = data.objects().mapNotNull { parseWork(it, language) }.filterNot(MangaDexSupport::hidden)
            val next = (offset + data.length()).takeIf { data.length() > 0 && it < payload.optInt("total") }
            CatalogResult(source, CatalogPolicy.unique(rows), Status.OK, next = next?.toString())
        } catch (_: org.json.JSONException) {
            CatalogResult(source, emptyList(), Status.ERROR, "Invalid catalog response")
        }
    }

    override suspend fun metadata(work: Work): CatalogResult {
        val id = MangaDexSupport.workId(work) ?: return CatalogResult(source, emptyList(), Status.ERROR)
        val url = withMetadata(endpoint.newBuilder().addPathSegment(id)).build()
        val fetch = fetchPublic(client, url.toString(), "application/json", sameHostRedirects = true)
        if (fetch.status != Status.OK) return CatalogResult(source, emptyList(), fetch.status, fetch.reason)
        val refreshed = runCatching { parseWork(JSONObject(fetch.body).getJSONObject("data"), work.language) }.getOrNull()
            ?.takeIf { MangaDexSupport.workId(it) == id }?.copy(url = work.url)
            ?: return CatalogResult(source, emptyList(), Status.ERROR, "Invalid work metadata")
        return CatalogResult(source, listOf(refreshed), Status.OK)
    }

    suspend fun refreshKnown(works: List<Work>): List<Work> {
        val known = works.mapNotNull { w -> MangaDexSupport.workId(w)?.let { it to w } }.groupBy({ it.first }, { it.second })
        return known.keys.chunked(40).flatMap { ids ->
            val url = withMetadata(endpoint.newBuilder().addQueryParameter("limit", ids.size.toString()))
                .apply {
                    ids.forEach { addQueryParameter("ids[]", it) }
                }.contentRatings().build()
            val fetch = fetchPublic(client, url.toString(), "application/json", 8_000_000L, sameHostRedirects = true)
            if (fetch.status != Status.OK) emptyList() else {
                val rows = runCatching { JSONObject(fetch.body).getJSONArray("data").objects() }.getOrDefault(emptyList())
                rows.mapNotNull { parseWork(it) }.flatMap { updated ->
                    known[MangaDexSupport.workId(updated)].orEmpty().map { old -> updated.copy(url = old.url) }
                }
            }
        }
    }

    override suspend fun inspect(work: Work) = inspect(work) {}

    override suspend fun inspect(work: Work, onPreview: suspend (WorkInspection) -> Unit): WorkInspection {
        val updated = metadata(work).works.firstOrNull()?.let { CatalogPolicy.mergeMetadata(work, it) } ?: work
        if (MangaDexSupport.hidden(updated)) {
            return WorkInspection(updated, ChapterResult(emptyList(), Status.EMPTY, true, MangaDexSupport.externalReaderReason))
        }
        val index = chapterFeed(MangaDexSupport.workId(updated) ?: return WorkInspection(updated,
            ChapterResult(emptyList(), Status.ERROR, false, "Invalid work ID"))) { first ->
            onPreview(WorkInspection(updated, first))
        }
        val classified = when {
            index.chapters.isNotEmpty() -> MangaDexSupport.nativeAvailable(updated)
            index.complete && (index.reason == MangaDexSupport.externalReaderReason ||
                MangaDexSupport.hasExternalPublication(updated)) -> MangaDexSupport.externalOnly(updated)
            else -> updated
        }
        return WorkInspection(classified, index)
    }

    override suspend fun chapters(work: Work): ChapterResult {
        val id = MangaDexSupport.workId(work)
            ?: return ChapterResult(emptyList(), Status.ERROR, false, "Invalid work ID")
        return chapterFeed(id)
    }

    private suspend fun chapterFeed(id: String, onPreview: suspend (ChapterResult) -> Unit = {}): ChapterResult {
        val found = mutableListOf<ChapterLink>()
        var offset = 0
        var external = false
        var previewSent = false
        repeat(21) {
            val pageSize = if (offset == 0) 100 else (10_000 - offset).coerceIn(1, 500)
            val url = "https://api.mangadex.org/manga/$id/feed".toHttpUrl().newBuilder()
                .addQueryParameter("limit",pageSize.toString()).addQueryParameter("offset",offset.toString())
                .addQueryParameter("order[volume]","asc").addQueryParameter("order[chapter]","asc")
                // With no external filter MangaDex returns both native and linked chapters.
                .contentRatings()
                .build()
            val fetched=fetchPublic(client,url.toString(),"application/json",sameHostRedirects=true)
            if(fetched.status!=Status.OK) return ChapterResult(ChapterOrder.sorted(found),fetched.status,false,fetched.reason)
            try {
                val json=JSONObject(fetched.body);val data=json.getJSONArray("data")
                for(i in 0 until data.length()){
                    val row=data.getJSONObject(i);val cid=row.getString("id");val a=row.getJSONObject("attributes")
                    fun field(k:String)=if(a.isNull(k))null else a.optString(k).takeIf{it.isNotBlank()}
                    val externalUrl = field("externalUrl")
                    if (externalUrl != null) {
                        val link = MangaDexSupport.externalChapter(externalUrl, field("title").orEmpty(),
                            field("chapter"), field("volume"), field("translatedLanguage"))
                        if (link == null) external = true else found.add(link)
                        continue
                    }
                    if (!MangaDexSupport.uuid.matches(cid) || a.optInt("pages", 0) <= 0) continue
                    found.add(ChapterLink(cid,field("title").orEmpty(),field("chapter"),field("volume"),field("translatedLanguage"),"https://mangadex.org/chapter/$cid",source.name,a.optInt("pages").takeIf{it>0}))
                }
                offset+=data.length()
                if (data.length() == 0 && offset < json.optInt("total", offset))
                    return ChapterResult(ChapterOrder.sorted(found), if (found.isEmpty()) Status.ERROR else Status.OK,
                        false, "MangaDex returned an empty page before the end of the feed")
                if(data.length()==0 || offset>=json.optInt("total",offset))
                    return ChapterResult(ChapterOrder.sorted(found),if(found.isEmpty())Status.EMPTY else Status.OK,true,
                        if (found.isEmpty() && external) MangaDexSupport.externalReaderReason else null)
                if (!previewSent && found.isNotEmpty()) {
                    previewSent = true
                    onPreview(ChapterResult(ChapterOrder.sorted(found), Status.OK, false))
                }
            } catch(e:CancellationException){throw e}
              catch(_:Exception){return ChapterResult(found,Status.ERROR,false,"Invalid feed")}
            if (offset >= 10_000) return ChapterResult(ChapterOrder.sorted(found), Status.OK, false, "MangaDex feed limit reached")
            delay(350)
        }
        return ChapterResult(ChapterOrder.sorted(found),Status.OK,false,"Page budget reached")
    }
}
class WrapperExtractor(cacheDirectory: File? = null, allowAdult: Boolean = false) {
    private val client = OkHttpClient.Builder().callTimeout(12, TimeUnit.SECONDS)
        .followRedirects(false).followSslRedirects(false)
        .apply { cacheDirectory?.let { cache(Cache(it, 16L * 1024 * 1024)) } }.build()
    internal val adapters = Sources.preferred.map {
        when (it.name) {
            "MangaDex" -> MangaDexExtractor(client, allowAdult)
            "ZonaTMO" -> TmoExtractor(it, client)
            "AnimeBbg" -> AnimeBbgExtractor(it, client)
            in RegionalCatalog.names -> RegionalCatalog(it, client)
            else -> PublicHtmlExtractor(it, client)
        }
    }
    private val limit = Semaphore(3)
    private val titleLookup = PublishedTitleLookup()
    private val inspectLimit = Semaphore(3)
    private val searchLimit = Semaphore(6)
    private val webtoonSearchLimit = Semaphore(4)
    private val lastGood = object : LinkedHashMap<String, List<Work>>(64, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String,List<Work>>?) = size > 64
    }
    suspend fun search(query: String, onResult: suspend (CatalogResult) -> Unit) = supervisorScope {
        adapters.map { adapter -> async {
            limit.withPermit {
                val result=try { adapter.search(query) } catch(e:CancellationException){throw e}
                    catch(_:Exception){CatalogResult(adapter.source,emptyList(),Status.ERROR,"Source failure")}
                val key=adapter.source.name+"|"+CatalogPolicy.normalize(query)
                val final=synchronized(lastGood) {
                    if(result.status==Status.OK || result.status==Status.EMPTY) {lastGood[key]=result.works;result}
                    else if(result.status==Status.ERROR) lastGood[key]?.let{result.copy(works=it,cached=true)}?:result
                    else result
                }
                onResult(final)
                final
            }
        } }.awaitAll()
    }
    internal suspend fun discoveryPage(source:Source,query:String?,cursor:String?, language: String? = null):CatalogResult {
        val adapter=adapters.firstOrNull{it.source==source}
            ?:return CatalogResult(source,emptyList(),Status.ERROR,"Unknown source")
        val permits = when {
            query.isNullOrBlank() -> limit
            source.name == "WEBTOON" -> webtoonSearchLimit
            else -> searchLimit
        }
        return permits.withPermit {
            withContext(Dispatchers.Default) { try {
                val page = when {
                    language != null && !ReadingLanguages.sourceSupports(source, language) ->
                        CatalogResult(source, emptyList(), Status.EMPTY)
                    language != null && adapter is MangaDexExtractor -> adapter.localizedPage(query, cursor, language)
                    language != null && source.name == "WEBTOON" && adapter is PublicHtmlExtractor ->
                        adapter.localizedPage(query, cursor, language)
                    query == null -> adapter.catalog(cursor)
                    else -> adapter.searchPage(query, cursor)
                }
                if (language == null) page else page.copy(works = page.works.mapNotNull { ReadingLanguages.forDiscovery(it, language) })
            }
            catch(e:CancellationException){throw e}
            catch(_:Exception){CatalogResult(source,emptyList(),Status.ERROR,"Source failure")}
            }
        }
    }
    internal suspend fun searchDiscovery(source: Source, query: String?, cursor: String?, locale: String): CatalogResult {
        if (source.name != "WEBTOON" || query.isNullOrBlank() || cursor != null) {
            val language = locale.takeIf { source.name != "MangaDex" && ReadingLanguages.sourceSupports(source, it) }
            return discoveryPage(source, query, cursor, language)
        }
        val locales = ReadingLanguages.searchWebtoonLanguages(query, locale)
        return coroutineScope {
            val pages = locales.map { language -> async { withTimeoutOrNull(3_200) { discoveryPage(source, query, null, language) } } }.awaitAll().filterNotNull()
            val works = CatalogPolicy.unique(pages.flatMap(CatalogResult::works))
            val outcome = when {
                works.isNotEmpty() -> Status.OK
                pages.any { it.status == Status.EMPTY || it.status == Status.OK } -> Status.EMPTY
                else -> pages.firstOrNull()?.status ?: Status.EMPTY
            }
            CatalogResult(source, works, outcome)
        }
    }

    internal suspend fun relatedEditions(source: Source, anchor: Work, language: String, publishedNames: List<String> = emptyList()): List<Work> {
        val officialSlug = WorkReferences.webtoonSeries(anchor.url)?.substringAfter(':')?.replace('-', ' ')
        val queries = (listOfNotNull(officialSlug, anchor.title) + publishedNames.take(3) + anchor.aliases +
            EditionCompatibility.aliases(anchor)).filter(PublishedTitle::valid)
            .distinctBy(CatalogPolicy::titleKey).take(4)
        for (query in queries) {
            val page = discoveryPage(source, query, null, if (source.name == "MangaDex") null else language)
            if (page.status == Status.BLOCKED || page.status == Status.ERROR) return emptyList()
            val matches = page.works.filter { EditionCompatibility.possibleWork(anchor, it) }
            if (matches.isNotEmpty()) return matches.take(3)
        }
        return emptyList()
    }

    /** Search each public catalog independently. A connection failure in one locale never prunes another. */
    internal suspend fun discoverEditions(anchor: Work, preferred: String, known: List<Work>,
        onMatches: suspend (List<Work>, Work) -> Unit) = supervisorScope {
        val seeds = known.filter { EditionCompatibility.sameWork(anchor, it) }
        val original = anchor.copy(aliases = (anchor.aliases + seeds.flatMap { listOf(it.title) + it.aliases }).distinct())
        val lookup = async { withTimeoutOrNull(6_000) { titleLookup.names(original) } }
        val prioritize = compareBy<Pair<Source, String>> { if (ReadingLanguages.same(it.second, preferred)) 0 else 1 }
        val jobs = Sources.preferred.flatMap { source ->
            ReadingLanguages.editionSearches(source, preferred).map { source to it }
        }.sortedWith(prioritize)
        jobs.map { (source, locale) -> launch {
            val sameCatalog = (seeds + anchor).any {
                val editionLanguage = if (source.name == "WEBTOON") ReadingLanguages.webtoonLanguage(it.url) else it.language
                it.source == source.name && (source.name == "MangaDex" || ReadingLanguages.same(editionLanguage, locale))
            }
            if (sameCatalog) return@launch
            val matches = withTimeoutOrNull(9_000) { relatedEditions(source, original, locale) }.orEmpty()
            if (matches.isNotEmpty()) {
                onMatches(matches, original)
            } else {
                val published = lookup.await()?.forLanguage(locale).orEmpty()
                    .filterNot { CatalogPolicy.titleKey(it) in EditionCompatibility.titles(original) }.take(3)
                if (published.isNotEmpty()) {
                    val named = original.copy(aliases = (original.aliases + published).distinct())
                    val editions = withTimeoutOrNull(8_000) { relatedEditions(source, named, locale, published) }.orEmpty()
                    if (editions.isNotEmpty()) onMatches(editions, named)
                }
            }
        } }.joinAll()
    }

    internal suspend fun publicRankings():List<Work> = supervisorScope{
        adapters.filter{it.source.name in setOf("ZonaTMO")}.map{adapter->async{
            limit.withPermit{
                try{adapter.popular().works.filter{CatalogPolicy.popularityRank(it)!=null&&PublishedTitle.valid(it.title)}}
                catch(ex:CancellationException){throw ex}catch(_:Exception){emptyList<Work>()}
            }
        }}.awaitAll().flatten()
    }
    internal suspend fun refreshMangaDexMetadata(works: List<Work>): List<Work> =
        adapters.filterIsInstance<MangaDexExtractor>().single().refreshKnown(works)

    suspend fun chapters(work:Work): ChapterResult = inspect(work).chapters
    internal suspend fun inspect(work: Work, onPreview: suspend (WorkInspection) -> Unit = {}): WorkInspection {
        if (work.source.startsWith("Web · ") && WebPublic.owner(work.url,work.source) != null)
            return withContext(Dispatchers.IO) { WebComics.inspect(work) }
        val adapter=adapters.firstOrNull{it.source.name==work.source && Sources.match(work.url)?.name==work.source}
            ?: return WorkInspection(work, ChapterResult(emptyList(),Status.ERROR,false,"Invalid source"))
        val caller = currentCoroutineContext().minusKey(Job)
        return inspectLimit.withPermit {
            withContext(Dispatchers.Default) {
                adapter.inspect(work) { result -> withContext(caller) { onPreview(result) } }
            }
        }
    }
    internal suspend fun firstChapters(work: Work): List<ChapterLink> {
        val source = Sources.match(work.url)?.takeIf { it.name == "WEBTOON" && it.name == work.source } ?: return emptyList()
        val series = fetchPublic(client, work.url, "text/html")
        if (series.status != Status.OK) return emptyList()
        return EpisodeIndex.parse(series.body, work, source)
    }

    fun homepage(url: String): String? = Sources.match(url)?.root
}
