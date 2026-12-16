package com.osorio.freemanga

import org.jsoup.Jsoup
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.math.BigDecimal

/** Reads published episode links only. No guessing episode IDs or fetching page images. */
object EpisodeIndex {
    private val label = Regex("(?:chapter|chap(?:ter)?\\.?|cap[ií]tulo|cap\\.?|episodio|episode|episódio|ép(?:isode)?|第|화|話|章节)\\s*[-:#]?\\s*(\\d+(?:[.,]\\d+)?)", RegexOption.IGNORE_CASE)
    private val webtoonNumber = Regex("(?i)(?:^|\\s)(?:ep(?:is[oó]d(?:e|io))?\\.?|chapter|cap[ií]tulo|#)\\s*[:#-]?\\s*(\\d+(?:[.,]\\d+)?)")
    private val mgekoNumber = Regex("""^\s*(\d+(?:[.,]\d+)?)(?:[-\s]|$)""")
    private val pathNumber = Regex("(?:chapter|capitulo|episode|episodio)[-_ /](\\d+(?:[.,]\\d+)?)", RegexOption.IGNORE_CASE)
    private fun num(s:String?)=s?.replace(',','.')?.toBigDecimalOrNull()?.stripTrailingZeros()?.toPlainString()
    fun workId(url:String):String? = url.toHttpUrlOrNull()?.let{it.queryParameter("title_no")?:it.queryParameter("titleId")}?.takeIf { it.matches(Regex("[0-9]+")) }
    fun webtoonEpisode(url: String): Int? =
        url.toHttpUrlOrNull()?.takeIf { Sources.match(url)?.name == "WEBTOON" }
            ?.queryParameter("episode_no")?.toIntOrNull()?.takeIf { it > 0 }

    fun isSeriesLink(url:String, source:Source):Boolean {
        val u=url.toHttpUrlOrNull()?:return false
        if(Sources.match(url)!=source)return false
        return when(source.name){
            "Naver Webtoon" -> u.encodedPath=="/webtoon/list" && workId(url)!=null
            "WEBTOON" -> u.encodedPath.endsWith("/list") && workId(url)!=null
            else -> false
        }
    }
    fun parse(html: String, work: Work, source: Source): List<ChapterLink> =
        parse(Jsoup.parse(html, work.url), work, source)

