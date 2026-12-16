package com.osorio.freemanga

import android.content.Context
import androidx.work.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit

/** Chapter refresh continues independently of catalog imports and notification permission. */
class TrackedChapterSync(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        refreshMutex.withLock { refreshTrackedWorks() }
    }

    private suspend fun refreshTrackedWorks(): Result {
        val context = applicationContext
        val now = System.currentTimeMillis()
        val favorites = favoriteWorks(context)
        val history = ReadingLog(context).use { log ->
            if (log.archiveExpired(favorites, now)) historyRevision.value++
            log.works()
        }
        val tracked = CatalogPolicy.unique(favorites + history).filter(CatalogStore::valid)
        val wrapper = WrapperExtractor()
        CatalogStore(context).use { store ->
            val due = tracked.map { it to store.refreshTimes(it) }
                .filter { (_, refresh) -> now - refresh.first >= TimeUnit.HOURS.toMillis(2) }
                .sortedBy { it.second.first }.take(12)
            val scheduled = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
            for (group in due.chunked(3)) {
                coroutineScope {
                    group.map { (work, refresh) -> async {
                        suspend fun update(edition: Work, evidence: Work? = null) {
                            if (!scheduled.add(CatalogStore.workKey(edition))) return
                            val inspected = withTimeoutOrNull(15_000) { wrapper.inspect(edition) } ?: return
                            if (evidence != null && !EditionCompatibility.sameWork(evidence, inspected.work)) return
                            store.saveInspection(edition, inspected)
                            if (inspected.chapters.chapters.isNotEmpty()) store.rememberEdition(work, inspected.work)
                        }

                        val stored = store.linkedEditions(work)
                        coroutineScope {
                            (listOf(work) + stored).distinctBy(CatalogStore::workKey).map { edition ->
                                async { update(edition) }
                            }.awaitAll()
                        }
                        val shouldDiscover = now - refresh.second >= TimeUnit.DAYS.toMillis(1)
                        val discovered = shouldDiscover && withTimeoutOrNull(25_000) {
                            wrapper.discoverEditions(work, work.language ?: "es", stored + work) { editions, evidence ->
                                editions.forEach { update(it, evidence) }
                            }
                            true
                        } == true
                        store.markRefreshed(work, now, discovered)
                    } }.awaitAll()
                }
            }
            if (due.isNotEmpty()) CatalogSyncWorker.publishRevision()
        }
        return Result.success()
    }

    companion object {
        internal val historyRevision = kotlinx.coroutines.flow.MutableStateFlow(0L)
        private val refreshMutex = Mutex()
        private val network = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        fun schedule(context: Context) {
            val work = PeriodicWorkRequestBuilder<TrackedChapterSync>(2, TimeUnit.HOURS)
                .setInitialDelay(2, TimeUnit.HOURS).setConstraints(network).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork("tracked-chapters", ExistingPeriodicWorkPolicy.KEEP, work)
            kick(context)
        }

        fun kick(context: Context) {
            val work = OneTimeWorkRequestBuilder<TrackedChapterSync>().setConstraints(network).build()
            WorkManager.getInstance(context).enqueueUniqueWork("tracked-chapters-soon", ExistingWorkPolicy.KEEP, work)
        }
    }
}
