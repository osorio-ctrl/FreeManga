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
            val title=a.text().ifBlank{a.attr("title")}.trim().take(240)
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
                    val chapterList = a.closest("#chapterlist, #c_list, .chapter-list, .chp-item") != null
                    val context=chapterList || a.parents().take(3).any{p -> p.classNames().any{it.contains("chapter",true)||it.contains("episode",true)||it.contains("capitulo",true)}}
                    val marked=label.find(a.attr("title") + " " + title)?.groupValues?.get(1)
                    val path=pathNumber.find(u.encodedPath)?.groupValues?.get(1)
                    if(!sameSeries && !context)return@mapNotNull null
                    val numberedRow = a.closest("[data-num], [data-chapterno]")
                    val rowNumber = numberedRow?.let { row -> row.attr("data-num").ifBlank { row.attr("data-chapterno") } }
                    num(marked?:path?:rowNumber?:if(sameSeries)u.pathSegments.lastOrNull() else null)
                }
            }?:return@mapNotNull null
            val lang=a.attr("hreflang").takeIf{it.isNotBlank()}?:pageLang
            ChapterLink(CatalogPolicy.canonical(url),title,n,null,lang,url,source.name)
        }.distinctBy(CatalogPolicy::chapterKey).sortedWith(compareBy<ChapterLink>{it.number?.toBigDecimalOrNull()?:BigDecimal.ZERO}.thenBy{it.language.orEmpty()})
    }
}
