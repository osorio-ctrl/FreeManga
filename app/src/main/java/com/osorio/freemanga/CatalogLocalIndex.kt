package com.osorio.freemanga

/** Immutable local index; grouping and normalization run once per snapshot. */
internal class CatalogLocalIndex(input:List<Work>, preferredLanguage:String="es"){
    // Merge newly discovered metadata for identical URLs without changing arrival order.
    private val merged=linkedMapOf<String,Work>().apply{
        for(w in input){
            if(Sources.match(w.url)?.name!=w.source)continue
            val key=CatalogPolicy.canonical(w.url)
            put(key,get(key)?.let{CatalogPolicy.mergeMetadata(it,w)}?:w)
        }
    }.values.filter{PublishedTitle.valid(it.title)&&!MangaDexSupport.hidden(it)}
    val identity=WorkIdentity(merged,preferredLanguage)
    val works=identity.works
    val shelves:Map<String,List<Work>> = linkedMapOf<String,List<Work>>().apply{
        if(works.isNotEmpty())put("@all",works)
        putAll(GenreTags.groups(works))
        val untagged=works.filter{GenreTags.keys(it.genres).isEmpty()}
        if(untagged.isNotEmpty())put("@unknown",untagged)
    }
    private val fields=works.map { w ->
        (listOf(w.title,w.category)+w.aliases+w.genres.flatMap(GenreTags::searchAliases)+w.artists).map(CatalogPolicy::searchKey)
    }
    fun findRanked(queries: List<String>): List<Work> {
        val terms = queries.map { CatalogPolicy.titleKey(it) to GenreTags.key(it) }.filter { it.first.isNotBlank() }
        return works.mapNotNull { work ->
            val titles = (listOf(work.title) + work.aliases).map(CatalogPolicy::titleKey)
            val genres = GenreTags.keys(work.genres)
            val score = terms.maxOfOrNull { (needle, genre) ->
                when {
                    needle in titles -> 4
                    titles.any { needle in it } -> 3
                    (listOf(work.title) + work.aliases).any { EditionCompatibility.matchesDocumentedAlias(it, needle) } -> 2
                    genre in genres -> 1
                    else -> 0
                }
            } ?: 0
            score.takeIf { it > 0 }?.let { work to it }
        }.sortedByDescending { it.second }.map { it.first }
    }

    fun findTitles(query:String):List<Work> = works.filter{CatalogPolicy.titleMatches(it,query)}
    fun find(query:String):List<Work>{
        val needle=CatalogPolicy.searchKey(query)
        if(needle.isBlank())return works
        val tag=GenreTags.key(query)
        return works.filterIndexed { i,w->fields[i].any{it.contains(needle)} || tag in GenreTags.keys(w.genres) }
    }
}
