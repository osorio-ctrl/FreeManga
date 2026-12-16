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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collect
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.VerticalPager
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
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.imageLoader
import kotlinx.coroutines.Dispatchers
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
    listOf(Icons.Outlined.Person, Icons.Outlined.Groups),
)

class MainActivity : ComponentActivity() {
    private var newsIntent by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.getBooleanExtra("open_news", false)) newsIntent++
        CoverCache.install(applicationContext)
        CatalogSyncWorker.schedule(applicationContext)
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
            CompositionLocalProvider(LocalReaderTheme provides animatedTheme, LocalThemeGradient provides gradient, LocalAppLanguage provides language) {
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
    fun navigate(page:Int){
        val target=page.coerceIn(0,NavigationPages.count-1)
        navigationJob?.cancel()
        navigationDestination=target
        navigationJob=navigationScope.launch{
            try{
                pager.animateScrollToPage(target, animationSpec = tween(320, easing = FastOutSlowInEasing))
            }finally{if(navigationDestination==target)navigationDestination=null}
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
    var insights by rememberSaveable { mutableIntStateOf(-1) }
    var settings by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(newsIntent) { if(newsIntent>0)navigate(2) }
    LaunchedEffect(pager.settledPage){if(pager.settledPage !in 0..1)search=false}
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("library", 0) }
    val remote = remember { mutableStateListOf<Work>().apply {
        runCatching { val a = org.json.JSONArray(prefs.getString("remote", "[]")); for (i in 0 until a.length()) { val o=a.getJSONObject(i); add(CatalogStore.decodeWork(o)) } }
    } }
    fun persistRemote() { val a=org.json.JSONArray(); remote.forEach { a.put(CatalogStore.encodeWork(it)) }; prefs.edit().putString("remote",a.toString()).apply() }
    fun open(url: String) {
        val host = Sources.host(url)
        if (host == null || (host != "animenewsnetwork.com" && Sources.match(url) == null && !CommunityFeed.isClubLink(url))) return
        val uri=Uri.parse(url)
        runCatching { CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(context,uri) }
            .recoverCatching { context.startActivity(Intent(Intent.ACTION_VIEW,uri)) }
    }
    var localPages by remember { mutableStateOf<List<Uri>>(emptyList()) }
    val pickLocalPages=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()){uris->
        localPages=uris.filter{it.scheme=="content"}.distinct().take(1000)
    }
    val wrapper = remember { WrapperExtractor(java.io.File(context.cacheDir, "catalog-http")) }
    val store = remember { CatalogStore(context.applicationContext) }
    val language=LocalAppLanguage.current
    var feedSeed by remember{mutableStateOf(StarterCatalog.works)}
    var popularWorks by remember{mutableStateOf<List<Work>>(emptyList())}
    var correctedMetadata by remember{mutableStateOf<Map<String,Work>>(emptyMap())}
    fun applyCorrections(works:List<Work>)=works.map{w->correctedMetadata[CatalogPolicy.canonical(w.url)]?:w}
    var selectedWork by remember { mutableStateOf<Work?>(null) }
    val catalogRevision by CatalogSyncWorker.revision.collectAsState()
    val liveScope=rememberCoroutineScope()
    fun localized(works: List<Work>) = applyCorrections(works).mapNotNull { ReadingLanguages.forDiscovery(it, language) }
    val discoverySources = remember(language) { ReadingLanguages.sources(language) }
    val feedSession = remember(catalogRevision, language) {
        LiveCatalogSession(discoverySources, null, { source, query, cursor -> wrapper.discoveryPage(source, query, cursor, language) })
    }
    var feedBatch by remember(feedSession){mutableStateOf(LiveCatalogSession.Batch(emptyList(),true,0,false))}
    var feedLoading by remember(feedSession){mutableStateOf(false)}
    val homeIndex by produceState(CatalogLocalIndex(localized(StarterCatalog.works),language),feedSeed,feedBatch.works,language,correctedMetadata){
        value=withContext(Dispatchers.Default){CatalogLocalIndex(localized(feedSeed+feedBatch.works),language)}
    }
    val queries = if (search && !groupSearch && showSearchBar) imageQueries.ifEmpty { arrayListOf(query.trim()) }
        .filter(String::isNotBlank) else emptyList()
    val groupQueries = if (search && groupSearch) groupImages.ifEmpty { arrayListOf(groupQuery.trim()) }
        .filter(String::isNotBlank) else emptyList()
    val searchingCatalog = queries.isNotEmpty()
    val searchSession = remember(queries, language) {
        CatalogSearchBatch(queries) { title ->
            LiveCatalogSession(discoverySources, title, { source, requested, cursor ->
                wrapper.discoveryPage(source, requested, cursor, language)
            })
        }
    }
    var searchBatch by remember(searchSession){mutableStateOf(LiveCatalogSession.Batch(emptyList(),true,0,false))}
    var searchingSources by remember(searchSession){mutableStateOf(false)}
    val emptySearchIndex = remember(language) { CatalogLocalIndex(emptyList(), language) }
    val indexedSearch by produceState(emptyList<String>() to emptySearchIndex, homeIndex, searchBatch.works, language, queries) {
        value = if (!searchingCatalog) queries to homeIndex else withContext(Dispatchers.Default) {
            queries to CatalogLocalIndex(localized(feedSeed + feedBatch.works + searchBatch.works).filter { work ->
                queries.any { CatalogPolicy.titleMatches(work, it) }
            }, language)
        }
    }
    val searchIndex = if (indexedSearch.first == queries) indexedSearch.second else emptySearchIndex
    fun sameSavedEdition(a: Work, b: Work) = ReadingLanguages.code(a.language) == ReadingLanguages.code(b.language) &&
        (homeIndex.identity.same(a, b) || searchIndex.identity.same(a, b) || EditionCompatibility.sameWork(a, b))
    fun isSaved(w: Work) = remote.any { sameSavedEdition(it, w) }
    fun toggleWork(w: Work) {
        if (isSaved(w)) remote.removeAll { sameSavedEdition(it, w) } else remote.add(w)
        persistRemote()
    }
    LaunchedEffect(catalogRevision,language){
        val cached = withContext(Dispatchers.IO) {
            CatalogCloud(context.applicationContext,store).seedBundled()
            StarterCatalog.combine(store.feedWorks())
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
    LaunchedEffect(catalogRevision, language){
        popularWorks = emptyList()
        val ranked=localized(wrapper.publicRankings())
        if(ranked.isNotEmpty())popularWorks=ranked
    }
    fun moreFeed(){
        if(feedLoading||!feedBatch.hasMore)return
        feedLoading=true
        liveScope.launch{
            try{feedBatch=feedSession.next{feedBatch=it}}finally{feedLoading=false}
        }
    }
    // Requests are tied to the query/session. Changing the text cancels the old effect.
    var searchRequest by remember(searchSession){mutableIntStateOf(0)}
    fun moreSearch(){if(!searchingSources&&searchBatch.hasMore)searchRequest++}
    LaunchedEffect(searchSession,searchRequest){
        if (!searchingCatalog) return@LaunchedEffect
        if (searchRequest == 0 && imageQueries.isEmpty()) delay(850)
        searchingSources = true
        try { searchSession.next { searchBatch = it } } finally { searchingSources = false }
    }
    val scope = rememberCoroutineScope()
    val readingLog = remember { ReadingLog(context.applicationContext) }
    var readingStats by remember { mutableStateOf(ReadingStats()) }
    var readingRevision by remember { mutableIntStateOf(0) }
    LaunchedEffect(readingRevision) { readingStats = withContext(Dispatchers.IO) { readingLog.stats() } }
    val tracked = remember(remote.toList(), readingStats.works) {
        CatalogPolicy.unique((remote.toList() + readingStats.works).filter(CatalogStore::valid))
    }
    var recentChapters by remember { mutableStateOf<List<Pair<Work, ChapterLink>>>(emptyList()) }
    LaunchedEffect(tracked, tab) {
        if (tab != 0) return@LaunchedEffect
        while (true) {
            recentChapters = withContext(Dispatchers.IO) { store.recent(tracked) }
            delay(30_000)
        }
    }
    var articles by remember { mutableStateOf(CommunityFeed.cachedNews(context)) }
    var newsRefresh by remember { mutableIntStateOf(0) }
    var newsLoading by remember { mutableStateOf(false) }
    var selectedArticle by remember { mutableStateOf<Article?>(null) }
    LaunchedEffect(newsRefresh){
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
    val allChapters = remember(editionIndices) { editionIndices.values.flatMap { it.chapters.chapters } }
    val timeline = remember(allChapters, readerLanguage, preferredSource, actualChapter, readingChapter) {
        val current = actualChapter ?: readingChapter
        ChapterTimeline.merge(allChapters + listOfNotNull(current), readerLanguage, preferredSource, current)
    }

    val retiredSourceMessage = tr("Esta fuente ya no está disponible.")
    val externalReaderMessage = tr("Esta edición solo está disponible en un lector externo.")
    fun selectBook(work: Work, chapter: ChapterLink? = null) {
        if (!CatalogStore.valid(work)) {
            Toast.makeText(context, retiredSourceMessage, Toast.LENGTH_SHORT).show()
            return
        }
        val latest = correctedMetadata[CatalogStore.workKey(work)] ?: work
        if (MangaDexSupport.hidden(latest)) {
            Toast.makeText(context, externalReaderMessage, Toast.LENGTH_SHORT).show()
            return
        }
        if (selectedWork == work && chapter == null) return
        inspectedWork = null
        editionIndices = emptyMap()
        actualChapter = null
        positionToMatch = null
        readerLanguage = ReadingLanguages.base(chapter?.language ?: work.language) ?: language
        preferredSource = work.source
        indexLoading = true
        readerResult = null
        readingChapter = chapter?.takeIf { Sources.match(it.url)?.name == it.source }
        readerAttempt = 0
        val catalogEdition = (searchIndex.identity.editions(work) + homeIndex.identity.editions(work))
            .firstOrNull { CatalogStore.workKey(it) == CatalogStore.workKey(work) && it != work }
        selectedWork = catalogEdition?.copy(language = work.language) ?: work
        indexAttempt++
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
        indexLoading = true
    }

    LaunchedEffect(selectedWork, indexAttempt, readerLanguage) {
        val work = selectedWork ?: return@LaunchedEffect
        val currentLocale = readerLanguage
        val rootKey = CatalogStore.workKey(work)
        val resumeKey = ReadingLanguages.editionKey(work.copy(language = currentLocale))
        val previous = lastChapter.getString(resumeKey, null)
        val legacy = lastChapter.getString(rootKey, null)
        val checked = mutableSetOf<String>()
        val rootMetadata = kotlinx.coroutines.CompletableDeferred<Work>()
        indexLoading = true

        fun openAvailable(waitForPosition: Boolean) {
            if (readingChapter != null) return
            val published = editionIndices.values.flatMap { it.chapters.chapters }
            val chapters = ChapterTimeline.merge(published, currentLocale, preferredSource)
            val saved = published.firstOrNull {
                CatalogPolicy.chapterKey(it) in listOfNotNull(previous, legacy) && ReadingLanguages.same(it.language, currentLocale)
            }
            val corresponding = (positionToMatch ?: saved)?.let { ChapterTimeline.corresponding(it, chapters) }
            if (waitForPosition && corresponding == null && (positionToMatch != null || (saved == null && previous != null))) return
            val initial = (if (positionToMatch != null) corresponding ?: saved else saved) ?: chapters.firstOrNull()
            initial?.let(::readChapter)
        }

        fun publish(original: Work, result: WorkInspection) {
            editionIndices = editionIndices + (CatalogStore.workKey(original) to result)
            if (CatalogStore.workKey(original) == rootKey) inspectedWork = result.work
            openAvailable(waitForPosition = true)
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
            withContext(Dispatchers.IO) { store.saveInspection(edition, result) }
        }

        // Let a published or cached chapter open while discovery and index refresh keep running.
        openAvailable(waitForPosition = true)
        val snapshot = feedSeed + feedBatch.works + searchBatch.works + remote.toList() + readingStats.works
        val known = withContext(Dispatchers.Default) {
            WorkIdentity(snapshot + work, currentLocale).editions(work)
                .filter { CatalogStore.valid(it) && !MangaDexSupport.hidden(it) }
        }
        coroutineScope {
            launch { collect(work) }
            known.filter { it.source == "MangaDex" || ReadingLanguages.same(it.language, currentLocale) }
                .filter { CatalogStore.workKey(it) != rootKey }.take(12).forEach { edition -> launch { collect(edition, work) } }

            val candidates = ReadingLanguages.sources(currentLocale)
            val seed = work.copy(aliases = (work.aliases + known.filter { EditionCompatibility.sameWork(work, it) }
                .flatMap { listOf(it.title) + it.aliases }).distinct())
            val dex = candidates.first { it.name == "MangaDex" }
            val dexAliases = kotlinx.coroutines.CompletableDeferred<List<Work>>()
            launch {
                val matches = if (work.source == dex.name) listOf(work) else
                    withTimeoutOrNull(12_000) { wrapper.relatedEditions(dex, seed, currentLocale) }.orEmpty()
                dexAliases.complete(matches.filter { EditionCompatibility.sameWork(seed, it) })
                matches.forEach { if (CatalogStore.workKey(it) != rootKey) launch { collect(it, seed) } }
            }
            candidates.filter { it != dex }.forEach { source ->
                launch {
                    val direct = if (known.any { it.source == source.name && ReadingLanguages.same(it.language, currentLocale) })
                        emptyList() else withTimeoutOrNull(12_000) { wrapper.relatedEditions(source, seed, currentLocale) }.orEmpty()
                    if (direct.isNotEmpty()) {
                        direct.forEach { launch { collect(it, seed) } }
                    } else if (known.none { it.source == source.name && ReadingLanguages.same(it.language, currentLocale) }) {
                        val aliases = dexAliases.await()
                        val additional = aliases.flatMap { listOf(it.title) + it.aliases }
                            .filter { CatalogPolicy.titleKey(it) !in EditionCompatibility.titles(seed) }.distinct()
                        if (additional.isNotEmpty()) {
                            val anchor = seed.copy(title = additional.first(), aliases = additional.drop(1) + listOf(seed.title) + seed.aliases)
                            val editions = withTimeoutOrNull(12_000) { wrapper.relatedEditions(source, anchor, currentLocale) }.orEmpty()
                            editions.forEach { launch { collect(it, anchor) } }
                        }
                    }
                }
            }
        }
        openAvailable(waitForPosition = false)
        indexLoading = false
    }

    LaunchedEffect(readingChapter, readerAttempt) {
        val chapter = readingChapter ?: return@LaunchedEffect
        val result = chapterReader.loadCached(chapter, force = readerAttempt > 0)
        actualChapter = chapter
        readerResult = result
    }

    val copies = remember(readingChapter, allChapters) {
        readingChapter?.let { ChapterTimeline.alternatives(it, allChapters) }.orEmpty()
    }
    LaunchedEffect(readingChapter, copies, readerResult?.status) {
        if (readerResult?.status !in setOf(Status.ERROR, Status.EMPTY) || readerResult?.chapter != null) return@LaunchedEffect
        for (alternative in copies) {
            val replacement = chapterReader.loadCached(alternative)
            if (replacement.chapter != null) {
                actualChapter = alternative
                readerResult = replacement
                break
            }
        }
    }

    val displayedChapter = actualChapter ?: readingChapter
    val actualEdition = selectedWork?.let { work ->
        val chapter = displayedChapter ?: return@let work
        val owningEdition = editionIndices.values.firstOrNull { index ->
            index.work.source == chapter.source && index.chapters.chapters.any {
                CatalogPolicy.chapterKey(it) == CatalogPolicy.chapterKey(chapter)
            }
        }?.work ?: inspectedWork ?: work
        owningEdition.copy(language = ReadingLanguages.code(chapter.language) ?: owningEdition.language)
    }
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
    val keyboardBottom = WindowInsets.ime.asPaddingValues().calculateBottomPadding()
    val topSpace = statusHeight + 62.dp
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Cream,
        contentColor = Ink,
    ) {
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)).background(Cream)) {
            VerticalPager(state = pager, modifier = backdrop.source(Modifier.fillMaxSize()), beyondViewportPageCount = 0,
                horizontalAlignment = Alignment.CenterHorizontally, userScrollEnabled = !search) { page ->
                    val bottomSpace = if (page in 0..1 || page == 6) maxOf(systemBottom, keyboardBottom) + 74.dp else systemBottom + 16.dp
                    when(page){
                        0,1->HomeCatalog(if (searchingCatalog) searchIndex else homeIndex, queries,
                            if (searchingCatalog) searchingSources else feedLoading,
                            hasMore = if (searchingCatalog) searchBatch.hasMore else feedBatch.hasMore,
                            unavailable = if (searchingCatalog) searchBatch.unavailable else feedBatch.unavailable,
                            capped = if (searchingCatalog) searchBatch.capped else feedBatch.capped,
                            onMore = { if (searchingCatalog) moreSearch() else moreFeed() },
                            topSpace = topSpace, bottomSpace = bottomSpace,
                            onRefresh={CatalogSyncWorker.refresh(context.applicationContext)},isSaved=::isSaved,
                            onOpen=::selectBook,onSave=::toggleWork,
                            articles=if(page==0)articles else emptyList(),onArticle={selectedArticle=it},
                            mixed=page==0,popularWorks=if(page==0)popularWorks else emptyList(),activePage=pager.settledPage==page,chapters=if(page==0)recentChapters else emptyList(),
                            onChapter={work,chapter->selectBook(work,chapter)})
                        2->NewsScreen(tracked,recentChapters,articles,newsLoading,{newsRefresh++},
                            onArticle={selectedArticle=it},read={work,chapter->selectBook(work,chapter)},
                            topSpace=topSpace,bottomSpace=bottomSpace)
                        6->ClubsScreen(::open, groupQueries, topSpace, bottomSpace, onSettings = { settings = true })
                        else->Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                            .padding(start=16.dp,end=16.dp,top=topSpace,bottom=bottomSpace),
                            verticalArrangement=Arrangement.spacedBy(14.dp)){
                            Spacer(Modifier.height(4.dp))
                            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                                val menu=NavigationPages.menu(page)
                                Icon(tabs[menu],tr(names[menu]),tint=Ink,modifier=Modifier.size(27.dp))
                                Spacer(Modifier.weight(1f))
                                if(page==5)Symbol(Icons.Outlined.Settings,tr("Ajustes")){settings=true}
                            }
                            when(page){
                                3,4->{
                            val entries = if (page == 3) remote.toList() else readingStats.works
                            val books = remember(entries, homeIndex) {
                                WorkIdentity(entries + entries.flatMap(homeIndex.identity::editions), language).libraryEditions(entries)
                            }
                            if (books.isEmpty()) Text(tr(if (page == 3) "Toca el corazón de una obra para guardarla." else "Aquí aparecen las obras que vas leyendo."))
                            books.chunked(3).forEach { group ->
                                Column {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                        group.forEach { book ->
                                            WorkCover(book, Modifier.weight(1f).height(155.dp), isSaved(book), { selectBook(book) }, { toggleWork(book) }, showLanguage = true)
                                        }
                                        repeat(3 - group.size) { Spacer(Modifier.weight(1f)) }
                                    }
                                    Box(Modifier.fillMaxWidth().height(8.dp).background(Sage, RoundedCornerShape(4.dp)))
                                }
                            }
                            Panel {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                                    Symbol(Icons.Outlined.PieChart, tr("Géneros favoritos")) { insights = 0 }
                                    Symbol(Icons.Outlined.BarChart, tr("Progreso de lectura")) { insights = 1 }
                                    Symbol(Icons.Outlined.TrendingUp, tr("Actividad de lectura")) { insights = 2 }
                                }
                            }
                    
                                }
                                5->{
                            Box(Modifier.fillMaxWidth().height(168.dp), contentAlignment = Alignment.Center) {
                                CozyArt(9, Modifier.width(210.dp).height(166.dp))
                            }
                            ReadingCalendar(readingStats)
                            ReadingBadges(readingStats)
                            Panel {
                                TextButton(onClick = onThemes) {
                                    Icon(Icons.Outlined.Palette, null)
                                    Spacer(Modifier.width(9.dp))
                                    Text(tr("Temas"))
                                }
                            }
                    
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                        }
                    }
            }
            val first = NavigationPages.starts[tab]
            PageTabs(backdrop, NavigationPages.labels[tab], pageIcons[tab], pager.currentPage - first,
                onSelect = { navigate(first + it) }, modifier = Modifier.align(Alignment.TopCenter))
            MenuBubble(backdrop, names, tabs, tab, onSelect = { group ->
                if (group != tab) { clearSearch(); search = false }
                navigate(NavigationPages.starts[group])
            }, onStep = { delta ->
                clearSearch()
                search = false
                navigate(NavigationPages.nextMenu(pager.currentPage, delta))
            }, modifier = Modifier.align(Alignment.CenterEnd))
            if (showSearchBar) key(groupSearch) {
                val known = if (groupSearch) emptyList() else homeIndex.works
                GlassSearchBar(backdrop, if (groupSearch) "Buscar grupo" else "Buscar por título",
                    if (groupSearch) groupQuery else query,
                    if (groupSearch) groupImages.size else imageQueries.size,
                    search, known, onEdit = { search = true }, onText = ::updateText, onBatch = ::updateImages,
                    onClear = ::clearSearch, modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding())
            }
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
        val imageUris = remember(book) { book?.pages.orEmpty().map(Uri::parse) }
        val fallbackUris = remember(book) { book?.fallbackPages.orEmpty().map(Uri::parse) }
        val sourceOptions = remember(allChapters, readerLanguage, chapter) {
            allChapters.filter { ReadingLanguages.same(it.language, readerLanguage) }
                .map(ChapterLink::source).distinct().sorted()
        }
        val edition = actualEdition ?: work
        LocalComicReader(imageUris, chapter?.let(CatalogPolicy::chapterKey), book?.referer,
            title = (inspectedWork ?: work).title, chapter = chapter, chapters = timeline,
            sources = sourceOptions, readerLanguage = readerLanguage, searchingChapters = indexLoading,
            loading = (chapter == null && indexLoading) || (chapter != null && readerResult == null),
            error = readerResult?.reason ?: if (chapter == null && !indexLoading)
                tr("No hay capítulos de esta obra en este idioma.") else null,
            fallbackPages = fallbackUris,
            onChapter = ::readChapter, onLanguage = ::changeReaderLanguage,
            onSource = { source ->
                preferredSource = source
                val current = chapter
                if (current != null) ChapterTimeline.alternatives(current, allChapters)
                    .firstOrNull { it.source == source }?.let(::readChapter)
            },
            onRetry = { if (chapter == null) { indexLoading = true; indexAttempt++ } else { readerResult = null; readerAttempt++ } },
            onReadStarted = {
                scope.launch {
                    withContext(Dispatchers.IO) { readingLog.started(edition) }
                    readingRevision++
                }
            },
            onPageRead = { page, total ->
                if (chapter != null) scope.launch {
                    val changed = withContext(Dispatchers.IO) { readingLog.record(edition, CatalogPolicy.chapterKey(chapter), page, total) }
                    if (changed) readingRevision++
                }
            }, onClose = { selectedWork = null; readingChapter = null; readerResult = null })
    }
    if (insights >= 0) InsightsDialog(insights, readingStats) { insights = -1 }
    if (settings) ReadingSettingsDialog(
        onClose = { settings = false },
        onLocal = { settings = false; pickLocalPages.launch(arrayOf("image/*")) },
        onUpdates = { settings = false; updateSettings = true },
        onLanguage = { settings = false; onLanguage() }
    )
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
@Composable internal fun Panel(content: @Composable ColumnScope.()->Unit) { Surface(shape=Round,color=Paper,shadowElevation=2.dp,modifier=Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(10.dp),content=content)} }
@Composable private fun Symbol(icon:ImageVector,label:String,selected:Boolean=false,onClick:()->Unit) {
    val scale by animateFloatAsState(if(selected)1.06f else 1f,spring(stiffness=Spring.StiffnessLow),label="scale")
    val color by animateColorAsState(if(selected)Sage else Color.Transparent,tween(200),label="selection")
    IconButton(onClick=onClick,modifier=Modifier.size(48.dp).scale(scale).background(color,CircleShape)){Icon(icon,label,tint=if(selected)Green else Ink,modifier=Modifier.size(23.dp))}
}
@Composable private fun WorkCover(w:Work,modifier:Modifier,saved:Boolean,onOpen:()->Unit,onSave:()->Unit,showSave:Boolean=true, showLanguage: Boolean = false){
    // No per-work detail request on browsing. Only published cover URLs are displayed.
    val cover=coverModel(w,w.cover)
    val context = LocalContext.current
    val loader = remember(context, w.source) {
        if (w.source == "MangaDex") CoverCache.mangaDexImages(context) else context.imageLoader
    }
    var failed by remember(cover){mutableStateOf(false)}
    Box(modifier.shadow(3.dp,RoundedCornerShape(13.dp)).border(2.dp,Paper,RoundedCornerShape(13.dp)).clip(RoundedCornerShape(13.dp)).background(Sage).clickable(onClick=onOpen).semantics{contentDescription=w.title}){
        if(cover!=null&&!failed){
            AsyncImage(cover,w.title,loader,Modifier.fillMaxSize(),contentScale=ContentScale.Crop,onError={failed=true})
        }else{
            Icon(Icons.Outlined.MenuBook,null,modifier=Modifier.align(Alignment.Center).size(32.dp),tint=Green)
        }
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent,Color(0xCC263D2F)))).padding(start=6.dp,end=if(showSave)35.dp else 6.dp,top=18.dp,bottom=7.dp)){
            Column {
                if (showLanguage && w.language != null) Text(ReadingLanguages.label(w.language),
                    color = Color.White, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                Text(w.title,color=Color.White,style=MaterialTheme.typography.labelSmall,maxLines=2)
            }
        }
        if(showSave)IconButton(onClick=onSave,modifier=Modifier.align(Alignment.BottomEnd).padding(4.dp).size(31.dp).background(Paper,CircleShape)){
            Icon(if(saved)Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder,tr(if(saved)"Quitar de favoritos: " else "Añadir a favoritos: ")+w.title,tint=if(saved)Coral else Green,modifier=Modifier.size(17.dp))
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


@Composable private fun coverModel(work: Work, coverUrl: String? = work.cover): Any? {
    val context = LocalContext.current
    return remember(work, coverUrl) {
        val source = Sources.match(work.url)?.takeIf { it.name == work.source }
        if (source == null) null else bundledCover(work) ?: coverUrl?.let { url ->
            coil.request.ImageRequest.Builder(context).data(url)
                .setHeader("Referer", source.root).build()
        }
    }
}

@Composable private fun HomeCatalog(
    index: CatalogLocalIndex, queries: List<String>, refreshing: Boolean,
    hasMore:Boolean,unavailable:Int,capped:Boolean,onMore:()->Unit,
    topSpace: Dp, bottomSpace: Dp, onRefresh: () -> Unit,
    isSaved: (Work) -> Boolean, onOpen: (Work) -> Unit, onSave: (Work) -> Unit,
    articles:List<Article> = emptyList(),onArticle:(Article)->Unit = {},
    mixed:Boolean=false,popularWorks:List<Work> = emptyList(),activePage:Boolean=true,chapters:List<Pair<Work,ChapterLink>> = emptyList(),
    onChapter:(Work,ChapterLink)->Unit = {_,_->}
) {
    var expanded by rememberSaveable { mutableStateOf<String?>(null) }
    val language=LocalAppLanguage.current
    val works=index.works
    val showResults = queries.isNotEmpty()
    val matches = if (showResults) index.works else emptyList()
    val shelves=index.shelves
    val allLabel=tr("Todas las obras")
    val unknownLabel=tr("Sin género registrado")
    val resultsLabel=tr("Resultados")
    fun label(key:String)=when(key){"@all"->allLabel;"@unknown"->unknownLabel;else->GenreTags.label(key,language)}
    val shelfScroll=rememberLazyListState()
    val gridScroll=rememberLazyGridState()
    val latestMore by rememberUpdatedState(onMore)
    // A scroll position change, not a recomposition or a size change, triggers the prefetch.
    LaunchedEffect(activePage,queries,expanded){
        if(!activePage)return@LaunchedEffect
        if(expanded!=null){
            snapshotFlow{gridScroll.firstVisibleItemIndex to gridScroll.firstVisibleItemScrollOffset}
                .distinctUntilChanged().collect{(i,offset)->
                    val info=gridScroll.layoutInfo
                    if((i>0||offset>0)&&info.visibleItemsInfo.lastOrNull()?.index?.let{it>=info.totalItemsCount-6}==true)latestMore()
                }
        }else if(showResults){
            snapshotFlow{shelfScroll.firstVisibleItemIndex to shelfScroll.firstVisibleItemScrollOffset}
                .distinctUntilChanged().collect{(i,offset)->
                    val info=shelfScroll.layoutInfo
                    if((i>0||offset>0)&&info.visibleItemsInfo.lastOrNull()?.index?.let{it>=info.totalItemsCount-3}==true)latestMore()
                }
        }
    }
    BackHandler(activePage&&expanded!=null){expanded=null}
    LaunchedEffect(queries){if(showResults){expanded=null;shelfScroll.scrollToItem(0)}}
    val selected=expanded
    if(selected!=null){
        Column(Modifier.fillMaxSize().padding(start=16.dp,end=16.dp,top=topSpace)){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Symbol(Icons.Outlined.ArrowBack,tr("Volver")){expanded=null}
                Text(label(selected),style=MaterialTheme.typography.titleLarge,modifier=Modifier.weight(1f))
                Text((shelves[selected]?.size?:0).toString(),style=MaterialTheme.typography.labelMedium)
            }
            LazyVerticalGrid(columns=GridCells.Adaptive(108.dp),state=gridScroll,modifier=Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement=Arrangement.spacedBy(9.dp),verticalArrangement=Arrangement.spacedBy(12.dp),
                contentPadding=PaddingValues(top=8.dp,bottom=bottomSpace)){
                gridItems(shelves[selected].orEmpty(),key=CatalogStore::workKey){w->
                    WorkCover(w,Modifier.fillMaxWidth().aspectRatio(.70f),isSaved(w),{onOpen(w)},{onSave(w)})
                }
                if(hasMore)item(span={androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan)}){
                    MoreCatalogButton(refreshing,onMore)
                }
            }
        }
    }else{
        LazyColumn(Modifier.fillMaxSize().padding(horizontal=16.dp),state=shelfScroll,contentPadding=PaddingValues(top=topSpace,bottom=bottomSpace),
            verticalArrangement=Arrangement.spacedBy(14.dp)){
            if(mixed&&!showResults)item("featured"){
                val ranked by produceState(emptyList<Work>(),index,popularWorks,language){
                    value=withContext(Dispatchers.Default){
                        val available=popularWorks+works.filter{CatalogPolicy.popularityRank(it) != null}
                        WorkIdentity(available,language).works.filter{CatalogPolicy.popularityRank(it) != null&&it.cover!=null}
                            .sortedBy{CatalogPolicy.popularityRank(it) ?: Int.MAX_VALUE}.take(20)
                    }
                }
                Column(verticalArrangement=Arrangement.spacedBy(5.dp)){
                    CozyArt(8,Modifier.fillMaxWidth().height(205.dp))
                    Text(tr("Populares por fuente"),style=MaterialTheme.typography.titleMedium,color=Green)
                    if(ranked.isNotEmpty())PopularCoverFlow(ranked,isSaved,onOpen,onSave)
                    else Text(tr("No hay rankings disponibles todavía."),style=MaterialTheme.typography.bodySmall)
                }
            }
            if(showResults){
                item("results"){
                    Column {
                        Text("$resultsLabel · ${matches.size}" + if (hasMore) "+" else "", style = MaterialTheme.typography.titleSmall)
                        if (queries.size > 1) Text(queries.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                    }
                }
                if(matches.isEmpty())item("empty"){Text(tr(if(refreshing)"Buscando obras disponibles…" else "Sin obras disponibles en esta sección"))}
                items(matches.chunked(3),key={row->"search:"+CatalogStore.workKey(row.first())}){row->
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(9.dp)){
                        row.forEach{w->WorkCover(w,Modifier.weight(1f).aspectRatio(.70f),isSaved(w),{onOpen(w)},{onSave(w)})}
                        repeat(3-row.size){Spacer(Modifier.weight(1f))}
                    }
                }
                if(hasMore)item("search-more"){MoreCatalogButton(refreshing,onMore)}
                if(unavailable>0||capped)item("search-status"){Text(
                    if(capped)tr("Límite temporal de esta sesión alcanzado") else tr("Fuentes no disponibles")+": "+unavailable,
                    style=MaterialTheme.typography.labelSmall)}
            }else{
                if(mixed&&chapters.isNotEmpty())item("recent-chapters"){
                    Column(verticalArrangement=Arrangement.spacedBy(6.dp)){
                        Text(tr("Capítulos de tu biblioteca"),style=MaterialTheme.typography.titleSmall)
                        chapters.take(3).forEach{(work,chapter)->ChapterNewsCard(work,chapter){onChapter(work,chapter)}}
                    }
                }
                // Alternate complete genre shelves with illustrated news cards.
                val rows=shelves.entries.toList()
                val headlines=if(mixed)articles.take(12) else emptyList()
                val count=maxOf(rows.size,headlines.size)
                for(i in 0 until count){
                    if(i<rows.size)item("shelf:"+rows[i].key){
                        val row=rows[i]
                    Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                            Text("${label(row.key)} · ${row.value.size}",modifier=Modifier.weight(1f),style=MaterialTheme.typography.titleSmall)
                            IconButton(onClick={expanded=row.key}){Icon(Icons.Outlined.MoreVert,tr("Ver todas"),tint=Ink)}
                        }
                        val rowScroll=rememberLazyListState()
                        LaunchedEffect(activePage,row.key){
                            if(!activePage)return@LaunchedEffect
                            snapshotFlow{rowScroll.firstVisibleItemIndex to rowScroll.firstVisibleItemScrollOffset}
                                .distinctUntilChanged().collect{(i,offset)->
                                    val info=rowScroll.layoutInfo
                                    if((i>0||offset>0)&&info.visibleItemsInfo.lastOrNull()?.index?.let{it>=info.totalItemsCount-3}==true)latestMore()
                                }
                        }
                        LazyRow(state=rowScroll,horizontalArrangement=Arrangement.spacedBy(9.dp)){
                            items(row.value,key=CatalogStore::workKey){w->
                                WorkCover(w,Modifier.width(112.dp).height(156.dp),isSaved(w),{onOpen(w)},{onSave(w)})
                            }
                            if(hasMore)item("next:"+row.key){
                                Box(Modifier.width(92.dp).height(156.dp),contentAlignment=Alignment.Center){
                                    MoreCatalogButton(refreshing,onMore)
                                }
                            }
                        }
                    }
                    }
                    if(i<headlines.size)item("news:"+headlines[i].url){NewsArticleCard(headlines[i]){onArticle(headlines[i])}}
                }
            }
            if(!refreshing)item("refresh"){TextButton(onClick=onRefresh){Text(tr("Actualizar catálogo"))}}
        }
    }
}

