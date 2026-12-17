package com.osorio.freemanga

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

internal data class SuggestedSeries(val id: Int, val names: Set<String>)
internal data class PublishedSuggestions(val genres: List<String>, val series: List<SuggestedSeries>)

internal object SuggestionLookup {
    private val client = OkHttpClient.Builder().callTimeout(5,TimeUnit.SECONDS).followRedirects(false).build()
    private val cache = object : LinkedHashMap<String,PublishedSuggestions>(48,.75f,true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String,PublishedSuggestions>?) = size > 48
    }
    suspend fun forWork(work: Work): PublishedSuggestions? = withContext(Dispatchers.IO) {
        val key = CatalogPolicy.canonical(work.url)
        synchronized(cache) { cache[key] }?.let { return@withContext it }
        val id = WorkReferences.of(work).firstOrNull { it.startsWith("al:") }?.substringAfter(':')?.toIntOrNull()
        val variables = JSONObject()
        val argument = if (id != null) { variables.put("id",id); "id: \$id" }
            else { variables.put("name",work.title); "search: \$name" }
        val declaration = if (id != null) "\$id: Int!" else "\$name: String!"
        val fields = "id title { romaji english native }"
        val query = """query($declaration) { Page(page:1,perPage:5) { media($argument,type:MANGA) {
            $fields synonyms genres recommendations(sort:RATING_DESC,perPage:12) {
                nodes { rating mediaRecommendation { $fields type } }
            }
        } } }"""
        val body = JSONObject().put("query",query).put("variables",variables).toString()
            .toRequestBody("application/json".toMediaType())
        try {
            val req = Request.Builder().url("https://graphql.anilist.co").post(body).build()
            client.newCall(req).readPublic { response ->
                if (!response.isSuccessful) return@readPublic null
                val data = JSONObject(response.peekBody(250_000).string()).optJSONObject("data")
                val rows = data?.optJSONObject("Page")?.optJSONArray("media")?.objects().orEmpty()
                val aliases = EditionCompatibility.titles(work)
                val hit = rows.singleOrNull { row -> if (id != null) row.optInt("id") == id else
                    PublishedTitleLookup.namesFromAni(row).forLanguage("en").any { CatalogPolicy.titleKey(it) in aliases }
                } ?: return@readPublic null
                val suggestions = hit.optJSONObject("recommendations")?.optJSONArray("nodes")?.objects().orEmpty()
                    .filter { it.optInt("rating") > 0 }.mapNotNull { it.optJSONObject("mediaRecommendation") }
                    .filter { it.optString("type") == "MANGA" }.map { row ->
                        SuggestedSeries(row.optInt("id"),PublishedTitleLookup.namesFromAni(row).forLanguage("en")
                            .map(CatalogPolicy::titleKey).filter(EditionCompatibility::distinctive).toSet())
                    }
                val genres = hit.optJSONArray("genres")
                PublishedSuggestions((0 until (genres?.length() ?: 0)).map { genres!!.getString(it) },suggestions)
            }?.also { synchronized(cache) { cache[key] = it } }
        } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
    }
}
