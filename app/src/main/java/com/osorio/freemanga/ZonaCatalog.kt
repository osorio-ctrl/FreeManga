package com.osorio.freemanga

import android.content.Context
import androidx.compose.runtime.*
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.Cache
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import org.jsoup.Jsoup

internal data class ZonaGenre(val label: String, val url: String) {
    val key get() = GenreTags.key(label)
}

internal class ZonaCatalog(context: Context) {
    private val source = Sources.all.first { it.name == "ZonaTMO" }
    private val client = OkHttpClient.Builder().callTimeout(10, TimeUnit.SECONDS)
        .cache(Cache(File(context.cacheDir, "zona-metadata"), 12L * 1024 * 1024))
        .followRedirects(false).build()
    private val extractor = TmoExtractor(source, client)
    private val prefs = context.getSharedPreferences("zona-taxonomy", Context.MODE_PRIVATE)
    private val slots = Semaphore(4)
    private val inFlight = ConcurrentHashMap.newKeySet<String>()
    private val failedAt = ConcurrentHashMap<String, Long>()
    val metadata = MutableStateFlow<Map<String, Work>>(emptyMap())
    val genres = MutableStateFlow(prefs.getString("directory", "").orEmpty().lineSequence()
        .mapNotNull { line -> line.split('\t', limit = 2).takeIf { it.size == 2 }?.let { ZonaGenre(it[0], it[1]) } }
        .filter { validTag(it.url) }.toList())

    suspend fun loadGenres() {
        val result = fetchPublic(client, source.root + "generos", "text/html", 2_500_000L, sameHostRedirects = true)
        if (result.status != Status.OK) return
        val entries = parseGenres(result.body, result.finalUrl ?: source.root)
        if (entries.isNotEmpty()) {
            genres.value = entries
            prefs.edit().putString("directory", entries.joinToString("\n") { it.label + "\t" + it.url }).apply()
        }
    }

    suspend fun genrePage(tag: ZonaGenre, page: Int) = extractor.genrePage(tag.url, page)

    suspend fun enrich(works: List<Work>) {
        val todo = works.filter { it.source == source.name && it.ranks["publisher:zona-genres"] != 1 }
            .distinctBy(CatalogStore::workKey)
        todo.chunked(4).forEach { batch ->
            coroutineScope {
                batch.map { work -> async {
                    val key = CatalogStore.workKey(work)
                    if (key in metadata.value || System.currentTimeMillis() - (failedAt[key] ?: 0) < 120_000 ||
                        !inFlight.add(key)) return@async null
                    try {
                        val inspected = slots.withPermit { extractor.inspect(work) }.work
                        if (inspected.ranks["publisher:zona-genres"] == 1) key to inspected
                        else { failedAt[key] = System.currentTimeMillis(); null }
                    } finally {
                        inFlight.remove(key)
                    }
                } }.awaitAll().filterNotNull().takeIf { it.isNotEmpty() }?.let { updates ->
                    metadata.update { (it + updates).entries.toList().takeLast(1800).associate { row -> row.toPair() } }
                }
            }
        }
    }

    companion object {
        private fun validTag(raw: String): Boolean {
            val url = raw.toHttpUrlOrNull() ?: return false
            return Sources.host(raw) == "zonatmo.org" && url.pathSegments.size == 2 &&
                url.pathSegments[0] == "tag" && url.pathSegments[1].isNotBlank()
        }

        internal fun parseGenres(html: String, base: String): List<ZonaGenre> = Jsoup.parse(html, base)
            .select("a[href]").mapNotNull { link ->
                val url = link.absUrl("href")
                if (!validTag(url)) return@mapNotNull null
                val text = link.text().replace(Regex("""\s+\d[\d.,\s]*$"""), "").trim()
                text.takeIf(String::isNotBlank)?.let { ZonaGenre(it, url) }
            }.distinctBy(ZonaGenre::url)
    }
}

internal val LocalZonaCatalog = staticCompositionLocalOf<ZonaCatalog?> { null }

internal fun mergeZonaMetadata(work: Work, rows: Map<String, Work>): Work =
    rows[CatalogStore.workKey(work)]?.let { CatalogPolicy.mergeMetadata(work, it).copy(language = work.language ?: it.language) } ?: work

@Composable
internal fun zonaWorksWithMetadata(works: List<Work>, inspect: Boolean = true): List<Work> {
    val catalog = LocalZonaCatalog.current ?: return works
    val metadata by catalog.metadata.collectAsState()
    val requested = remember(works) { works.filter { it.source == "ZonaTMO" }.takeLast(28) }
    LaunchedEffect(catalog, requested, inspect) { if (inspect) catalog.enrich(requested) }
    return remember(works, metadata) { works.map { mergeZonaMetadata(it, metadata) } }
}
