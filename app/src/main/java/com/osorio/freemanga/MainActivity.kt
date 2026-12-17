package com.osorio.freemanga

import android.content.Intent
import android.widget.Toast
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.browser.customtabs.CustomTabsIntent
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.ui.zIndex
import kotlinx.coroutines.Job
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.imageLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

private val Cream: Color @Composable get() = LocalReaderTheme.current.background
private val Paper: Color @Composable get() = LocalReaderTheme.current.paper
private val Ink: Color @Composable get() = LocalReaderTheme.current.ink
private val Green: Color @Composable get() = LocalReaderTheme.current.accent
private val Sage: Color @Composable get() = LocalReaderTheme.current.accent.copy(alpha = .18f)
private val Coral: Color @Composable get() = LocalReaderTheme.current.colors[3]
private val Round = RoundedCornerShape(20.dp)
private val tabs = listOf(Icons.Outlined.Home, Icons.Outlined.MenuBook, Icons.Outlined.Person)
private val names = listOf("Inicio", "Biblioteca", "Cuenta")
private val pageIcons = listOf(
    listOf(Icons.Outlined.DynamicFeed, Icons.Outlined.MenuBook, Icons.Outlined.Newspaper),
    listOf(Icons.Outlined.FavoriteBorder, Icons.Outlined.History),
    listOf(Icons.Outlined.Person, Icons.Outlined.Groups, Icons.Outlined.Settings),
)

class MainActivity : ComponentActivity() {
    private var newsIntent by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.getBooleanExtra("open_news", false)) newsIntent++
        CoverCache.install(applicationContext)
        CatalogSyncWorker.schedule(applicationContext)
        TrackedChapterSync.schedule(applicationContext)
        WebComics.renderInline = InlineComicDom(applicationContext)::render
        NewPipeBridge.install(OkHttpClient())
        val preferences = getSharedPreferences("appearance", MODE_PRIVATE)
        setContent {
            var theme by remember { mutableStateOf(readerThemes.firstOrNull { it.id == preferences.getString("theme", null) } ?: readerThemes.first()) }
            var gradient by remember { mutableStateOf(preferences.getBoolean("gradient", false)) }
            var showThemes by rememberSaveable { mutableStateOf(false) }
            var languageChoice by remember { mutableStateOf(savedLanguage(this@MainActivity)) }
            var showLanguage by rememberSaveable { mutableStateOf(false) }
            val language=languageCode(languageChoice)
            val animatedTheme=animatedReaderTheme(theme)
            SideEffect {
                val background = animatedTheme.background.toArgb()
                val bars = if (theme.dark) SystemBarStyle.dark(background) else SystemBarStyle.light(background, background)
                enableEdgeToEdge(bars, bars)
            }
            val zona = remember { ZonaCatalog(applicationContext) }
            CompositionLocalProvider(LocalReaderTheme provides animatedTheme, LocalThemeGradient provides gradient,
                LocalAppLanguage provides language, LocalZonaCatalog provides zona) {
                MaterialTheme(colorScheme = animatedTheme.colorScheme()) {
                    FreeManga(newsIntent, onThemes = { showThemes = true }, onLanguage = { showLanguage = true })
                    if(showLanguage)LanguageDialog(languageChoice,{choice->
                        languageChoice=choice
                        getSharedPreferences("app-language",MODE_PRIVATE).edit().putString("choice",choice).apply()
                    },{showLanguage=false})
                    if (showThemes) ThemesDialog(theme, gradient, onGradient = {
                        gradient = it
                        preferences.edit().putBoolean("gradient", it).apply()
                    }, onTheme = {
                        theme = it
                        preferences.edit().putString("theme", it.id).apply()
                    }, onClose = { showThemes = false })
                }
            }
        }
    }

    // Android Back (including emulator/mouse Back) uses the dispatcher. Hardware
    // Escape and Alt+Left use the same internal route instead of finishing the activity.
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if(event.keyCode==KeyEvent.KEYCODE_ESCAPE ||
            (event.keyCode==KeyEvent.KEYCODE_DPAD_LEFT && event.isAltPressed)){
            if(event.action==KeyEvent.ACTION_UP)onBackPressedDispatcher.onBackPressed()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra("open_news", false)) newsIntent++
    }
}

