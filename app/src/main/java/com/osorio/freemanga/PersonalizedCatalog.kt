package com.osorio.freemanga

import kotlin.math.ln
import kotlin.math.sqrt

/** Actual read pages only. Opening a cover or a title search is not a preference signal. */
internal data class ReadingAffinity(val work:Work,val pages:Int,val chapters:Int,val recentChapters:Int)
internal data class PersonalizedCatalog(
    val shelves:Map<String,List<Work>>,
    val artistLabels:Map<String,String> = emptyMap(),
    val priorityCount:Int=0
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
            val artistNames=mutableMapOf<String,String>()
            val readUrls=hashSetOf<String>()
            for(a in activity.filter{it.pages>0}){
                val key=CatalogPolicy.canonical(a.work.url)
                val w=byUrl[key]?.let{CatalogPolicy.mergeMetadata(a.work,it)}?:a.work
                readUrls.add(key)
                // Sublinear weighting keeps long vertical chapters from dominating every preference.
                // Recent chapters count more, but earlier actual reads still contribute.
                val weight=sqrt(a.chapters.coerceAtLeast(1).toDouble())+
                    1.5*sqrt(a.recentChapters.coerceAtLeast(0).toDouble())+
                    .25*ln(1.0+a.pages)
                for(g in GenreTags.keys(w.genres))genreWeights[g]=(genreWeights[g]?:0.0)+weight
                for(k in artists(w))artistWeights[k]=(artistWeights[k]?:0.0)+weight
                for(name in w.artists){val k=artistKey(name);if(k.isNotBlank())artistNames.putIfAbsent(k,name)}
            }
            if(genreWeights.isEmpty()&&artistWeights.isEmpty())return PersonalizedCatalog(feed.shelves)
            val candidates=archive.works
            val scores=hashMapOf<String,Double>()
            val read=hashSetOf<String>()
            val genreKeys=hashMapOf<String,List<String>>()
            val artistKeys=hashMapOf<String,List<String>>()
            for(w in candidates){
                val k=CatalogPolicy.canonical(w.url)
                val g=GenreTags.keys(w.genres);val a=artists(w)
                genreKeys[k]=g;artistKeys[k]=a
                scores[k]=g.sumOf{genreWeights[it]?:0.0}+2.0*a.sumOf{artistWeights[it]?:0.0}
                if(archive.identity.editions(w).any{CatalogPolicy.canonical(it.url) in readUrls})read.add(k)
            }
            fun score(w:Work)=scores[CatalogPolicy.canonical(w.url)]?:0.0
            fun ranked(rows:List<Work>)=rows.sortedWith(compareBy<Work>{CatalogPolicy.canonical(it.url) in read}.thenByDescending(::score))
            val rows=linkedMapOf<String,List<Work>>()
            val labels=linkedMapOf<String,String>()
            // Distinct personalized shelves precede the rotating, general-purpose discovery rows.
            val recommendations=ranked(candidates.filter{score(it)>0&&CatalogPolicy.canonical(it.url) !in read}).take(40)
            if(recommendations.isNotEmpty())rows["@personal"]=recommendations
            val preferredGenres=genreWeights.entries.sortedByDescending{it.value}.take(4)
            for((g,_) in preferredGenres){
                val matches=ranked(candidates.filter{g in genreKeys[CatalogPolicy.canonical(it.url)].orEmpty()}).take(125)
                if(matches.isNotEmpty())rows[g]=matches
            }
            val preferredArtists=artistWeights.entries.sortedByDescending{it.value}.take(3)
            for((a,_) in preferredArtists){
                val matches=ranked(candidates.filter{a in artistKeys[CatalogPolicy.canonical(it.url)].orEmpty()}).take(125)
                if(matches.isNotEmpty()){
                    val k="@artist:$a";rows[k]=matches;labels[k]=artistNames[a]?:a
                }
            }
            val priority=rows.size
            // All original discovery sections are retained. Search indexes are never reordered.
            for((key,works) in feed.shelves)if(key !in rows)rows[key]=works
            return PersonalizedCatalog(rows,labels,priority)
        }
    }
}
