package com.osorio.freemanga

import android.content.Context
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

internal class CatalogImport(context: Context, private val store: CatalogStore, private val wrapper: WrapperExtractor) {
    private val progress = context.getSharedPreferences("catalog-import", Context.MODE_PRIVATE)
    private val reader = ChapterReader()
    private val images = OkHttpClient.Builder().callTimeout(8, TimeUnit.SECONDS).followRedirects(false).build()

    data class Progress(val hasMore: Boolean, val succeeded: Boolean)

    suspend fun advance(onBatch: suspend () -> Unit = {}): Progress = importLock.withLock {
        var advanced = false
        var succeeded = false
        // Read the two primary sources first, then make progress on every configured source.
        val sources = wrapper.adapters.sortedBy { if (it is TmoExtractor) 0 else 1 }
        for (adapter in sources) {
            val name = adapter.source.name
            val now = System.currentTimeMillis()
            if (adapter is TmoExtractor && now >= progress.getLong("ranking:$name", 0)) {
                val ranking = adapter.popular()
                if (ranking.status == Status.OK) {
                    val validated = accept(adapter, ranking, refresh = true)
                    if (validated.works.isNotEmpty()) {
                        store.replaceRanking(adapter.source, validated.works)
                        onBatch()
                    }
                }
                progress.edit().putLong("ranking:$name", now + TimeUnit.HOURS.toMillis(6)).apply()
            }
            if (now < progress.getLong("retry:$name", 0)) continue
            val page = adapter.catalog(progress.getString("next:$name", null))
            if (page.status == Status.OK || page.status == Status.EMPTY) {
                val validated = accept(adapter, page)
                store.save(validated)
                succeeded = true
                progress.edit().putString("next:$name", page.next)
                    .putLong("retry:$name", if (page.next == null) now + TimeUnit.HOURS.toMillis(6) else 0).apply()
                advanced = advanced || page.next != null
                if (validated.works.isNotEmpty()) onBatch()
            } else {
                store.save(page)
                progress.edit().putLong("retry:$name", now + TimeUnit.MINUTES.toMillis(15)).apply()
            }
        }
        Progress(advanced, succeeded)
    }

    suspend fun accept(adapter: CatalogExtractor, batch: CatalogResult, refresh: Boolean = false): CatalogResult {
        if (batch.status != Status.OK) return batch
        val known = if (refresh) emptySet() else store.hasWorks(batch.works.map(CatalogStore::workKey))
        val accepted = mutableListOf<Work>()
        for (group in batch.works.filterNot { CatalogStore.workKey(it) in known }.chunked(2)) {
            accepted += coroutineScope { group.map { candidate -> async { validate(adapter, candidate) } }.awaitAll().filterNotNull() }
            delay(300)
        }
        return batch.copy(works = accepted)
    }

    private suspend fun validate(adapter: CatalogExtractor, candidate: Work): Work? {
        val inspection = adapter.inspect(candidate)
        val work = inspection.work
        val chapters = inspection.chapters
        if (work.title.isBlank() || chapters.status != Status.OK || chapters.chapters.isEmpty()) return null
        if (adapter is TmoExtractor && !chapters.complete) return null
        val sample = chapters.chapters.first()
        val pages = reader.loadCached(sample).chapter ?: return null
        if (!hasImage(pages.pages.first(), pages.referer, 160)) return null
        val cover = work.cover?.takeIf { hasImage(it, adapter.source.root, 120) }
            ?: listOfNotNull(pages.pages.getOrNull(1), pages.pages.getOrNull(pages.pages.size - 3))
                .distinct().firstOrNull { hasImage(it, pages.referer, 240, coverAspect = true) }
            ?: return null
        store.saveChapters(work, chapters)
        return work.copy(cover = cover, verified = true)
    }

    private suspend fun hasImage(url: String, referer: String?, minimumWidth: Int, coverAspect: Boolean = false) = withContext(Dispatchers.IO) {
        if (!PublishedImages.validUrl(url)) return@withContext false
        try {
            val request = Request.Builder().url(url).apply { referer?.let { header("Referer", it) } }.build()
            images.newCall(request).execute().use { response ->
                val body = response.body ?: return@use false
                if (!response.isSuccessful || body.contentType()?.type != "image") return@use false
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeStream(body.byteStream(), null, bounds)
                bounds.outWidth >= minimumWidth && bounds.outHeight >= 120 &&
                    (!coverAspect || bounds.outHeight.toDouble() / bounds.outWidth in 0.9..2.2)
            }
        } catch (_: IOException) {
            false
        }
    }

    companion object {
        private val importLock = Mutex()
    }
}