@Composable private fun FreeManga(newsIntent: Int, onThemes: () -> Unit, onLanguage: () -> Unit) {
    val pager=rememberPagerState(initialPage=if(newsIntent>0)2 else 0,pageCount={NavigationPages.count})
    val tab=NavigationPages.menu(pager.settledPage)
    val navigationScope=rememberCoroutineScope()
    var navigationJob by remember{mutableStateOf<Job?>(null)}
    var navigationDestination by remember{mutableStateOf<Int?>(null)}
    val menuTransition = remember { Animatable(0f) }
    val pagerMoving by remember { derivedStateOf { pager.isScrollInProgress } }
    val navigating = pagerMoving || navigationDestination != null
    fun navigate(page:Int, vertical: Boolean = false){
        val target=page.coerceIn(0,NavigationPages.count-1)
        if (target == navigationDestination || (target == pager.settledPage && navigationDestination == null && !pager.isScrollInProgress)) return
        navigationJob?.cancel()
        navigationDestination=target
        navigationJob=navigationScope.launch{
            try{
                menuTransition.snapTo(0f)
                if (vertical && NavigationPages.menu(target) != NavigationPages.menu(pager.settledPage)) {
                    val direction = if (target > pager.settledPage) 1f else -1f
                    menuTransition.animateTo(-direction * .24f, tween(135))
                    pager.scrollToPage(target)
                    menuTransition.snapTo(direction * .24f)
                    menuTransition.animateTo(0f, tween(245, easing = FastOutSlowInEasing))
                } else {
                    pager.animateScrollToPage(target, animationSpec = tween(320, easing = FastOutSlowInEasing))
                }
            } finally {
                if (navigationDestination == target) navigationDestination = null
            }
        }
    }
    var search by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var groupQuery by rememberSaveable { mutableStateOf("") }
    var imageQueries by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var groupImages by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    val groupSearch = pager.settledPage == 6
    val showSearchBar = groupSearch || pager.settledPage in 0..1

    fun clearSearch() {
        if (groupSearch) {
            groupQuery = ""
            groupImages = arrayListOf()
        } else {
            query = ""
            imageQueries = arrayListOf()
        }
    }
    fun updateText(text: String) {
        search = true
        if (groupSearch) {
            groupImages = arrayListOf()
            groupQuery = text
        } else {
            imageQueries = arrayListOf()
            query = text
        }
    }
    fun updateImages(titles: List<String>) {
        clearSearch()
        search = true
        if (groupSearch) groupImages = ArrayList(titles) else imageQueries = ArrayList(titles)
    }
    var navigationHistory by rememberSaveable { mutableStateOf(arrayListOf<Int>()) }
    var lastVisitedPage by rememberSaveable { mutableIntStateOf(pager.settledPage) }
    LaunchedEffect(pager.settledPage,navigationDestination) {
        if(navigationDestination!=null)return@LaunchedEffect
        val destination=pager.settledPage
        if(destination!=lastVisitedPage){
            navigationHistory=ArrayList(NavigationHistory.visit(navigationHistory,lastVisitedPage,destination))
            lastVisitedPage=destination
        }
    }
    // Register before children so a genre, drawer or dialog can handle Back first.
    BackHandler {
        if(search && showSearchBar){
            search=false
            clearSearch()
        }else{
            val current=pager.settledPage
            val (destination,remaining)=NavigationHistory.back(navigationHistory,current)
            navigationHistory=ArrayList(remaining)
            lastVisitedPage=destination
            navigate(destination)
        }
    }
    var mangaGenres by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var mangaKind by rememberSaveable { mutableStateOf<String?>(null) }
    fun browseGenre(genre: String) {
        clearSearch()
        search = false
        mangaGenres = ArrayList(listOfNotNull(genre.takeUnless { it == "@all" }))
        mangaKind = null
        navigate(1)
    }
    LaunchedEffect(newsIntent) { if(newsIntent>0)navigate(2) }
    LaunchedEffect(pager.settledPage) { if (pager.settledPage !in 0..1 && pager.settledPage != 6) search = false }
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val searchPrefs = remember { context.getSharedPreferences("search-history", 0) }
    var mangaHistory by remember { mutableStateOf(readSearchHistory(searchPrefs, "manga")) }
    var groupHistory by remember { mutableStateOf(readSearchHistory(searchPrefs, "groups")) }
    fun saveSearchHistory(history: List<String>) {
        if (groupSearch) groupHistory = history else mangaHistory = history
        searchPrefs.edit().putString(if (groupSearch) "groups" else "manga", org.json.JSONArray(history).toString()).apply()
    }
    fun rememberSearch(text: String) {
        val term = SearchQueries.entries(listOf(text)).firstOrNull() ?: return
        val history = if (groupSearch) groupHistory else mangaHistory
        val key = CatalogPolicy.titleKey(term)
        saveSearchHistory((listOf(term) + history.filter { CatalogPolicy.titleKey(it) != key }).take(35))
    }
    var savedWorks by remember { mutableStateOf(favoriteWorks(context)) }
    fun open(url: String) {
        val host = Sources.host(url)
        if (host == null || (host != "animenewsnetwork.com" && Sources.match(url) == null &&
                !CommunityFeed.isClubLink(url) && !CommunityBoards.canOpen(url))) return
        val uri=Uri.parse(url)
        runCatching { CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(context,uri) }
            .recoverCatching { context.startActivity(Intent(Intent.ACTION_VIEW,uri)) }
    }
    var localPages by remember { mutableStateOf<List<Uri>>(emptyList()) }
    val pickLocalPages=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()){uris->
        localPages=uris.filter{it.scheme=="content"}.distinct().take(1000)
    }
    val contentPrefs = remember { context.getSharedPreferences("content-visibility", 0) }
    var enabledContent by remember {
        mutableStateOf(contentPrefs.getStringSet("enabled", ContentPreferences.defaults)?.toSet() ?: ContentPreferences.defaults)
    }
    val zona = checkNotNull(LocalZonaCatalog.current)
    val zonaMetadata by zona.metadata.collectAsState()
    val officialGenres by zona.genres.collectAsState()
    LaunchedEffect(zona) { zona.loadGenres() }
    val officialByKey = remember(officialGenres) { officialGenres.groupBy(ZonaGenre::key).mapValues { (_, tags) ->
        tags.maxBy { tag -> if (GenreTags.label(tag.key, "es").equals(tag.label, true)) 2
            else if (tag.label.contains(" ")) 1 else 0 }
    } }
    val allowAdult = "adult" in enabledContent
    val titleLookup = remember { PublishedTitleLookup() }
    val wrapper = remember(allowAdult) { WrapperExtractor(java.io.File(context.cacheDir, "catalog-http"), allowAdult) }
    val store = remember { CatalogStore(context.applicationContext) }
    val language=LocalAppLanguage.current
    var feedSeed by remember{mutableStateOf(StarterCatalog.works)}
    val rankingPrefs = remember { context.getSharedPreferences("popular-rankings", 0) }
    var popularWorks by remember { mutableStateOf(emptyList<Work>()) }
    LaunchedEffect(rankingPrefs) {
        val cachedRanking = withContext(Dispatchers.IO) {
            val cached = rankingPrefs.getString("works", null)
                ?: runCatching { context.assets.open("catalog-seed/popular.json").bufferedReader().use { it.readText() } }.getOrNull()
            runCatching {
                org.json.JSONArray(cached.orEmpty()).objects().map(CatalogStore::decodeWork)
                    .filter { CatalogStore.valid(it) && CatalogPolicy.popularityRank(it) != null }
            }.getOrDefault(emptyList())
        }
        if (popularWorks.isEmpty()) popularWorks = cachedRanking
    }
    var correctedMetadata by remember{mutableStateOf<Map<String,Work>>(emptyMap())}
    fun applyCorrection(work: Work): Work {
        val corrected = correctedMetadata[CatalogStore.workKey(work)]?.let { CatalogPolicy.mergeMetadata(work, it) } ?: work
        return mergeZonaMetadata(corrected, zonaMetadata)
    }
    fun visible(work: Work, identity: WorkIdentity? = null): Boolean {
        val metadata = applyCorrection(work)
        return ContentPreferences.allows(metadata, enabledContent) &&
            identity?.editions(work).orEmpty().map(::applyCorrection)
                .all { enabledContent.containsAll(ContentPreferences.restrictions(it)) }
    }
    var selectedWork by remember { mutableStateOf<Work?>(null) }
    val catalogRevision by CatalogSyncWorker.revision.collectAsState()
    fun localized(works: List<Work>) = works.asSequence().map(::applyCorrection)
        .mapNotNull { ReadingLanguages.forDiscovery(it, language) }.toList()
    val discoverySources = remember(language) { ReadingLanguages.sources(language) }
    var retryCatalog by remember { mutableIntStateOf(0) }
    val feedSession = remember(language, retryCatalog, wrapper) {
        LiveCatalogSession(discoverySources, null, { source, query, cursor -> wrapper.discoveryPage(source, query, cursor, language) })
    }
    var feedBatch by remember(feedSession){mutableStateOf(LiveCatalogSession.Batch(emptyList(),true,0,false))}
    var feedLoading by remember(feedSession){mutableStateOf(false)}
    LaunchedEffect(enabledContent) {
        mangaGenres = ArrayList(mangaGenres.filter { it !in ContentPreferences.categories || it in enabledContent })
    }
    val requestedTags = remember(mangaGenres, officialByKey, language, enabledContent) {
        mangaGenres.filter { it !in ContentPreferences.categories || it in enabledContent }
            .mapNotNull(officialByKey::get).filter { language == "es" }
    }
    var genreRequest by remember(requestedTags) { mutableIntStateOf(0) }
    var genreNext by remember(requestedTags) { mutableStateOf(requestedTags.associateWith { 1 }) }
    var genreWorks by remember(requestedTags) { mutableStateOf(emptyList<Work>()) }
    var failedGenrePages by remember(requestedTags) { mutableStateOf(emptyMap<ZonaGenre, Int>()) }
    var genreLoading by remember(requestedTags) { mutableStateOf(requestedTags.isNotEmpty()) }
    LaunchedEffect(requestedTags, genreRequest) {
        if (requestedTags.isEmpty()) return@LaunchedEffect
        genreLoading = true
        try {
            val pages = genreNext.toList()
            for (batch in pages.chunked(3)) {
                val replies = coroutineScope {
                    batch.map { (tag, page) -> async { tag to zona.genrePage(tag, page) } }.map { it.await() }
                }
                for ((tag, result) in replies) {
                    val page = genreNext.getValue(tag)
                    genreNext = genreNext - tag
                    if (result.status in setOf(Status.ERROR, Status.BLOCKED)) {
                        failedGenrePages = failedGenrePages + (tag to page)
                    } else {
                        genreWorks = genreWorks + result.works.map { it.copy(genres = (it.genres + tag.label).distinct()) }
                        result.next?.toIntOrNull()?.takeIf { it > page }?.let { genreNext = genreNext + (tag to it) }
                    }
                }
            }
        } finally { genreLoading = false }
    }
    val initialHomeIndex = remember(language) { CatalogLocalIndex(localized(StarterCatalog.works), language) }
    val homeIndex by produceState(initialHomeIndex,
        feedSeed, feedBatch.works, language, correctedMetadata, zonaMetadata) {
        value = withContext(Dispatchers.Default) {
            CatalogLocalIndex(localized(feedSeed + feedBatch.works), language).also { it.shelves }
        }
    }
    val genreIndex by produceState(homeIndex, homeIndex, genreWorks, language, correctedMetadata, zonaMetadata) {
        value = if (genreWorks.isEmpty()) homeIndex else withContext(Dispatchers.Default) {
            val editions = homeIndex.works.flatMap(homeIndex.identity::editions)
            CatalogLocalIndex(editions + localized(genreWorks), language).also { it.shelves }
        }
    }
    val topChecks = remember(popularWorks, feedSeed, feedBatch.works, genreWorks) {
        CatalogPolicy.unique(popularWorks.take(20) + genreWorks.takeLast(16) +
            feedBatch.works.filter { it.source == "ZonaTMO" }.takeLast(16) + feedSeed.take(12))
    }
    LaunchedEffect(topChecks) { zona.enrich(topChecks) }
    val mangaInput = if (search && !groupSearch && showSearchBar)
        imageQueries.ifEmpty { arrayListOf(query.trim()) }.filter(String::isNotBlank) else emptyList()
    var settledQueries by remember { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(mangaInput) {
        if (mangaInput.isNotEmpty() && imageQueries.isEmpty()) delay(210)
        settledQueries = mangaInput
    }
    val queries = if (mangaInput.isEmpty()) emptyList() else settledQueries
    val groupQueries = if (search && groupSearch) groupImages.ifEmpty { arrayListOf(groupQuery.trim()) }
        .filter(String::isNotBlank) else emptyList()
    val searchingCatalog = queries.isNotEmpty()
    val genreSearch = queries.any(GenreTags::recognized)
    fun searchCatalog(title: String) = LiveCatalogSession(if (WebPublic.source(title) == null) Sources.preferred else emptyList(), title, { source, requested, cursor ->
        wrapper.searchDiscovery(source, requested, cursor, language)
    }, pauseMs = 0L, parallelSources = Sources.preferred.size)
    val searchSession = remember(queries, language, retryCatalog, wrapper) {
        CatalogSearchBatch(queries, ::searchCatalog)
    }
    var searchBatch by remember(searchSession) { mutableStateOf(LiveCatalogSession.Batch(emptyList(), true, 0, false)) }
    var searchingSources by remember(searchSession) { mutableStateOf(searchingCatalog) }
    var aliasPage by remember(searchSession) { mutableStateOf<List<Work>>(emptyList()) }
    var aliasPending by remember(searchSession) { mutableStateOf(queries.size == 1 && !genreSearch && WebPublic.source(queries.first()) == null) }
    var webWorks by remember(searchSession) { mutableStateOf(emptyList<Work>()) }
    var webPending by remember(searchSession) { mutableStateOf(false) }
    val emptySearchIndex = remember(language) { CatalogLocalIndex(emptyList(), language) }
    val extraSearch by produceState(emptySearchIndex, searchBatch.works, aliasPage, webWorks, language, zonaMetadata, correctedMetadata) {
        value = withContext(Dispatchers.Default) {
            CatalogLocalIndex((searchBatch.works + aliasPage + webWorks).map(::applyCorrection), language)
        }
    }
    val rankedPopular by produceState(emptyList<Work>(), popularWorks, homeIndex, enabledContent, zonaMetadata, correctedMetadata) {
        value = withContext(Dispatchers.Default) {
            val records = popularWorks.map(::applyCorrection) +
                homeIndex.works.filter { CatalogPolicy.popularityRank(it) != null }
            WorkIdentity(records, language).works.filter { work ->
                work.cover != null && CatalogPolicy.popularityRank(work) != null && visible(work, homeIndex.identity)
            }.sortedBy(CatalogPolicy::popularityRank).take(20)
        }
    }
    val initialStarterIndex = remember(language) { CatalogLocalIndex(StarterCatalog.works, language) }
    val starterSearch by produceState(initialStarterIndex, feedSeed, language) {
        value = withContext(Dispatchers.Default) { CatalogLocalIndex(StarterCatalog.combine(feedSeed), language) }
    }
    val indexedSearch by produceState(emptyList<String>() to emptySearchIndex,
        homeIndex, extraSearch, starterSearch, language, queries) {
        value = if (queries.isEmpty()) queries to emptySearchIndex else withContext(Dispatchers.Default) {
            val records = listOf(homeIndex, extraSearch, starterSearch).flatMap { index ->
                index.findRanked(queries).flatMap(index.identity::editions)
            }
            queries to CatalogLocalIndex(records, language)
        }
    }
    LaunchedEffect(searchBatch.works, queries) {
        if (queries.isNotEmpty()) zona.enrich(searchBatch.works.filter { it.source == "ZonaTMO" }.take(20))
    }
    val searchIndex = if (indexedSearch.first == queries) indexedSearch.second else emptySearchIndex
    val results by produceState(emptyList<Work>(), searchIndex, queries) {
        value = withContext(Dispatchers.Default) { searchIndex.findRanked(queries) }
    }
    val filteredSearch by produceState(emptyList<Work>() to false, results, enabledContent, zonaMetadata,
        correctedMetadata, searchIndex) {
        value = withContext(Dispatchers.Default) {
            results.filter { visible(it, searchIndex.identity) } to results.any {
                !enabledContent.containsAll(ContentPreferences.restrictions(applyCorrection(it)))
            }
        }
    }
    val (rankedResults, hiddenSearch) = filteredSearch
    val directResults by rememberUpdatedState(results.isNotEmpty())
    LaunchedEffect(searchSession) {
        val requested = queries.singleOrNull()?.takeUnless { genreSearch || WebPublic.source(it) != null } ?: return@LaunchedEffect
        try {
            delay(950)
            if (directResults) return@LaunchedEffect
            val names = titleLookup.queryNames(requested)
                .filterNot { CatalogPolicy.titleKey(it) == CatalogPolicy.titleKey(requested) }.take(2)
            if (directResults || names.isEmpty()) return@LaunchedEffect
            CatalogSearchBatch(names, ::searchCatalog).next { batch ->
                aliasPage = batch.works.map { it.copy(aliases = it.aliases + requested) }
            }
        } finally { aliasPending = false }
    }
    LaunchedEffect(searchSession, searchingSources, aliasPending) {
        if (queries.isEmpty() || searchingSources || aliasPending) return@LaunchedEffect
        val missing = withContext(Dispatchers.Default) {
            queries.filter { term ->
                val key = CatalogPolicy.titleKey(term)
                val topic = GenreTags.key(term)
                val candidates = listOf(homeIndex,starterSearch,extraSearch).flatMap { it.findRanked(listOf(term)) } +
                    searchBatch.works + aliasPage
                candidates.none { work ->
                    topic in GenreTags.keys(work.genres) ||
                        (!GenreTags.recognized(term) && key in EditionCompatibility.titles(work)) ||
                        (WebPublic.source(term) != null && CatalogPolicy.canonical(term) == CatalogPolicy.canonical(work.url))
                }
            }
        }
        if (missing.isEmpty()) return@LaunchedEffect
        webPending = true
        try {
            coroutineScope {
                missing.forEach { term -> launch {
                    WebComics.search(term,GenreTags.recognized(term)) { found ->
                        webWorks = CatalogPolicy.unique(webWorks + found)
                        WebPublic.source(found.url)?.let { source -> withContext(Dispatchers.IO) {
                            store.save(CatalogResult(source,listOf(found),Status.OK))
                        } }
                    }
                } }
            }
        } finally { webPending = false }
    }
    fun sameSavedEdition(a: Work, b: Work) = ReadingLanguages.code(a.language) == ReadingLanguages.code(b.language) &&
        (homeIndex.identity.same(a, b) || searchIndex.identity.same(a, b) || EditionCompatibility.sameWork(a, b))
    val isSaved: (Work) -> Boolean = remember(savedWorks, homeIndex, searchIndex) {
        val editionsByLanguage = savedWorks.groupBy { ReadingLanguages.code(it.language) }
        val keysByLanguage = editionsByLanguage.mapValues { (_, editions) ->
            editions.flatMap { homeIndex.identity.editions(it) + searchIndex.identity.editions(it) }
                .mapTo(hashSetOf(), CatalogStore::workKey)
        }
        val matches = mutableMapOf<Work, Boolean>()
        val lookup: (Work) -> Boolean = { work ->
            val languageCode = ReadingLanguages.code(work.language)
            val editions = editionsByLanguage[languageCode]
            editions != null && (keysByLanguage.getValue(languageCode).contains(CatalogStore.workKey(work)) ||
                matches.getOrPut(work) { editions.any { sameSavedEdition(it, work) } })
        }
        lookup
    }
    val toggleWork: (Work) -> Unit = { work ->
        val current = savedWorks
        val remaining = current.filterNot { sameSavedEdition(it, work) }
        val updated = if (remaining.size == current.size) current + work else remaining
        savedWorks = updated
        context.getSharedPreferences("library", 0).edit()
            .putString("remote", org.json.JSONArray(updated.map(CatalogStore::encodeWork)).toString()).apply()
        TrackedChapterSync.kick(context)
    }
    LaunchedEffect(catalogRevision,language){
        val cached = withContext(Dispatchers.IO) {
            val cloud = CatalogCloud(context.applicationContext, store)
            cloud.seedBundled()
            StarterCatalog.combine(store.feedWorks() + cloud.regionalSeed())
        }
        feedSeed = cached
        val refreshed = wrapper.refreshMangaDexMetadata(cached.filter(MangaDexSupport::needsCheck))
        if (refreshed.isNotEmpty()) {
            val byUrl = refreshed.associateBy(CatalogStore::workKey)
            feedSeed = cached.map { work ->
                byUrl[CatalogStore.workKey(work)]?.let { CatalogPolicy.mergeMetadata(work, it) } ?: work
            }
            withContext(Dispatchers.IO) { store.refreshMangaDexMetadata(refreshed) }
        }
    }
    LaunchedEffect(wrapper) {
        val ranked = wrapper.publicRankings().filter { it.cover != null }.take(34)
        if (ranked.isNotEmpty()) {
            popularWorks = (ranked + popularWorks).distinctBy(CatalogStore::workKey).take(34)
            rankingPrefs.edit().putString("works", org.json.JSONArray(popularWorks.map(CatalogStore::encodeWork)).toString()).apply()
        }
    }
    var feedRequest by remember(feedSession) { mutableIntStateOf(0) }
    fun moreFeed() {
        if (feedLoading || !feedBatch.hasMore) return
        feedLoading = true
        feedRequest++
    }
    LaunchedEffect(feedSession, feedRequest) {
        feedLoading = true
        try {
            repeat(if (feedRequest == 0) 2 else 1) { iteration ->
                if (feedBatch.hasMore) {
                    if (iteration > 0) delay(350)
                    feedBatch = feedSession.next { feedBatch = it }
                }
            }
        } finally {
            feedLoading = false
        }
    }
    // Requests are tied to the query/session. Changing the text cancels the old effect.
    var searchRequest by remember(searchSession){mutableIntStateOf(0)}
    fun moreSearch() {
        if (searchingSources || !searchBatch.hasMore) return
        searchingSources = true
        searchRequest++
    }
    LaunchedEffect(searchSession,searchRequest){
        if (!searchingCatalog) return@LaunchedEffect
        if (searchRequest == 0 && imageQueries.isEmpty()) delay(120)
        searchingSources = true
        try { searchSession.next { searchBatch = it } } finally { searchingSources = false }
    }
    val scope = rememberCoroutineScope()
    val readingLog = remember { ReadingLog(context.applicationContext) }
    var readingStats by remember { mutableStateOf(ReadingStats()) }
    var readingRevision by remember { mutableIntStateOf(0) }
    val archivedRevision by TrackedChapterSync.historyRevision.collectAsState()
    val retentionStarted = remember { readingLog.retentionStarted() }
    val historyNow by produceState(System.currentTimeMillis(), pager.settledPage == 4) {
        if (pager.settledPage == 4) while (true) {
            value = System.currentTimeMillis()
            delay(60_000)
        }
    }
    LaunchedEffect(readingRevision, archivedRevision, savedWorks, historyNow) {
        readingStats = withContext(Dispatchers.IO) {
            readingLog.archiveExpired(favoriteWorks(context), historyNow)
            readingLog.stats()
        }
    }
    val historyWarnings = remember(readingStats.lastRead, savedWorks, retentionStarted, historyNow) {
        readingStats.works.mapNotNull { work ->
            val key = ReadingLanguages.editionKey(work)
            if (HistoryRetention.isProtected(work, savedWorks)) null else readingStats.lastRead[key]?.let { whenSeen ->
                HistoryRetention.warning(whenSeen, retentionStarted, historyNow)?.let { key to it }
            }
        }.toMap()
    }
    val mangoPrefs = remember { context.getSharedPreferences("mango-recipes", 0) }
    var mango by remember {
        mutableStateOf(MangoProgress(mangoPrefs.getInt("harvested", 0), mangoPrefs.getInt("spent", 0),
            MangoRecipes.all.associate { it.id to mangoPrefs.getInt("recipe-${it.id}", 0) }.filterValues { it > 0 }))
    }
    var shownHarvest by remember { mutableIntStateOf(mango.harvested) }
    LaunchedEffect(readingStats.uniquePages) {
        val count = mango.afterReading(readingStats.uniquePages).harvested
        if (count != mango.harvested) {
            mango = mango.copy(harvested = count)
            mangoPrefs.edit().putInt("harvested", count).apply()
        }
    }
    fun prepareRecipe(recipe: MangoRecipe) {
        val updated = mango.redeem(recipe, recipe.goal.measure(readingStats))
        if (updated != mango) {
            mango = updated
            mangoPrefs.edit().putInt("spent", updated.spent)
                .putInt("recipe-${recipe.id}", updated.levels.getValue(recipe.id)).apply()
        }
    }

    var articles by remember { mutableStateOf(CommunityFeed.cachedNews(context)) }
    var newsLoading by remember { mutableStateOf(false) }
    var selectedArticle by remember { mutableStateOf<Article?>(null) }
    var animeNews by rememberSaveable { mutableStateOf(true) }
    var mangaNews by rememberSaveable { mutableStateOf(true) }
    val filteredNews = remember(articles, animeNews, mangaNews) {
        articles.filter { CommunityFeed.matchesNews(it, animeNews, mangaNews) }
    }
    LaunchedEffect(Unit){
        newsLoading=true
        try{ articles=CommunityFeed.news(context) }finally{ newsLoading=false }
    }
    var inspectedWork by remember { mutableStateOf<Work?>(null) }
    var readerLanguage by remember { mutableStateOf(language) }
    var preferredSource by remember { mutableStateOf("") }
    var editionIndices by remember { mutableStateOf<Map<String, WorkInspection>>(emptyMap()) }
    var readingChapter by remember { mutableStateOf<ChapterLink?>(null) }
    var actualChapter by remember { mutableStateOf<ChapterLink?>(null) }
    var readerResult by remember { mutableStateOf<ReaderResult?>(null) }
    var positionToMatch by remember { mutableStateOf<ChapterLink?>(null) }
    var indexLoading by remember { mutableStateOf(false) }
    var indexAttempt by remember { mutableIntStateOf(0) }
    var readerAttempt by remember { mutableIntStateOf(0) }
    val chapterReader = remember { ChapterReader() }
    val lastChapter = remember { context.getSharedPreferences("last-chapter", 0) }
    LaunchedEffect(savedWorks, readingStats.works) {
        zona.enrich((savedWorks + readingStats.works).take(36))
    }
    val allChapters = remember(editionIndices) { editionIndices.values.flatMap { it.chapters.chapters } }
    val timeline = remember(allChapters, readerLanguage, preferredSource, actualChapter, readingChapter) {
        val current = actualChapter ?: readingChapter
        ChapterTimeline.choices(allChapters + listOfNotNull(current), readerLanguage, preferredSource, current)
    }

    val retiredSourceMessage = tr("Esta fuente ya no está disponible.")
    val externalReaderMessage = tr("Esta edición solo está disponible en un lector externo.")
    fun selectBook(work: Work, chapter: ChapterLink? = null) {
        if (!CatalogStore.valid(work)) {
            Toast.makeText(context, retiredSourceMessage, Toast.LENGTH_SHORT).show()
            return
        }
        if (!visible(work, homeIndex.identity) || !visible(work, searchIndex.identity)) return
        val latest = applyCorrection(work)
        if (MangaDexSupport.hidden(latest)) {
            Toast.makeText(context, externalReaderMessage, Toast.LENGTH_SHORT).show()
            return
        }
        if (selectedWork == work && chapter == null) return
        if (search) {
            keyboard?.hide()
            focusManager.clearFocus()
        }
        inspectedWork = null
        editionIndices = emptyMap()
        actualChapter = null
        positionToMatch = null
        readerLanguage = ReadingLanguages.base(chapter?.language)
            ?: ReadingLanguages.base(work.language).takeIf { pager.settledPage in 3..4 }
            ?: work.language?.takeIf { work.source.startsWith("Web · ") }?.let(ReadingLanguages::base)
            ?: language
        preferredSource = work.source
        indexLoading = true
        readerResult = null
        readingChapter = chapter?.takeIf { WebPublic.owner(it.url,it.source) != null }
        readerAttempt = 0
        val catalogEdition = (searchIndex.identity.editions(work) + homeIndex.identity.editions(work))
            .firstOrNull { CatalogStore.workKey(it) == CatalogStore.workKey(work) && it != work }
        selectedWork = catalogEdition?.copy(language = work.language) ?: work
        indexAttempt++
    }

    val suggestionHistory = remember { mutableListOf<Pair<Work,ChapterLink?>>() }
    fun exitBook() {
        val parent = suggestionHistory.removeLastOrNull()
        if (parent != null) selectBook(parent.first,parent.second)
        else {
            selectedWork = null
            readingChapter = null
            readerResult = null
        }
    }

    fun readChapter(chapter: ChapterLink) {
        if (chapter == readingChapter || chapter == actualChapter) return
        positionToMatch = null
        readerResult = null
        actualChapter = null
        readerAttempt = 0
        readingChapter = chapter
    }

    fun changeReaderLanguage(next: String) {
        if (readerLanguage == next) return
        positionToMatch = actualChapter ?: readingChapter ?: positionToMatch
        readerLanguage = next
        readerResult = null
        actualChapter = null
        readingChapter = null
        readerAttempt = 0
    }

    var needWebCopies by remember(selectedWork) { mutableStateOf(false) }
    LaunchedEffect(selectedWork, indexAttempt, needWebCopies) {
        val work = selectedWork ?: return@LaunchedEffect
        val currentLocale = readerLanguage
        val rootKey = CatalogStore.workKey(work)
        val checked = mutableSetOf<String>()
        val rootMetadata = kotlinx.coroutines.CompletableDeferred<Work>()
        indexLoading = true

        fun publish(original: Work, result: WorkInspection) {
            editionIndices = editionIndices + (CatalogStore.workKey(original) to result)
            if (CatalogStore.workKey(original) == rootKey) inspectedWork = result.work
        }

        suspend fun collect(edition: Work, anchor: Work? = null) {
            val key = CatalogStore.workKey(edition)
            if (!checked.add(key)) return
            val cached = withContext(Dispatchers.IO) { store.chapters(edition) }
            if (key !in editionIndices && cached.isNotEmpty() &&
                (anchor == null || EditionCompatibility.sameWork(anchor, edition))) {
                publish(edition, WorkInspection(edition, ChapterResult(cached, Status.OK, false)))
            }
            val result = try {
                wrapper.inspect(edition) { preview ->
                    if (key == rootKey) rootMetadata.complete(preview.work)
                    if (anchor == null || EditionCompatibility.sameWork(anchor, preview.work)) {
                        val partial = preview.chapters.copy(chapters = ChapterOrder.sorted(preview.chapters.chapters + cached))
                        publish(edition, preview.copy(chapters = partial))
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                WorkInspection(edition, ChapterResult(emptyList(), Status.ERROR, false, "Index unavailable"))
            }
            if (key == rootKey) rootMetadata.complete(result.work)
            if (anchor != null && !EditionCompatibility.sameWork(anchor, result.work) &&
                !EditionCompatibility.sameWork(rootMetadata.await(), result.work)) return
            val fresh = result.chapters
            val rows = when {
                fresh.complete || fresh.status == Status.BLOCKED || MangaDexSupport.hidden(result.work) -> fresh.chapters
                else -> ChapterOrder.sorted(fresh.chapters + cached)
            }
            val merged = result.copy(chapters = fresh.copy(chapters = rows))
            publish(edition, merged)
            if (PublishedTitle.valid(result.work.title)) {
                val correction = if (key == rootKey) CatalogPolicy.mergeMetadata(work, result.work) else result.work
                correctedMetadata = (correctedMetadata + (key to correction)).entries.toList().takeLast(200).associate { it.toPair() }
            }
            withContext(Dispatchers.IO) {
                store.saveInspection(edition, result)
                if (key != rootKey && result.chapters.chapters.isNotEmpty()) store.rememberEdition(work, result.work)
            }
        }

        val remembered = withContext(Dispatchers.IO) { store.linkedEditions(work) }
        val snapshot = homeIndex.identity.editions(work) + searchIndex.identity.editions(work) +
            starterSearch.identity.editions(work) + savedWorks + readingStats.works
        val known = withContext(Dispatchers.Default) {
            val related = snapshot.filter { EditionCompatibility.possibleWork(work, it) }
            (remembered + WorkIdentity(listOf(work) + related, currentLocale).editions(work))
                .distinctBy(CatalogStore::workKey).filter { CatalogStore.valid(it) && !MangaDexSupport.hidden(it) }
        }
        try {
            coroutineScope {
                val inspections = mutableListOf(launch { collect(work) })
                val trusted = remembered.mapTo(hashSetOf(), CatalogStore::workKey)
                known.filter { CatalogStore.workKey(it) != rootKey }.forEach { edition ->
                    inspections += launch { collect(edition, work.takeUnless { CatalogStore.workKey(edition) in trusted }) }
                }
                suspend fun searchWebEditions() {
                    WebComics.search(work.title,false) { match ->
                        if (EditionCompatibility.sameWork(work, match)) collect(match,work)
                    }
                }
                val searchWeb = needWebCopies || work.source.startsWith("Web · ")
                if (searchWeb) launch { searchWebEditions() }
                wrapper.discoverEditions(work, currentLocale, known) { editions, anchor ->
                    coroutineScope { editions.forEach { edition -> launch { collect(edition, anchor) } } }
                }
                inspections.forEach { it.join() }
                if (!searchWeb && editionIndices.values.none { it.chapters.chapters.isNotEmpty() }) searchWebEditions()
            }
        } finally {
            indexLoading = false
        }
    }

    LaunchedEffect(selectedWork, readerLanguage, allChapters, indexLoading) {
        val work = selectedWork ?: return@LaunchedEffect
        if (readingChapter != null) return@LaunchedEffect
        val preferred = ChapterTimeline.merge(allChapters, readerLanguage, preferredSource)
        val savedKey = lastChapter.getString(ReadingLanguages.editionKey(work.copy(language = readerLanguage)), null)
            ?: lastChapter.getString(CatalogStore.workKey(work), null)
        val saved = preferred.firstOrNull { CatalogPolicy.chapterKey(it) == savedKey }
        val position = positionToMatch
        val corresponding = position?.let { ChapterTimeline.corresponding(it, preferred) }
        if (indexLoading && corresponding == null && (position != null || (savedKey != null && saved == null)))
            return@LaunchedEffect
        (corresponding ?: saved ?: preferred.firstOrNull())?.let(::readChapter)
    }

    LaunchedEffect(readingChapter, readerAttempt) {
        val chapter = readingChapter ?: return@LaunchedEffect
        val result = chapterReader.loadCached(chapter, force = readerAttempt > 0)
        if (result.chapter != null || readerResult?.chapter == null) {
            actualChapter = result.redirected ?: chapter
            readerResult = result
        }
    }

    val copies = remember(readingChapter, allChapters) {
        readingChapter?.let { ChapterTimeline.alternatives(it, allChapters) }.orEmpty()
    }
    LaunchedEffect(readingChapter, copies, readerResult?.status, indexLoading) {
        if (readerResult?.status !in setOf(Status.ERROR, Status.EMPTY, Status.BLOCKED) || readerResult?.chapter != null) return@LaunchedEffect
        for (alternative in copies) {
            val replacement = chapterReader.loadCached(alternative)
            if (replacement.chapter != null) {
                actualChapter = replacement.redirected ?: alternative
                readerResult = replacement
                return@LaunchedEffect
            }
        }
        if (!indexLoading && selectedWork?.source?.startsWith("Web · ") == false) needWebCopies = true
    }

    val displayedChapter = actualChapter ?: readingChapter
    val actualEdition = remember(selectedWork, displayedChapter, editionIndices, inspectedWork) { selectedWork?.let { work ->
        val chapter = displayedChapter ?: return@let work
        val owningEdition = editionIndices.values.firstOrNull { index ->
            index.work.source == chapter.source && index.chapters.chapters.any {
                CatalogPolicy.chapterKey(it) == CatalogPolicy.chapterKey(chapter)
            }
        }?.work ?: inspectedWork ?: work
        owningEdition.copy(language = ReadingLanguages.code(chapter.language) ?: owningEdition.language)
    } }
    LaunchedEffect(selectedWork, displayedChapter, readerResult?.chapter) {
        val origin = selectedWork ?: return@LaunchedEffect
        val chapter = displayedChapter ?: return@LaunchedEffect
        if (readerResult?.chapter == null) return@LaunchedEffect
        val key = CatalogPolicy.chapterKey(chapter)
        val lang = ReadingLanguages.base(chapter.language)
        lastChapter.edit()
            .putString(ReadingLanguages.editionKey(origin.copy(language = lang)), key)
            .putString(ReadingLanguages.editionKey((actualEdition ?: origin).copy(language = lang)), key)
            .apply()
    }

    val updater = remember { AppUpdate(context.applicationContext) }
    val installedVersion=remember(updater){updater.installedVersion()}
    val updatePrefs = remember { context.getSharedPreferences("app-updates", 0) }
    var automatic by rememberSaveable { mutableStateOf(updatePrefs.getBoolean("automatic", true)) }
    var updateSettings by rememberSaveable { mutableStateOf(false) }
    var showUpdate by rememberSaveable { mutableStateOf(false) }
    var updateStatus by remember { mutableStateOf<UpdateStatus?>(null) }
    var notifiedVersion by rememberSaveable { mutableLongStateOf(0) }
    fun publishUpdate(result: UpdateStatus, notify: Boolean) {
        updateStatus = result
        if (notify && result is UpdateStatus.Ready && result.version != notifiedVersion) {
            notifiedVersion = result.version
            showUpdate = true
        }
    }
    LaunchedEffect(updateSettings) {
        if(updateSettings && updateStatus==null){
            updateStatus=UpdateStatus.Checking
            publishUpdate(updater.prepare(),notify=false)
        }
    }
    LaunchedEffect(Unit) {
        // Remove the encrypted preference left by older builds.
        context.getSharedPreferences("update-auth", 0).edit().clear().apply()
    }
    LaunchedEffect(automatic) {
        if (automatic) while (true) {
            if (updateStatus !is UpdateStatus.Ready) publishUpdate(updater.prepare(), notify = true)
            delay(15 * 60 * 1000L)
        }
    }
    val backdropLayer = rememberGraphicsLayer()
    val backdrop = remember(backdropLayer) { PageBackdrop(backdropLayer) }
    val statusHeight = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val systemBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val topSpace = statusHeight + 62.dp
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Cream,
        contentColor = Ink,
    ) {
        Box(Modifier.fillMaxSize().background(Cream)) {
            val searchOpen = search && showSearchBar
            val feedMotion = !navigating && selectedWork == null && localPages.isEmpty()
            HorizontalPager(state = pager,
                modifier = backdrop.source(Modifier.fillMaxSize(), frozen = searchOpen).graphicsLayer {
                    val movement = menuTransition.value
                    translationY = size.height * movement
                    alpha = 1f - kotlin.math.abs(movement) / .24f
                }, beyondViewportPageCount = 0, userScrollEnabled = !searchOpen,
                verticalAlignment = Alignment.Top) { page ->
                    val bottomSpace = if (page in 0..1 || page == 6) systemBottom + 74.dp else systemBottom + 16.dp
                    when(page){
                        0,1->HomeCatalog(
                            if (page == 1 && requestedTags.isNotEmpty()) genreIndex else homeIndex,
                            refreshing = if (page == 1 && requestedTags.isNotEmpty()) genreLoading else feedLoading,
                            hasMore = if (page == 1 && requestedTags.isNotEmpty()) genreNext.isNotEmpty() else feedBatch.hasMore,
                            sourcesFailed = if (page == 1 && requestedTags.isNotEmpty()) failedGenrePages.isNotEmpty() else feedBatch.unavailable > 0,
                            onRetry = {
                                if (page == 1 && requestedTags.isNotEmpty()) {
                                    genreNext = genreNext + failedGenrePages
                                    failedGenrePages = emptyMap()
                                    genreRequest++
                                } else retryCatalog++
                            },
                            onMore = {
                                if (page == 1 && requestedTags.isNotEmpty()) {
                                    if (!genreLoading && genreNext.isNotEmpty()) genreRequest++
                                } else moreFeed()
                            },
                            topSpace = topSpace, bottomSpace = bottomSpace, isSaved=isSaved,
                            onOpen=::selectBook,onSave=toggleWork,
                            articles=if(page==0)filteredNews else emptyList(),onArticle={selectedArticle=it},
                            mixed = page == 0, popularWorks = if (page == 0) rankedPopular else emptyList(),
                            official = officialByKey, enabledContent = enabledContent, pagesRead = readingStats.uniquePages,
                            harvested = mango.harvested, showHarvest = mango.harvested > shownHarvest,
                            onHarvestShown = { shownHarvest = mango.harvested },
                            activePage = pager.settledPage == page && feedMotion && !searchOpen,
                            genres = mangaGenres, kind = mangaKind, onGenres = { mangaGenres = ArrayList(it) },
                            onKind = { mangaKind = it }, onBrowseGenre = ::browseGenre)
                        2->NewsScreen(filteredNews, newsLoading, animeNews, mangaNews,
                            onAnime = { animeNews = !animeNews }, onManga = { mangaNews = !mangaNews },
                            onArticle = { selectedArticle = it }, topSpace=topSpace, bottomSpace=bottomSpace)
                        6->ClubsScreen(::open, emptyList(), topSpace, bottomSpace,
                            onOpenWork = { selectBook(it) }, isSaved = isSaved, onSave = toggleWork,
                            enabledContent = enabledContent, known = homeIndex.identity)
                        7->Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                            .padding(top = topSpace, bottom = bottomSpace)) {
                            ReadingSettingsPage(onLocal = { pickLocalPages.launch(arrayOf("image/*")) },
                                onUpdates = { updateSettings = true }, onLanguage = onLanguage, onThemes = onThemes)
                        }
                        3,4 -> {
                            val history = page == 4
                            val records = if (history) readingStats.works else savedWorks
                            val books by produceState(emptyList<Work>(), records, homeIndex, language, enabledContent,
                                correctedMetadata, zonaMetadata) {
                                value = withContext(Dispatchers.Default) {
                                    val entries = records.map(::applyCorrection).filter { visible(it, homeIndex.identity) }
                                    WorkIdentity(entries + entries.flatMap(homeIndex.identity::editions), language).libraryEditions(entries)
                                }
                            }
                            LibraryBooks(books, history, topSpace, bottomSpace, isSaved, { selectBook(it) }, toggleWork,
                                warnings = if (history) historyWarnings else emptyMap()) { book ->
                                val editions = readingStats.works.filter { sameSavedEdition(it, book) }
                                scope.launch {
                                    withContext(Dispatchers.IO) {
                                        val chapters = readingLog.remove(editions)
                                        val progress = context.getSharedPreferences("reading-progress", 0).edit()
                                        chapters.forEach { progress.remove(it) }
                                        progress.apply()
                                        val resume = lastChapter.edit()
                                        (editions + book).flatMap {
                                            listOf(ReadingLanguages.editionKey(it), CatalogStore.workKey(it))
                                        }.distinct().forEach { resume.remove(it) }
                                        resume.apply()
                                    }
                                    readingRevision++
                                }
                            }
                        }
                        5 -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                            .padding(top = topSpace, bottom = bottomSpace),
                            verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            Box(Modifier.fillMaxWidth().height(168.dp), contentAlignment = Alignment.Center) {
                                CozyArt(9, Modifier.width(210.dp).height(166.dp))
                            }
                            ProfileContentToggles(enabledContent) { category ->
                                enabledContent = if (category in enabledContent) enabledContent - category else enabledContent + category
                                contentPrefs.edit().putStringSet("enabled", enabledContent).apply()
                            }
                            ReadingCalendar(readingStats)
                            MangoRecipeShelf(readingStats, mango, ::prepareRecipe)
                        }
                    }
            }
            if (!searchOpen) {
                val first = NavigationPages.starts[tab]
                PageTabs(backdrop, NavigationPages.labels[tab], pageIcons[tab], pager.currentPage - first,
                    onSelect = { navigate(first + it) }, modifier = Modifier.align(Alignment.TopCenter))
                MenuBubble(backdrop, names, tabs, tab, onSelect = { group ->
                    if (group != tab) { clearSearch(); search = false }
                    navigate(NavigationPages.starts[group], vertical = true)
                }, onStep = { delta ->
                    val destination = NavigationPages.nextMenu(pager.settledPage, delta)
                    if (NavigationPages.menu(destination) != tab) {
                        clearSearch()
                        search = false
                        navigate(destination, vertical = true)
                    }
                }, modifier = Modifier.align(Alignment.CenterEnd))
                if (showSearchBar) SearchLauncher(backdrop, if (groupSearch) "Buscar grupo" else "Buscar por título o género",
                    { search = true }, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
            }
            AnimatedVisibility(searchOpen, Modifier.fillMaxSize(),
                enter = fadeIn(tween(245)) + slideInVertically(tween(255, easing = FastOutSlowInEasing)) { it / 8 },
                exit = fadeOut(tween(175)) + slideOutVertically(tween(185)) { it / 10 }) { key(groupSearch) {
                val input = if (groupSearch) groupQuery else query
                val history = if (groupSearch) groupHistory else mangaHistory
                SearchOverlay(backdrop, if (groupSearch) "Buscar grupo" else "Buscar por título o género",
                    input, if (groupSearch) groupImages.size else imageQueries.size, active = searchOpen,
                    knownWorks = if (groupSearch) emptyList() else homeIndex.works, history = history,
                    onText = ::updateText, onBatch = { terms -> terms.reversed().forEach(::rememberSearch); updateImages(terms) },
                    onSubmit = ::rememberSearch, onPick = { rememberSearch(it); updateText(it) },
                    onRemove = { removed -> saveSearchHistory(history.filterNot { it == removed }) },
                    onClear = ::clearSearch, onClose = { search = false; clearSearch() }) {
                    if (groupSearch && groupQueries.isNotEmpty()) {
                        ClubsScreen(::open, groupQueries, 4.dp, 12.dp,
                            onOpenWork = { rememberSearch(groupQuery); selectBook(it) }, isSaved = isSaved,
                            onSave = toggleWork, enabledContent = enabledContent, known = homeIndex.identity)
                    } else {
                        MangaSearchResults(rankedResults, queries, hiddenSearch, searchingSources || aliasPending || webPending || (genreSearch && feedLoading),
                            searchBatch.hasMore || (genreSearch && feedBatch.hasMore), searchBatch.unavailable > 0,
                            { if (searchBatch.hasMore) moreSearch() else if (genreSearch) moreFeed() }, { retryCatalog++ },
                            isSaved, { work -> rememberSearch(query); selectBook(work) }, toggleWork)
                    }
                }
            } }
        }
    }
    selectedArticle?.let{article->ArticleDialog(article){selectedArticle=null}}
    if (localPages.isNotEmpty()) LocalComicReader(localPages,
        onPageRead = { page, total ->
            val localKey = "local:" + localPages.joinToString("|").hashCode()
            scope.launch {
                if (withContext(Dispatchers.IO) { readingLog.record(null, localKey, page, total) }) readingRevision++
            }
        }, onClose = { localPages = emptyList() })
    selectedWork?.let { work ->
        val chapter = displayedChapter
        val book = readerResult?.chapter
        val imageUris = remember(book) { book?.pages.orEmpty().map { it?.let(Uri::parse) } }
        val fallbackUris = remember(book) { book?.fallbackPages.orEmpty().map { it?.let(Uri::parse) } }
        val sourceOptions = remember(allChapters, readerLanguage, chapter) {
            allChapters.filter { ReadingLanguages.same(it.language, readerLanguage) }
                .map(ChapterLink::source).distinct().sorted()
        }
        val edition = actualEdition ?: work
        val official = MangaDexSupport.officialReader(inspectedWork ?: work)
        val alternateCopy = remember(chapter, allChapters) { chapter?.let { ChapterTimeline.alternatives(it, allChapters).firstOrNull() } }
        val noChapters = allChapters.isEmpty()
        val unavailable = editionIndices.values.any { it.chapters.status in setOf(Status.ERROR, Status.BLOCKED) }
        val incomplete = remember(editionIndices, readerLanguage, work) {
            editionIndices.values.any { inspection ->
                val index = inspection.chapters
                val related = CatalogStore.workKey(inspection.work) == CatalogStore.workKey(work) ||
                    ReadingLanguages.same(inspection.work.language, readerLanguage)
                related && !index.complete && (index.status in setOf(Status.ERROR, Status.BLOCKED) ||
                    index.reason?.contains(Regex("(?i)incomplete|continuation|feed limit|before the end")) == true)
            }
        }
        val discussionEditions = remember(editionIndices) { editionIndices.values.map(WorkInspection::work) }
        val availableLanguages = remember(allChapters) { allChapters.mapNotNull { ReadingLanguages.base(it.language) }.distinct() }
        LocalComicReader(imageUris, chapter?.let(CatalogPolicy::chapterKey), book?.referer,
            title = (inspectedWork ?: work).title, chapter = chapter, chapterChoices = timeline,
            sources = sourceOptions, readerLanguage = readerLanguage, searchingChapters = indexLoading,
            incompleteIndex = incomplete, onRefreshIndex = { indexAttempt++ },
            loading = (chapter == null && indexLoading) || (chapter != null && readerResult == null),
            error = readerResult?.reason ?: if (chapter == null && !indexLoading) tr(when {
                !noChapters -> "Elige un capítulo en otro idioma."
                official != null -> "La fuente muestra la ficha, pero la lectura está en la página oficial."
                unavailable -> "Algunas fuentes no respondieron. Puedes volver a intentar."
                else -> "Las fuentes consultadas no tienen capítulos públicos de esta obra."
            }) else null,
            fallbackPages = fallbackUris, work = inspectedWork ?: work,
            pageDocuments = book?.pageDocuments == true,
            similarContent = {
                val anchor = inspectedWork ?: work
                val rows by produceState<List<SimilarWork>?>(null,anchor,homeIndex,enabledContent,zonaMetadata,correctedMetadata) {
                    val catalog = homeIndex
                    value = withContext(Dispatchers.Default) { catalog.similar(anchor) { visible(it,catalog.identity) } }
                    SuggestionLookup.forWork(anchor)?.let { published ->
                        value = withContext(Dispatchers.Default) { catalog.similar(anchor,published) { visible(it,catalog.identity) } }
                    }
                }
                SimilarWorkList(rows) { target ->
                    selectBook(target)
                    if (selectedWork?.url == target.url) suggestionHistory.add(work to chapter)
                }
            },
            discussionEditions = discussionEditions,
            availableLanguages = availableLanguages,
            episodeCounts = remember(allChapters) { allChapters.mapNotNull(ChapterLink::language)
                .mapNotNull(ReadingLanguages::base).distinct().associateWith { value ->
                    ChapterTimeline.merge(allChapters, value, preferredSource).size
                } },
            onPublisher = official?.let { url -> {
                runCatching { CustomTabsIntent.Builder().build().launchUrl(context, Uri.parse(url)) }
                Unit
            } },
            onChapter = ::readChapter, onLanguage = ::changeReaderLanguage,
            onSource = { source ->
                preferredSource = source
                val current = chapter
                if (current != null) ChapterTimeline.alternatives(current, allChapters)
                    .firstOrNull { it.source == source }?.let(::readChapter)
            },
            onRetry = { if (chapter == null) { indexLoading = true; indexAttempt++ } else { readerResult = null; readerAttempt++ } },
            onRefreshPages = { readerAttempt++ },
            onAlternateCopy = alternateCopy?.let { link -> { readChapter(link) } },
            onReadStarted = {
                scope.launch {
                    withContext(Dispatchers.IO) { readingLog.started(edition) }
                    readingRevision++
                    TrackedChapterSync.kick(context)
                }
            },
            onPageRead = { page, total ->
                if (chapter != null) scope.launch {
                    val changed = withContext(Dispatchers.IO) { readingLog.record(edition, CatalogPolicy.chapterKey(chapter), page, total) }
                    if (changed) readingRevision++
                }
            }, onClose = ::exitBook)
    }
    if (updateSettings) UpdatesDialog(
        automatic = automatic, status = updateStatus, installed = installedVersion,
        onAutomatic = {
            automatic = it
            updatePrefs.edit().putBoolean("automatic", it).apply()
        },
        onCheck = {
            updateStatus = UpdateStatus.Checking
            scope.launch { publishUpdate(updater.prepare(), notify = false) }
        },
        onInstall = { apk -> updater.install(apk) },
        onClose = { updateSettings = false }
    )
    if (showUpdate && !updateSettings && selectedWork == null && localPages.isEmpty()) {
        val ready = updateStatus as? UpdateStatus.Ready
        if (ready != null) AlertDialog(
            onDismissRequest = { showUpdate = false },
            title = { Text(tr("Actualización disponible")) },
            text = { Text(tr("FreeManga %s está lista. Android te pedirá confirmar la instalación.").format(ready.version)) },
            confirmButton = { TextButton(onClick = { if (updater.install(ready.apk)) showUpdate = false }) { Text(tr("Instalar")) } },
            dismissButton = { TextButton(onClick = { showUpdate = false }) { Text(tr("Más tarde")) } }
        )
    }

}
@Composable internal fun Panel(horizontalPadding: Dp = 12.dp, content: @Composable ColumnScope.() -> Unit) {
    Surface(shape = Round, color = Paper, shadowElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = horizontalPadding, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}
@OptIn(ExperimentalFoundationApi::class)
@Composable internal fun WorkCover(w:Work,modifier:Modifier,saved:Boolean,onOpen:()->Unit,onSave:()->Unit,showSave:Boolean=true, showLanguage: Boolean = false, imageSize: Pair<Int, Int>? = null,
    onLongPress: (() -> Unit)? = null, deleting: Boolean = false){
    // No per-work detail request on browsing. Only published cover URLs are displayed.
    val cover = coverModel(w, imageSize)
    val context = LocalContext.current
    val loader = remember(context, w.source) {
        CoverCache.images(context,w.source)
    }
    var failed by remember(cover){mutableStateOf(false)}
    val gesture = if (onLongPress == null) Modifier.clickable(onClick = onOpen)
        else Modifier.combinedClickable(onClick = onOpen, onLongClick = onLongPress)
    val description = if (deleting) tr("Borrar del historial") + ": " + w.title else w.title
    Box(modifier.shadow(3.dp,RoundedCornerShape(13.dp)).border(2.dp,Paper,RoundedCornerShape(13.dp))
        .clip(RoundedCornerShape(13.dp)).background(Sage)){
        if(cover!=null&&!failed){
            AsyncImage(cover,null,loader,Modifier.fillMaxSize(),contentScale=ContentScale.Crop,onError={failed=true})
        }else{
            Icon(Icons.Outlined.MenuBook,null,modifier=Modifier.align(Alignment.Center).size(32.dp),tint=Green)
        }
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent,Color(0xCC263D2F)))).padding(start=if(showSave && !deleting)48.dp else 6.dp,end=6.dp,top=18.dp,bottom=7.dp)){
            Column {
                if (showLanguage && w.language != null) Text(ReadingLanguages.label(w.language),
                    color = Color.White, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                Text(w.title,color=Color.White,style=MaterialTheme.typography.labelSmall,maxLines=2)
            }
        }
        if (deleting) {
            Box(Modifier.matchParentSize().background(Color(0xD3A92E3A)), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Delete, null, tint = Color.White, modifier = Modifier.size(36.dp))
            }
        }
        Box(Modifier.matchParentSize().then(gesture).semantics { contentDescription = description })
        if (showSave && !deleting) {
            IconToggleButton(checked = saved, onCheckedChange = { onSave() },
                modifier = Modifier.align(Alignment.BottomStart).size(48.dp)) {
                Box(Modifier.size(31.dp).background(Paper, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(if (saved) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                        tr(if (saved) "Quitar de favoritos: " else "Añadir a favoritos: ") + w.title,
                        tint = if (saved) Coral else Green, modifier = Modifier.size(19.dp))
                }
            }
        }
    }
}


