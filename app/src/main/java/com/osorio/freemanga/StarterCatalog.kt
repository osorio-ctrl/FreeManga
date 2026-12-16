package com.osorio.freemanga

/** Initial bookmarks to verified public publisher pages, not copied chapters. */
internal object StarterCatalog {
    private const val ROOT="https://www.webtoons.com"
    private const val CDN="https://webtoon-phinf.pstatic.net"
    private fun item(title:String,path:String,art:String,language:String="en",aliases:List<String> = emptyList())=
        Work(title, ROOT + path, "WEBTOON", CDN + art, language, aliases, "Webtoon",
            genres = listOfNotNull(mapOf("fantasy" to "Fantasía", "action" to "Acción", "romance" to "Romance",
                "super-hero" to "Superhéroes")[path.split('/').getOrNull(2)]))
    private val frieren = Work("Sousou no Frieren", "https://zonatmo.org/library/manga/12447/sousou-no-frieren",
        "ZonaTMO", "https://storage.zonatmo.org/proxy/02c9e518e7c75ecba6cb95b8298c99fa.webp", "es",
        aliases = listOf("Frieren", "Frieren: Beyond Journey's End", "Frieren: Más allá del final del viaje", "葬送のフリーレン"),
        category = "manga", genres = listOf("Aventura", "Horror", "Recuentos de la vida", "Magia"),
        ranks = mapOf("publisher:zona-audience" to 1, "publisher:zona-genres" to 1))
    val works=listOf(
        frieren,
        Work("Quiero matar a mi esposa en la mazmorra",
            "https://animebbg.net/obras/quiero-matar-a-mi-esposa-en-la-mazmorra.5057/", "AnimeBbg",
            "https://data.animebbg.net/abbg_catalog/covers/5/5057.jpg", "es",
            aliases = listOf("Yome wo Dungeon de Koroshitai", "嫁をダンジョンで殺したい", "I want to kill my wife in a dungeon"),
            category = "Manga", references = listOf("manga-one:28639")),
        item("Goblin Inc.", "/en/action/goblin-inc/list?title_no=11544",
            "/20261110_5/1794282133512PvPCW_PNG/3Goblin_Inc__Landing_Page_Character.png"),
        item("The Otherworldly Family Man", "/en/fantasy/the-otherworldly-family-man/list?title_no=10750",
            "/20260731_274/1785454536630aG1IW_PNG/6The_Otherworldly_Family_Man_Landing_Page_Character.png",
            aliases = listOf("Otherworldly Man", "Otherworldly Family Man")),
        item("Tower of God","/es/fantasy/tower-of-god/list?title_no=1718","/20230324_64/1679612177711Smf0u_PNG/6TowerOfGod_landingpage_desktop_fg.png","es"),
        item("El mejor desarrollador inmobiliario","/es/fantasy/the-greatest-estate-developer/list?title_no=7948","/20211116_29/1637004533211yvA4R_PNG/4The%2BGreatest%2BEstate%2BDeveloper_Launch_desktop_landingpage_FG.png","es",listOf("The Greatest Estate Developer")),
        item("Omniscient Reader","/en/action/omniscient-reader/list?title_no=2154","/20261124_186/1795497300803diPHr_PNG/3Omniscient_Reader_Landing_Page_Character.png","en",listOf("Lector omnisciente")),
        item("Lore Olympus","/en/romance/lore-olympus/list?title_no=1320","/20200802_66/15963235483478wkcP_PNG/03_EC9E91ED9288EC8381EC84B8_PC_ECBA90EBA6ADED84B0.png"),
        item("unOrdinary","/en/super-hero/unordinary/list?title_no=679","/20211209_125/16390047730591meV1_PNG/4unOrdinary_desktop_landingpage_FG.png"),
        item("The Remarried Empress","/en/fantasy/the-remarried-empress/list?title_no=2135","/20241227_121/1735266287793rN8qs_PNG/7EpisodeList_PC_Character.png")
    )
    fun combine(discovered:List<Work>):List<Work> {
        val byUrl=discovered.associateBy{CatalogPolicy.canonical(it.url)}
        val starters=works.map{w->byUrl[CatalogPolicy.canonical(w.url)]?.let{it.copy(cover=it.cover?:w.cover,aliases=(it.aliases+w.aliases).distinct())}?:w}
        val real=discovered.filter{it.cover!=null}
        return CatalogPolicy.unique(starters+real+discovered)
    }
}
