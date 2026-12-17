package com.osorio.freemanga

import kotlin.math.ln
import kotlin.math.sqrt

internal data class SimilarWork(val work: Work, val artist: String?, val genres: List<String>, val recommended: Boolean = false)

internal fun CatalogLocalIndex.similar(anchor: Work, published: PublishedSuggestions? = null, allowed: (Work) -> Boolean): List<SimilarWork> {
    val tags = GenreTags.keys(anchor.genres + published?.genres.orEmpty()).toSet()
    val ids = published?.series.orEmpty().mapTo(hashSetOf()) { "al:" + it.id }
    val names = published?.series.orEmpty().flatMap { it.names }.toSet()
    val artists = EditionCompatibility.creators(anchor)
    if (tags.isEmpty() && artists.isEmpty() && ids.isEmpty()) return emptyList()
    val frequency = tags.associateWith { shelves[it]?.size ?: 0 }
    val excluded = identity.editions(anchor).mapTo(hashSetOf()) { CatalogPolicy.canonical(it.url) }
    return works.asSequence().mapNotNull { candidate ->
        val candidateTags = GenreTags.keys(candidate.genres).toSet()
        val shared = tags.intersect(candidateTags).sortedBy { frequency[it] }
        val creator = candidate.artists.firstOrNull { CatalogPolicy.titleKey(it) in artists }
        val al = candidate.references.firstOrNull { it.startsWith("al:") }
        val recommended = if (al != null) al in ids else names.isNotEmpty() && EditionCompatibility.titles(candidate).any { it in names }
        if (!recommended && creator == null && shared.isEmpty()) return@mapNotNull null
        if (CatalogPolicy.canonical(candidate.url) in excluded || !allowed(candidate)) return@mapNotNull null
        val score = shared.sumOf { 1.0 + ln((works.size + 1.0) / (1.0 + (frequency[it] ?: 0))) } /
            sqrt(maxOf(1,tags.size + candidateTags.size).toDouble()) + (if (creator != null) 4.0 else 0.0) + (if (recommended) 6.0 else 0.0)
        SimilarWork(candidate,creator,shared.take(3),recommended) to score
    }.sortedWith(compareByDescending<Pair<SimilarWork,Double>> { it.second }
        .thenBy { CatalogPolicy.popularityRank(it.first.work) ?: Int.MAX_VALUE })
        .filterNot { EditionCompatibility.sameWork(anchor,it.first.work) }.take(24).map { it.first }.toList()
}