private fun bundledCover(work: Work): Int? = if (work.source == "WEBTOON") when (EpisodeIndex.workId(work.url)) {
            "1718" -> R.drawable.cover_1718
            "7948" -> R.drawable.cover_7948
            "2154" -> R.drawable.cover_2154
            "1320" -> R.drawable.cover_1320
            "679" -> R.drawable.cover_679
            "2135" -> R.drawable.cover_2135
            else -> null
        } else null


internal fun workCoverRequest(context: android.content.Context, work: Work, size: Pair<Int, Int>? = null): coil.request.ImageRequest? {
    val source = WebPublic.owner(work.url,work.source) ?: return null
    val model = bundledCover(work) ?: work.cover ?: return null
    return coil.request.ImageRequest.Builder(context).data(model)
        .setHeader("Referer", source.root)
        .apply { size?.let { size(it.first, it.second) } }.build()
}

@Composable private fun coverModel(work: Work, size: Pair<Int, Int>?): Any? {
    val context = LocalContext.current
    return remember(work.url, work.cover, size) { workCoverRequest(context, work, size) }
}

@Composable private fun HomeCatalog(
    index: CatalogLocalIndex, refreshing: Boolean,
    hasMore: Boolean, sourcesFailed: Boolean, onRetry: () -> Unit, onMore: () -> Unit, topSpace: Dp, bottomSpace: Dp,
    isSaved: (Work) -> Boolean, onOpen: (Work) -> Unit, onSave: (Work) -> Unit,
    articles: List<Article>, onArticle: (Article) -> Unit,
    mixed: Boolean, popularWorks: List<Work>, activePage: Boolean,
    official: Map<String, ZonaGenre>, enabledContent: Set<String>, pagesRead: Int, harvested: Int, showHarvest: Boolean, onHarvestShown: () -> Unit,
    genres: List<String>, kind: String?, onGenres: (List<String>) -> Unit, onKind: (String?) -> Unit, onBrowseGenre: (String) -> Unit,
) {
    val language = LocalAppLanguage.current
    val visibility by produceState(emptyList<Work>() to emptyMap<String, List<Work>>(), index, enabledContent, official, mixed) {
        value = withContext(Dispatchers.Default) {
            val admitted = index.works.filter { work -> ContentPreferences.allows(work, enabledContent) &&
                index.identity.editions(work).all { enabledContent.containsAll(ContentPreferences.restrictions(it)) } }
            val allowed = admitted.mapTo(hashSetOf(), CatalogStore::workKey)
            val shelves = index.shelves.filterKeys { !mixed || it.startsWith("@") || official.isEmpty() || it in official }
                .mapValues { (_, works) -> works.filter { CatalogStore.workKey(it) in allowed } }
                .filterValues { it.isNotEmpty() }
            admitted to shelves
        }
    }
    val (admitted, shelves) = visibility
    val shelfScroll = rememberLazyListState()
    val gridScroll = rememberLazyGridState()
    val flat = !mixed
    val entries by produceState(emptyList<Work>(), admitted, genres, kind, mixed) {
        value = if (mixed) admitted else withContext(Dispatchers.Default) {
            admitted.filter { work -> (kind == null || workKind(work) == kind) && matchesCatalogGenres(work, genres) }
        }
    }
    val allLabel = tr("Todas las obras")
    val unknownLabel = tr("Sin género registrado")
    fun label(key: String) = when (key) {
        "@all" -> allLabel
        "@unknown" -> unknownLabel
        else -> if (GenreTags.recognized(key)) GenreTags.label(key, language) else official[key]?.label ?: GenreTags.label(key, language)
    }
    LaunchedEffect(genres, kind) {
        gridScroll.scrollToItem(0)
    }

    if (flat) {
        AutoPage(activePage, hasMore && !refreshing, entries.size, { gridScroll.nearEnd() && (genres.isEmpty() || gridScroll.canScrollBackward) }, onMore)
        LazyVerticalGrid(columns = GridCells.Adaptive(105.dp), state = gridScroll,
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(9.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(top = topSpace, bottom = bottomSpace)) {
            item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                val options = remember(shelves, genres, official, enabledContent, language) {
                    (genres + shelves.keys.filterNot { it == "@all" } + official.keys)
                        .distinct().filter { it !in ContentPreferences.categories || it in enabledContent }
                        .associateWith(::label)
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val types = listOf("Manga", "Manhwa", "Manhua", "Webtoon", "Cómic")
                    val translated = types.associateWith { tr(it) }
                    CatalogFilterButtons(tr("Tipo de obra"), kind, types, { translated[it] ?: it }, onKind)
                    if (options.isNotEmpty()) CatalogGenrePicker(options, genres, onGenres)
                }
            }
            gridItems(entries, key = CatalogStore::workKey) { work ->
                WorkCover(work, Modifier.fillMaxWidth().aspectRatio(.70f), isSaved(work), { onOpen(work) }, { onSave(work) })
            }
            if (genres.isNotEmpty() && hasMore && !refreshing) item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                TextButton(onClick = onMore) { Text(tr("Más obras")) }
            }
            if (entries.isEmpty() && !refreshing && !hasMore) item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                if (sourcesFailed) RetryCatalog(onRetry) else EndOfResults()
            }
        }
    } else {
        var newsWindow by remember { mutableIntStateOf(12) }
        AutoPage(activePage, (hasMore && !refreshing) || newsWindow < articles.size, shelves.size to newsWindow,
            { shelfScroll.nearEnd() }) {
            if (newsWindow < articles.size) newsWindow += 12
            if (hasMore && !refreshing) onMore()
        }
        val rows = remember(shelves, official, language) {
            val keys = sortedGenreKeys(shelves.keys.associateWith(::label), language)
            (listOf("@all") + keys.filterNot { it.startsWith("@") } + "@unknown").mapNotNull { key ->
                shelves[key]?.let { key to it }
            }
        }
        LazyColumn(Modifier.fillMaxSize(), state = shelfScroll,
            contentPadding = PaddingValues(bottom = bottomSpace), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item("featured") {
                val featuredVisible by remember { derivedStateOf {
                    shelfScroll.layoutInfo.visibleItemsInfo.any { it.key == "featured" }
                } }
                FeaturedWorks(popularWorks, activePage && featuredVisible, enabledContent, pagesRead, harvested, showHarvest, onHarvestShown, isSaved, onOpen, onSave)
            }
            val headlines = articles.take(newsWindow)
            for (i in 0 until maxOf(rows.size, headlines.size)) {
                if (i < rows.size) item("shelf:" + rows[i].first) {
                    val row = rows[i]
                    val rowScroll = rememberLazyListState()
                    AutoPage(activePage, hasMore && !refreshing, row.second.size,
                        { rowScroll.firstVisibleItemIndex > 0 && rowScroll.nearEnd(4) }, onMore)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth().padding(start = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(label(row.first), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                            IconButton(onClick = { onBrowseGenre(row.first) }) {
                                Icon(Icons.Outlined.MoreVert, tr("Ver todas"), tint = Ink)
                            }
                        }
                        LazyRow(state = rowScroll, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            items(row.second, key = CatalogStore::workKey) { work ->
                                WorkCover(work, Modifier.width(112.dp).height(156.dp), isSaved(work), { onOpen(work) }, { onSave(work) })
                            }
                        }
                    }
                }
                if (i < headlines.size) item("news:" + headlines[i].url) { NewsArticleCard(headlines[i]) { onArticle(headlines[i]) } }
            }
            if (rows.isEmpty() && headlines.isEmpty() && !refreshing && !hasMore) item {
                if (sourcesFailed) RetryCatalog(onRetry) else EndOfResults()
            }
        }
    }
}

