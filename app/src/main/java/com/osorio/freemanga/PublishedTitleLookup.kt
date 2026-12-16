package com.osorio.freemanga

import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONObject

internal data class LocalizedNames(val localized: Map<String, List<String>> = emptyMap(), val common: List<String> = emptyList()) {
    fun forLanguage(language: String): List<String> = (
        localized.filterKeys { ReadingLanguages.same(it, language) }.values.flatten() + common +
            localized.values.flatten()
        ).filter(PublishedTitle::valid).distinctBy(CatalogPolicy::titleKey)
}

internal class PublishedTitleLookup {
    private val http = OkHttpClient.Builder().callTimeout(5, TimeUnit.SECONDS).followRedirects(false).build()
    private val cache = object : LinkedHashMap<String, LocalizedNames>(48, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, LocalizedNames>?) = size > 48
    }

    suspend fun names(work: Work): LocalizedNames {
        val key = CatalogPolicy.canonical(work.url)
        synchronized(cache) { cache[key] }?.let { return it }
        val resolved = coroutineScope {
            val dex = async { mangaDex(work) }
            val ani = async { aniList(work.title, WorkReferences.of(work), listOf(work.title) + work.aliases) }
            merge(dex.await(), ani.await())
        }
        if (resolved.localized.isNotEmpty() || resolved.common.isNotEmpty()) synchronized(cache) { cache[key] = resolved }
        return resolved
    }

    suspend fun queryNames(query: String): List<String> {
        val key = "query:" + CatalogPolicy.titleKey(query)
        if (CatalogPolicy.titleKey(query).length < 4) return emptyList()
        synchronized(cache) { cache[key] }?.let { return it.common }
        val result = aniList(query, emptySet(), listOf(query)).forLanguage("en").take(6)
        if (result.isNotEmpty()) synchronized(cache) { cache[key] = LocalizedNames(common = result) }
        return result
    }

    private suspend fun mangaDex(work: Work): LocalizedNames {
        val refs = WorkReferences.of(work)
        val exact = (listOf(work.title) + work.aliases).map(CatalogPolicy::titleKey).filter(String::isNotBlank).toSet()
        val id = refs.firstOrNull { it.startsWith("md:") }?.substringAfter(':')?.takeIf(MangaDexSupport.uuid::matches)
        val base = "https://api.mangadex.org/manga".toHttpUrl().newBuilder()
        val url = if (id != null) base.addPathSegment(id).build()
            else base.addQueryParameter("title", work.title).addQueryParameter("limit", "10").build()
        val reply = fetchPublic(http, url.toString(), "application/json", sameHostRedirects = true)
        if (reply.status != Status.OK) return LocalizedNames()
        return runCatching {
            val data = JSONObject(reply.body)
            if (id != null) namesFromDex(data.getJSONObject("data").getJSONObject("attributes"))
            else {
                val matches = data.getJSONArray("data").objects().mapNotNull { item ->
                    val attrs = item.optJSONObject("attributes") ?: return@mapNotNull null
                    val other = WorkReferences.fromDex(attrs.optJSONObject("links")).toSet()
                    val names = namesFromDex(attrs)
                    if (EditionCompatibility.conflicts(refs, other)) null
                    else if (refs.intersect(other).isNotEmpty()) names to 2
                    else if (names.localized.values.flatten().any { CatalogPolicy.titleKey(it) in exact }) names to 1
                    else null
                }.sortedByDescending { it.second }
                matches.firstOrNull()?.takeIf { first -> matches.drop(1).none { it.second == first.second } }?.first
                    ?: LocalizedNames()
            }
        }.getOrDefault(LocalizedNames())
    }

    private suspend fun aniList(query: String, refs: Set<String>, exact: List<String>): LocalizedNames = withContext(Dispatchers.IO) {
        try {
            val id = refs.firstOrNull { it.startsWith("al:") }?.substringAfter(':')?.toIntOrNull()
            val variables = JSONObject()
            val selection = "id idMal title { romaji english native } synonyms countryOfOrigin"
            val document = if (id != null) {
                variables.put("id", id)
                "query(\$id:Int){Media(id:\$id,type:MANGA){$selection}}"
            } else {
                variables.put("query", query)
                "query(\$query:String){Page(page:1,perPage:6){media(type:MANGA,search:\$query){$selection}}}"
            }
            val body = JSONObject().put("query", document).put("variables", variables)
                .toString().toRequestBody("application/json".toMediaType())
            val request = Request.Builder().url("https://graphql.anilist.co").post(body)
                .header("User-Agent", "FreeManga/0.2 (public metadata client)").build()
            http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext LocalizedNames()
                val data = JSONObject(response.peekBody(500_000L).string()).optJSONObject("data") ?: return@withContext LocalizedNames()
                if (id != null) return@withContext data.optJSONObject("Media")?.let(::namesFromAni) ?: LocalizedNames()
                val keys = exact.map(CatalogPolicy::titleKey).filter(String::isNotBlank).toSet()
                val candidates = data.optJSONObject("Page")?.optJSONArray("media")?.objects().orEmpty()
                val matches = candidates.mapNotNull { item ->
                    val names = namesFromAni(item)
                    val external = setOf("al:" + item.optInt("id"), "mal:" + item.optInt("idMal", -1))
                    if (EditionCompatibility.conflicts(refs, external.filterNot { it.endsWith(":-1") }.toSet())) null
                    else if (external.intersect(refs).isNotEmpty()) names to 2
                    else if (names.forLanguage("en").any { CatalogPolicy.titleKey(it) in keys }) names to 1
                    else null
                }.sortedByDescending { it.second }
                matches.firstOrNull()?.takeIf { first -> matches.drop(1).none { it.second == first.second } }?.first
                    ?: LocalizedNames()
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { LocalizedNames() }
    }

    companion object {
        internal fun namesFromDex(attrs: JSONObject): LocalizedNames {
            val rows = listOfNotNull(attrs.optJSONObject("title")) + attrs.optJSONArray("altTitles")?.objects().orEmpty()
            return LocalizedNames(rows.flatMap { row ->
                row.keys().asSequence().map { key -> key to row.optString(key) }.filter { PublishedTitle.valid(it.second) }.toList()
            }.groupBy({ it.first }, { it.second }))
        }

        internal fun namesFromAni(item: JSONObject): LocalizedNames {
            val titles = item.optJSONObject("title") ?: JSONObject()
            val native = when (item.optString("countryOfOrigin")) { "JP" -> "ja"; "KR" -> "ko"; "CN", "TW" -> "zh"; else -> "und" }
            val localized = mapOf("en" to listOf(titles.optString("english")), native to listOf(titles.optString("native")))
            val synonyms = item.optJSONArray("synonyms")
            return LocalizedNames(localized, listOf(titles.optString("romaji")) +
                (0 until (synonyms?.length() ?: 0)).mapNotNull { index -> synonyms?.optString(index)?.takeIf(PublishedTitle::valid) })
        }

        internal fun merge(a: LocalizedNames, b: LocalizedNames) = LocalizedNames(
            (a.localized.keys + b.localized.keys).associateWith { a.localized[it].orEmpty() + b.localized[it].orEmpty() },
            a.common + b.common)
    }
}
