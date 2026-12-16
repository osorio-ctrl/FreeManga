package com.osorio.freemanga

import org.jsoup.Jsoup
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.math.BigDecimal

/** Reads published episode links only. No guessing episode IDs or fetching page images. */
object EpisodeIndex {
    private val label = Regex("(?:chapter|chap(?:ter)?\\.?|cap[ií]tulo|cap\\.?|episodio|episode|episódio|ép(?:isode)?|第|화|話|章节)\\s*[-:#]?\\s*(\\d+(?:[.,]\\d+)?)", RegexOption.IGNORE_CASE)
    private val pathNumber = Regex("(?:chapter|capitulo|episode|episodio)[-_ /](\\d+(?:[.,]\\d+)?)", RegexOption.IGNORE_CASE)
    private fun num(s:String?)=s?.replace(',','.')?.toBigDecimalOrNull()?.stripTrailingZeros()?.toPlainString()
    fun workId(url:String):String? = url.toHttpUrlOrNull()?.let{it.queryParameter("title_no")?:it.queryParameter("titleId")}?.takeIf { it.matches(Regex("[0-9]+")) }
    fun isSeriesLink(url:String, source:Source):Boolean {
        val u=url.toHttpUrlOrNull()?:return false
        if(Sources.match(url)!=source)return false
        return when(source.name){
            "Naver Webtoon" -> u.encodedPath=="/webtoon/list" && workId(url)!=null
            "WEBTOON" -> u.encodedPath.endsWith("/list") && workId(url)!=null
            else -> false
        }
    }
    /** Only rendered, published links belonging to this exact MangaVault series. */
    internal fun mangaVaultVisibleIndex(raw:String,work:Work):List<ChapterLink>{
        if(work.source!="MangaVault"||Sources.match(work.url)?.name!=work.source)return emptyList()
        val root=work.url.toHttpUrlOrNull()?:return emptyList()
        val series=root.pathSegments.dropLastWhile(String::isEmpty)
        if(series.size!=2||series.first()!="manga")return emptyList()
        val json=runCatching{org.json.JSONArray(raw)}.getOrNull()?:return emptyList()
        if(json.length()>2000)return emptyList()
        val rows=(0 until json.length()).mapNotNull{i->
            val row=json.optJSONArray(i)?:return@mapNotNull null
            val url=row.optString(0)
            if(Sources.match(url)?.name!=work.source)return@mapNotNull null
            val u=url.toHttpUrlOrNull()?:return@mapNotNull null
            val path=u.pathSegments.dropLastWhile(String::isEmpty)
            if(path.size!=3||path.take(2)!=series)return@mapNotNull null
            val text=row.optString(1).trim().take(240)
            val n=num(label.find(text)?.groupValues?.get(1)
                ?:text.takeIf{it.matches(Regex("[0-9]+(?:[.,][0-9]+)?"))}
                ?:path.last().takeIf{it.matches(Regex("[0-9]+(?:[.,][0-9]+)?"))})
                ?:return@mapNotNull null
            ChapterLink(CatalogPolicy.canonical(url),text.ifBlank{"Capítulo $n"},n,null,work.language,url,work.source)
        }
        return ChapterOrder.sorted(rows)
    }
    fun parse(html:String, work:Work, source:Source):List<ChapterLink>{
        if(Sources.match(work.url)!=source)return emptyList()
        val doc=Jsoup.parse(html,work.url)
        doc.select("script,iframe,object,embed,aside,[role=advertisement]").remove()
        val pageLang=doc.selectFirst("html")?.attr("lang")?.takeIf{it.isNotBlank()}?:work.language
        val root=work.url.toHttpUrlOrNull()?:return emptyList()
        return doc.select("a[href]").mapNotNull { a ->
            val url=a.absUrl("href").substringBefore('#')
            if(Sources.match(url)!=source)return@mapNotNull null
            val u=url.toHttpUrlOrNull()?:return@mapNotNull null
            if(CatalogPolicy.canonical(url)==CatalogPolicy.canonical(work.url))return@mapNotNull null
            val title=a.selectFirst(".chapter-title, .episode-title, .chapternum, .chapter-name, .chapter-number")?.text().orEmpty()
                .ifBlank{a.attr("title")}.ifBlank{a.text()}.trim().take(240)
            val n=when(source.name){
                "Naver Webtoon" -> {
                    if(u.encodedPath!="/webtoon/detail" || workId(url)==null || workId(url)!=workId(work.url))return@mapNotNull null
                    num(u.queryParameter("no"))
                }
                "WEBTOON" -> {
                    if(!u.encodedPath.endsWith("/viewer") || workId(url)==null || workId(url)!=workId(work.url))return@mapNotNull null
                    num(u.queryParameter("episode_no"))
                }
                else -> {
                    // Generic mode: require an explicit chapter label or a published chapter link
                    // associated with this work. Never infer unpublished episode URLs.
                    val sameSeries=u.encodedPath.startsWith(root.encodedPath.trimEnd('/')+"/")
                    val selector=ContentProfiles.get(source.name)?.rows.orEmpty()
                    // Manga Oni publishes the chapter's marker inside the anchor,
                    // not on the anchor or its parent. Only accept the observed entry structure.
                    val oniEntry = if(source.name=="Manga Oni") a.selectFirst(".entry-title .timeago[data-num]") else null
                    val chapterList = (selector.isNotBlank() && a.closest(selector)!=null) || oniEntry!=null
                    val context=chapterList || a.parents().take(3).any{p -> p.classNames().any{it.contains("chapter",true)||it.contains("episode",true)||it.contains("capitulo",true)}}
                    val marked=label.find(a.attr("title") + " " + title)?.groupValues?.get(1)
                    val path=pathNumber.find(u.encodedPath)?.groupValues?.get(1)
                    if(!sameSeries && !context)return@mapNotNull null
                    val numberedRow = a.closest("[data-num], [data-chapterno], [data-chapter-number], [data-chapter]")
                    val rowNumber = numberedRow?.let { row -> row.attr("data-num").ifBlank { row.attr("data-chapterno") }.ifBlank{row.attr("data-chapter-number")}.ifBlank{row.attr("data-chapter")} }?.takeIf{it.isNotBlank()}
                    // Some public lists use just "12.5" rather than "Chapter 12.5".
                    // Require a dedicated chapter container for bare numeric anchor text.
                    val bare=title.takeIf{chapterList&&it.matches(Regex("[0-9]+(?:[.,][0-9]+)?"))}
                    // Prefer the visible chapter label. A timeago marker is not itself a reliable chapter number.
                    num(marked?:path?:rowNumber?:bare?:if(sameSeries)u.pathSegments.lastOrNull() else null)
                }
            }?:return@mapNotNull null
            val lang=a.attr("hreflang").takeIf{it.isNotBlank()}?:pageLang
            val volume=a.closest("[data-volume]")?.attr("data-volume")?.takeIf{it.isNotBlank()}
            ChapterLink(CatalogPolicy.canonical(url),title.ifBlank{"Capítulo $n"},n,volume,lang,url,source.name)
        }.let(ChapterOrder::sorted)
    }
}


