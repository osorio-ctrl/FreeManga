package com.osorio.freemanga

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.Jsoup
import org.jsoup.nodes.Element

internal enum class NewsMediaKind { IMAGE, GIF, VIDEO, AUDIO, YOUTUBE, EMBED, FILE }
internal data class NewsMedia(val kind:NewsMediaKind,val url:String,val label:String="",val poster:String?=null,val mime:String?=null)
internal data class NewsDetails(val image:String?,val author:String?,val media:List<NewsMedia>,val status:Status=Status.OK,
    val paragraphs:List<String> = emptyList(),val reason:String?=null,val editorialRecognized:Boolean=false)

/** Read ordinary publicly visible editorial content locally, without executing scripts,
 * accessing hidden/restricted content, copying to a server or downloading external player streams. */
internal object NewsMediaParser {
    private fun safe(url:String)=PublishedImages.validUrl(url)&&url.length<=3000
    private fun extension(url:String)=url.toHttpUrlOrNull()?.encodedPath?.substringAfterLast('.')?.lowercase().orEmpty()
    private val imageExt=setOf("jpg","jpeg","png","webp","avif","bmp","heic")
    private val videoExt=setOf("mp4","webm","m4v","mov","m3u8","mpd")
    private val audioExt=setOf("mp3","m4a","aac","ogg","opus","wav","flac")
    private val fileExt=setOf("pdf","zip","epub","txt","doc","docx","ppt","pptx","xls","xlsx","csv")
    fun youtube(url:String):String?{
        val u=url.toHttpUrlOrNull()?.takeIf{safe(url)}?:return null
        val host=u.host.removePrefix("www.")
        val id=when{
            host=="youtu.be"->u.pathSegments.firstOrNull()
            host in setOf("youtube.com","m.youtube.com","youtube-nocookie.com")->
                if(u.encodedPath=="/watch")u.queryParameter("v")
                else if(u.pathSegments.firstOrNull() in setOf("embed","shorts","live"))u.pathSegments.getOrNull(1) else null
            else->null
        }?.takeIf{it.matches(Regex("[A-Za-z0-9_-]{11}"))}?:return null
        return "https://www.youtube.com/watch?v=$id"
    }
    fun embedUrl(url: String): String? {
        youtube(url)?.let { return "https://www.youtube.com/embed/" + it.substringAfter("v=") }
        val link = url.toHttpUrlOrNull()?.takeIf { safe(url) } ?: return null
        val host = link.host.removePrefix("www.")
        val id = link.pathSegments.lastOrNull()?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{2,40}")) } ?: return null
        return when {
            host in setOf("player.vimeo.com", "vimeo.com") && id.all(Char::isDigit) ->
                "https://player.vimeo.com/video/$id" + link.queryParameter("h")
                    ?.takeIf { it.matches(Regex("[A-Za-z0-9_-]{1,40}")) }?.let { "?h=$it" }.orEmpty()
            host in setOf("dailymotion.com", "geo.dailymotion.com") &&
                (link.encodedPath.contains("/video/") || link.encodedPath.startsWith("/player/")) ->
                "https://www.dailymotion.com/embed/video/$id"
            else -> null
        }
    }

