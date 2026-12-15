package com.osorio.freemanga

/** Immutable local index; grouping and normalization run once per snapshot. */
internal class CatalogLocalIndex(input:List<Work>, preferredLanguage:String="es"){
    val identity=WorkIdentity(input,preferredLanguage)
    val works=identity.works
    private val fields=works.map { w ->
        (listOf(w.title,w.category)+w.aliases+w.genres+w.artists).map(CatalogPolicy::searchKey)
    }
    fun find(query:String):List<Work>{
        val needle=CatalogPolicy.searchKey(query)
        if(needle.isBlank())return works
        return works.filterIndexed { i,_->fields[i].any{it.contains(needle)} }
    }
}
