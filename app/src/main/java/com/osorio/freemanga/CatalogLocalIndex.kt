package com.osorio.freemanga

/** Immutable local index; grouping and normalization run once per snapshot. */
internal class CatalogLocalIndex(input:List<Work>, preferredLanguage:String="es"){
    // Merge newly discovered metadata for identical URLs without changing arrival order.
    private val merged=linkedMapOf<String,Work>().apply{
        for(w in input){
            if(WebPublic.owner(w.url,w.source) == null)continue
            val key=CatalogPolicy.canonical(w.url)
            put(key,get(key)?.let{CatalogPolicy.mergeMetadata(it,w)}?:w)
        }
    }.values.filter{PublishedTitle.valid(it.title)&&!MangaDexSupport.hidden(it)}
    val identity=WorkIdentity(merged,preferredLanguage)
    val works=identity.works
    private val normalized = works.map { work ->
        val titles = listOf(work.title) + work.aliases
        Pair(titles.map(CatalogPolicy::titleKey), GenreTags.keys(work.genres).toSet())
    }
    val shelves:Map<String,List<Work>> by lazy { linkedMapOf<String,List<Work>>().apply{
        if(works.isNotEmpty())put("@all",works)
        putAll(GenreTags.groups(works))
        val untagged=works.filter{GenreTags.keys(it.genres).isEmpty()}
        if(untagged.isNotEmpty())put("@unknown",untagged)
    } }
    private val fields by lazy { works.map { w ->
        (listOf(w.title,w.category)+w.aliases+w.genres.flatMap(GenreTags::searchAliases)+w.artists).map(CatalogPolicy::searchKey)
    } }
    fun findRanked(queries: List<String>): List<Work> {
        val addresses = queries.filter { WebPublic.source(it) != null }.map(CatalogPolicy::canonical).toSet()
        val terms = queries.map { CatalogPolicy.titleKey(it) to GenreTags.key(it) }.filter { it.first.isNotBlank() }
        return works.mapIndexedNotNull { index, work ->
            val (titles, genres) = normalized[index]
            val byAddress = addresses.isNotEmpty() && (CatalogPolicy.canonical(work.url) in addresses ||
                work.references.any { it.startsWith("web-index:") && it.removePrefix("web-index:") in addresses })
            val score = if (byAddress) 8 else terms.maxOfOrNull { (needle, genre) ->
                val title = titles.maxOfOrNull { CatalogPolicy.titleScore(it, needle) } ?: 0
                when {
                    title > 0 -> title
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