@Composable
private fun RetryCatalog(onRetry: () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(vertical = 14.dp), contentAlignment = Alignment.Center) {
        IconButton(onClick = onRetry) { Icon(Icons.Outlined.Refresh, tr("Reintentar")) }
    }
}

private fun workKind(work: Work): String = when {
    work.source == "WEBTOON" -> "Webtoon"
    work.category.contains("manhwa", true) -> "Manhwa"
    work.category.contains("manhua", true) -> "Manhua"
    work.category.contains("webtoon", true) -> "Webtoon"
    work.category.contains("comic", true) || work.category.contains("cómic", true) -> "Cómic"
    else -> "Manga"
}

@Composable
private fun CatalogFilterButtons(label: String, selected: String?, options: List<String>, name: (String) -> String,
    onSelect: (String?) -> Unit) {
    LazyRow(Modifier.fillMaxWidth().semantics { contentDescription = label },
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
        items(options, key = { it }) { option ->
            val active = selected == option
            Surface(onClick = { onSelect(option.takeUnless { active }) }, shape = RoundedCornerShape(12.dp),
                color = Coral.copy(alpha = if (active) .72f else .32f), contentColor = Ink,
                modifier = Modifier.semantics { this.selected = active }) {
                Text(name(option), Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    style = MaterialTheme.typography.bodyMedium, maxLines = 1)
            }
        }
    }
}

