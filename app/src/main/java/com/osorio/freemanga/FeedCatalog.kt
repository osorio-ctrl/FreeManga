package com.osorio.freemanga

/** Fill a sparse shelf using cached works that can actually appear in this feed. */
internal object FeedCatalog {
    fun build(
        visible: List<Work>, archive: List<Work>, language: String,
        enabledContent: Set<String>, minimum: Int = 120,
    ): CatalogLocalIndex {
        val blocked = archive.filter(PublishedExternalReader::excluded)
            .map { CatalogPolicy.canonical(it.url) }.toHashSet()
        fun eligible(work: Work): Boolean =
            work.source != "MangaVault" && CatalogPolicy.canonical(work.url) !in blocked &&
                Sources.isCatalogWork(work) && PublishedTitle.valid(work.title) &&
                !PublishedExternalReader.excluded(work) && ContentVisibility.allows(work, enabledContent)

        val current = DiscoveryRanking.combine(visible.filter(::eligible))
        val projected = current.mapNotNull { DiscoveryLanguage.discoveryProject(it, language) }
        val missing = (minimum - projected.size).coerceAtLeast(0)
        val reserve = if (missing == 0) emptyList() else {
            val shown = projected.map { CatalogPolicy.canonical(it.url) }.toHashSet()
            val candidates = archive.asSequence().filter(::eligible)
                .mapNotNull { DiscoveryLanguage.discoveryProject(it, language) }
                .filter { shown.add(CatalogPolicy.canonical(it.url)) }.toList()
            DiscoveryRanking.ordered(candidates).take(missing)
        }
        val localized = projected + reserve
        val fallback = if (localized.size < 24) DiscoveryRanking.ordered(current).take(120) else emptyList()
        return CatalogLocalIndex(localized + fallback, language, enabledContent = enabledContent)
    }
}
