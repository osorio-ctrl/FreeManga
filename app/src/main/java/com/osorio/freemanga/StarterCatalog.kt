package com.osorio.freemanga

/** Initial bookmarks to verified public publisher pages, not copied chapters. */
internal object StarterCatalog {
    private const val ROOT="https://www.webtoons.com"
    private const val CDN="https://webtoon-phinf.pstatic.net"
    private fun item(title:String,path:String,art:String,language:String="en",aliases:List<String> = emptyList())=
        Work(title, ROOT + path, "WEBTOON", CDN + art, language, aliases, "Webtoon",
            genres = listOfNotNull(mapOf("fantasy" to "Fantasía", "action" to "Acción", "romance" to "Romance",
                "super-hero" to "Superhéroes")[path.split('/').getOrNull(2)]))
    val works=listOf(
        item("Tower of God","/es/fantasy/tower-of-god/list?title_no=1718","/20230324_64/1679612177711Smf0u_PNG/6TowerOfGod_landingpage_desktop_fg.png","es"),
        item("El mejor desarrollador inmobiliario","/es/fantasy/the-greatest-estate-developer/list?title_no=7948","/20211116_29/1637004533211yvA4R_PNG/4The%2BGreatest%2BEstate%2BDeveloper_Launch_desktop_landingpage_FG.png","es",listOf("The Greatest Estate Developer")),
        item("Omniscient Reader","/en/action/omniscient-reader/list?title_no=2154","/20261124_186/1795497300803diPHr_PNG/3Omniscient_Reader_Landing_Page_Character.png","en",listOf("Lector omnisciente")),
        item("Lore Olympus","/en/romance/lore-olympus/list?title_no=1320","/20200802_66/15963235483478wkcP_PNG/03_EC9E91ED9288EC8381EC84B8_PC_ECBA90EBA6ADED84B0.png"),
        item("unOrdinary","/en/super-hero/unordinary/list?title_no=679","/20211209_125/16390047730591meV1_PNG/4unOrdinary_desktop_landingpage_FG.png"),
        item("The Remarried Empress","/en/fantasy/the-remarried-empress/list?title_no=2135","/20241227_121/1735266287793rN8qs_PNG/7EpisodeList_PC_Character.png"),
        Work("I'm the Queen in This Life", "$ROOT/en/fantasy/im-the-queen-in-this-life/list?title_no=4886",
            "WEBTOON", language = "en", category = "Webtoon", genres = listOf("Fantasy")),
        Work("The Otherworldly Family Man", "$ROOT/en/fantasy/the-otherworldly-family-man/list?title_no=10750",
            "WEBTOON", language = "en", category = "Webtoon", genres = listOf("Fantasy")),
        Work("Callate dragona malvada, ya no quiero criar hijos contigo",
            "https://zonatmo.org/library/manhua/32154/callate-dragona-malvada-ya-no-quiero-criar-hijos-contigo",
            "ZonaTMO", language = "es", category = "Manhua", genres = listOf("Fantasy", "Romance"),
            aliases = listOf("Shut Up, Malevolent Dragon! I Don’t Want to Have Any More Children With You"))
    )
    fun combine(discovered:List<Work>):List<Work> {
        val byUrl=discovered.associateBy{CatalogPolicy.canonical(it.url)}
        val starters=works.map{w->byUrl[CatalogPolicy.canonical(w.url)]?.let{it.copy(cover=it.cover?:w.cover,aliases=(it.aliases+w.aliases).distinct())}?:w}
        val real=discovered.filter{it.cover!=null}
        return if(discovered.isEmpty()) starters else CatalogPolicy.unique(starters.filter{CatalogPolicy.canonical(it.url) in byUrl}+real+discovered)
    }
}
