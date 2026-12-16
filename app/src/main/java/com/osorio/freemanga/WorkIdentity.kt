package com.osorio.freemanga

/** Display-level identity. Physical source records and their chapter/history keys are never deleted. */
internal class WorkIdentity(input:List<Work>, preferredLanguage:String="es") {
    private val originals=CatalogPolicy.unique(input)
    private val parents=IntArray(originals.size){it}
    private val members=Array(originals.size){mutableListOf(it)}
    private fun root(i:Int):Int { var p=i;while(parents[p]!=p)p=parents[p];var j=i;while(parents[j]!=j){val next=parents[j];parents[j]=p;j=next};return p }
    private val names = originals.map(EditionCompatibility::titles)
    private val creators = originals.map(EditionCompatibility::creators)
    private val cover = originals.map(EditionCompatibility::cover)
    private val references = originals.map(WorkReferences::of)

    private fun canJoin(i: Int, j: Int) = EditionCompatibility.sameEvidence(
        names[i], names[j], creators[i], creators[j], cover[i], cover[j], references[i], references[j])
    private fun join(i:Int,j:Int){
        val a=root(i);val b=root(j);if(a==b)return
        // Do not let a single ambiguous alias bridge conflicting author groups.
        val aAuthors=members[a].flatMap{creators[it]}.toSet()
        val bAuthors=members[b].flatMap{creators[it]}.toSet()
        val aRefs = members[a].flatMap { references[it] }.toSet()
        val bRefs = members[b].flatMap { references[it] }.toSet()
        if (EditionCompatibility.conflicts(aRefs, bRefs)) return
        if (aAuthors.isNotEmpty() && bAuthors.isNotEmpty() && aAuthors.none { it in bAuthors } &&
            aRefs.none { it in bRefs }) return
        val large=if(members[a].size>=members[b].size)a else b
        val small=if(large==a)b else a
        parents[small]=large;members[large].addAll(members[small]);members[small].clear()
    }
    private val byUrl=mutableMapOf<String,List<Work>>()
    val works:List<Work>
    init{
        val buckets=mutableMapOf<String,MutableList<Int>>()
        originals.indices.forEach { i ->
            val keys = names[i] + references[i].map { "ref:$it" } + cover[i]?.let { image -> creators[i].map { "cover:$image|$it" } }.orEmpty()
            keys.forEach{k->
            val seen=buckets.getOrPut(k){mutableListOf()}
            for(j in seen){if(root(i)!=root(j)&&canJoin(i,j))join(i,j)}
            seen.add(i)
        }}
        val groups=originals.indices.groupBy{root(it)}.values
        works=groups.map{ids->
            val editions=ids.map{originals[it]}
            val best=editions.sortedWith(compareByDescending<Work>{it.verified}
                .thenByDescending { ReadingLanguages.same(it.language, preferredLanguage) }
                .thenByDescending { it.source == "ZonaTMO" }
                .thenByDescending{it.cover!=null}
                .thenByDescending{CatalogPolicy.popularityRank(it) != null}).first()
            val display=best.copy(
                aliases=editions.flatMap{listOf(it.title)+it.aliases}.filter{it!=best.title}.distinct(),
                genres=editions.flatMap{it.genres}.distinct(),
                artists=editions.flatMap{it.artists}.distinct(),
                references=editions.flatMap(WorkReferences::of).distinct())
            editions.forEach{byUrl[CatalogPolicy.canonical(it.url)]=editions}
            display
        }
    }
    fun editions(w:Work):List<Work> = byUrl[CatalogPolicy.canonical(w.url)] ?: listOf(w)
    fun same(a:Work,b:Work):Boolean = CatalogPolicy.canonical(a.url)==CatalogPolicy.canonical(b.url) ||
        editions(a).any{CatalogPolicy.canonical(it.url)==CatalogPolicy.canonical(b.url)}
    fun distinct(works:List<Work>):List<Work> = works.distinctBy{w->editions(w).map{CatalogPolicy.canonical(it.url)}.minOrNull()?:CatalogPolicy.canonical(w.url)}
    fun libraryEditions(input: List<Work>): List<Work> = input.distinctBy { work ->
        val group = editions(work).minOf { CatalogPolicy.canonical(it.url) }
        group to ReadingLanguages.code(work.language)
    }
}
