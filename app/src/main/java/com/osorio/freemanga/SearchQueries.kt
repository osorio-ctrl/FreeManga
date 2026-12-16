package com.osorio.freemanga

internal object SearchQueries {
    const val maxEntries = 8
    private val ignoredLine = Regex(
        """^(?:chapter|capítulo|capitulo|episode|epis[oó]dio|volume|vol\.?|scan|page|página)\s*[:.#-]?\s*\d+(?:[.,]\d+)?$""",
        RegexOption.IGNORE_CASE
    )
    private val webText = Regex("""(?:https?://|www\.|@[\p{L}\p{N}_])""", RegexOption.IGNORE_CASE)

    fun entries(lines: Iterable<String>, limit: Int = maxEntries): List<String> = lines
        .map { it.trim().replace(Regex("\\s+"), " ").take(130) }
        .filter { it.any(Char::isLetter) && CatalogPolicy.titleKey(it).length >= 2 }
        .distinctBy(CatalogPolicy::titleKey)
        .take(limit)

    fun imageTitles(blocks: List<List<String>>, knownNames: Map<String, String>): List<String> {
        val suggestions = blocks.asSequence().flatMap { block ->
            val lines = block.map(String::trim).filter {
                it.length in 2..110 && !ignoredLine.matches(it) && !webText.containsMatchIn(it)
            }
            val combined = lines.joinToString(" ").takeIf { lines.size in 2..3 && it.length <= 85 }
            val exactBlock = combined?.let { knownNames[CatalogPolicy.titleKey(it)] }
            if (exactBlock != null) {
                sequenceOf(exactBlock)
            } else {
                val exactLines = lines.mapNotNull { knownNames[CatalogPolicy.titleKey(it)] }
                if (exactLines.isNotEmpty()) exactLines.asSequence()
                else (lines + listOfNotNull(combined)).asSequence()
            }
        }.toList()
        return entries(suggestions, 24)
    }

    fun groupMatches(name: String, query: String): Boolean {
        val tokens = CatalogPolicy.titleKey(query).split(' ').filter(String::isNotBlank)
        val title = CatalogPolicy.titleKey(name)
        return tokens.all { it in title }
    }
}