/** Chapter identity stays separate from ordering; never renumber specials or change source IDs. */
internal object ChapterOrder {
    fun numeric(value:String?)=value?.trim()?.replace(',','.')?.toBigDecimalOrNull()?.stripTrailingZeros()
    private val comparator=compareBy<ChapterLink>{numeric(it.volume)?:BigDecimal.ZERO}
        .thenBy{numeric(it.number)==null}.thenBy{numeric(it.number)?:BigDecimal.ZERO}
        .thenBy{CatalogPolicy.normalize(it.title)}.thenBy{it.language.orEmpty()}
    fun sorted(chapters:List<ChapterLink>)=chapters.distinctBy(CatalogPolicy::chapterKey).sortedWith(comparator)
    /** Continue only to a known, later numbered chapter in the same source and language. */
    internal fun nextPublished(current:ChapterLink?,chapters:List<ChapterLink>):ChapterLink?{
        current?:return null
        val number=numeric(current.number)?:return null
        val rows=sorted(chapters.filter{it.source==current.source&&it.language==current.language&&numeric(it.number)!=null})
        val index=rows.indexOfFirst{CatalogPolicy.chapterKey(it)==CatalogPolicy.chapterKey(current)}
        if(index<0)return null
        val volume=numeric(current.volume)
        return rows.drop(index+1).firstOrNull{candidate->
            val nextVolume=numeric(candidate.volume)
            if(volume!=null&&nextVolume!=null&&nextVolume>volume)true
            else if(candidate.volume==current.volume||(volume!=null&&nextVolume==volume))
                numeric(candidate.number)!!>number
            else false
        }
    }
    /** Same numbered chapter in an independently verified edition. A missing volume
     * is permitted only when the candidate is unambiguous. Never change language. */
    fun alternative(current:ChapterLink,rows:List<ChapterLink>,targetLanguage:String):ChapterLink?{
        val number=numeric(current.number)?:return null
        val language=DiscoveryLanguage.base(targetLanguage)
        if(language.isBlank())return null
        val volume=numeric(current.volume)
        val matches=sorted(rows.filter{
            numeric(it.number)==number&&DiscoveryLanguage.base(it.language)==language&&
                (volume==null||numeric(it.volume)==null||numeric(it.volume)==volume)
        })
        val volumes=matches.mapNotNull{numeric(it.volume)}.distinct()
        if(volumes.size>1)return null
        return matches.firstOrNull{sameChapter(current,it)}?:matches.singleOrNull()
    }
    fun sameChapter(a:ChapterLink,b:ChapterLink):Boolean {
        val n=numeric(a.number)?:return false
        if(n.compareTo(numeric(b.number)?:return false)!=0)return false
        // Unknown translation/volume cannot be assumed to be equivalent.
        fun lang(s:String?)=when(val l=s?.lowercase()?.replace('_','-')){
            "eng"->"en";"spa"->"es";"por"->"pt";else->l
        }
        if(lang(a.language).isNullOrBlank()||lang(a.language)!=lang(b.language))return false
        return if(a.volume.isNullOrBlank()||b.volume.isNullOrBlank()) a.volume.isNullOrBlank()&&b.volume.isNullOrBlank()
            else numeric(a.volume)?.let{it.compareTo(numeric(b.volume)?:return false)==0}?: (a.volume==b.volume)
    }
}

