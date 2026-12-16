package com.osorio.freemanga

import kotlin.math.ln
import kotlin.math.sqrt

/** Actual read pages only. Opening a cover or a title search is not a preference signal. */
internal data class ReadingAffinity(val work:Work,val pages:Int,val chapters:Int,val recentChapters:Int)
internal data class PersonalizedCatalog(
    val shelves:Map<String,List<Work>>
){
    companion object{
        fun build(feed:CatalogLocalIndex, archive:CatalogLocalIndex, activity:List<ReadingAffinity>):PersonalizedCatalog{
            if(activity.none{it.pages>0})return PersonalizedCatalog(feed.shelves)
            fun artistKey(s:String)=CatalogPolicy.titleKey(s)
            fun artists(w:Work)=w.artists.map{artistKey(it)}.filter{it.isNotBlank()&&it !in setOf("unknown","desconocido","desconhecido","n a","null","undefined")}.distinct()
            val byUrl=hashMapOf<String,Work>()
            for(w in archive.works){
                for(edition in archive.identity.editions(w))byUrl[CatalogPolicy.canonical(edition.url)]=edition
            }
            val genreWeights=mutableMapOf<String,Double>()
            val artistWeights=mutableMapOf<String,Double>()
            for(a in activity.filter{it.pages>0}){
                val key=CatalogPolicy.canonical(a.work.url)
                val w=byUrl[key]?.let{CatalogPolicy.mergeMetadata(a.work,it)}?:a.work
                // Sublinear weighting keeps long vertical chapters from dominating every preference.
                // Recent chapters count more, but earlier actual reads still contribute.
                val weight=sqrt(a.chapters.coerceAtLeast(1).toDouble())+
                    1.5*sqrt(a.recentChapters.coerceAtLeast(0).toDouble())+
                    .25*ln(1.0+a.pages)
                for(g in GenreTags.keys(w.genres))genreWeights[g]=(genreWeights[g]?:0.0)+weight
                for(k in artists(w))artistWeights[k]=(artistWeights[k]?:0.0)+weight
            }
            if(genreWeights.isEmpty()&&artistWeights.isEmpty())return PersonalizedCatalog(feed.shelves)
            // Reorder only existing shelves and their existing members.
            // Artist affinity affects ranking, never creates a separate category.
            val scores=hashMapOf<String,Double>()
            fun score(w:Work):Double=scores.getOrPut(CatalogPolicy.canonical(w.url)){
                val metadata=byUrl[CatalogPolicy.canonical(w.url)]?.let{CatalogPolicy.mergeMetadata(w,it)}?:w
                GenreTags.keys(metadata.genres).sumOf{genreWeights[it]?:0.0}+
                    2.0*artists(metadata).sumOf{artistWeights[it]?:0.0}
            }
            val categories=feed.shelves.keys.filterNot{it.startsWith("@")}
                .sortedByDescending{genreWeights[it]?:0.0}.iterator()
            val rows=linkedMapOf<String,List<Work>>()
            for(key in feed.shelves.keys){
                val orderedKey=if(key.startsWith("@"))key else categories.next()
                rows[orderedKey]=feed.shelves.getValue(orderedKey).sortedWith(
                    compareByDescending<Work>{DiscoveryRanking.score(it)>0}
                        .thenByDescending{w->
                            val affinity=score(w)
                            DiscoveryRanking.score(w)+.65*affinity/(1.0+affinity)
                        })
            }
            return PersonalizedCatalog(rows)
        }
    }
}
