package com.osorio.freemanga

internal object EditionCompatibility {
    // Published aliases for editions that expose different translated titles and cover URLs.
    private val documentedAliases = listOf(
        listOf("Villano Sin Rival", "Villano Sin Igual", "Villain Unrivaled", "Agyeogmussang", "악역무쌍")
    ).flatMap { names ->
        val keys = names.map(CatalogPolicy::titleKey).toSet()
        keys.map { it to keys }
    }.toMap()

    fun titles(work: Work): Set<String> {
        val keys = (listOf(work.title) + work.aliases).map(CatalogPolicy::titleKey).filter { it.length >= 3 }
        return keys.flatMap { documentedAliases[it] ?: setOf(it) }.toSet()
    }

    fun aliases(work: Work): List<String> = (listOf(work.title) + work.aliases)
        .map(CatalogPolicy::titleKey).flatMap { documentedAliases[it].orEmpty() }.distinct()

    fun matchesDocumentedAlias(title: String, query: String): Boolean =
        documentedAliases[CatalogPolicy.titleKey(title)]?.any { it.contains(query) } == true

    private fun knownAlias(aNames: Set<String>, bNames: Set<String>) =
        aNames.any { it in documentedAliases && it in bNames }

    fun creators(work: Work) = work.artists.map(CatalogPolicy::titleKey).filter(String::isNotBlank).toSet()
    fun cover(work: Work) = work.cover?.substringBefore('?')?.takeIf(String::isNotBlank)

    fun conflicts(a: Set<String>, b: Set<String>): Boolean {
        val left = a.groupBy { it.substringBefore(':') }
        val right = b.groupBy { it.substringBefore(':') }
        // One provider's unique work ID must not be bridged by a similar title.
        return left.keys.intersect(right.keys).any { namespace ->
            namespace in setOf("md", "mal", "al", "mu", "manga-one") && left.getValue(namespace).none { it in right.getValue(namespace) }
        }
    }

    fun distinctive(key: String) = key.length >= 12 || (key.length >= 8 && ' ' in key) ||
        (key.length >= 4 && key.any { Character.UnicodeScript.of(it.code) in eastAsianScripts })

    private val eastAsianScripts = setOf(Character.UnicodeScript.HAN, Character.UnicodeScript.HANGUL,
        Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA)

    fun sameWork(a: Work, b: Work): Boolean {
        if (CatalogPolicy.canonical(a.url) == CatalogPolicy.canonical(b.url)) return true
        val aNames = titles(a)
        val bNames = titles(b)
        val aAuthors = creators(a)
        val bAuthors = creators(b)
        val aRefs = WorkReferences.of(a)
        val bRefs = WorkReferences.of(b)
        if (!sameEvidence(aNames, bNames, aAuthors, bAuthors, cover(a), cover(b), aRefs, bRefs)) return false
        if (aRefs.any { it in bRefs } || aAuthors.any { it in bAuthors } ||
            (cover(a) != null && cover(a) == cover(b))) return true
        // A distinctive alias published for a work is evidence; a repeated display title alone is ambiguous.
        return CatalogPolicy.titleKey(a.title) != CatalogPolicy.titleKey(b.title) &&
            aNames.any { it in bNames && distinctive(it) }
    }

    fun possibleWork(a: Work, b: Work) = CatalogPolicy.canonical(a.url) == CatalogPolicy.canonical(b.url) ||
        sameEvidence(titles(a), titles(b), creators(a), creators(b), cover(a), cover(b),
            WorkReferences.of(a), WorkReferences.of(b))

    private val genericTitleWords = setOf("el", "la", "de", "del", "los", "the", "and", "manga", "manhwa", "sin")
    private fun plausibleCoverAlias(a: Set<String>, b: Set<String>): Boolean {
        val left = a.flatMap { it.split(' ') }.filter { it.length >= 3 && it !in genericTitleWords }.toSet()
        val right = b.flatMap { it.split(' ') }.filter { it.length >= 3 && it !in genericTitleWords }.toSet()
        return left.intersect(right).any { it.length >= 5 }
    }

    fun sameEvidence(
        aNames: Set<String>, bNames: Set<String>, aAuthors: Set<String>, bAuthors: Set<String>,
        aCover: String?, bCover: String?, aRefs: Set<String>, bRefs: Set<String>
    ): Boolean {
        if (conflicts(aRefs, bRefs)) return false
        if (aRefs.any { it in bRefs } || knownAlias(aNames, bNames)) return true
        val authorMatch = aAuthors.any { it in bAuthors }
        if (aAuthors.isNotEmpty() && bAuthors.isNotEmpty() && !authorMatch) return false
        val sameCover = aCover != null && aCover == bCover
        return (sameCover && (authorMatch || plausibleCoverAlias(aNames, bNames))) ||
            aNames.any { it in bNames && (distinctive(it) || authorMatch || sameCover) }
    }
}
