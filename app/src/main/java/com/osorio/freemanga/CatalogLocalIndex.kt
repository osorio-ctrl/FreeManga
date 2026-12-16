package com.osorio.freemanga

/** Immutable local index; grouping and normalization run once per snapshot. */
internal class CatalogLocalIndex(input:List<Work>, preferredLanguage:String="es",strictLanguage:Boolean=false,enabledContent:Set<String>?=null){
    // Merge newly discovered metadata for identical URLs without changing arrival order.
    private val merged=linkedMapOf<String,Work>().apply{
        for(w in input){
            if(!Sources.isCatalogWork(w))continue
            val key=CatalogPolicy.canonical(w.url)
            put(key,get(key)?.let{CatalogPolicy.mergeMetadata(it,w)}?:w)
        }
    }.values.filter{PublishedTitle.valid(it.title)&&(enabledContent==null||ContentVisibility.allows(it,enabledContent))}
    val identity=WorkIdentity(if(strictLanguage)merged.mapNotNull{DiscoveryLanguage.discoveryProject(it,preferredLanguage)} else merged,preferredLanguage)
    val works=DiscoveryRanking.ordered(identity.works)
    val shelves:Map<String,List<Work>> by lazy { linkedMapOf<String,List<Work>>().apply{
        if(works.isNotEmpty())put("@all",works)
        putAll(GenreTags.groups(works))
        val untagged=works.filter{GenreTags.keys(it.genres).isEmpty()}
        if(untagged.isNotEmpty())put("@unknown",untagged)
    }
    }
    private val fields by lazy { works.map { w ->
        (listOf(w.title,w.category)+w.aliases+w.genres.flatMap(GenreTags::searchAliases)+w.artists).map(CatalogPolicy::searchKey)
    }
    }
    private val titleKeys by lazy { works.map{w->(listOf(w.title)+w.aliases).map{CatalogPolicy.titleKey(it).take(240)}} }
    fun searchSections(query:String):Map<String,List<Work>>{
        val q=CatalogPolicy.titleKey(query)
        if(q.isBlank())return emptyMap()
        fun match(value:String):Boolean{
            val k=CatalogPolicy.titleKey(value)
            return k==q||(q.length>=3&&k.contains(q))
        }
        fun genre(w:Work,broad:Boolean)=w.genres.any{tag->
            GenreTags.isBroad(GenreTags.key(tag))==broad&&GenreTags.searchAliases(tag).any(::match)
        }
        return linkedMapOf(
            "Títulos" to findTitles(query),
            "Géneros" to works.filter{genre(it,true)},
            "Artistas" to works.filter{it.artists.any(::match)},
            "Etiquetas" to works.filter{genre(it,false)},
            "Tipos de obra" to works.filter{match(it.category)}
        ).filterValues{it.isNotEmpty()}
    }
    fun findTitles(query:String):List<Work>{
        if(query.isBlank())return works
        val q=CatalogPolicy.titleKey(query)
        return works.mapIndexed{i,w->w to CatalogPolicy.titleScoreKeys(titleKeys[i],q)}
            .filter{it.second>0}.sortedWith(compareByDescending<Pair<Work,Int>>{it.second}
                .thenByDescending{DiscoveryRanking.score(it.first)}).map{it.first}
    }
    fun findDiscovery(query:String):List<Work>{
        if(query.isBlank())return works
        val q=CatalogPolicy.titleKey(query)
        if(q.isBlank())return emptyList()
        return works.mapIndexed{i,w->w to CatalogPolicy.discoverySearchScore(w,query,CatalogPolicy.titleScoreKeys(titleKeys[i],q))}
            .filter{it.second>0}.sortedWith(compareByDescending<Pair<Work,Int>>{it.second}
                .thenByDescending{DiscoveryRanking.score(it.first)}).map{it.first}
    }
    fun find(query:String):List<Work>{
        val needle=CatalogPolicy.searchKey(query)
        if(needle.isBlank())return works
        val tag=GenreTags.key(query)
        return works.filterIndexed { i,w->fields[i].any{it.contains(needle)} || tag in GenreTags.keys(w.genres) }
    }
}
