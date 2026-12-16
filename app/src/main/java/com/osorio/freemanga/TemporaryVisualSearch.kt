package com.osorio.freemanga

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.CachePolicy
import coil.request.SuccessResult
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.*
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs

internal data class VisualSearchResult(val query:String,val matches:List<Work>)

/** Local recognition only. No photograph or attachment is uploaded or persisted. */
internal object TemporaryVisualSearch{
    suspend fun analyze(context:Context,uri:Uri,archive:CatalogLocalIndex):VisualSearchResult=withContext(Dispatchers.IO){
        val mime=context.contentResolver.getType(uri).orEmpty()
        if(mime.startsWith("text/")){
            val text=context.contentResolver.openInputStream(uri)?.bufferedReader()?.use{r->
                val buf=CharArray(8192);val n=r.read(buf);if(n>0)String(buf,0,n)else ""
            }.orEmpty()
            return@withContext VisualSearchResult(bestQuery(text.lines(),archive),emptyList())
        }
        val bitmap=if(mime=="application/pdf")pdfFirstPage(context,uri)else image(context,uri)
        try{
            val recognizer=TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            val text=try{
                suspendCancellableCoroutine<String>{c->
                    recognizer.process(InputImage.fromBitmap(bitmap,0))
                        .addOnSuccessListener{if(c.isActive)c.resume(it.text)}
                        .addOnFailureListener{if(c.isActive)c.resumeWithException(it)}
                }
            }finally{recognizer.close()}
            val q=bestQuery(text.lines(),archive)
            // Approximate near-duplicate covers only, bounded and cache-only.
            // Never initiate dozens of network requests for a photograph.
            val target=fingerprint(bitmap)
            val candidates=((if(q.isNotBlank())archive.findTitles(q).take(24) else emptyList())+archive.works.take(100)).distinctBy{it.url}.take(100)
            val ranked=mutableListOf<Pair<Work,Int>>()
            for(w in candidates){
                ensureActive()
                val cover=w.cover?.takeIf(PublishedImages::validUrl)?:continue
                val req=ImageRequest.Builder(context).data(cover).size(96,128).allowHardware(false)
                    .networkCachePolicy(CachePolicy.DISABLED).diskCachePolicy(CachePolicy.READ_ONLY).memoryCachePolicy(CachePolicy.READ_ONLY).build()
                val result=context.imageLoader.execute(req) as? SuccessResult?:continue
                val thumbnail=result.drawable.toBitmap(32,32)
                val hash=fingerprint(thumbnail)
                val distance=java.lang.Long.bitCount(target xor hash)
                if(distance<=10)ranked.add(w to distance)
            }
            VisualSearchResult(q,ranked.sortedBy{it.second}.take(12).map{it.first})
        }finally{bitmap.recycle()}
    }
    private fun bestQuery(lines:List<String>,archive:CatalogLocalIndex):String{
        val candidates=lines.map{it.trim().take(160)}.filter{it.length>=3&&it.any(Char::isLetter)}.distinct().take(12)
        val combined=candidates.take(3).joinToString(" ").take(180)
        val options=(listOf(combined)+candidates).filter{it.isNotBlank()}
        return options.map{q->q to (archive.findTitles(q).firstOrNull()?.let{CatalogPolicy.titleScore(it,q)}?:0)}
            .maxByOrNull{it.second}?.takeIf{it.second>0}?.first?:candidates.maxByOrNull{it.length}.orEmpty()
    }
    private fun image(context:Context,uri:Uri):Bitmap{
        if(Build.VERSION.SDK_INT>=28)return ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver,uri)){decoder,info,_->
            val s=maxOf(info.size.width,info.size.height);if(s>1600)decoder.setTargetSampleSize((s+1599)/1600)
            decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
        }
        val opt=BitmapFactory.Options().apply{inJustDecodeBounds=true}
        context.contentResolver.openInputStream(uri)?.use{BitmapFactory.decodeStream(it,null,opt)}
        val max=maxOf(opt.outWidth,opt.outHeight);require(max>0)
        val actual=BitmapFactory.Options().apply{inSampleSize=((max+1599)/1600).coerceAtLeast(1)}
        return context.contentResolver.openInputStream(uri)?.use{BitmapFactory.decodeStream(it,null,actual)}?:error("Unsupported image")
    }
    private fun pdfFirstPage(context:Context,uri:Uri):Bitmap{
        val fd=context.contentResolver.openFileDescriptor(uri,"r")?:error("Unavailable file")
        PdfRenderer(fd).use{renderer->
            require(renderer.pageCount>0)
            renderer.openPage(0).use{page->
                val scale=1600f/maxOf(page.width,page.height).coerceAtLeast(1)
                val bitmap=Bitmap.createBitmap((page.width*scale).toInt().coerceAtLeast(1),(page.height*scale).toInt().coerceAtLeast(1),Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(android.graphics.Color.WHITE)
                page.render(bitmap,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                return bitmap
            }
        }
    }
    private fun fingerprint(bitmap:Bitmap):Long{
        val small=Bitmap.createScaledBitmap(bitmap,9,8,true)
        fun gray(x:Int,y:Int):Int{
            val p=small.getPixel(x,y)
            return (android.graphics.Color.red(p)*299+android.graphics.Color.green(p)*587+android.graphics.Color.blue(p)*114)/1000
        }
        var hash=0L
        for(y in 0..7)for(x in 0..7)if(gray(x,y)>gray(x+1,y))hash=hash or (1L shl (y*8+x))
        if(small!==bitmap)small.recycle()
        return hash
    }
}