    internal fun parse(doc: org.jsoup.nodes.Document, work: Work, source: Source): List<ChapterLink> {
        if (Sources.match(work.url) != source) return emptyList()
        doc.select("script,iframe,object,embed,aside,[role=advertisement]").remove()
        val pageLang=ReadingLanguages.webtoonLanguage(work.url)?:doc.selectFirst("html")?.attr("lang")?.takeIf{it.isNotBlank()}?:work.language
        val root=work.url.toHttpUrlOrNull()?:return emptyList()
        return doc.select("a[href]").mapNotNull { a ->
            val url=a.absUrl("href").substringBefore('#')
            if(Sources.match(url)!=source)return@mapNotNull null
            val u=url.toHttpUrlOrNull()?:return@mapNotNull null
            if(CatalogPolicy.canonical(url)==CatalogPolicy.canonical(work.url))return@mapNotNull null
            val title=a.selectFirst(".chapter-title, .episode-title, .chapternum, .chapter-name, .chapter-number, .subj")?.text().orEmpty()
                .ifBlank{a.attr("title")}.ifBlank{a.text()}.trim().take(240)
            val displayedNumber = if (source.name == "WEBTOON") webtoonNumber.find(title)?.groupValues?.get(1) else null
            val n=when(source.name){
                "Naver Webtoon" -> {
                    if(u.encodedPath!="/webtoon/detail" || workId(url)==null || workId(url)!=workId(work.url))return@mapNotNull null
                    num(u.queryParameter("no"))
                }
                "MGeko" -> {
                    if (a.closest(".chapter-list, #chapterlist, #c_list") == null ||
                        u.pathSegments.getOrNull(0) != "reader") return@mapNotNull null
                    val visible = a.selectFirst(".chapter-number")?.ownText()?.trim().orEmpty()
                    num(mgekoNumber.find(visible)?.groupValues?.get(1) ?: pathNumber.find(u.encodedPath)?.groupValues?.get(1))
                }
                "WEBTOON" -> {
                    if(!u.encodedPath.endsWith("/viewer") || workId(url)==null || workId(url)!=workId(work.url))return@mapNotNull null
                    num(displayedNumber ?: u.queryParameter("episode_no"))
                }
                else -> {
                    // Generic mode: require an explicit chapter label or a published chapter link
                    // associated with this work. Never infer unpublished episode URLs.
                    val sameSeries=u.encodedPath.startsWith(root.encodedPath.trimEnd('/')+"/")
                    val selector=ContentProfiles.get(source.name)?.rows.orEmpty()
                    val chapterList = selector.isNotBlank() && a.closest(selector)!=null
                    val context=chapterList || a.parents().take(3).any{p -> p.classNames().any{it.contains("chapter",true)||it.contains("episode",true)||it.contains("capitulo",true)}}
                    val marked=label.find(a.attr("title") + " " + title)?.groupValues?.get(1)
                    val path=pathNumber.find(u.encodedPath)?.groupValues?.get(1)
                    if(!sameSeries && !context)return@mapNotNull null
                    val numberedRow = a.closest("[data-num], [data-chapterno], [data-chapter-number], [data-chapter]")
                    val rowNumber = numberedRow?.let { row -> row.attr("data-num").ifBlank { row.attr("data-chapterno") }.ifBlank{row.attr("data-chapter-number")}.ifBlank{row.attr("data-chapter")} }?.takeIf{it.isNotBlank()}
                    // Some public lists use just "12.5" rather than "Chapter 12.5".
                    // Require a dedicated chapter container for bare numeric anchor text.
                    val bare=title.takeIf{chapterList&&it.matches(Regex("[0-9]+(?:[.,][0-9]+)?"))}
                    num(marked?:path?:rowNumber?:bare?:if(sameSeries)u.pathSegments.lastOrNull() else null)
                }
            }
            if (n == null && source.name != "MGeko") return@mapNotNull null
            val lang = a.attr("hreflang").takeIf(String::isNotBlank) ?:
                (if (source.name == "MGeko") ReadingLanguages.code(u.pathSegments.getOrNull(1)) else null) ?: pageLang
            val volume=a.closest("[data-volume]")?.attr("data-volume")?.takeIf{it.isNotBlank()}
            val publishedTitle = if (source.name == "MGeko" && n == null) {
                a.selectFirst(".chapter-number")?.ownText()?.trim()?.takeIf { it.isNotEmpty() && it != "-eng-li" }
                    ?: u.encodedPath.substringAfterLast("-chapter-").trimEnd('/').removeSuffix("-eng-li").replace('-', ' ')
            } else title
            ChapterLink(CatalogPolicy.canonical(url), publishedTitle.ifBlank { "Capítulo " + n.orEmpty() }, n,
                volume, lang, url, source.name, publishedNumber = n != null && (source.name != "WEBTOON" || displayedNumber != null))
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

/** Explicit per-source selectors. These are parsing profiles, not proof of site support. */
internal data class ContentProfile(val rows:String,val title:String,val images:String)
internal object ContentProfiles{
    private val profiles=mapOf(
        "MangaDex" to ContentProfile("","h1",""),
        "Uchuujin Mangas" to ContentProfile(".wp-manga-chapter, .chapter-list, #chapterlist",".post-title h1, h1","#readerarea noscript img, .reading-content img, .page-break img"),
        "ZonaTMO" to ContentProfile("li[data-chapter-number]","h1.zt-hd__title","img.reader-image"),
        "WEBTOON" to ContentProfile("#_listUl, #_episodeList",".subj, h1","#_imageList img._images"),
        "NAVER WEBTOON" to ContentProfile("", "h1, .title_bx", "img.toon_image"),
        "Shōnen Jump+" to ContentProfile("", "h1", ""),
        "AnimeBbg" to ContentProfile(".abbgChList", "h1", ".abbgReader-page img.abbgReader-img"),
        "Fliptru" to ContentProfile(".chapter-list-item", "h1", ".comic_page_image img, #comicPages .comic-page-image img"),
        "MGeko" to ContentProfile("#chapterlist, .chapter-list, #c_list","h1, .novel-title","img.mgr-page"),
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
