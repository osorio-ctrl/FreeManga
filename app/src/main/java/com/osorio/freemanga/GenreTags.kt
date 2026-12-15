package com.osorio.freemanga

/** Normalize labels, not titles. Numbered shelves and translated names share one genre key. */
internal object GenreTags {
    private val families=mapOf(
        "action" to listOf("Acción","Ação","Action"),"adventure" to listOf("Aventura","Aventura","Adventure"),
        "fantasy" to listOf("Fantasía","Fantasia","Fantasy"),"romance" to listOf("Romance","Romance","Romance"),
        "comedy" to listOf("Comedia","Comédia","Comedy"),"drama" to listOf("Drama","Drama","Drama"),
        "mystery" to listOf("Misterio","Mistério","Mystery"),"horror" to listOf("Terror","Terror","Horror"),
        "sci-fi" to listOf("Ciencia ficción","Ficção científica","Sci-fi"),
        "slice of life" to listOf("Vida cotidiana","Cotidiano","Slice of life"),
        "supernatural" to listOf("Sobrenatural","Sobrenatural","Supernatural"),
        "sports" to listOf("Deportes","Esportes","Sports"),"historical" to listOf("Histórico","Histórico","Historical"),
        "psychological" to listOf("Psicológico","Psicológico","Psychological"),
        "school" to listOf("Escolar","Escolar","School life"),"martial arts" to listOf("Artes marciales","Artes marciais","Martial arts"),
        "isekai" to listOf("Isekai","Isekai","Isekai"),"thriller" to listOf("Suspenso","Suspense","Thriller"),
        "superhero" to listOf("Superhéroes","Super-heróis","Superheroes"),
        "reincarnation" to listOf("Reencarnación","Reencarnação","Reincarnation"),
        "music" to listOf("Música","Música","Music"),"mecha" to listOf("Mecha","Mecha","Mecha"),
        "tragedy" to listOf("Tragedia","Tragédia","Tragedy"),"magic" to listOf("Magia","Magia","Magic"))
    private fun clean(s:String)=s.trim().replace(Regex("\\s+\\d+$"),"").replace(Regex("\\s+")," ").trim()
    private val aliases=buildMap{
        families.forEach{(id,names)->put(CatalogPolicy.searchKey(id),id);names.forEach{put(CatalogPolicy.searchKey(it),id)}}
        mapOf("aventuras" to "adventure","adventures" to "adventure","acao" to "action","acciones" to "action",
            "science fiction" to "sci-fi","science-fiction" to "sci-fi","ciencia-ficcion" to "sci-fi",
            "school" to "school","school-life" to "school","slice-of-life" to "slice of life","super-hero" to "superhero",
            "super heroes" to "superhero","historica" to "historical").forEach{(k,v)->put(k,v)}
    }
    fun key(raw:String):String{
        val normalized=CatalogPolicy.searchKey(clean(raw))
        return aliases[normalized]?:normalized
    }
    fun label(id:String,language:String):String = families[id]?.get(when(language){"pt"->1;"en"->2;else->0})
        ?: id.replaceFirstChar{it.titlecase()}
    fun groups(works:List<Work>):Map<String,List<Work>> = works.flatMap{w->
        w.genres.map(::key).filter{it.isNotBlank()&&it !in setOf("manga","manhwa","manhua","webtoon","novel","sin categoria")}.distinct().map{it to w}
    }.groupBy({it.first},{it.second}).toSortedMap().mapValues{(_,v)->CatalogPolicy.unique(v)}
}
