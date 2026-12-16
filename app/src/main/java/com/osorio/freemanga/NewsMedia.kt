package com.osorio.freemanga

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.Jsoup
import org.jsoup.nodes.Element

internal enum class NewsMediaKind { IMAGE, GIF, VIDEO, AUDIO, YOUTUBE, EMBED, FILE }
internal data class NewsMedia(val kind:NewsMediaKind,val url:String,val label:String="",val poster:String?=null,val mime:String?=null)
internal data class NewsDetails(val image:String?,val author:String?,val media:List<NewsMedia>,val status:Status=Status.OK)

/** Read only public publisher-declared media links. No executing page scripts, downloading
 * external player streams, or reproducing the publisher's article body. */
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
    fun reference(url:String,label:String="",mime:String="",poster:String?=null,hint:NewsMediaKind?=null):NewsMedia?{
        if(!safe(url))return null
        youtube(url)?.let{return NewsMedia(NewsMediaKind.YOUTUBE,it,label.take(160),poster?.takeIf(::safe))}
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
    private fun refs(root:Element):List<NewsMedia>{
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
                    val url=e.absUrl("src").ifBlank{child?.absUrl("src").orEmpty()}
                    reference(url,label,e.attr("type").ifBlank{child?.attr("type").orEmpty()},e.absUrl("poster"),if(tag=="video")NewsMediaKind.VIDEO else NewsMediaKind.AUDIO)
                }
                "iframe"->{
                    val url=e.absUrl("src").ifBlank{e.absUrl("data-src")}
                    val host=url.toHttpUrlOrNull()?.host.orEmpty()
                    if(youtube(url)!=null||host in setOf("player.vimeo.com","www.dailymotion.com","geo.dailymotion.com"))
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
        val media=row.select("enclosure, media|content, media|thumbnail").mapNotNull{e->
            val url=e.attr("url")
            val hint=if(e.tagName().endsWith("thumbnail"))NewsMediaKind.IMAGE else null
            reference(url,e.attr("title"),e.attr("type"),hint=hint)
        }
        return (media+refs(html.body())).distinctBy{it.url}.take(40)
    }
    fun parse(html:String,url:String):NewsDetails{
        val doc=Jsoup.parse(html,url)
        val image=doc.selectFirst("meta[property=og:image],meta[name=twitter:image]")?.absUrl("content")?.takeIf(::safe)
        val author=doc.selectFirst("meta[name=author],meta[property=article:author]")?.attr("content")?.trim()?.takeIf{it.isNotBlank()&&it.length<=100&&!it.startsWith("http")}
        // ANN's editorial body only; don't fall back to all page images, sidebars or ads.
        val body=doc.selectFirst("[itemprop=articleBody], #content-zone .meat, .meat, .article-body, article")
        val media=body?.let(::refs).orEmpty()
        return NewsDetails(image,author,media)
    }
}
