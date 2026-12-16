package com.osorio.freemanga

/** Stronger identity check for automatic reading than for display deduplication. */
internal object EditionCompatibility {
    fun sameWork(a:Work,b:Work):Boolean{
        if(CatalogPolicy.canonical(a.url)==CatalogPolicy.canonical(b.url))return true
        val names=(listOf(a.title)+a.aliases).map(CatalogPolicy::searchKey).filter{it.length>=9}.toSet()
        if(names.intersect((listOf(b.title)+b.aliases).map(CatalogPolicy::searchKey).toSet()).isEmpty())return false
        val authors=a.artists.map(CatalogPolicy::searchKey).filter{it.isNotBlank()}.toSet()
        val others=b.artists.map(CatalogPolicy::searchKey).filter{it.isNotBlank()}.toSet()
        if(authors.isNotEmpty()&&others.isNotEmpty())return authors.intersect(others).isNotEmpty()
        // Do not auto-switch ambiguous title-only matches.
        return a.cover!=null&&a.cover==b.cover
    }
}