@Composable private fun MoreCatalogButton(loading:Boolean,onMore:()->Unit){
    TextButton(onClick=onMore,enabled=!loading){
        if(loading)CircularProgressIndicator(Modifier.size(18.dp),strokeWidth=2.dp)
        else Text(tr("Más obras"))
    }
}

/** Centered cover-flow with depth and rotation derived from the continuous swipe offset. */
@Composable private fun PopularCoverFlow(works:List<Work>,isSaved:(Work)->Boolean,onOpen:(Work)->Unit,onSave:(Work)->Unit){
    val state=rememberPagerState(initialPage=0){works.size}
    BoxWithConstraints(Modifier.fillMaxWidth().height(230.dp)){
        val cardWidth=(maxWidth*.48f).coerceIn(110.dp,174.dp)
        val side=((maxWidth-cardWidth)/2).coerceAtLeast(0.dp)
        HorizontalPager(state=state,pageSize=PageSize.Fixed(cardWidth),contentPadding=PaddingValues(horizontal=side),
            pageSpacing=(-18).dp,beyondViewportPageCount=2,verticalAlignment=Alignment.CenterVertically,
            modifier=Modifier.fillMaxSize(),key={CatalogStore.workKey(works[it])}){page->
            val offset=(page-state.currentPage)-state.currentPageOffsetFraction
            val distance=kotlin.math.abs(offset).coerceIn(0f,1f)
            val w=works[page]
            Box(Modifier.fillMaxWidth().height(205.dp).zIndex(1f-distance).graphicsLayer{
                scaleX=1f-.23f*distance
                scaleY=1f-.23f*distance
                rotationZ=offset.coerceIn(-1f,1f)*8f
                rotationY=-offset.coerceIn(-1f,1f)*22f
                cameraDistance=12f*density
                translationY=12.dp.toPx()*distance
                alpha=1f-.10f*distance
            }){
                WorkCover(w,Modifier.fillMaxSize(),isSaved(w),{onOpen(w)},{onSave(w)})
            }
        }
    }
    Text("${state.currentPage+1} / ${works.size}",style=MaterialTheme.typography.labelSmall,color=Ink,
        modifier=Modifier.fillMaxWidth(),textAlign=androidx.compose.ui.text.style.TextAlign.Center)
}
