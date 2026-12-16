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
    }.values.filter{PublishedTitle.valid(it.title)}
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
    fun findTitles(query:String):List<Work> = works.map{it to CatalogPolicy.titleScore(it,query)}
        .filter{it.second>0}.sortedByDescending{it.second}.map{it.first}
    fun find(query:String):List<Work>{
        val needle=CatalogPolicy.searchKey(query)
        if(needle.isBlank())return works
        val tag=GenreTags.key(query)
        return works.filterIndexed { i,w->fields[i].any{it.contains(needle)} || tag in GenreTags.keys(w.genres) }
    }
}
