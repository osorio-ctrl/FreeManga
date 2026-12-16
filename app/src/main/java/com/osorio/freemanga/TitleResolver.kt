package com.osorio.freemanga

import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONObject
import org.jsoup.nodes.Document

internal object PublishedTitleAliases{
    fun names(w:Work)=(listOf(w.title)+w.localizedTitles.values+w.aliases)
        .map{it.trim()}.filter{PublishedTitle.valid(it)}.distinctBy(CatalogPolicy::titleKey)
    fun distinctive(key:String)=key.length>=12||(key.length>=8&&' ' in key)||
        (key.length>=4&&key.any{Character.UnicodeScript.of(it.code) in setOf(Character.UnicodeScript.HAN,Character.UnicodeScript.HANGUL,Character.UnicodeScript.HIRAGANA,Character.UnicodeScript.KATAKANA)})
    fun queries(w:Work,target:String?):List<String>{
        val localized=w.localizedTitles.filterKeys{DiscoveryLanguage.base(it)==target}.values
        return (localized+w.title+w.localizedTitles.values+w.aliases)
            .filter{PublishedTitle.valid(it)}.distinctBy(CatalogPolicy::titleKey).take(8)
    }
    fun fromDocument(doc:Document):List<String>{
        val result=mutableListOf<String>()
        fun add(raw:String){raw.split(Regex("[;|\\n]+")).map{it.trim()}.filter{PublishedTitle.valid(it)}.forEach{result.add(it)}}
        doc.select("[itemprop=alternateName],meta[name=alternateTitle],.alternative-title,.alternate-title,.manga-alternative,.zt-hd__alternative,.zt-hd__alt-title").forEach{
            add(it.attr("content").ifBlank{it.text()})
        }
        // Label/value fields, not arbitrary tags, descriptions or surrounding text.
        val label=Regex("(?i)^(?:t[ií]tulos? alternativos?|nombres? alternativos?|otros nombres|alternative names?|alternative titles?|associated names?|original title|t[ií]tulo original|outros nomes|nomes alternativos)\\s*:?$")
        doc.select("dt,th,strong,b,span,label").filter{label.matches(it.ownText().trim())}.forEach{
            val next=it.nextElementSibling()
            if(next!=null)add(next.text())
            else if(it.parent()?.childrenSize()==1){
                val value=it.parent()?.nextElementSibling()
                if(value!=null&&value.tagName() in setOf("dd","td"))add(value.text())
            }
        }
        return result.distinctBy(CatalogPolicy::titleKey).take(40)
    }
    fun matches(seed:Work,aliases:List<String>,authors:List<String>):Boolean{
        val names=names(seed).map(CatalogPolicy::titleKey).filter(::distinctive).toSet()
        if(names.intersect(aliases.map(CatalogPolicy::titleKey).toSet()).isEmpty())return false
        val a=seed.artists.map(CatalogPolicy::titleKey).filter{it.isNotBlank()}.toSet()
        val b=authors.map(CatalogPolicy::titleKey).filter{it.isNotBlank()}.toSet()
        return a.isEmpty()||b.isEmpty()||a.intersect(b).isNotEmpty()
    }
}
internal object TitleResolver{
    private data class Record(val names:List<String>,val authors:List<String>,val localized:Map<String,String> = emptyMap())
    private val cache=object:LinkedHashMap<String,Pair<Long,Work>>(64,.75f,true){
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<String,Pair<Long,Work>>?)=size>128
    }
    private fun muRecord(o:JSONObject):Record{
        val titles=listOf(o.optString("title"))+o.optJSONArray("associated")?.objects().orEmpty().map{it.optString("title")}
        val authors=o.optJSONArray("authors")?.objects().orEmpty().map{it.optString("name")}
        return Record(titles.filter(PublishedTitle::valid),authors.filter{it.isNotBlank()})
    }
    private suspend fun mangaUpdates(seed:Work,client:OkHttpClient):Record?=withContext(Dispatchers.IO){
        val query=PublishedTitleAliases.names(seed).firstOrNull()?:return@withContext null
        val request=Request.Builder().url("https://api.mangaupdates.com/v1/series/search")
            .post(JSONObject().put("search",query).put("search_type","title").toString().toRequestBody("application/json".toMediaType()))
            .header("Accept","application/json").build()
        val search=client.newCall(request).execute().use{r->
            if(!r.isSuccessful)return@withContext null
            JSONObject(r.peekBody(2_000_000L).string())
        }
        val records=search.optJSONArray("results")?.objects().orEmpty().mapNotNull{it.optJSONObject("record")}.take(5)
        val matches=mutableListOf<Record>()
        for(row in records){
            val id=row.optLong("series_id",0)
            if(id<=0)continue
            val detail=fetchPublic(client,"https://api.mangaupdates.com/v1/series/$id","application/json")
            if(detail.status!=Status.OK)continue
            val record=muRecord(JSONObject(detail.body))
            if(PublishedTitleAliases.matches(seed,record.names,record.authors))matches+=record
            if(matches.size>1)break
        }
        matches.singleOrNull()
    }
    private suspend fun jikan(seed:Work,client:OkHttpClient):Record?{
        val url="https://api.jikan.moe/v4/manga".toHttpUrl().newBuilder()
            .addQueryParameter("q",seed.title).addQueryParameter("limit","10").build()
        val r=fetchPublic(client,url.toString(),"application/json",3_000_000L)
        if(r.status!=Status.OK)return null
        val rows=JSONObject(r.body).optJSONArray("data")?.objects().orEmpty().map{item->
            val names=item.optJSONArray("titles")?.objects().orEmpty()
            val localized=names.mapNotNull{
                val code=when(it.optString("type")){"English"->"en";"Japanese"->"ja";"Spanish"->"es";"Portuguese"->"pt";else->null}
                code?.let{c->c to it.optString("title")}
            }.toMap()
            Record((listOf(item.optString("title"))+names.map{it.optString("title")}).filter(PublishedTitle::valid),
                item.optJSONArray("authors")?.objects().orEmpty().map{it.optString("name")},localized)
        }
        return rows.filter{PublishedTitleAliases.matches(seed,it.names,it.authors)}.singleOrNull()
    }
    suspend fun resolve(work:Work,known:List<Work>,client:OkHttpClient):Work=supervisorScope{
        var seed=work.copy(aliases=(work.aliases+known.filter{EditionCompatibility.sameWork(work,it)||DiscoveryLanguage.samePublishedTitle(work,it)}
            .flatMap(PublishedTitleAliases::names)).distinct())
        val key=CatalogPolicy.canonical(work.url)
        synchronized(cache){cache[key]?.takeIf{System.currentTimeMillis()-it.first<24*60*60*1000L}?.second}?.let{
            return@supervisorScope seed.copy(aliases=(seed.aliases+PublishedTitleAliases.names(it)).distinct(),localizedTitles=seed.localizedTitles+it.localizedTitles)
        }
        suspend fun <T> attempt(block:suspend ()->T):T?=try{withTimeoutOrNull(14_000){block()}}catch(e:CancellationException){throw e}catch(_:Exception){null}
        val external=async{attempt{mangaUpdates(seed,client)}}
        val mal=async{attempt{jikan(seed,client)}}
        // MangaDex metadata search is deliberately not filtered by translation language.
        val dex=async{attempt{MangaDexExtractor(client).search(seed.title).works.filter{
            DiscoveryLanguage.samePublishedTitle(seed,it)||EditionCompatibility.sameWork(seed,it)
        }.singleOrNull()}}
        val records=listOfNotNull(external.await(),mal.await())
        val md=dex.await()
        seed=seed.copy(aliases=(seed.aliases+records.flatMap{it.names}+md?.let(PublishedTitleAliases::names).orEmpty()).distinct(),
            localizedTitles=seed.localizedTitles+records.flatMap{it.localized.entries}.associate{it.toPair()}+md?.localizedTitles.orEmpty())
        if(records.isNotEmpty()||md!=null)synchronized(cache){cache[key]=System.currentTimeMillis() to seed}
        seed
    }
}
