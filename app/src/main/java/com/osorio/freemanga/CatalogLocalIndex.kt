package com.osorio.freemanga

/** Pre-normalize the searchable fields once per immutable catalog snapshot, not per keystroke. */
internal class CatalogLocalIndex(val works:List<Work>){
    private val fields=works.map { w ->
        (listOf(w.title,w.category)+w.aliases+w.genres+w.artists).map(CatalogPolicy::searchKey)
    }
    fun find(query:String):List<Work>{
        val needle=CatalogPolicy.searchKey(query)
        if(needle.isBlank())return works
        return works.filterIndexed { i,_->fields[i].any{it.contains(needle)} }
    }
}
