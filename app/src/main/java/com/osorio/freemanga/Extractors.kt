package com.osorio.freemanga

import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.Cache
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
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
        Source("KuManga", "https://www.kumanga.com/"),
        Source("Manga Oni", "https://manga-oni.com/"),
        Source("MangaVault", "https://mangavault.lat/"),
        Source("MangaDex", "https://mangadex.org/"),
        Source("Uchuujin Mangas", "https://uchuujinmangas.com/"),
        Source("ZonaTMO", "https://zonatmo.org/"),
        Source("WEBTOON", "https://www.webtoons.com/"),
        Source("MGeko", "https://www.mgeko.cc/"),
        Source("NovelCool", "https://www.novelcool.com/"),
    )
    // Snapshot IDs are part of the server protocol, not array offsets. Never renumber.
    private val slots=mapOf("KuManga" to 0,"Manga Oni" to 1,"MangaVault" to 2,"MangaDex" to 4,
        "Uchuujin Mangas" to 5,"ZonaTMO" to 11,"WEBTOON" to 12,"MGeko" to 13,"NovelCool" to 14)
    fun snapshotId(source:Source)=slots.getValue(source.name)
    // KuManga's homepage publishes both individual chapter links and series links.
    // Reject known reader routes without discarding previously valid series URLs.
    fun isCatalogWork(work:Work):Boolean {
        if(match(work.url)?.name!=work.source)return false
        if(work.source!="KuManga")return true
        val path=work.url.toHttpUrlOrNull()?.encodedPath?:return false
        return path.startsWith("/manga/")&&!Regex("(?i)/manga/(?:c|leer|reader|chapter)/.+").matches(path)
    }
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
    val verified: Boolean = false, val synopsis:String? = null,
    val availableLanguages:List<String> = emptyList(), val localizedTitles:Map<String,String> = emptyMap())
/** Publication/translation language, not the language of a title string or UI. */
internal object DiscoveryLanguage {
    fun base(raw:String?)=when(val lang=raw.orEmpty().trim().lowercase(Locale.ROOT).replace('_','-').substringBefore('-')){
        "eng"->"en";"spa"->"es";"por"->"pt";else->lang
    }
    private val fixed=mapOf("KuManga" to "es","Manga Oni" to "es","MangaVault" to "es",
        "Uchuujin Mangas" to "es","ZonaTMO" to "es","MGeko" to "en","NovelCool" to "en")
    fun sourceAllowed(source:Source,language:String)=fixed[source.name]?.let{it==base(language)}?:true
    fun published(source:String,url:String,declared:String?):String? {
        if(source=="WEBTOON")return url.toHttpUrlOrNull()?.pathSegments?.firstOrNull()
            ?.takeIf{base(it) in setOf("en","es","pt","fr","de","id","th","zh")}
        return fixed[source]?:declared?.takeIf{it.isNotBlank()}
    }
    /** Only link an old title to a different source using a distinctive exact title/alias
     * and no conflicting published creators. Do not invent translated titles. */
    fun samePublishedTitle(a:Work,b:Work):Boolean{
        val names=PublishedTitleAliases.names(a).map(CatalogPolicy::titleKey).filter(PublishedTitleAliases::distinctive).toSet()
        val shared=names.intersect(PublishedTitleAliases.names(b).map(CatalogPolicy::titleKey).toSet())
        if(shared.isEmpty())return false
        val authors=a.artists.map(CatalogPolicy::titleKey).filter{it.isNotBlank()}.toSet()
        val other=b.artists.map(CatalogPolicy::titleKey).filter{it.isNotBlank()}.toSet()
        return authors.isEmpty()||other.isEmpty()||authors.intersect(other).isNotEmpty()
    }
    // Preserve both Portuguese variants when building a reader index.
    fun readerEditions(w:Work,language:String):List<Work>{
        val target=base(language)
        if(w.source!="MangaDex")return listOfNotNull(project(w,target))
        val variants=w.availableLanguages.filter{base(it)==target}.distinct()
        val projected=project(w,target)
        return if(projected==null)emptyList() else variants.map{variant->
            projected.copy(language=variant,title=w.localizedTitles[variant]?:projected.title)
        }
    }
    fun discoveryProject(w:Work,language:String):Work?{
        if(PublishedExternalReader.excluded(w))return null
        return project(w,language)
    }
    fun project(w:Work,language:String):Work?{
        val target=base(language)
        if(w.source=="MangaDex"){
            val edition=(if(target=="pt")w.availableLanguages.firstOrNull{it=="pt-br"} else null)
                ?:w.availableLanguages.firstOrNull{base(it)==target}?:return null
            val title=w.localizedTitles[edition]?:w.localizedTitles[target]
                ?:w.localizedTitles.entries.firstOrNull{base(it.key)==target}?.value?:w.title
            return w.copy(title=title,language=edition,aliases=(w.aliases+w.title).filter{it!=title}.distinct())
        }
        val actual=published(w.source,w.url,w.language)
        return if(base(actual)==target)w.copy(language=actual) else null
    }
}
enum class Status { OK, EMPTY, BLOCKED, ERROR }
data class CatalogResult(val source: Source, val works: List<Work>, val status: Status,
    val reason: String? = null, val cached: Boolean = false, val next: String? = null)
data class ChapterLink(val id: String, val title: String, val number: String?, val volume: String?,
    val language: String?, val url: String, val source: String, val expectedPages: Int? = null)
data class ChapterResult(val chapters: List<ChapterLink>, val status: Status, val complete: Boolean,
    val reason: String? = null, val externalChapters:List<PublishedExternalChapter> = emptyList())

data class PublishedExternalChapter(val title:String,val number:String?,val language:String?,val url:String,
    val id:String="",val volume:String?=null)
