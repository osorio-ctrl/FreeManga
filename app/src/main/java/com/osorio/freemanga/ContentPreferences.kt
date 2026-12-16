package com.osorio.freemanga

internal object ContentPreferences {
    val emoji = linkedMapOf("adult" to "🔞", "gore" to "🩸", "horror" to "👻", "girls love" to "♀️", "boys love" to "♂️")
    val categories = emoji.keys
    val defaults = categories - "adult"

    fun restrictions(work: Work): Set<String> = buildSet {
        addAll(GenreTags.keys(work.genres).filter { it in categories })
        if (work.ranks["publisher:adult"] == 1 || GenreTags.key(work.category) == "adult") add("adult")
    }

    fun needsZonaMetadata(work: Work, enabled: Set<String>): Boolean =
        work.source == "ZonaTMO" && work.ranks["publisher:zona-genres"] != 1 &&
            (!enabled.containsAll(categories - "adult") ||
                ("adult" !in enabled && work.ranks["publisher:zona-audience"] != 1))

    fun allows(work: Work, enabled: Set<String>): Boolean =
        enabled.containsAll(restrictions(work)) && !needsZonaMetadata(work, enabled)

    private val communityLabels = mapOf(
        "adult" to Regex("""(?:\+1[89]|1[89]\+|\b(?:nsfw|hentai|smut)\b)"""),
        "horror" to Regex("""\b(?:horror|terror)\b"""),
        "gore" to Regex("""\bgore\b"""),
        "girls love" to Regex("""\b(?:gl|yuri|girls'? love|shoujo[ -]ai)\b"""),
        "boys love" to Regex("""\b(?:bl|yaoi|boys'? love|shou?nen[ -]ai)\b"""),
    )

    fun allowsCommunity(labels: String, works: List<Work>, enabled: Set<String>): Boolean {
        val key = CatalogPolicy.searchKey(labels)
        if (communityLabels.any { (category, pattern) -> category !in enabled && pattern.containsMatchIn(key) }) return false
        return works.isEmpty() || works.any { allows(it, enabled) } ||
            works.any { enabled.containsAll(restrictions(it)) && needsZonaMetadata(it, enabled) }
    }
}
