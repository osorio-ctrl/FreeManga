package com.osorio.freemanga

/** Stable semantic IDs for publisher tags. Original metadata is never rewritten. */
internal object GenreTags {
    private val families=mapOf(
        "action" to listOf("Acción","Ação","Action","acciones","acao","액션","アクション","动作"),
        "adventure" to listOf("Aventura","Aventura","Adventure","aventuras","adventures","모험","冒険","冒险"),
        "fantasy" to listOf("Fantasía","Fantasia","Fantasy","fantasy fiction","판타지","ファンタジー","奇幻"),
        "romance" to listOf("Romance","Romance","Romance","romántico","romantic","romantico","로맨스","恋愛","爱情"),
        "comedy" to listOf("Comedia","Comédia","Comedy","humor","comedic","코미디","コメディ","喜剧"),
        "drama" to listOf("Drama","Drama","Drama","드라마","ドラマ","剧情"),
        "mystery" to listOf("Misterio","Mistério","Mystery","misterios","mysteries","ミステリー","미스터리","悬疑"),
        "horror" to listOf("Terror","Terror","Horror","horror fiction","공포","ホラー","恐怖"),
        "sci-fi" to listOf("Ciencia ficción","Ficção científica","Sci-fi","science fiction","scifi","sf","ciencia ficcion","ficcion cientifica","science-fiction","科幻"),
        "slice of life" to listOf("Vida cotidiana","Cotidiano","Slice of life","vida diaria","recuentos de la vida","recuento de la vida","dia a dia","日常","일상"),
        "supernatural" to listOf("Sobrenatural","Sobrenatural","Supernatural","超自然","초자연"),
        "sports" to listOf("Deportes","Esportes","Sports","deporte","esporte","sport","esportivos","スポーツ","스포츠","运动"),
        "historical" to listOf("Histórico","Histórico","Historical","historica","historicos","historical fiction","history","historia","歴史","역사"),
        "psychological" to listOf("Psicológico","Psicológico","Psychological","psicologica","psicologia","psychology"),
        "school" to listOf("Escolar","Escolar","School life","school","vida escolar","vida estudiantil","school-life","escola","colegio","学園","校园"),
        "martial arts" to listOf("Artes marciales","Artes marciais","Martial arts","arte marcial","武術","武术","무술"),
        "isekai" to listOf("Isekai","Isekai","Isekai","otro mundo","mundo alternativo","other world","异世界","異世界","이세계"),
        "thriller" to listOf("Suspenso","Suspense","Thriller","suspense","thrillers"),
        "superhero" to listOf("Superhéroes","Super-heróis","Superheroes","super hero","super heroes","superheroe","superherois","superhero"),
        "reincarnation" to listOf("Reencarnación","Reencarnação","Reincarnation","reincarnated","reencarnacao","reencarnacion","転生","환생"),
        "music" to listOf("Música","Música","Music","musical"),
        "mecha" to listOf("Mecha","Mecha","Mecha","mechas"),
        "tragedy" to listOf("Tragedia","Tragédia","Tragedy","tragic","tragico"),
        "magic" to listOf("Magia","Magia","Magic","magico","magical"),
        "girls love" to listOf("Girls' Love","Girls' Love","Girls' Love","girls love","girl love","girl's love","girls-love","gl","g l","yuri","shoujo ai","shōjo ai","shojo ai","amor entre chicas","amor entre mujeres","amor entre garotas","amor entre meninas","百合"),
        "boys love" to listOf("Boys' Love","Boys' Love","Boys' Love","boys love","boy love","boy's love","boys-love","bl","b l","yaoi","shounen ai","shōnen ai","shonen ai","amor entre chicos","amor entre hombres","amor entre garotos","amor entre meninos","ボーイズラブ"),
        "shounen" to listOf("Shōnen","Shōnen","Shōnen","shonen","shounen","少年"),
        "shoujo" to listOf("Shōjo","Shōjo","Shōjo","shojo","shoujo","少女"),
        "seinen" to listOf("Seinen","Seinen","Seinen","青年"),
        "josei" to listOf("Josei","Josei","Josei","女性"),
        "harem" to listOf("Harén","Harém","Harem","harem"),
        "reverse harem" to listOf("Harén inverso","Harém reverso","Reverse harem","harem inverso","harem reverso"),
        "ecchi" to listOf("Ecchi","Ecchi","Ecchi","etchi"),
        "adult" to listOf("Adulto","Adulto","Adult","adultos","adult only","18+","r18","r-18","r 18","+18","mayores de 18","mature","sexual content","contenido sexual","conteúdo sexual","sexual themes","smut","nsfw","erotica","erótico","erotico","suggestive","explicit","hentai","pornographic"),
        "gore" to listOf("Gore","Gore","Gore","sangriento","graphic violence","violencia gráfica","violência gráfica","blood and gore","guro","extreme violence"),
        "survival" to listOf("Supervivencia","Sobrevivência","Survival","sobrevivencia"),
        "military" to listOf("Militar","Militar","Military","militares"),
        "war" to listOf("Guerra","Guerra","War","guerras"),
        "demons" to listOf("Demonios","Demônios","Demons","demon","demonio","demonios"),
        "monsters" to listOf("Monstruos","Monstros","Monsters","monster","monstruo","monstro"),
        "vampires" to listOf("Vampiros","Vampiros","Vampires","vampire","vampiro"),
        "zombies" to listOf("Zombis","Zumbis","Zombies","zombie","zombi","zumbi"),
        "animals" to listOf("Animales","Animais","Animals","animal"),
        "cooking" to listOf("Cocina","Culinária","Cooking","culinaria","food","gastronomia"),
        "games" to listOf("Juegos","Jogos","Games","gaming","video games","videojuegos","videogames"),
        "virtual reality" to listOf("Realidad virtual","Realidade virtual","Virtual reality","vr"),
        "time travel" to listOf("Viajes en el tiempo","Viagem no tempo","Time travel","viaje en el tiempo","viagens no tempo","time travelling","time traveling"),
        "time loop" to listOf("Bucle temporal","Loop temporal","Time loop","loop de tiempo"),
        "regression" to listOf("Regresión","Regressão","Regression","regresion","regressao"),
        "revenge" to listOf("Venganza","Vingança","Revenge","vinganca"),
        "detective" to listOf("Detectives","Detetives","Detective","detetive"),
        "crime" to listOf("Crimen","Crime","Crime","crimenes","crimes"),
        "police" to listOf("Policial","Policial","Police","policia"),
        "medical" to listOf("Medicina","Medicina","Medical","medico","medicina"),
        "workplace" to listOf("Vida laboral","Vida profissional","Workplace","office life","vida de oficina","ambiente de trabalho"),
        "family" to listOf("Familia","Família","Family","familias"),
        "friendship" to listOf("Amistad","Amizade","Friendship","amigos"),
        "politics" to listOf("Política","Política","Politics","political"),
        "philosophical" to listOf("Filosófico","Filosófico","Philosophical","filosofia"),
        "post apocalypse" to listOf("Postapocalíptico","Pós-apocalíptico","Post-apocalyptic","post apocalyptic","postapocalyptic","pos apocaliptico"),
        "apocalypse" to listOf("Apocalipsis","Apocalipse","Apocalypse","apocaliptico"),
        "dystopia" to listOf("Distopía","Distopia","Dystopia","dystopian"),
        "cyberpunk" to listOf("Cyberpunk","Cyberpunk","Cyberpunk"),
        "steampunk" to listOf("Steampunk","Steampunk","Steampunk"),
        "space" to listOf("Espacio","Espaço","Space","outer space","espacio exterior"),
        "aliens" to listOf("Extraterrestres","Alienígenas","Aliens","alien","alienigenas"),
        "cultivation" to listOf("Cultivación","Cultivo","Cultivation","cultivo"),
        "murim" to listOf("Murim","Murim","Murim"),
        "villainess" to listOf("Villanas","Vilãs","Villainess","villana","vilã","villainesses"),
        "royalty" to listOf("Realeza","Realeza","Royalty","royal","reyes"),
        "office romance" to listOf("Romance laboral","Romance de escritório","Office romance","romance de oficina"),
        "one shot" to listOf("One-shot","One-shot","One-shot","oneshot","one shots"),
        "full color" to listOf("A color","Colorido","Full color","color","full colour","a todo color"),
        "long strip" to listOf("Formato vertical","Formato vertical","Long strip","longstrip","vertical strip"),
        "4 koma" to listOf("4-koma","4-koma","4-koma","yonkoma","4koma","四コマ"),
        "anthology" to listOf("Antología","Antologia","Anthology","antologias"),
        "adaptation" to listOf("Adaptación","Adaptação","Adaptation","adaptacion","adaptacao"),
        "doujinshi" to listOf("Dōjinshi","Dōjinshi","Dōjinshi","doujin","同人誌"),
        "parody" to listOf("Parodia","Paródia","Parody","parodias"),
        "gender bender" to listOf("Cambio de género","Troca de gênero","Gender bender","genderbend","gender bending"),
        "crossdressing" to listOf("Travestismo","Crossdressing","Crossdressing","cross dressing"),
        "lgbtq" to listOf("LGBTQ+","LGBTQ+","LGBTQ+","lgbt","lgbtq","lgbtqia","lgbtqia+"),
        "web comic" to listOf("Cómic web","Quadrinho digital","Web comic","webcomic","web comics"),
        "dark fantasy" to listOf("Fantasía oscura","Fantasia sombria","Dark fantasy","fantasia oscura"),
        "high fantasy" to listOf("Alta fantasía","Alta fantasia","High fantasy"),
        "urban fantasy" to listOf("Fantasía urbana","Fantasia urbana","Urban fantasy"),
        "wuxia" to listOf("Wuxia","Wuxia","Wuxia","武侠"),
        "super powers" to listOf("Superpoderes","Superpoderes","Super powers","superpowers","super power","poderes sobrenaturais")
    )
    // NFKC handles width variants. Apostrophes join words, other punctuation separates them.
    // Do not use fuzzy similarity: distinct genres such as romance and office romance stay distinct.
    private fun clean(raw:String):String {
        val normalized=CatalogPolicy.searchKey(raw)
            .replace(Regex("['’‘ʼ＇\u0060´]"),"")
            .replace(Regex("[\\p{P}\\p{S}]+")," ")
            .replace(Regex("\\s+")," ").trim()
        // Remove old shelf suffixes only if a non-numeric label precedes them.
        return normalized.replace(Regex("(?<=\\p{L})\\s+\\d+$"),"").trim()
    }
    private val aliases=buildMap<String,String>{
        families.forEach{(id,labels)->
            put(clean(id),id)
            labels.forEach{put(clean(it),id)}
        }
    }
    private val excluded=setOf("manga","manhwa","manhua","webtoon","novel","novela","light novel","sin categoria","sem categoria","uncategorized","unknown")
    fun key(raw:String):String{
        val normalized=clean(raw)
        return aliases[normalized]?:normalized
    }
    fun isGenre(id:String)=id.isNotBlank()&&id !in excluded
    fun keys(tags:List<String>)=tags.map(::key).filter(::isGenre).distinct()
    fun label(id:String,language:String):String=families[id]?.get(when(language){"pt"->1;"en"->2;else->0})
        ?:id.replaceFirstChar{it.titlecase()}
    fun searchAliases(raw:String):List<String>{
        val id=key(raw)
        return listOf(raw,id)+families[id].orEmpty()
    }
    // Sources often combine both classifications in one published tag array.
    // Treat broad genres as genres and specific themes/formats as tags.
    private val broad=setOf("action","adventure","fantasy","romance","comedy","drama","mystery","horror","sci-fi","slice of life","supernatural","sports","historical","psychological","school","martial arts","thriller","boys love","girls love","ecchi","adult","gore","shounen","shoujo","seinen","josei")
    fun isBroad(id:String)=id in broad
    fun groups(works:List<Work>):Map<String,List<Work>> = works.flatMap{w->
        keys(w.genres).map{it to w}
    }.groupBy({it.first},{it.second}).toSortedMap().mapValues{(_,v)->CatalogPolicy.unique(v)}
}

internal object ContentVisibility{
    val categories=listOf("boys love","girls love","adult","gore")
    fun restricted(tags:List<String>):Set<String>{
        val keys=GenreTags.keys(tags)
        return buildSet{
            if("boys love" in keys)add("boys love")
            if("girls love" in keys)add("girls love")
            if("adult" in keys||"ecchi" in keys||"suggestive" in keys)add("adult")
            if("gore" in keys)add("gore")
        }
    }
    fun allows(tags:List<String>,enabled:Set<String>)=enabled.containsAll(restricted(tags))
    fun allows(work:Work,enabled:Set<String>)=allows(work.genres+work.category,enabled)
    fun groupAllowed(name:String,enabled:Set<String>):Boolean{
        val normalized=CatalogPolicy.titleKey(name)
        val labels=categories.filter{kind->
            val terms=when(kind){
                "boys love"->listOf("yaoi","boys love","bl")
                "girls love"->listOf("yuri","girls love","gl")
                "adult"->listOf("adult only","nsfw","hentai","smut")
                else->listOf("gore","guro")
            }
            terms.any{term->(" "+normalized+" ").contains(" "+term+" ")}
        }
        return enabled.containsAll(labels)
    }
}
