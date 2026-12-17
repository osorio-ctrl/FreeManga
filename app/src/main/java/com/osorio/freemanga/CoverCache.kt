package com.osorio.freemanga

import android.content.Context
import coil.Coil
import coil.ImageLoader
import coil.disk.DiskCache
import coil.imageLoader
import coil.request.ImageRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.io.File

internal object CoverCache {
    private var installed=false
    private var dexLoader: ImageLoader? = null

    private var webLoader: ImageLoader? = null
    @Synchronized fun images(context: Context, source: String?): ImageLoader {
        if (source == "MangaDex") return mangaDexImages(context)
        if (source?.startsWith("Web · ") != true) return context.imageLoader
        return webLoader ?: context.applicationContext.imageLoader.newBuilder()
            .okHttpClient { WebPublic.client }.build().also { webLoader = it }
    }
    @Synchronized fun mangaDexImages(context: Context): ImageLoader {
        val app = context.applicationContext
        return dexLoader ?: app.imageLoader.newBuilder()
            .okHttpClient { MangaDexSupport.imageClient() }
            .build().also { dexLoader = it }
    }
    @Synchronized fun install(context:Context){
        if(installed)return
        installed=true
        Coil.setImageLoader{
            ImageLoader.Builder(context.applicationContext)
                .components {
                    if(android.os.Build.VERSION.SDK_INT>=28)add(coil.decode.ImageDecoderDecoder.Factory())
                    else add(coil.decode.GifDecoder.Factory())
                }
                .diskCache{DiskCache.Builder().directory(File(context.cacheDir,"cover-cache-v1")).maxSizeBytes(96L*1024*1024).build()}
                .build()
        }
    }
    suspend fun resolve(context:Context,work:Work):String? {
        val prefs=context.getSharedPreferences("cover-lookup-v1",0)
        val key=CatalogPolicy.canonical(work.url)
        prefs.getString(key,null)?.takeIf(PublishedImages::validUrl)?.let{return it}
        if(System.currentTimeMillis()-prefs.getLong("retry:"+key,0)<6L*60*60*1000)return null
        val result=try{PublishedImages.publishedCover(work)?.takeIf(PublishedImages::validUrl)}
            catch(e:CancellationException){throw e}catch(_:Exception){null}
        prefs.edit().apply{
            if(result!=null)putString(key,result)
            else putLong("retry:"+key,System.currentTimeMillis())
        }.apply()
        return result
    }
    suspend fun warm(context:Context,works:List<Work>){
        val ordered=works.sortedBy{CatalogPolicy.normalize(it.title)}
        val selected=CatalogPolicy.unique(works.filter{CatalogPolicy.popularityRank(it) != null}.take(3)+works.take(6)+ordered.take(18)+
            ordered.groupBy{it.category}.values.flatMap{it.take(2)}+
            ordered.flatMap{w->w.genres.map{it to w}}.groupBy({it.first},{it.second}).values.flatMap{it.take(2)}).take(48)
        for(batch in selected.chunked(3))coroutineScope{
            batch.map{w->async{
                try{
                    val cover=w.cover ?: resolve(context,w)
                    if(cover==null)return@async
                    val request=ImageRequest.Builder(context).data(cover).size(240,360).apply{
                        Sources.match(w.url)?.let{setHeader("Referer",it.root)}
                    }.build()
                    val loader = images(context,w.source)
                    loader.execute(request)
                }catch(e:CancellationException){throw e}catch(_:Exception){}
            }}.awaitAll()
        }
    }
}