internal object PublishedExternalReader{
    private val publishers=mapOf(
        "mangaplus.shueisha.co.jp" to "MANGA Plus","kodansha.us" to "Kodansha",
        "azuki.co" to "Omoi","omoi.com" to "Omoi",
        "comikey.com" to "Comikey","br.comikey.com" to "Comikey Brasil",
        "mangaup.com" to "MANGA UP!","global.manga-up.com" to "MANGA UP!",
        "webtoons.com" to "WEBTOON")
    // Backward-compatible metadata flags in a non-ranking key namespace.
    private const val checked="publisher:checked"
    private const val viz="publisher:viz"
    private const val kmanga="publisher:kmanga"
    // Version 2 revisits existing records previously checked only for VIZ.
    private const val policyVersion=2
    fun needsPublisherCheck(w:Work)=w.source=="MangaDex"&&(w.ranks[checked]?:0)<policyVersion
    fun excluded(w:Work)=w.ranks[viz]==1||w.ranks[kmanga]==1||excludedUrl(w.url)
    fun excludedUrl(url:String)=Sources.host(url) in setOf("viz.com","shonenjump.com","kmanga.kodansha.com")
    fun publisherFlags(official:String?):Map<String,Int> = when(Sources.host(official.orEmpty())){
        "viz.com","shonenjump.com"->mapOf(checked to policyVersion,viz to 1)
        "kmanga.kodansha.com"->mapOf(checked to policyVersion,kmanga to 1)
        else->mapOf(checked to policyVersion)
    }
    fun mergeFlags(previous:Map<String,Int>,incoming:Map<String,Int>,merged:Map<String,Int>):Map<String,Int>{
        val version=incoming[checked]?:0
        val prior=previous[checked]?:0
        // Older or incomplete snapshots cannot overwrite a newer publisher check.
        val authoritative=if(version>=prior&&version>0)incoming else previous
        return (merged-checked-viz-kmanga)+authoritative.filterKeys{it==checked||it==viz||it==kmanga}
    }
    fun allowed(url:String):Boolean{
        val host=Sources.host(url)?:return false
        if(excludedUrl(url))return false
        return host in publishers||Sources.match(url)?.name?.let{it!="MangaDex"}==true
    }
    fun provider(url:String)=publishers[Sources.host(url)]?:Sources.match(url)?.name?:Sources.host(url).orEmpty()
    // Reuse only a configured native reader; publisher-only links stay on their
    // official site, with its own subscriptions, regions and login restrictions.
    fun nativeChapter(chapter:PublishedExternalChapter):ChapterLink?{
        if(!allowed(chapter.url))return null
        val source=Sources.match(chapter.url)?.takeIf{it.name!="MangaDex"}?:return null
        val path=chapter.url.toHttpUrlOrNull()?.encodedPath.orEmpty()
        if(source.name=="WEBTOON"&&!path.endsWith("/viewer"))return null
        if(source.name!="WEBTOON"&&!Regex("(?i)(chapter|capitulo|capítulo|/leer/|/reader/|/ch-|/c/|/lectura/)").containsMatchIn(path))return null
        return ChapterLink(chapter.id.ifBlank{CatalogPolicy.canonical(chapter.url)},chapter.title,
            chapter.number,chapter.volume,chapter.language,chapter.url,source.name)
    }
    fun permitsNavigation(initial:String,target:String):Boolean{
        if(!allowed(initial)||!allowed(target))return false
        val from=Sources.host(initial);val to=Sources.host(target)
        if(from==to)return true
        return (from=="azuki.co"&&to=="omoi.com")||
            (from=="mangaup.com"&&to=="global.manga-up.com")||
            (from=="comikey.com"&&to=="br.comikey.com")
    }
}

internal data class WorkInspection(val work: Work, val chapters: ChapterResult)

/** Dated positions in real, ordered publisher listings. Stored in the existing
 * ranks map for backward-compatible metadata snapshots, not inferred from import time. */
internal object DiscoveryRanking{
    private const val RECENT="recent:"
    private const val POPULAR="popular:"
    fun today()=java.time.LocalDate.now(java.time.ZoneOffset.UTC)
    private fun date(key:String)=runCatching{java.time.LocalDate.parse(key.substringAfter(':'))}.getOrNull()
    private fun fresh(key:String,day:java.time.LocalDate):Boolean{
        val d=date(key)?:return false
        return !d.isAfter(day)&&!d.isBefore(day.minusDays(14))
    }
    fun stamp(rows:List<Work>,kind:String,offset:Int=0,day:java.time.LocalDate=today()):List<Work>{
        require(kind=="recent"||kind=="popular")
        return rows.mapIndexed{i,w->w.copy(ranks=merge(w.ranks,mapOf("$kind:$day" to offset+i+1),day))}
    }
    fun merge(a:Map<String,Int>,b:Map<String,Int>,day:java.time.LocalDate=today()):Map<String,Int>{
        val combined=a+b
        val output=combined.filterKeys{!it.startsWith(RECENT)&&!it.startsWith(POPULAR)}.toMutableMap()
        for(prefix in listOf(RECENT,POPULAR)){
            val latest=combined.keys.filter{it.startsWith(prefix)&&date(it)?.let{d->!d.isAfter(day)}==true}.maxOrNull()?:continue
            val n=listOfNotNull(a[latest],b[latest]).filter{it>0}.minOrNull()?:continue
            output[latest]=n
        }
        return output
    }
    fun popularity(w:Work,day:java.time.LocalDate=today()):Int?=
        w.ranks.filterKeys{it.startsWith(POPULAR)&&fresh(it,day)}.values.filter{it>0}.minOrNull()
    fun score(w:Work,day:java.time.LocalDate=today()):Double =
        w.ranks.filterKeys{(it.startsWith(RECENT)||it.startsWith(POPULAR))&&fresh(it,day)}.entries
            .filter{it.value>0}.maxOfOrNull{(key,rank)->
                val age=java.time.temporal.ChronoUnit.DAYS.between(date(key)!!,day).toDouble()
                1.0/(1.0+rank/25.0)/(1.0+age/3.0)
            }?:0.0
    fun combine(rows:List<Work>):List<Work>{
        val map=linkedMapOf<String,Work>()
        for(w in rows){
            val key=CatalogPolicy.canonical(w.url)
            map[key]=map[key]?.let{CatalogPolicy.mergeMetadata(it,w)}?:w
        }
        return map.values.toList()
    }
    // Only genuine publisher rankings; never present an unranked title as popular.
    // A language-filtered feed window may contain no popularity ranks at all.
    fun featuredForLanguage(window:List<Work>,archive:List<Work>,language:String,
        previous:List<Work> = emptyList(),limit:Int=20):List<Work>{
        val pool=combine(window+archive).mapNotNull{DiscoveryLanguage.discoveryProject(it,language)}
        val preferred=window.map{CatalogPolicy.canonical(it.url)}.toHashSet()
        val seen=previous.map{CatalogPolicy.canonical(it.url)}.toHashSet()
        val ranked=pool.filter{score(it)>0}
        val popular=ranked.filter{popularity(it)!=null}
        val recent=ranked.filter{popularity(it)==null}
        fun order(rows:List<Work>)=rows.sortedWith(compareBy<Work>{CatalogPolicy.canonical(it.url) in seen}
            .thenByDescending{CatalogPolicy.canonical(it.url) in preferred}
            .thenByDescending{score(it)})
        return (order(popular)+order(recent)).take(limit)
    }
    fun historicalPopularity(w:Work):Int?=w.ranks.filterKeys{it.startsWith(POPULAR)&&date(it)!=null}.values.filter{it>0}.minOrNull()
    // Do not invent popularity. Prefer the latest saved genuine ranks and otherwise
    // show clearly labelled catalog recommendations until sources publish rankings.
    fun featuredFallback(rows:List<Work>,language:String,previous:List<Work>,limit:Int):List<Work>{
        val pool=combine(rows).mapNotNull{DiscoveryLanguage.discoveryProject(it,language)}
        val seen=previous.map{CatalogPolicy.canonical(it.url)}.toHashSet()
        val historical=pool.filter{historicalPopularity(it)!=null}
        val candidates=historical.ifEmpty{pool.filter{it.cover!=null}.ifEmpty{pool}}
        return candidates.sortedWith(compareBy<Work>{CatalogPolicy.canonical(it.url) in seen}
            .thenByDescending{it.ranks.keys.filter{key->key.startsWith(POPULAR)}.maxOrNull().orEmpty()}
            .thenBy{historicalPopularity(it)?:Int.MAX_VALUE}).take(limit)
    }
    fun ordered(rows:List<Work>):List<Work>{
        val day=today()
        return rows.map{it to score(it,day)}.sortedByDescending{it.second}.map{it.first}
    }
    // Rotate genuine publisher-ranked candidates first; never pin the same anchors.
    // Previous window is a preference, not a permanent blacklist when the pool is exhausted.
    fun window(featured:List<Work>,directory:List<Work>,cycle:Long,limit:Int=125,
        previous:List<Work> = emptyList()):List<Work>{
        if(limit<=0)return emptyList()
        val pool=ordered(combine(featured+directory).filterNot(PublishedExternalReader::excluded))
        val previousKeys=previous.map{CatalogPolicy.canonical(it.url)}.toHashSet()
        val ranked=pool.filter{score(it)>0}
        val unknown=pool.filter{score(it)==0.0}
        fun rotate(rows:List<Work>,count:Int):List<Work>{
            if(rows.isEmpty()||count<=0)return emptyList()
            val start=Math.floorMod(cycle*count,rows.size.toLong()).toInt()
            return List(rows.size){rows[(start+it)%rows.size]}
                .sortedBy{CatalogPolicy.canonical(it.url) in previousKeys}.take(count)
        }
        // Keep enough ranked candidates in reserve for subsequent refreshes.
        val quota=if(ranked.size<=1)ranked.size else minOf(limit, maxOf(1,minOf(48,ranked.size/2)))
        val selected=rotate(ranked,quota)
        val keys=selected.map{CatalogPolicy.canonical(it.url)}.toHashSet()
        val unseenRanked=ranked.filter{CatalogPolicy.canonical(it.url) !in keys &&
            CatalogPolicy.canonical(it.url) !in previousKeys}
        // On a refresh prefer additional unseen ranked works, then other published directory records.
        val extra=if(previous.isEmpty())emptyList() else rotate(unseenRanked, (quota-selected.count{CatalogPolicy.canonical(it.url) !in previousKeys}).coerceAtLeast(0))
        val primary=combine(selected+extra)
        return ordered(combine(primary+rotate(unknown,limit-primary.size))).take(limit)
    }
    private val latestLabels=setOf("ultimas actualizaciones","ultimos capitulos","ultimos mangas","nuevos mangas","novedades","recientes","latest updates","latest releases","latest manga","recently updated","new releases","new originals","recent updates","latest chapters","latest comics","recently released","ultimas novidades","atualizacoes recentes","ultimos lancamentos","novos mangas")
    private val popularLabels=setOf("populares","mas populares","en tendencia","tendencias","popular","popular manga","most popular","trending","top manga","ranking","most read","most viewed","top comics","popular series","mais populares","mais lidos","em alta")
    /** A heading explicitly labels a public list. Do not rank arbitrary homepage tiles. */
    fun fromHtml(doc:org.jsoup.nodes.Document,source:Source,parse:(String)->List<Work>):List<Work>{
        val output=mutableListOf<Work>()
        for(heading in doc.select("h1,h2,h3,h4,[role=heading]")){
            val title=CatalogPolicy.titleKey(heading.text())
            val kind=when(title){in latestLabels->"recent";in popularLabels->"popular";else->continue}
            val sections=heading.parents().take(3).filter{it.tagName() !in setOf("html","body","main","nav","aside","footer")}
            val list=sections.firstNotNullOfOrNull{section->
                if(section.select("h1,h2,h3,h4,[role=heading]").any{it!=heading&&CatalogPolicy.titleKey(it.text()) in (latestLabels+popularLabels)})null
                else parse(section.outerHtml()).takeIf{it.size in 2..150}
            }.orEmpty()
            output+=stamp(list,kind)
        }
        return combine(output)
    }
}

