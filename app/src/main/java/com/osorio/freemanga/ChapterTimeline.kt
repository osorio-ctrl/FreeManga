package com.osorio.freemanga

internal data class ChapterChoice(
    val key: String,
    val preferred: ChapterLink?,
    val translations: List<ChapterLink>,
    val copies: Set<String>,
) {
    val displayed: ChapterLink get() = preferred ?: translations.first()
    fun contains(chapter: ChapterLink?) = chapter != null && CatalogPolicy.chapterKey(chapter) in copies
}

internal object ChapterTimeline {
    private fun publisherSequence(chapter: ChapterLink): String? {
        if (chapter.source != "WEBTOON" || chapter.publishedNumber) return null
        val series = WorkReferences.webtoonSeries(chapter.url) ?: return null
        val sequence = EpisodeIndex.webtoonEpisode(chapter.url) ?: return null
        return "$series:$sequence"
    }

    /** A chapter available in the desired language never gets a fallback selector. */
    fun choices(chapters: List<ChapterLink>, language: String?, preferred: String, current: ChapterLink? = null): List<ChapterChoice> {
        val copies = chapters.distinctBy(CatalogPolicy::chapterKey)
        val buckets = copies.groupBy { chapter ->
            publishedNumber(chapter)?.let { "number:$it" } ?: publisherSequence(chapter)
                ?: "copy:" + CatalogPolicy.chapterKey(chapter)
        }
        val priority = compareByDescending<ChapterLink> { it == current }
            .thenByDescending { ReadingLanguages.code(it.language) == ReadingLanguages.code(language) }
            .thenByDescending { it.source == preferred }
        val choices = buckets.flatMap { (key, editions) ->
            val byVolume = editions.groupBy(::volume)
            val groups = if (byVolume.keys.count { it != null } > 1) byVolume else mapOf(null to editions)
            groups.map { (volume, entries) ->
                val selected = entries.filter { language == null || ReadingLanguages.same(it.language, language) }
                    .minWithOrNull(priority)
                val alternatives = if (selected != null) emptyList() else entries
                    .groupBy { ReadingLanguages.base(it.language) }
                    .values.map { it.minWith(priority) }
                    .sortedWith(compareBy<ChapterLink> { ReadingLanguages.base(it.language) == null }
                        .thenBy { ReadingLanguages.label(it.language) })
                ChapterChoice("$key:${volume.orEmpty()}", selected, alternatives,
                    entries.mapTo(hashSetOf(), CatalogPolicy::chapterKey))
            }
        }
        val restarts = buckets.values.any { editions ->
            publishedNumber(editions.first()) != null && editions.mapNotNull(::volume).distinct().size > 1
        }
        if (restarts) {
            val byChapter = choices.associateBy { CatalogPolicy.chapterKey(it.displayed) }
            return ChapterOrder.sorted(choices.map(ChapterChoice::displayed)).map { byChapter.getValue(CatalogPolicy.chapterKey(it)) }
        }
        return choices.sortedWith(compareBy<ChapterChoice> { ChapterOrder.numeric(it.displayed.number) == null }
            .thenBy { ChapterOrder.numeric(it.displayed.number) })
    }

    private fun volume(chapter: ChapterLink): String? =
        ChapterOrder.numeric(chapter.volume)?.toPlainString() ?: chapter.volume?.trim()?.takeIf(String::isNotBlank)

    private fun groups(chapters: List<ChapterLink>, language: String?): List<List<ChapterLink>> {
        val rows = chapters.filter { language == null || ReadingLanguages.same(it.language, language) }
            .distinctBy(CatalogPolicy::chapterKey)
        return rows.groupBy { ReadingLanguages.base(it.language) }.values.flatMap { translations ->
            translations.groupBy(::publishedNumber).flatMap { (number, copies) ->
                if (number == null || copies.first().language.isNullOrBlank()) {
                    copies.map(::listOf)
                } else {
                    val byVolume = copies.groupBy(::volume)
                    // Missing volume is safe to combine only when this number does not restart.
                    if (byVolume.keys.count { it != null } <= 1) listOf(copies) else byVolume.values
                }
            }
        }
    }

    fun merge(
        chapters: List<ChapterLink>, language: String?, preferredSource: String, current: ChapterLink? = null
    ): List<ChapterLink> {
        val preference = compareByDescending<ChapterLink> { it == current }
            .thenByDescending { ReadingLanguages.code(it.language) == ReadingLanguages.code(language) }
            .thenByDescending { it.source == preferredSource }
        val entries = groups(chapters, language).map { it.minWith(preference) }
        val restarts = entries.groupBy { ChapterOrder.numeric(it.number) }.any { (number, copies) ->
            number != null && copies.mapNotNull(::volume).distinct().size > 1
        }
        return if (restarts) ChapterOrder.sorted(entries) else entries.sortedWith(
            compareBy<ChapterLink> { ChapterOrder.numeric(it.number) == null }
                .thenBy { ChapterOrder.numeric(it.number) }
        )
    }

    fun alternatives(chapter: ChapterLink, chapters: List<ChapterLink>): List<ChapterLink> =
        groups(listOf(chapter) + chapters, chapter.language)
            .firstOrNull { chapter in it }.orEmpty().filter { it != chapter }

    fun position(chapter: ChapterLink, chapters: List<ChapterLink>): Int {
        val key = CatalogPolicy.chapterKey(chapter)
        return chapters.indexOfFirst { CatalogPolicy.chapterKey(it) == key }
    }

    private fun publishedNumber(chapter: ChapterLink) =
        ChapterOrder.numeric(chapter.number).takeIf { chapter.publishedNumber }

    fun corresponding(chapter: ChapterLink, chapters: List<ChapterLink>): ChapterLink? {
        val number = publishedNumber(chapter) ?: return null
        val copies = chapters.filter { publishedNumber(it) == number }
        return copies.firstOrNull { volume(it) == volume(chapter) }
            ?: copies.singleOrNull()?.takeIf { volume(it) == null || volume(chapter) == null }
    }
}