internal object ChapterTimeline {
    private fun volume(chapter: ChapterLink): String? =
        ChapterOrder.numeric(chapter.volume)?.toPlainString() ?: chapter.volume?.trim()?.takeIf { it.isNotEmpty() }

    fun merge(
        chapters: List<ChapterLink>,
        language: String,
        preferredSource: String,
        current: ChapterLink? = null,
    ): List<ChapterLink> {
        val target = DiscoveryLanguage.base(language)
        val rows = (listOfNotNull(current) + chapters)
            .filter { DiscoveryLanguage.base(it.language) == target }
            .distinctBy(CatalogPolicy::chapterKey)
        val preference = compareBy<ChapterLink> { it.source == "MangaVault" }
            .thenByDescending { it.source == preferredSource }
        val numbered = rows.filter { ChapterOrder.numeric(it.number) != null }
            .groupBy { ChapterOrder.numeric(it.number) }
        val entries = numbered.values.flatMap { copies ->
            val volumes = copies.mapNotNull(::volume).distinct()
            if (volumes.size > 1) {
                copies.filter { volume(it) != null }.groupBy(::volume).values.map { editions ->
                    editions.firstOrNull { it == current } ?: editions.minWith(preference)
                } + copies.filter { volume(it) == null }
            } else {
                listOf(copies.firstOrNull { it == current } ?: copies.minWith(preference))
            }
        }
        // Volume orders series whose numbering restarts. Otherwise sort globally by chapter,
        // since some publishers omit the volume even when their numbering is continuous.
        val restarts = numbered.values.any { copies -> copies.mapNotNull(::volume).distinct().size > 1 }
        val ordered = if (restarts) ChapterOrder.sorted(entries)
            else entries.sortedBy { ChapterOrder.numeric(it.number) }
        return ordered + ChapterOrder.sorted(rows.filter { ChapterOrder.numeric(it.number) == null })
    }