object CatalogPolicy {
    fun normalize(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFKC)
        .lowercase(Locale.ROOT).replace(Regex("\\s+"), " ").trim()
    internal fun searchKey(text: String): String = Normalizer.normalize(
        Normalizer.normalize(normalize(text), Normalizer.Form.NFD)
            .replace(Regex("(?<=\\p{IsLatin})\\p{M}+"), ""), Normalizer.Form.NFC)
    // Search normalization is separate from stored titles and genre matching.
    internal fun titleKey(raw:String):String = searchKey(raw)
        .replace(Regex("['’‘ʼ`´]"),"")
        .replace(Regex("[^\\p{L}\\p{N}]+")," ").trim()
    private val smallWords=setOf("a","an","the","in","of","to","and","is","im","i","de","del","la","el","los","las","en","do","da","o","e")
    private fun distance(a:String,b:String):Int {
        if(kotlin.math.abs(a.length-b.length)>2)return 3
        var older=IntArray(b.length+1){it}
        var prev=older
        for(i in 1..a.length){
            val next=IntArray(b.length+1);next[0]=i
            for(j in 1..b.length){
                next[j]=minOf(prev[j]+1,next[j-1]+1,prev[j-1]+if(a[i-1]==b[j-1])0 else 1)
                if(i>1&&j>1&&a[i-1]==b[j-2]&&a[i-2]==b[j-1])next[j]=minOf(next[j],older[j-2]+1)
            }
            older=prev;prev=next
        }
        return prev[b.length]
    }
    internal fun titleScore(work:Work,query:String):Int =
        titleScoreKeys((listOf(work.title)+work.aliases).map{titleKey(it).take(240)},titleKey(query),query.isBlank())
    internal fun titleScoreKeys(keys:List<String>,normalizedQuery:String,blankQuery:Boolean=false):Int {
        val q=normalizedQuery.take(180)
        if(q.isBlank())return if(blankQuery)1 else 0
        val qWords=q.split(' ').filter{it.isNotBlank()}
        val significant=qWords.filter{it !in smallWords}.ifEmpty{qWords}
        return keys.maxOfOrNull{s->
            when {
                s==q -> 1000
                s.replace(" ","")==q.replace(" ","") -> 980
                s.startsWith(q+" ") -> 900
                s.contains(q) -> 850
                else -> {
                    val words=s.split(' ').filter{it.isNotBlank()}
                    val scores=significant.map{w->
                        if(words.any{it==w})100
                        else if(w.length>=3&&words.any{it.startsWith(w)})85
                        else if(w.length>=4&&words.any{v->distance(w,v)<=if(w.length>=8)2 else 1})65
                        else 0
                    }
                    if(scores.isEmpty()||scores.any{it==0})0
                    else if(significant.size==1&&scores.single()<100&&significant.single().length<4)0
                    else 400+scores.sum()/scores.size
                }
            }
        }?:0
    }
    fun titleMatches(work:Work,query:String):Boolean = titleScore(work,query)>0
    // Exact/alias, prefix and fuzzy title matches remain above metadata-only matches.
    // Metadata matches are deliberately separate from titleMatches (used by title-only parsers).
    internal fun discoverySearchScore(work:Work,query:String,title:Int=titleScore(work,query)):Int {
        val q=titleKey(query)
        if(q.isBlank()||title>=400)return title
        val artist=work.artists.map(::titleKey)
        val genres=(work.genres.flatMap(GenreTags::searchAliases)+work.genres+work.category).map(::titleKey)
        val tag=GenreTags.key(query)
        val meta=when{
            artist.any{it==q} || genres.any{it==q} || tag in GenreTags.keys(work.genres)->350
            q.length>=3 && (artist+genres).any{it.contains(q)}->300
            else->0
        }
        return maxOf(title,meta)
    }
    internal fun discoveryMatches(work:Work,query:String)=discoverySearchScore(work,query)>0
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
            ranks = PublishedExternalReader.mergeFlags(previous.ranks,incoming.ranks,DiscoveryRanking.merge(previous.ranks,incoming.ranks)),
            verified = previous.verified || incoming.verified,
            synopsis=preferred.synopsis?:other.synopsis,
            availableLanguages=incoming.availableLanguages.ifEmpty{previous.availableLanguages},
            localizedTitles=previous.localizedTitles+incoming.localizedTitles)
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
internal suspend fun fetchPublic(client:OkHttpClient,url:String,accept:String,maxBytes:Long=2_000_000L,
    sameHostRedirects:Boolean=false):Fetch=withContext(Dispatchers.IO){
    val origin=Sources.host(url)?:return@withContext Fetch(Status.ERROR,reason="Invalid HTTPS URL")
    // Always inspect each redirect before following it. No cookies, authorization,
    // browser impersonation, challenge solving or access-control retries.
    val transport=client.newBuilder().followRedirects(false).followSslRedirects(false).build()
    var current=url
    val visited=mutableSetOf<String>()
    for(hop in 0..4){
        if(!visited.add(current))return@withContext Fetch(Status.ERROR,reason="Redirect loop")
        try{
            var next:String?=null
            val result=transport.newCall(Request.Builder().url(current)
                .header("User-Agent","FreeManga/0.2 (public catalog client)")
                .header("Accept",accept).build()).execute().use{r->
                val challenge=r.header("cf-mitigated").equals("challenge",true)
                val code=r.code
                val server=if(r.header("server")?.contains("cloudflare",true)==true)" (Cloudflare response)" else ""
                if(challenge)return@use Fetch(Status.BLOCKED,reason="HTTP $code: Cloudflare challenge",finalUrl=current)
                if(code in setOf(301,302,303,307,308)){
                    val target=r.header("Location")?.let{r.request.url.resolve(it)?.toString()}
                    if(sameHostRedirects&&target!=null&&Sources.host(target)==origin&&hop<4){
                        next=target
                        return@use Fetch(Status.ERROR,reason="Redirect pending")
                    }
                    return@use Fetch(Status.ERROR,reason="HTTP $code: redirect not permitted or limit reached",finalUrl=current)
                }
                if(code in setOf(401,402,403,407,429,451))
                    return@use Fetch(Status.BLOCKED,reason="HTTP $code$server",finalUrl=current)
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
        catalog(cursor).let{it.copy(works=it.works.filter{w->CatalogPolicy.discoveryMatches(w,query)})}
    suspend fun metadata(work:Work):CatalogResult=CatalogResult(source,emptyList(),Status.EMPTY,"No metadata adapter")
    suspend fun popular(): CatalogResult = CatalogResult(source, emptyList(), Status.EMPTY)
    suspend fun featured():CatalogResult=popular()
    suspend fun inspect(work: Work): WorkInspection = WorkInspection(work, chapters(work))
    suspend fun inspectProgressive(work:Work,onPartial:suspend (ChapterResult)->Unit):WorkInspection=inspect(work)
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
        matches += page.works.filter { CatalogPolicy.discoveryMatches(it, query) }
        cursor = page.next
        if (cursor == null) return CatalogResult(source, CatalogPolicy.unique(matches), if (matches.isEmpty()) Status.EMPTY else Status.OK)
        delay(650)
    }
    reason = if (cursor != null) "Búsqueda parcial; el catálogo continúa importándose" else null
    return CatalogResult(source, CatalogPolicy.unique(matches), if (matches.isEmpty()) Status.EMPTY else Status.OK, reason)
}


internal data class CatalogProfile(val title:String,val tags:String,val labels:Set<String>,val entries:List<String> = emptyList())
internal object CatalogProfiles{
    private fun p(title:String,tags:String,vararg labels:String)=CatalogProfile(title,tags,labels.toSet())
    private val profiles=mapOf(
        "KuManga" to p(".manga-title, .title, h3, h4",".genres a, .genre","biblioteca","catalogo","mangas"),
        "Manga Oni" to p(".post-title, .manga-title, h3, h4","[rel=tag], .genre","mangas","catalogo","biblioteca"),
        "MangaVault" to p(".series-title, .manga-title, h3, h4",".genres a, .genre","catalogo","biblioteca","mangas"),
        "Uchuujin Mangas" to p(".post-title, .manga-title, h3, h4",".genres a, [rel=tag]","mangas","biblioteca","catalogo"),
        "MGeko" to p(".novel-title, .manga-title, h3, h4",".genres a, .genre","manga list","novels","manga","browse"),
        "NovelCool" to p(".novel-title, .novel-item-title, h3, h4",".genres a, .genre","novels","novel list","browse"),
        "WEBTOON" to CatalogProfile(".subj, .title_name, .title, h3, h4",".genre, .genre_name, [itemprop=genre]",emptySet(),
            listOf("en","es","pt","pt-br","fr","de","id","th","zh-hant").map{"https://www.webtoons.com/$it/originals"}),
    )
    fun get(source:Source)=profiles[source.name]?:p("h2, h3, h4, .title, .manga-title, .subj","[rel=tag], .genres a, .genre","biblioteca","catalogo")
}
internal object CatalogNavigation{
    fun next(doc:org.jsoup.nodes.Document,source:Source,current:String):String?{
        val base=current.toHttpUrlOrNull()?:return null
        fun path(s:String)=s.trimEnd('/').replace(Regex("/page/\\d+$"),"")
        return doc.select("a[rel=next], a.next.page-numbers, .pagination a[href], .paging a[href], .pager a[href]").firstOrNull{a->
            val label=CatalogPolicy.searchKey(a.text()).ifBlank{CatalogPolicy.searchKey(a.attr("aria-label"))}
            val url=a.absUrl("href");val target=url.toHttpUrlOrNull()
            val next=a.attr("rel").split(" ").contains("next")||a.hasClass("next")||label in setOf("next","siguiente","proximo","next page","pagina siguiente","›","»","→","다음")
            next&&target!=null&&Sources.match(url)==source&&CatalogPolicy.canonical(url)!=CatalogPolicy.canonical(current)&&path(target.encodedPath)==path(base.encodedPath)
        }?.absUrl("href")
    }
}
internal fun publishedChapterCount(doc:org.jsoup.nodes.Document,source:String):Int?{
    val explicit=doc.selectFirst("[data-total-chapters], [data-chapter-count]")?.let{
        it.attr("data-total-chapters").ifBlank{it.attr("data-chapter-count")}.toIntOrNull()?.takeIf{n->n>0}
    }
    if(explicit!=null||source!="MangaVault")return explicit
    return doc.select("h2,h3,h4").firstNotNullOfOrNull{
        Regex("""(?i)^\s*(?:cap[ií]tulos|chapters)\s*\(\s*(\d+)\s*\)\s*$""").matchEntire(it.text())
            ?.groupValues?.get(1)?.toIntOrNull()?.takeIf{n->n>0}
    }
}

internal fun publishedSynopsis(doc:org.jsoup.nodes.Document):String? =
    sequenceOf(doc.selectFirst(".summary_text, .description-summary, .manga-summary, .series-description, [itemprop=description]")?.text(),
        doc.selectFirst("meta[property=og:description], meta[name=description]")?.attr("content"))
        .filterNotNull().map{it.trim()}.firstOrNull{it.length>=20}?.take(2500)

internal suspend fun publicWorkMetadata(client:OkHttpClient,source:Source,work:Work):CatalogResult{
    if(Sources.match(work.url)!=source)return CatalogResult(source,emptyList(),Status.ERROR,"Invalid source")
    val response=fetchPublic(client,work.url,"text/html",8_000_000L,sameHostRedirects=true)
    if(response.status!=Status.OK)return CatalogResult(source,emptyList(),response.status,response.reason)
    val doc=Jsoup.parse(response.body,response.finalUrl?:work.url)
    val genres=doc.select(CatalogProfiles.get(source).tags+", .zt-hd__genre, .genre-chip, .manga-genres a, [itemprop=genre], meta[property=book:genre]")
        .map{it.attr("content").ifBlank{it.text()}.trim()}.filter{it.isNotBlank()&&it.length<=120}.distinct()
    val artists=doc.select("[itemprop=author], [itemprop=illustrator], .author-content a, .artist-content a").eachText().distinct()
    val ratings=doc.select("[itemprop=contentRating],meta[name=rating],[data-content-rating],[data-age-rating]").map{
        it.attr("content").ifBlank{it.attr("data-content-rating")}.ifBlank{it.attr("data-age-rating")}.ifBlank{it.text()}
    }.filter{it.isNotBlank()&&it.length<=60}
    val explicitAdult=doc.select("[data-adult=true],[data-adult=1],[data-nsfw=true],[data-nsfw=1]").isNotEmpty()
    return CatalogResult(source,listOf(work.copy(genres=(work.genres+genres+ratings+(if(explicitAdult)listOf("adult")else emptyList())).distinct(),artists=(work.artists+artists).distinct())),Status.OK,
        if(genres.isEmpty())"No explicit genre tags" else null)
}

internal class PublicHtmlExtractor(override val source: Source, private val client: OkHttpClient, private val discoveryLanguage:String?=null) : CatalogExtractor {
    override suspend fun search(query: String) = if(source.name=="WEBTOON"&&query.isNotBlank())searchPage(query,null) else searchPublishedCatalog(query)
    private val webtoonDirectories=java.util.concurrent.ConcurrentHashMap<String,Pair<Long,List<Work>>>()
    override suspend fun searchPage(query:String,cursor:String?):CatalogResult{
        if(source.name!="WEBTOON")return super.searchPage(query,cursor)
        // Search official published directories independently of the rotating feed.
        // Genres are only discovery partitions; final scoring uses title/aliases only.
        val genres=listOf("fantasy","romance","action","drama","comedy","slice-of-life","superhero","sci-fi","thriller","supernatural","mystery","sports","historical","heartwarming","horror","graphic-novel")
        val languages=discoveryLanguage?.let{if(it=="pt")listOf("pt","pt-br")else listOf(it)}?:listOf("en","es","pt","pt-br","fr","de","id","th","zh-hant")
        val paths=languages.map{"${source.root}$it/originals"}+languages.flatMap{lang->genres.map{"${source.root}$lang/genres/$it"}}
        val start=cursor?.toIntOrNull()?.coerceAtLeast(0)?:0
        if(start>=paths.size)return CatalogResult(source,emptyList(),Status.EMPTY)
        val selected=if(start==0)listOf(0,languages.size) else listOf(start)
        val matches=mutableListOf<Work>();var accessible=0;var reason:String?=null;var failure=Status.ERROR
        for(i in selected.filter{it<paths.size}){
            val url=paths[i]
            val now=System.currentTimeMillis()
            val cached=webtoonDirectories[url]?.takeIf{now-it.first<30*60*1000}
            val rows=if(cached!=null)cached.second else {
                val result=fetchPublic(client,url,"text/html",12_000_000L,sameHostRedirects=true)
                if(result.status!=Status.OK){
                    reason=result.reason;failure=result.status
                    if(result.status==Status.BLOCKED)return CatalogResult(source,matches,if(accessible>0)Status.OK else failure,reason)
                    continue
                }
                parse(result.body,source,"",result.finalUrl?:url).also{webtoonDirectories[url]=now to it}
            }
            accessible++
            matches+=rows.filter{CatalogPolicy.discoveryMatches(it,query)}
            if(i!=selected.last())delay(650)
        }
        val next=(start+1).let{if(it==languages.size)it+1 else it}.takeIf{it<paths.size}
        return CatalogResult(source,CatalogPolicy.unique(matches),if(accessible>0)Status.OK else failure,reason,next=next?.toString())
    }
    override suspend fun metadata(work:Work)=publicWorkMetadata(client,source,work)
    override suspend fun popular():CatalogResult{
        val url=if(source.name=="WEBTOON"&&discoveryLanguage!=null)"${source.root}$discoveryLanguage/" else source.root
        val r=fetchPublic(client,url,"text/html",12_000_000L,sameHostRedirects=true)
        if(r.status!=Status.OK)return CatalogResult(source,emptyList(),r.status,r.reason)
        val base=r.finalUrl?:url
        val doc=Jsoup.parse(r.body,base)
        val rows=DiscoveryRanking.fromHtml(doc,source){parse(it,source,"",base)}
        return CatalogResult(source,rows,if(rows.isEmpty())Status.EMPTY else Status.OK)
    }
    override suspend fun catalog(cursor:String?):CatalogResult{
        val profile=CatalogProfiles.get(source)
        val entries=if(source.name=="WEBTOON"&&discoveryLanguage!=null){
            (if(discoveryLanguage=="pt")listOf("pt","pt-br")else listOf(discoveryLanguage)).map{"${source.root}$it/originals"}
        }else profile.entries.ifEmpty{listOf(source.root)}
        val pending=if(cursor==null)entries else cursor.split("|").filter{Sources.match(it)==source}.distinct()
        val url=pending.firstOrNull()?:return CatalogResult(source,emptyList(),Status.EMPTY,"Invalid cursor")
        val fetched=fetchPublic(client,url,"text/html",12_000_000L,sameHostRedirects=true)
        if(fetched.status!=Status.OK)return CatalogResult(source,emptyList(),fetched.status,fetched.reason)
        val base=fetched.finalUrl?:url
        val doc=Jsoup.parse(fetched.body,base)
        val works=DiscoveryRanking.combine(parse(fetched.body,source,"",base)+
            DiscoveryRanking.fromHtml(doc,source){parse(it,source,"",base)})
        val queue=mutableListOf<String>()
        CatalogNavigation.next(doc,source,base)?.let{queue.add(it)}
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
    override suspend fun chapters(work: Work) = inspect(work).chapters

    override suspend fun inspect(work: Work): WorkInspection=inspectProgressive(work){}
    override suspend fun inspectProgressive(work:Work,onPartial:suspend (ChapterResult)->Unit): WorkInspection {
        if (Sources.match(work.url) != source) return WorkInspection(work, ChapterResult(emptyList(), Status.ERROR, false, "Invalid source"))
        if(!Sources.isCatalogWork(work))return WorkInspection(work,ChapterResult(emptyList(),Status.ERROR,false,"Link is not a series detail page"))
        val response = fetchPublic(client, work.url, "text/html",12_000_000L,sameHostRedirects=true)
        if(response.status != Status.OK) return WorkInspection(work, ChapterResult(emptyList(), response.status, false, response.reason))
        val base=response.finalUrl?:work.url
        val resolvedWork=work.copy(url=base)
        if(!Sources.isCatalogWork(resolvedWork))return WorkInspection(work,ChapterResult(emptyList(),Status.ERROR,false,"Redirect did not return a series detail page"))
        val doc = Jsoup.parse(response.body, base)
        val rows = EpisodeIndex.parse(response.body, resolvedWork, source).toMutableList()
        if(rows.isNotEmpty())onPartial(ChapterResult(ChapterOrder.sorted(rows),Status.OK,false))
        val visited = mutableSetOf(work.url,base)
        val workPath = base.toHttpUrlOrNull()?.encodedPath
        var next = CatalogNavigation.next(doc,source,base)
        var pagesRead=1
        var partialReason:String?=null
        while (next != null && workPath == next.toHttpUrlOrNull()?.encodedPath &&
            Sources.match(next) == source && visited.add(next) && pagesRead<100) {
            val page = fetchPublic(client, next, "text/html",12_000_000L,sameHostRedirects=true)
            if (page.status != Status.OK){partialReason=page.reason;break}
            val current=page.finalUrl?:next
            if(current.toHttpUrlOrNull()?.encodedPath!=workPath){partialReason="Chapter list redirect changed series path";break}
            rows += EpisodeIndex.parse(page.body, resolvedWork, source)
            if(rows.isNotEmpty())onPartial(ChapterResult(ChapterOrder.sorted(rows),Status.OK,false))
            next = CatalogNavigation.next(Jsoup.parse(page.body,current),source,current)
            pagesRead++
            if (next != null) delay(1000)
        }
        if(next!=null&&partialReason==null)partialReason="Chapter index continuation remains"
        val declaredTotal=publishedChapterCount(doc,source.name)
        if(source.name=="MangaVault"&&declaredTotal!=null&&rows.distinctBy(CatalogPolicy::chapterKey).size<declaredTotal){
            partialReason="Incomplete published index: "+rows.distinctBy(CatalogPolicy::chapterKey).size+" / "+declaredTotal
        }
        val lastPageRead=next==null&&partialReason==null&&declaredTotal!=null&&rows.distinctBy(CatalogPolicy::chapterKey).size==declaredTotal
        // The WEBTOON reader often publishes its full index in the episode menu.
        if (source.name == "WEBTOON") {
            val first = rows.firstOrNull { it.number == "1" }
            if (first != null) {
                val viewer = fetchPublic(client, first.url, "text/html", 8_000_000L)
                if (viewer.status == Status.OK) rows += EpisodeIndex.parse(viewer.body, work, source)
            }
        }
        val title = doc.selectFirst(ContentProfiles.get(source.name)?.title?.ifBlank{"main h1, h1"}?:"main h1, h1")
            ?.text()?.takeIf(PublishedTitle::valid) ?: work.title
        val cover = doc.selectFirst("meta[property=og:image]")?.absUrl("content")
            ?.takeIf(PublishedImages::validUrl) ?: work.cover
        val tags = doc.select("[rel=tag], .manga-genres a, .genres a, a[href*=/genre/]").eachText().distinct()
        val artists = doc.select("[itemprop=author], [itemprop=illustrator], .author-content a, .artist-content a").eachText().distinct()
        val type = doc.selectFirst("[itemprop=bookFormat], .book-type, .series-type")?.text().orEmpty()
        val result = work.copy(title = title, cover = cover, genres = tags.ifEmpty { work.genres },
            artists = artists.ifEmpty { work.artists }, category = type.ifBlank { work.category },
            aliases = (work.aliases + work.title + PublishedTitleAliases.fromDocument(doc)).filter { it != title }.distinct(), synopsis=publishedSynopsis(doc)?:work.synopsis)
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
                Work(name, url.substringBefore('#'), source.name, cover,
                    if(source.name=="WEBTOON")DiscoveryLanguage.published(source.name,url,lang) else lang?:DiscoveryLanguage.published(source.name,url,null),genres=a.select(profile.tags).eachText().distinct(),
                    artists=a.select("[itemprop=author], [itemprop=illustrator], .author-name, .artist-name").eachText().distinct())
                    .takeIf { Sources.isCatalogWork(it)&&CatalogPolicy.titleMatches(it, query) }
            })
        }
    }
}
internal class MangaDexExtractor(private val client: OkHttpClient, private val discoveryLanguage:String?=null) : CatalogExtractor {
    override val source = Sources.all.first { it.name == "MangaDex" }
    override suspend fun search(query: String) = page(query, 0)
    override suspend fun searchPage(query:String,cursor:String?):CatalogResult{
        // Native title search first; also scan the real ranked directory for metadata matches.
        // The independent cursor keeps exact-title pagination available.
        val parts=cursor?.split(":")
        val titleOffset=parts?.getOrNull(0)?.toIntOrNull()?:if(cursor==null)0 else -1
        val browseOffset=parts?.getOrNull(1)?.toIntOrNull()?:if(cursor==null)0 else -1
        val title=if(titleOffset>=0)page(query,titleOffset) else null
        if(title?.status==Status.BLOCKED)return title
        if(title!=null&&browseOffset>=0)delay(650)
        val browse=if(browseOffset>=0){
            val actualOffset=(browseOffset/2)*100
            page("",actualOffset,if(browseOffset%2==0)"latestUploadedChapter" else "followedCount")
        }else null
        val rows=DiscoveryRanking.combine(title?.works.orEmpty()+browse?.works.orEmpty())
            .filter{CatalogPolicy.discoveryMatches(it,query)}
        val nextTitle=title?.next?.toIntOrNull()?:-1
        val nextBrowse=if(browse!=null&&(browse.next!=null||browseOffset%2==0)&&browse.status==Status.OK)browseOffset+1 else -1
        val next=if(nextTitle>=0||nextBrowse>=0)"$nextTitle:$nextBrowse" else null
        val accessible=listOfNotNull(title,browse).any{it.status==Status.OK||it.status==Status.EMPTY}
        return CatalogResult(source,rows,if(accessible)Status.OK else title?.status?:browse?.status?:Status.EMPTY,next=next)
    }
    override suspend fun catalog(cursor: String?) = page("", cursor?.toIntOrNull() ?: 0)
    override suspend fun popular()=page("",0,"followedCount")
    override suspend fun featured():CatalogResult{
        val recent=page("",0)
        if(recent.status==Status.BLOCKED)return recent
        delay(650)
        val popular=popular()
        val rows=DiscoveryRanking.combine(recent.works+popular.works)
        return if(rows.isNotEmpty())CatalogResult(source,rows,Status.OK) else recent
    }
    private suspend fun page(query: String, offset: Int,order:String="latestUploadedChapter",ids:List<String> = emptyList()): CatalogResult {
        val url = "https://api.mangadex.org/manga".toHttpUrl().newBuilder()
            .addQueryParameter("limit", "100").addQueryParameter("offset", offset.toString()).addQueryParameter("contentRating[]", "safe")
            .apply{if(discoveryLanguage==null)addQueryParameter("contentRating[]", "suggestive")}.addQueryParameter("includes[]", "cover_art").addQueryParameter("includes[]", "artist").addQueryParameter("includes[]", "author")
            .apply {
                if(ids.isNotEmpty())ids.forEach{addQueryParameter("ids[]",it)}
                else if (query.isNotBlank()) addQueryParameter("title", query.trim()) else addQueryParameter("order[$order]", "desc")
                discoveryLanguage?.let{lang->
                    if(lang=="pt"){
                        addQueryParameter("availableTranslatedLanguage[]","pt-br")
                        addQueryParameter("availableTranslatedLanguage[]","pt")
                    }else addQueryParameter("availableTranslatedLanguage[]",lang)
                }
            }.build()
        val fetched = fetchPublic(client, url.toString(), "application/json",8_000_000L)
        if (fetched.status != Status.OK) return CatalogResult(source, emptyList(), fetched.status, fetched.reason)
        return try {
            val payload = JSONObject(fetched.body)
            val data = payload.getJSONArray("data")
            val rows = (0 until data.length()).mapNotNull { i ->
                val row = data.getJSONObject(i); val id = row.getString("id")
                val attrs = row.getJSONObject("attributes")
                val titles = attrs.getJSONObject("title")
                val keys = titles.keys().asSequence().toList()
                val language = listOf("en", "es").firstOrNull { titles.optString(it).isNotBlank() } ?: keys.firstOrNull()
                val localized=keys.associateWith{titles.optString(it)}.toMutableMap()
                val available=attrs.optJSONArray("availableTranslatedLanguages")?.let{a->
                    (0 until a.length()).mapNotNull{i->a.optString(i).takeIf{it.isNotBlank()&&it!="null"}}
                }.orEmpty()
                val name = language?.let { titles.optString(it) }.orEmpty()
                val aliases = keys.map { titles.optString(it) }.toMutableList()
                attrs.optJSONArray("altTitles")?.let { a ->
                    for (j in 0 until a.length()) {
                        val obj = a.getJSONObject(j)
                        obj.keys().forEach { key-> aliases.add(obj.optString(key)); if(obj.optString(key).isNotBlank())localized.putIfAbsent(key,obj.optString(key)) }
                    }
                }
                val cover = row.optJSONArray("relationships")?.let { a -> (0 until a.length()).map { a.getJSONObject(it) }.firstOrNull { it.optString("type") == "cover_art" }?.optJSONObject("attributes")?.optString("fileName") }
                val artists = row.optJSONArray("relationships")?.objects().orEmpty()
                    .filter { it.optString("type") in listOf("author", "artist") }
                    .mapNotNull { it.optJSONObject("attributes")?.optString("name")?.takeIf(String::isNotBlank) }.distinct()
                val genres = attrs.optJSONArray("tags")?.objects().orEmpty().filter {
                    it.optJSONObject("attributes")?.optString("group") in listOf("genre","theme")
                }.mapNotNull { it.optJSONObject("attributes")?.optJSONObject("name")?.optString("en") } + listOfNotNull(attrs.optString("contentRating").takeIf{it in setOf("suggestive","erotica","pornographic")})
                val descriptions=attrs.optJSONObject("description")
                val synopsis=descriptions?.let{d->listOfNotNull(discoveryLanguage,language,"en","es","pt-br").firstNotNullOfOrNull{k->d.optString(k).takeIf{it.isNotBlank()&&it!="null"}}}
                if (name.isBlank()) null else Work(name, "https://mangadex.org/title/$id", source.name,
                    cover?.takeIf { it.isNotBlank() }?.let { "https://uploads.mangadex.org/covers/$id/$it" }, language, aliases.filter { it.isNotBlank() }.distinct(), "Manga", genres, artists,ranks=PublishedExternalReader.publisherFlags(attrs.optJSONObject("links")?.optString("engtl")),synopsis=synopsis,availableLanguages=available,localizedTitles=localized)
            }
            val next = (offset + data.length()).takeIf { data.length() > 0 && it < payload.optInt("total") }
            val ranked=if(query.isBlank()&&ids.isEmpty())DiscoveryRanking.stamp(rows,if(order=="followedCount")"popular" else "recent",offset)else rows
            CatalogResult(source, CatalogPolicy.unique(ranked), Status.OK, next = next?.toString())
        } catch (e: CancellationException) { throw e }
          catch (_: Exception) { CatalogResult(source, emptyList(), Status.ERROR, "Invalid catalog response") }
    }
    /** Revisit existing IDs, independent of the recent/popular directory cursor. */
    internal suspend fun refreshKnown(works:List<Work>):CatalogResult{
        val ids=works.mapNotNull{w->w.url.toHttpUrlOrNull()?.pathSegments?.getOrNull(1)}
            .filter{it.matches(Regex("[a-fA-F0-9-]{36}"))}.distinct().take(100)
        return if(ids.isEmpty())CatalogResult(source,emptyList(),Status.EMPTY) else page("",0,ids=ids)
    }
    override suspend fun inspect(work:Work):WorkInspection=inspectProgressive(work){}
    override suspend fun inspectProgressive(work:Work,onPartial:suspend (ChapterResult)->Unit):WorkInspection{
        val (updated,index)=supervisorScope{
            val metadata=async{
                refreshKnown(listOf(work)).works.firstOrNull()?.let{fresh->
                    val merged=CatalogPolicy.mergeMetadata(work,fresh)
                    DiscoveryLanguage.project(merged,work.language.orEmpty())?:merged
                }?:work
            }
            val rows=chaptersProgressive(work,onPartial)
            metadata.await() to rows
        }
        // Some titles have a publisher series link but no chapter rows at all.
        // Use only the actual official URL supplied by MangaDex, never guess it.
        if(index.status==Status.EMPTY&&index.chapters.isEmpty()&&index.externalChapters.isEmpty()&&
            (work.language==null||DiscoveryLanguage.base(work.language)=="en")){
            val id=work.url.toHttpUrlOrNull()?.pathSegments?.getOrNull(1)
                ?.takeIf{it.matches(Regex("[a-fA-F0-9-]{36}"))}
            if(id!=null){
                val response=fetchPublic(client,"https://api.mangadex.org/manga/$id","application/json")
                if(response.status==Status.OK){
                    val official=runCatching{JSONObject(response.body).getJSONObject("data")
                        .getJSONObject("attributes").optJSONObject("links")?.optString("engtl")}.getOrNull()
                    if(!official.isNullOrBlank()&&PublishedExternalReader.allowed(official)){
                        return WorkInspection(updated,index.copy(
                            reason="The official publisher lists the series on its own reader.",
                            externalChapters=listOf(PublishedExternalChapter(updated.title,null,"en",official))))
                    }
                }
            }
        }
        return WorkInspection(updated,index)
    }
    // Official public feed: metadata and source links only, no page images or bypass.
    override suspend fun chapters(work: Work): ChapterResult=chaptersProgressive(work){}
    private suspend fun chaptersProgressive(work:Work,onPartial:suspend (ChapterResult)->Unit):ChapterResult{
        if (Sources.match(work.url)?.name != source.name) return ChapterResult(emptyList(), Status.ERROR, false, "Invalid source")
        val id = runCatching { URI(work.url).path.split('/').getOrNull(2) }.getOrNull()
            ?.takeIf { it.matches(Regex("[a-fA-F0-9-]{36}")) }
            ?: return ChapterResult(emptyList(), Status.ERROR, false, "Invalid work ID")
        val found = mutableListOf<ChapterLink>()
        val external=mutableListOf<PublishedExternalChapter>()
        var withoutPages=0
        var offset = 0
        repeat(20) {
            val url = "https://api.mangadex.org/manga/$id/feed".toHttpUrl().newBuilder()
                .addQueryParameter("limit","100").addQueryParameter("offset",offset.toString())
                .addQueryParameter("order[volume]","asc").addQueryParameter("order[chapter]","asc")
                // Leave includeExternalUrl unset: 1 means ONLY external chapters.
                .addQueryParameter("includeFuturePublishAt","0")
                .addQueryParameter("contentRating[]","safe").addQueryParameter("contentRating[]","suggestive")
                .apply{work.language?.takeIf{it.isNotBlank()}?.let{addQueryParameter("translatedLanguage[]",it)}}
                .build()
            val fetched=fetchPublic(client,url.toString(),"application/json")
            if(fetched.status!=Status.OK) return ChapterResult(ChapterOrder.sorted(found),fetched.status,false,fetched.reason,external.distinctBy{it.url})
            try {
                val json=JSONObject(fetched.body);val data=json.getJSONArray("data")
                for(i in 0 until data.length()){
                    val row=data.getJSONObject(i);val cid=row.getString("id");val a=row.getJSONObject("attributes")
                    fun field(k:String)=if(a.isNull(k))null else a.optString(k).takeIf{it.isNotBlank()}
                    val externalUrl=field("externalUrl")
                    if(!externalUrl.isNullOrBlank()){
                        if(PublishedExternalReader.allowed(externalUrl))external+=PublishedExternalChapter(
                            field("title").orEmpty(),field("chapter"),field("translatedLanguage"),externalUrl,cid,field("volume"))
                        continue
                    }
                    if(a.optInt("pages",0)<=0){withoutPages++;continue}
                    found.add(ChapterLink(cid,field("title").orEmpty(),field("chapter"),field("volume"),field("translatedLanguage"),"https://mangadex.org/chapter/$cid",source.name,a.optInt("pages").takeIf{it>0}))
                }
                offset+=data.length()
                if(found.isNotEmpty())onPartial(ChapterResult(ChapterOrder.sorted(found),Status.OK,false,externalChapters=external.distinctBy{it.url}))
                if(data.length()==0 || offset>=json.optInt("total",offset))
                    return ChapterResult(ChapterOrder.sorted(found),if(found.isEmpty())Status.EMPTY else Status.OK,true,
                        if(found.isEmpty())when{
                            external.isNotEmpty()->"Published chapters are available through an official external reader."
                            withoutPages>0->"Chapter records exist, but no readable pages are published."
                            else->"No chapters published in the selected language."
                        }else null,external.distinctBy{it.url})
            } catch(e:CancellationException){throw e}
              catch(_:Exception){return ChapterResult(found,Status.ERROR,false,"Invalid feed")}
            delay(500)
        }
        return ChapterResult(ChapterOrder.sorted(found),if(found.isEmpty())Status.EMPTY else Status.OK,false,"Page budget reached",external.distinctBy{it.url})
    }
}
class WrapperExtractor(cacheDirectory: File? = null,private val discoveryLanguage:String?=null,private val enabledContent:Set<String>?=null) {
    private val client = OkHttpClient.Builder().callTimeout(12, TimeUnit.SECONDS)
        .followRedirects(false).followSslRedirects(false)
        .apply { cacheDirectory?.let { cache(Cache(it, 16L * 1024 * 1024)) } }.build()
    internal val adapters = Sources.preferred.map {
        when (it.name) {
            "MangaDex" -> MangaDexExtractor(client,discoveryLanguage)
            "ZonaTMO" -> TmoExtractor(it, client)
            else -> PublicHtmlExtractor(it, client,discoveryLanguage)
        }
    }
    private val limit = Semaphore(3)
    private val readerLimit = Semaphore(3)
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
    internal suspend fun discoveryPage(source:Source,query:String?,cursor:String?):CatalogResult {
        val adapter=adapters.firstOrNull{it.source==source}
            ?:return CatalogResult(source,emptyList(),Status.ERROR,"Unknown source")
        return limit.withPermit {
            try{
                val result=if(query==null)adapter.catalog(cursor) else adapter.searchPage(query,cursor)
                val localized=if(discoveryLanguage==null)result.works else result.works.mapNotNull{DiscoveryLanguage.discoveryProject(it,discoveryLanguage)}
                result.copy(works=localized.filter{enabledContent==null||ContentVisibility.allows(it,enabledContent)})
            }
            catch(e:CancellationException){throw e}
            catch(_:Exception){CatalogResult(source,emptyList(),Status.ERROR,"Source failure")}
        }
    }
    internal suspend fun matchingEditions(work:Work,known:List<Work>):List<Work> = supervisorScope{
        // Identify the work in language-independent bibliographic databases first.
        // Never translate a title literally and treat it as a published edition.
        val resolved=TitleResolver.resolve(work,known,client)
        val existing=(listOf(resolved)+known).filter{EditionCompatibility.sameWork(resolved,it)||DiscoveryLanguage.samePublishedTitle(resolved,it)}
        val discovered=adapters.filter{discoveryLanguage==null||DiscoveryLanguage.sourceAllowed(it.source,discoveryLanguage)}.map{adapter->async{
            limit.withPermit{
                val result=mutableListOf<Work>()
                // Give each source its own budget. Keep matches even when later searches time out.
                withTimeoutOrNull(22_000){
                    for(query in PublishedTitleAliases.queries(resolved,discoveryLanguage)){
                        val response=try{adapter.search(query)}catch(e:CancellationException){throw e}catch(_:Exception){continue}
                        if(response.status==Status.BLOCKED)break
                        result+=response.works.filter{EditionCompatibility.sameWork(resolved,it)||DiscoveryLanguage.samePublishedTitle(resolved,it)}
                        if(result.isNotEmpty())break
                        delay(650)
                    }
                }
                result
            }
        }}.awaitAll().flatten()
        DiscoveryRanking.combine(existing+discovered)
    }
    internal suspend fun discoveryRankings():List<Work> = supervisorScope{
        adapters.filter{discoveryLanguage==null||DiscoveryLanguage.sourceAllowed(it.source,discoveryLanguage)}.map{adapter->async{
            limit.withPermit{
                try{
                    val rows=adapter.featured().works
                    rows.filter{PublishedTitle.valid(it.title)&&DiscoveryRanking.score(it)>0}
                }catch(ex:CancellationException){throw ex}catch(_:Exception){emptyList<Work>()}
            }
        }}.awaitAll().flatten().let{rows->
            (if(discoveryLanguage==null)rows else rows.mapNotNull{DiscoveryLanguage.discoveryProject(it,discoveryLanguage)}).filter{enabledContent==null||ContentVisibility.allows(it,enabledContent)}
        }
    }
    internal suspend fun publicRankings():List<Work> = supervisorScope{
        adapters.map{adapter->async{
            limit.withPermit{
                try{adapter.popular().works.filter{DiscoveryRanking.popularity(it)!=null&&PublishedTitle.valid(it.title)}}
                catch(ex:CancellationException){throw ex}catch(_:Exception){emptyList<Work>()}
            }
        }}.awaitAll().flatten()
    }
    suspend fun chapters(work:Work): ChapterResult = inspect(work).chapters
    internal suspend fun inspect(work:Work,onPartial:suspend (ChapterResult)->Unit={}): WorkInspection {
        val adapter=adapters.firstOrNull{it.source.name==work.source && Sources.match(work.url)?.name==work.source}
            ?: return WorkInspection(work, ChapterResult(emptyList(),Status.ERROR,false,"Invalid source"))
        // Reader inspections have their own permits; bulk discovery cannot occupy them.
        return readerLimit.withPermit { adapter.inspectProgressive(work,onPartial) }
    }
    internal suspend fun firstChapters(work: Work): List<ChapterLink> {
        val source = Sources.match(work.url)?.takeIf { it.name == "WEBTOON" && it.name == work.source } ?: return emptyList()
        val series = fetchPublic(client, work.url, "text/html")
        if (series.status != Status.OK) return emptyList()
        return EpisodeIndex.parse(series.body, work, source)
    }

    fun homepage(url: String): String? = Sources.match(url)?.root
}
