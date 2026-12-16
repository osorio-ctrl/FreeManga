package com.osorio.freemanga

internal object ContentPreferences {
    val categories = listOf("adult", "horror", "gore", "boys love", "girls love")
    val defaults = categories.filterNot { it == "adult" }.toSet()

    fun restrictions(work: Work): Set<String> = buildSet {
        addAll(GenreTags.keys(work.genres).filter { it in categories })
        if (work.ranks["publisher:adult"] == 1 || GenreTags.key(work.category) in setOf("adult", "erotica", "pornographic", "hentai")) {
            add("adult")
        }
    }

    fun allows(work: Work, enabled: Set<String>): Boolean = enabled.containsAll(restrictions(work))
}
