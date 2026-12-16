package com.osorio.freemanga

internal object ChapterTimeline {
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
