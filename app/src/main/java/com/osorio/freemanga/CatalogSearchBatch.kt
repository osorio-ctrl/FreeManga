package com.osorio.freemanga

import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** Search each recognized title through the normal source sessions and publish their combined progress. */
internal class CatalogSearchBatch(
    queries: List<String>,
    session: (String) -> LiveCatalogSession,
) {
    private val sessions = queries.associateWith(session)
    private val pages = mutableMapOf<String, LiveCatalogSession.Batch>()

    suspend fun next(onPartial: suspend (LiveCatalogSession.Batch) -> Unit) = coroutineScope {
        sessions.forEach { (query, session) ->
            if (pages[query]?.hasMore == false) return@forEach
            launch {
                pages[query] = session.next {
                    pages[query] = it
                    onPartial(snapshot())
                }
                onPartial(snapshot())
            }
        }
    }

    private fun snapshot(): LiveCatalogSession.Batch {
        val ordered = sessions.keys.mapNotNull(pages::get)
        return LiveCatalogSession.Batch(
            works = ordered.flatMap { it.works },
            hasMore = ordered.size < sessions.size || ordered.any { it.hasMore },
            unavailable = ordered.maxOfOrNull { it.unavailable } ?: 0,
            capped = ordered.any { it.capped },
        )
    }
}