    fun next(current: ChapterLink?, chapters: List<ChapterLink>): ChapterLink? {
        current ?: return null
        val number = ChapterOrder.numeric(current.number) ?: return null
        val position = chapters.indexOfFirst { CatalogPolicy.chapterKey(it) == CatalogPolicy.chapterKey(current) }
        val language = DiscoveryLanguage.base(chapters.getOrNull(position)?.language).takeIf { it.isNotBlank() }
            ?: return null
        return chapters.drop(position + 1).firstOrNull {
            val next = ChapterOrder.numeric(it.number) ?: return@firstOrNull false
            val fromVolume = ChapterOrder.numeric(current.volume)
            val toVolume = ChapterOrder.numeric(it.volume)
            DiscoveryLanguage.base(it.language) == language &&
                (if (fromVolume != null && toVolume != null && fromVolume != toVolume)
                    toVolume > fromVolume else next > number)
        }
    }
}

/** Explicit per-source selectors. These are parsing profiles, not proof of site support. */
internal data class ContentProfile(val rows:String,val title:String,val images:String)
internal object ContentProfiles{
    private val profiles=mapOf(
        "KuManga" to ContentProfile("#chapterlist, .chapter-list, .chapters","main h1, h1, .manga-title",".reading-content img, .chapter-images img, img.manga-page"),
        "Manga Oni" to ContentProfile(".listing-chapters_wrap, .wp-manga-chapter, .chapter-list, [data-chapter-number], [data-chapter], [data-num]",".post-title h1, main h1, h1",".reading-content img, .page-break img"),
        "MangaVault" to ContentProfile(".chapter-list, #chapterlist, .chapters","main h1, .series-title, h1",".chapter-content img, .reader-images img"),
        "MangaDex" to ContentProfile("","h1",""),
        "Uchuujin Mangas" to ContentProfile(".wp-manga-chapter, .chapter-list, #chapterlist",".post-title h1, h1","#readerarea noscript img, .reading-content img, .page-break img"),
        "ZonaTMO" to ContentProfile("li[data-chapter-number]","h1.zt-hd__title","img.reader-image"),
        "WEBTOON" to ContentProfile("#_listUl, #_episodeList",".subj, h1","#_imageList img._images"),
        "MGeko" to ContentProfile("#chapterlist, .chapter-list, #c_list","h1, .novel-title","img.mgr-page"),
        "NovelCool" to ContentProfile("#chapterlist, .chapter-list, .chapter-list-wrapper","h1, .novel-title","#viewer img.mangaread-manga-pic"),
    )
    fun get(source:String)=profiles[source]
}
internal object PublishedTitle {
    fun valid(raw:String):Boolean{
        val s=CatalogPolicy.normalize(raw)
        return s.length in 1..180 && s !in setOf("manga","manhwa","manhua","webtoon","novel","summary","more details","read more","ver mas","sin titulo","untitled","n/a","null","undefined","unknown","loading") &&
            !s.contains("summary n/a")&&!s.contains("more details")&&!s.contains("sinopsis n/a")&&s.any{it.isLetter()}
    }
}
