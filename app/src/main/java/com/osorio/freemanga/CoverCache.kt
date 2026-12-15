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
    fun install(context:Context){
        Coil.setImageLoader{
            ImageLoader.Builder(context.applicationContext)
                .diskCache{DiskCache.Builder().directory(File(context.cacheDir,"cover-cache-v1")).maxSizeBytes(96L*1024*1024).build()}
                .build()
        }
    }
    suspend fun warm(context:Context,works:List<Work>){
        val selected=CatalogPolicy.unique(works.take(24)+works.groupBy{it.category}.values.flatMap{it.take(2)}+
            works.flatMap{w->w.genres.map{it to w}}.groupBy({it.first},{it.second}).values.flatMap{it.take(2)})
            .filter{it.cover!=null}.take(48)
        for(batch in selected.chunked(3))coroutineScope{
            batch.map{w->async{
                try{
                    val request=ImageRequest.Builder(context).data(w.cover).size(240,360).apply{
                        Sources.match(w.url)?.let{setHeader("Referer",it.root)}
                    }.build()
                    context.imageLoader.execute(request)
                }catch(e:CancellationException){throw e}catch(_:Exception){}
            }}.awaitAll()
        }
    }
}
