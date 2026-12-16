package com.osorio.freemanga

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal data class ImageTitleSuggestions(val titles: List<String>, val unreadable: Int)

internal object VisualTitleSearch {
    suspend fun analyze(context: Context, images: List<Uri>, language: String, known: List<Work>): ImageTitleSuggestions =
        withContext(Dispatchers.IO) {
            val names = known.asSequence().flatMap { work ->
                (listOf(work.title) + work.aliases).asSequence().map { CatalogPolicy.titleKey(it) to work.title }
            }.toMap()
            val latin = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            val localized = when (language) {
                "ja" -> TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
                "ko" -> TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
                "zh" -> TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
                else -> null
            }
            var unreadable = 0
            var cached: List<Pair<String, Long>>? = null
            val perImage = mutableListOf<List<String>>()
            try {
                for (uri in images.distinct().take(SearchQueries.maxEntries)) {
                    ensureActive()
                    val titles = try {
                        val bitmap = decode(context, uri)
                        // ML Kit retains the input while its task runs. Keep the bitmap eligible
                        // for GC after completion rather than recycling it on coroutine cancellation.
                        val image = InputImage.fromBitmap(bitmap, 0)
                        val blocks = (localized?.let { recognize(it, image) }.orEmpty() + recognize(latin, image))
                        val recognized = SearchQueries.imageTitles(blocks, names)
                        if (known.isEmpty() || recognized.any { CatalogPolicy.titleKey(it) in names }) recognized
                        else {
                            val covers = cached ?: cachedCovers(context, known).also { cached = it }
                            val cover = similarCover(fingerprint(bitmap), covers)
                            listOfNotNull(cover) + recognized
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        emptyList()
                    }
                    if (titles.isEmpty()) unreadable++
                    perImage += titles
                }
            } finally {
                latin.close()
                localized?.close()
            }
            val ordered = (0 until (perImage.maxOfOrNull { it.size } ?: 0)).flatMap { rank ->
                perImage.mapNotNull { titles -> titles.getOrNull(rank) }
            }
            ImageTitleSuggestions(SearchQueries.entries(ordered, 24), unreadable)
        }

    private suspend fun recognize(recognizer: TextRecognizer, image: InputImage): List<List<String>> =
        suspendCancellableCoroutine<Text> { continuation ->
            recognizer.process(image).addOnSuccessListener { if (continuation.isActive) continuation.resume(it) }
                .addOnFailureListener { if (continuation.isActive) continuation.resumeWithException(it) }
                .addOnCanceledListener { continuation.cancel() }
        }.textBlocks.map { block -> block.lines.map { it.text } }

    private fun decode(context: Context, uri: Uri): Bitmap {
        require(uri.scheme == "content")
        val files = context.contentResolver
        if (Build.VERSION.SDK_INT >= 28) {
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(files, uri)) { decoder, info, _ ->
                val largest = maxOf(info.size.width, info.size.height)
                decoder.setTargetSampleSize(((largest + 1799) / 1800).coerceAtLeast(1))
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        files.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val largest = maxOf(bounds.outWidth, bounds.outHeight)
        require(largest > 0)
        val options = BitmapFactory.Options().apply { inSampleSize = ((largest + 1799) / 1800).coerceAtLeast(1) }
        return files.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) } ?: error("Image unavailable")
    }

    private suspend fun cachedCovers(context: Context, works: List<Work>): List<Pair<String, Long>> {
        val result = mutableListOf<Pair<String, Long>>()
        for (work in works.filter { it.cover != null }.distinctBy(Work::cover).take(100)) {
            val cover = work.cover?.takeIf(PublishedImages::validUrl) ?: continue
            val loader = if (work.source == "MangaDex") CoverCache.mangaDexImages(context) else context.imageLoader
            val request = ImageRequest.Builder(context).data(cover).size(32)
                .allowHardware(false).networkCachePolicy(CachePolicy.DISABLED)
                .diskCachePolicy(CachePolicy.READ_ONLY).memoryCachePolicy(CachePolicy.READ_ONLY).build()
            val cached = loader.execute(request) as? SuccessResult ?: continue
            result += work.title to fingerprint(cached.drawable.toBitmap(32, 32))
        }
        return result
    }

    private fun similarCover(hash: Long, covers: List<Pair<String, Long>>): String? {
        val ranked = covers.map { (title, candidate) -> title to java.lang.Long.bitCount(hash xor candidate) }
            .sortedBy { it.second }.distinctBy { CatalogPolicy.titleKey(it.first) }
        val first = ranked.firstOrNull() ?: return null
        return first.first.takeIf { first.second <= 8 && (ranked.getOrNull(1)?.second ?: 64) - first.second >= 3 }
    }

    private fun fingerprint(bitmap: Bitmap): Long {
        val small = Bitmap.createScaledBitmap(bitmap, 9, 8, true)
        fun gray(x: Int, y: Int): Int {
            val p = small.getPixel(x, y)
            return ((p shr 16 and 255) * 299 + (p shr 8 and 255) * 587 + (p and 255) * 114)
        }
        var hash = 0L
        for (y in 0..7) for (x in 0..7) if (gray(x, y) > gray(x + 1, y)) hash = hash or (1L shl (y * 8 + x))
        if (small !== bitmap) small.recycle()
        return hash
    }
}