    fun reference(url:String,label:String="",mime:String="",poster:String?=null,hint:NewsMediaKind?=null):NewsMedia?{
        if(!safe(url))return null
        youtube(url)?.let{return NewsMedia(NewsMediaKind.YOUTUBE,it,label.take(160),poster?.takeIf(::safe))}
        embedUrl(url)?.let { return NewsMedia(NewsMediaKind.EMBED, url, label.take(160), poster?.takeIf(::safe)) }
        val ext=extension(url)
        val type=mime.substringBefore(';').trim().lowercase()
        val kind=when{
            ext=="gif"||type=="image/gif"->NewsMediaKind.GIF
            type.startsWith("image/")||ext in imageExt->NewsMediaKind.IMAGE
            type.startsWith("video/")||type in setOf("application/vnd.apple.mpegurl","application/x-mpegurl","application/dash+xml")||ext in videoExt->NewsMediaKind.VIDEO
            type.startsWith("audio/")||ext in audioExt->NewsMediaKind.AUDIO
            ext in fileExt||type=="application/pdf"->NewsMediaKind.FILE
            else->hint?:return null
        }
        return NewsMedia(kind,url,label.trim().take(160),poster?.takeIf(::safe),type.ifBlank{null})
    }
    internal fun refs(root:Element):List<NewsMedia>{
        val out=mutableListOf<NewsMedia>()
        for(e in root.select("img, video, audio, iframe, a[href], source")){
            if(e.parents().any{it.tagName() in setOf("nav","aside","footer","script")||it.classNames().any{c->c in setOf("ads","advertisement","related","social","share")}})continue
            val tag=e.tagName()
            val label=e.attr("alt").ifBlank{e.attr("title")}.ifBlank{if(tag=="a")e.text() else ""}
            val media=when(tag){
                "img"->{
                    val url=listOf("data-src","data-original","data-lazy-src","src").asSequence().map{e.absUrl(it)}.firstOrNull{safe(it)}
                    if(url==null||e.attr("width")=="1"||e.attr("height")=="1")null
                    else reference(url,label,hint=NewsMediaKind.IMAGE)
                }
                "video","audio"->{
                    val child=e.select("source[src]").firstOrNull{safe(it.absUrl("src"))}
                    val url=e.absUrl("src").ifBlank{e.absUrl("data-src")}.ifBlank{child?.absUrl("src").orEmpty()}
                    reference(url,label,e.attr("type").ifBlank{child?.attr("type").orEmpty()},e.absUrl("poster"),if(tag=="video")NewsMediaKind.VIDEO else NewsMediaKind.AUDIO)
                }
                "iframe"->{
                    val url=e.absUrl("src").ifBlank{e.absUrl("data-src")}
                    if (embedUrl(url) != null)
                        reference(url,label,hint=NewsMediaKind.EMBED) else null
                }
                "a"->reference(e.absUrl("href"),label,e.attr("type"))
                else->null // <source> is handled by its parent; do not add duplicate variants
            }
            if(media!=null)out.add(media)
        }
        return out.distinctBy{it.url}.take(40)
    }
    fun feedMedia(row:Element,base:String):List<NewsMedia>{
        val html=Jsoup.parse(row.selectFirst("description")?.text().orEmpty(),base)
        val full=Jsoup.parse(row.children().firstOrNull{it.tagName().equals("content:encoded",true)}?.text().orEmpty(),base)
        val media=row.select("enclosure, media|content, media|thumbnail").mapNotNull{e->
            val url=e.attr("url")
            val hint=if(e.tagName().endsWith("thumbnail"))NewsMediaKind.IMAGE else null
            reference(url,e.attr("title"),e.attr("type"),hint=hint)
        }
        return (media+refs(html.body())+refs(full.body())).distinctBy{it.url}.take(40)
    }
    private fun editorialText(body:Element):List<String>{
        val copy=body.clone()
        copy.select("script,style,template,noscript,nav,aside,footer,header,iframe,video,audio,form,[hidden],[aria-hidden=true],.ads,.advertisement,.related,.social,.share,.paywall,.subscription-required").remove()
        copy.select("[style]").filter{it.attr("style").replace(" ","").lowercase().let{s->s.contains("display:none")||s.contains("visibility:hidden")}}.forEach{it.remove()}
        val text=copy.wholeText().trim()
        // Keep paragraph order and retain text in ordinary divs, not only <p> tags.
        val segments=mutableListOf<String>()
        val current=StringBuilder()
        fun flush(){
            val line=current.toString().replace(Regex("\\s+")," ").trim()
            if(line.isNotBlank())segments.add(line)
            current.setLength(0)
        }
        fun visit(node:org.jsoup.nodes.Node){
            if(node is org.jsoup.nodes.TextNode){current.append(node.wholeText);return}
            if(node is Element){
                val boundary=node.isBlock||node.tagName()=="br"
                if(boundary)flush()
                node.childNodes().forEach(::visit)
                if(boundary)flush()
            }
        }
        visit(copy);flush()
        return segments.ifEmpty{listOfNotNull(text.takeIf{it.isNotBlank()})}
    }
    fun feedParagraphs(row:Element,base:String):List<String>{
        val encoded=row.children().firstOrNull{it.tagName().equals("content:encoded",true)}?.text().orEmpty()
        if(encoded.isBlank())return emptyList()
        return editorialText(Jsoup.parse(encoded,base).body())
    }
    fun parse(html:String,url:String):NewsDetails{
        val doc=Jsoup.parse(html,url)
        val image=doc.selectFirst("meta[property=og:image],meta[name=twitter:image]")?.absUrl("content")?.takeIf(::safe)
        val author=doc.selectFirst("meta[name=author],meta[property=article:author]")?.attr("content")?.trim()?.takeIf{it.isNotBlank()&&it.length<=100&&!it.startsWith("http")}
        // ANN's editorial body only; don't fall back to all page images, sidebars or ads.
        // Prefer precise editorial containers before broad article elements.
        val body=listOf("[itemprop=articleBody]","#content-zone .meat",".meat",".article-body","article").firstNotNullOfOrNull{doc.selectFirst(it)}
        val restricted=doc.selectFirst("meta[itemprop=isAccessibleForFree][content=false], meta[property=isAccessibleForFree][content=false], .paywall, .subscription-required, [data-paywall=true]")!=null ||
            doc.select("script[type=application/ld+json]").any{Regex("\\\"isAccessibleForFree\\\"\\s*:\\s*(?:false|\\\"false\\\")",RegexOption.IGNORE_CASE).containsMatchIn(it.data())}
        if(restricted)return NewsDetails(image,author,emptyList(),Status.BLOCKED,reason="Publisher indicates restricted content")
        if(body==null)return NewsDetails(image,author,emptyList(),Status.ERROR,reason="Editorial layout not recognized")
        val visible=body.clone()
        visible.select("[hidden],[aria-hidden=true],.paywall,.subscription-required").remove()
        val media=refs(visible)
        val paragraphs=editorialText(visible)
        return NewsDetails(image,author,media,paragraphs=paragraphs,editorialRecognized=true)
    }
}