@Composable
private fun MangaSearchResults(
    entries: List<Work>, queries: List<String>, hiddenMatch: Boolean, loading: Boolean, hasMore: Boolean, unavailable: Boolean,
    onMore: () -> Unit, onRetry: () -> Unit, isSaved: (Work) -> Boolean, onOpen: (Work) -> Unit, onSave: (Work) -> Unit,
) {
    val scroll = rememberLazyGridState()
    LaunchedEffect(queries) { scroll.scrollToItem(0) }
    AutoPage(queries.isNotEmpty(), hasMore && !loading, entries.size, { scroll.nearEnd() }, onMore)
    LazyVerticalGrid(GridCells.Adaptive(105.dp), state = scroll, contentPadding = PaddingValues(vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(9.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        gridItems(entries, key = CatalogStore::workKey) { work ->
            WorkCover(work, Modifier.fillMaxWidth().aspectRatio(.70f), isSaved(work), { onOpen(work) }, { onSave(work) })
        }
        if (loading && entries.isEmpty()) item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        if (hiddenMatch) item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
            Text(tr("Los filtros de Perfil ocultan resultados de esta búsqueda."),
                Modifier.padding(14.dp), style = MaterialTheme.typography.bodyMedium)
        }
        if (entries.isEmpty() && !loading && !hasMore && !hiddenMatch) item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
            if (unavailable) RetryCatalog(onRetry) else EndOfResults()
        }
    }
}
