package com.osorio.freemanga

/** Display-level identity. Physical source records and their chapter/history keys are never deleted. */
internal class WorkIdentity(input:List<Work>, preferredLanguage:String="es") {
    private val originals=CatalogPolicy.unique(input)
    private val parents=IntArray(originals.size){it}
    private val members=Array(originals.size){mutableListOf(it)}
    private fun root(i:Int):Int { var p=i;while(parents[p]!=p)p=parents[p];var j=i;while(parents[j]!=j){val next=parents[j];parents[j]=p;j=next};return p }
    private val names=originals.map{titles(it)}
    private val creators=originals.map{w->w.artists.map(::key).filter{it.isNotBlank()}.toSet()}
    private val cover=originals.map{w->w.cover?.substringBefore('?')?.takeUnless{it.isBlank()}}
    private fun canJoin(i:Int,j:Int):Boolean {
        if(originals[i].url==originals[j].url)return true
        val shared=names[i].intersect(names[j])
        if(shared.isEmpty())return false
        val authorMatch=creators[i].intersect(creators[j]).isNotEmpty()
        val authorConflict=creators[i].isNotEmpty()&&creators[j].isNotEmpty()&&!authorMatch
        val coverMatch=cover[i]!=null&&cover[i]==cover[j]
        if(authorConflict&&!coverMatch)return false
        val distinctive=shared.any{it.length>=9&&(' ' in it||it.length>=12)}
        return coverMatch||authorMatch||distinctive
    }
    private fun join(i:Int,j:Int){
        val a=root(i);val b=root(j);if(a==b)return
        // Do not let a single ambiguous alias bridge conflicting author groups.
        val aAuthors=members[a].flatMap{creators[it]}.toSet()
        val bAuthors=members[b].flatMap{creators[it]}.toSet()
        if(aAuthors.isNotEmpty()&&bAuthors.isNotEmpty()&&aAuthors.intersect(bAuthors).isEmpty()&&!(cover[i]!=null&&cover[i]==cover[j]))return
        val large=if(members[a].size>=members[b].size)a else b
        val small=if(large==a)b else a
        parents[small]=large;members[large].addAll(members[small]);members[small].clear()
    }
    private val byUrl=mutableMapOf<String,List<Work>>()
    val works:List<Work>
    init{
        val buckets=mutableMapOf<String,MutableList<Int>>()
        names.forEachIndexed{i,keys->keys.forEach{k->
            val seen=buckets.getOrPut(k){mutableListOf()}
            for(j in seen){if(root(i)!=root(j)&&canJoin(i,j))join(i,j)}
            seen.add(i)
        }}
        val groups=originals.indices.groupBy{root(it)}.values
        works=groups.map{ids->
            val editions=ids.map{originals[it]}
            val best=editions.sortedWith(compareBy<Work>{it.source=="MangaVault"}.thenByDescending{it.verified}
                .thenByDescending{DiscoveryLanguage.base(it.language)==preferredLanguage}
                .thenByDescending{it.source=="ZonaTMO"}
                .thenByDescending{it.cover!=null}
                .thenByDescending{it.ranks.isNotEmpty()}).first()
            val display=best.copy(
                aliases=editions.flatMap{listOf(it.title)+it.aliases}.filter{it!=best.title}.distinct(),
                genres=editions.flatMap{it.genres}.distinct(),
                artists=editions.flatMap{it.artists}.distinct(),
                ranks=editions.fold(emptyMap<String,Int>()){acc,edition->DiscoveryRanking.merge(acc,edition.ranks)})
            editions.forEach{byUrl[CatalogPolicy.canonical(it.url)]=editions}
            display
        }
    }
    fun editions(w:Work):List<Work> = byUrl[CatalogPolicy.canonical(w.url)] ?: listOf(w)
    fun same(a:Work,b:Work):Boolean = CatalogPolicy.canonical(a.url)==CatalogPolicy.canonical(b.url) ||
        editions(a).any{CatalogPolicy.canonical(it.url)==CatalogPolicy.canonical(b.url)}
    fun distinct(works:List<Work>):List<Work> = works.distinctBy{w->editions(w).map{CatalogPolicy.canonical(it.url)}.minOrNull()?:CatalogPolicy.canonical(w.url)}
    companion object{
        private fun key(s:String)=CatalogPolicy.searchKey(s).replace(Regex("[\\p{P}\\p{S}]+")," ").replace(Regex("\\s+")," ").trim()
        private fun titles(w:Work)=(listOf(w.title)+w.aliases).map(::key).filter{it.length>=3}.toSet()
    }
}
