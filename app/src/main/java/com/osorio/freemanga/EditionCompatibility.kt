package com.osorio.freemanga

internal object EditionCompatibility {
    fun titles(work: Work) = (listOf(work.title) + work.aliases)
        .map(CatalogPolicy::titleKey).filter { it.length >= 3 }.toSet()

    fun creators(work: Work) = work.artists.map(CatalogPolicy::titleKey).filter(String::isNotBlank).toSet()
    fun cover(work: Work) = work.cover?.substringBefore('?')?.takeIf(String::isNotBlank)

    fun conflicts(a: Set<String>, b: Set<String>): Boolean {
        val left = a.groupBy { it.substringBefore(':') }
        val right = b.groupBy { it.substringBefore(':') }
        // One provider's unique work ID must not be bridged by a similar title.
        return left.keys.intersect(right.keys).any { namespace ->
            namespace in setOf("md", "mal", "al", "mu") && left.getValue(namespace).none { it in right.getValue(namespace) }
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

    fun sameEvidence(
        aNames: Set<String>, bNames: Set<String>, aAuthors: Set<String>, bAuthors: Set<String>,
        aCover: String?, bCover: String?, aRefs: Set<String>, bRefs: Set<String>
    ): Boolean {
        if (conflicts(aRefs, bRefs)) return false
        if (aRefs.any { it in bRefs }) return true
        val authorMatch = aAuthors.any { it in bAuthors }
        if (aAuthors.isNotEmpty() && bAuthors.isNotEmpty() && !authorMatch) return false
        val sameCover = aCover != null && aCover == bCover
        return (sameCover && authorMatch) ||
            aNames.any { it in bNames && (distinctive(it) || authorMatch || sameCover) }
    }
}
