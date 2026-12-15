package com.osorio.freemanga

import android.content.Context
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.TimeUnit

internal class CatalogImport(context: Context, private val store: CatalogStore, private val wrapper: WrapperExtractor) {
    // Revisit pages skipped by the old reader-validation filter, without deleting saved works.
    private val progress = context.getSharedPreferences("catalog-import-v3", Context.MODE_PRIVATE)

    data class Progress(val hasMore: Boolean, val succeeded: Boolean)

    suspend fun advance(only: Set<String>? = null, onBatch: suspend () -> Unit = {}): Progress = importLock.withLock {
        var advanced = false
        var succeeded = false
        // Read the two primary sources first, then make progress on every configured source.
        val sources = wrapper.adapters.filter { only == null || it.source.name in only }.sortedBy { if (it is TmoExtractor) 0 else 1 }
        for (adapter in sources) {
            val name = adapter.source.name
            val now = System.currentTimeMillis()
            if (adapter is TmoExtractor && now >= progress.getLong("ranking:$name", 0)) {
                val ranking = adapter.popular()
                if (ranking.status == Status.OK) {
                    val validated = ranking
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
                // Persist public metadata immediately, independently of reader availability.
                store.save(page)
                succeeded = true
                progress.edit().putString("next:$name", page.next)
                    .putLong("retry:$name", if (page.next == null) now + TimeUnit.HOURS.toMillis(6) else 0).apply()
                advanced = advanced || page.next != null
                if (page.works.isNotEmpty()) onBatch()
            } else {
                store.save(page)
                progress.edit().putLong("retry:$name", now + if(page.status==Status.BLOCKED) TimeUnit.HOURS.toMillis(6) else TimeUnit.MINUTES.toMillis(30)).apply()
            }
        }
        Progress(advanced, succeeded)
    }

    suspend fun accept(adapter: CatalogExtractor, batch: CatalogResult, refresh: Boolean = false): CatalogResult {
        // Discovery is not proof that a native reader is available.
        return batch.copy(works = batch.works.filter { CatalogStore.valid(it) && it.source == adapter.source.name })
    }

    companion object {
        private val importLock = Mutex()
    }
}
