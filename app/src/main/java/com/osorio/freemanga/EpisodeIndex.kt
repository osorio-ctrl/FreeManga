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
        "KuManga" to ContentProfile("#chapterlist, .chapter-list, .chapters","main h1, h1, .manga-title",".reading-content img, .chapter-images img, img.manga-page"),
        "Manga Oni" to ContentProfile(".listing-chapters_wrap, .wp-manga-chapter, .chapter-list",".post-title h1, main h1, h1",".reading-content img, .page-break img"),
        "MangaVault" to ContentProfile(".chapter-list, #chapterlist, .chapters","main h1, .series-title, h1",".chapter-content img, .reader-images img"),
        "ManhwaWeb" to ContentProfile("#chapterlist, .chapter-list, .chapters","main h1, h1",".chapter-images img, .reading-content img"),
        "MangaDex" to ContentProfile("","h1",""),
        "Uchuujin Mangas" to ContentProfile(".wp-manga-chapter, .chapter-list, #chapterlist",".post-title h1, h1",".reading-content img, .page-break img"),
        "MangaFire" to ContentProfile(".chapter-list, .chapters, #chapterlist","h1, .manga-title",".reader-images img, .chapter-images img"),
        "MANGA Plus" to ContentProfile("","h1",""),
        "Vortex Scans" to ContentProfile(".chapter-list, #chapterlist, .wp-manga-chapter","h1, .series-title","#readerarea img, .reading-content img"),
        "Comix" to ContentProfile(".chapter-list, #chapterlist, .chapters","h1, .manga-title",".reader-images img, .chapter-images img"),
        "LectorTMO" to ContentProfile(".chapter-list, #chapterlist","main h1, h1","main img[src*=leercapitulo], main img[alt*=página]"),
        "ZonaTMO" to ContentProfile("li[data-chapter-number]","h1.zt-hd__title","img.reader-image"),
        "WEBTOON" to ContentProfile("#_listUl, #_episodeList",".subj, h1","#_imageList img._images"),
        "MGeko" to ContentProfile("#chapterlist, .chapter-list, #c_list","h1, .novel-title","img.mgr-page"),
        "NovelCool" to ContentProfile("#chapterlist, .chapter-list, .chapter-list-wrapper","h1, .novel-title","#viewer img.mangaread-manga-pic"),
        "Naver Webtoon" to ContentProfile("[class*=EpisodeList], .episode_list","h1, [class*=ContentTitle__title]","#sectionContWide img, .wt_viewer img")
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
