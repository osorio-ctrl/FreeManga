package com.osorio.freemanga

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.database.sqlite.SQLiteException
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import android.util.Log
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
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
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.ui.zIndex
import kotlinx.coroutines.Job
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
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
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.imageLoader
import androidx.compose.foundation.pager.PagerState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.supervisorScope

private val Cream: Color @Composable get() = LocalReaderTheme.current.background
private val Paper: Color @Composable get() = LocalReaderTheme.current.paper
private val Ink: Color @Composable get() = LocalReaderTheme.current.ink
private val Green: Color @Composable get() = LocalReaderTheme.current.accent
private val Sage: Color @Composable get() = LocalReaderTheme.current.accent.copy(alpha = .18f)
private val Coral: Color @Composable get() = LocalReaderTheme.current.colors[3]
private val Round = RoundedCornerShape(20.dp)
private val tabs = listOf(Icons.Outlined.Home, Icons.Outlined.MenuBook, Icons.Outlined.Person)
private val names = listOf("Inicio", "Biblioteca", "Cuenta")

class MainActivity : ComponentActivity() {
    private var newsIntent by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.getBooleanExtra("open_news", false)) newsIntent++
        val recovery = application as FreeMangaApplication
        val report = recovery.startupError()
        if (report != null) showStartupRecovery(report)
        else openFreeManga(compatibilityMode = recovery.recentlyCrashed())
    }

    private fun showStartupRecovery(report: String) {
        val padding = (24 * resources.displayMetrics.density).toInt()
        val options = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, padding * 2, padding, padding)
            addView(TextView(context).apply {
                text = "FreeManga se cerró al iniciar"
                textSize = 22f
            })
            addView(Button(context).apply {
                text = "Abrir en modo compatible"
                setOnClickListener { openFreeManga(compatibilityMode = true) }
            })
            addView(Button(context).apply {
                text = "Copiar informe del error"
                setOnClickListener {
                    getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("FreeManga", report))
                    Toast.makeText(context, "Informe copiado", Toast.LENGTH_SHORT).show()
                }
            })
            addView(TextView(context).apply { text = report; setTextIsSelectable(true) })
        }
        setContentView(ScrollView(this).apply { addView(options) })
    }

    private fun openFreeManga(compatibilityMode: Boolean) {
        val recovery = application as FreeMangaApplication
        recovery.opening()
        CoverCache.install(applicationContext)
        val preferences = getSharedPreferences("appearance", MODE_PRIVATE)
        setContent {
            LaunchedEffect(Unit) {
                delay(8_000)
                recovery.opened()
                withContext(Dispatchers.IO) {
                    try {
                        CatalogSyncWorker.schedule(applicationContext)
                    } catch (error: IllegalStateException) {
                        Log.w("FreeManga", "Catalog sync could not be scheduled", error)
                    }
                }
            }
            var theme by remember { mutableStateOf(readerThemes.firstOrNull { it.id == preferences.getString("theme", null) } ?: readerThemes.first()) }
            var gradient by remember { mutableStateOf(preferences.getBoolean("gradient", false)) }
            var languageChoice by remember { mutableStateOf(savedLanguage(this@MainActivity)) }
            var showLanguage by rememberSaveable { mutableStateOf(false) }
            val language=languageCode(languageChoice)
            val animatedTheme=animatedReaderTheme(theme)
            SideEffect {
                val background = animatedTheme.background.toArgb()
                val bars = if (theme.dark) SystemBarStyle.dark(background) else SystemBarStyle.light(background, background)
                enableEdgeToEdge(if(theme.dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT) else SystemBarStyle.light(android.graphics.Color.TRANSPARENT,android.graphics.Color.TRANSPARENT), bars)
                if(android.os.Build.VERSION.SDK_INT>=29)window.isStatusBarContrastEnforced=false
            }
            CompositionLocalProvider(LocalReaderTheme provides animatedTheme, LocalThemeGradient provides gradient, LocalAppLanguage provides language) {
                MaterialTheme(colorScheme = animatedTheme.colorScheme()) {
                    FreeManga(newsIntent, theme, gradient, compatibilityMode, onGradient={
                        gradient=it;preferences.edit().putBoolean("gradient",it).apply()
                    },onTheme={
                        theme=it;preferences.edit().putString("theme",it.id).apply()
                    },onLanguage = { showLanguage = true })
                    if(showLanguage)LanguageDialog(languageChoice,{choice->
                        languageChoice=choice
                        getSharedPreferences("app-language",MODE_PRIVATE).edit().putString("choice",choice).apply()
                    },{showLanguage=false})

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

private suspend fun <T> readLocalData(label: String, fallback: T, read: () -> T): T =
    withContext(Dispatchers.IO) {
        try {
            read()
        } catch (error: SQLiteException) {
            Log.w("FreeManga", "Local data unavailable: $label", error)
            fallback
        }
    }

@Composable private fun FreeManga(newsIntent:Int,theme:ReaderTheme,gradient:Boolean,compatibilityMode:Boolean,onGradient:(Boolean)->Unit,onTheme:(ReaderTheme)->Unit,onLanguage:()->Unit){
    val pager=rememberPagerState(initialPage=if(newsIntent>0)2 else 0,pageCount={NavigationPages.count})
    val tab=NavigationPages.menu(pager.currentPage)
    val navigationScope=rememberCoroutineScope()
    var navigationJob by remember{mutableStateOf<Job?>(null)}
    var navigationDestination by remember{mutableStateOf<Int?>(null)}
    var navigationGeneration by remember{mutableIntStateOf(0)}
    fun navigate(page:Int){
        val target=page.coerceIn(0,NavigationPages.count-1)
        if(navigationDestination==target&&navigationJob?.isActive==true)return
        val generation=++navigationGeneration
        navigationJob?.cancel()
        navigationDestination=target
        navigationJob=navigationScope.launch{
            try{
                pager.scrollToMenuSmoothly(target)
            }finally{
                if(navigationGeneration==generation)navigationDestination=null
            }
        }
    }
    val searchResume=LocalContext.current.getSharedPreferences("search-resume-v1",0)
    var search by rememberSaveable { mutableStateOf(!compatibilityMode && newsIntent==0&&searchResume.getBoolean("active",false)) }
    var query by rememberSaveable { mutableStateOf(searchResume.getString("query","").orEmpty()) }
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
        if(search){
            search=false
            query=""
        }else{
            val current=pager.settledPage
            val (destination,remaining)=NavigationHistory.back(navigationHistory,current)
            navigationHistory=ArrayList(remaining)
            lastVisitedPage=destination
            navigate(destination)
        }
    }
    var settings by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(newsIntent) { if(newsIntent>0)navigate(2) }
    LaunchedEffect(pager.settledPage){if(pager.settledPage !in listOf(0,1,6))search=false}
    val context = LocalContext.current
    val searchHistory=remember{SearchHistory(context)}
    val communitySearch=remember{CommunitySearchState()}
    val groupSearch=pager.settledPage==6
    var visualMatches by remember{mutableStateOf<List<Work>>(emptyList())}
    var searchBusy by remember{mutableStateOf(false)}
    var searchMessage by remember{mutableStateOf<String?>(null)}
    val prefs = remember { context.getSharedPreferences("library", 0) }
    val remote = remember { mutableStateListOf<Work>().apply {
        runCatching { val a = org.json.JSONArray(prefs.getString("remote", "[]")); for (i in 0 until a.length()) { val o=a.getJSONObject(i); add(CatalogStore.decodeWork(o)) } }
    } }
    fun persistRemote() { val a=org.json.JSONArray(); remote.forEach { a.put(CatalogStore.encodeWork(it)) }; prefs.edit().putString("remote",a.toString()).apply() }
    fun open(url: String) {
        val host = Sources.host(url)
        if (host == null || (host != "animenewsnetwork.com" && Sources.match(url) == null && !PublishedExternalReader.allowed(url))) return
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
    val visibilityPrefs=remember{context.getSharedPreferences("discovery-content-v1",0)}
    var enabledContent by remember{mutableStateOf(visibilityPrefs.getStringSet("enabled",emptySet()).orEmpty().intersect(ContentVisibility.categories.toSet()))}
    fun toggleContent(category:String){
        enabledContent=if(category in enabledContent)enabledContent-category else enabledContent+category
        visibilityPrefs.edit().putStringSet("enabled",enabledContent.toSet()).apply()
        visualMatches=emptyList()
    }
    val discoveryWrapper=remember(language,enabledContent){WrapperExtractor(java.io.File(context.cacheDir,"catalog-http-"+language),language,enabledContent)}
    val discoverySources = Sources.primary
    val searchWrapper = remember(enabledContent) { WrapperExtractor(enabledContent = enabledContent) }
    var feedSeed by remember{mutableStateOf(StarterCatalog.works)}
    var searchArchive by remember{mutableStateOf<List<Work>>(emptyList())}
    val bundledFeed by produceState(emptyList<Work>(), language) {
        value = withContext(Dispatchers.IO) {
            CatalogCloud(context.applicationContext, store).bundledFeed(language)
        }
    }
    var popularWorks by remember(language){mutableStateOf<List<Work>>(emptyList())}
    var liveRankings by remember(language){mutableStateOf<List<Work>>(emptyList())}
    var rankingLoading by remember(language){mutableStateOf(true)}
    var correctedMetadata by remember{mutableStateOf<Map<String,Work>>(emptyMap())}
    fun applyCorrections(works:List<Work>)=works.map{w->correctedMetadata[CatalogPolicy.canonical(w.url)]?.let{CatalogPolicy.mergeMetadata(w,it)}?:w}
    var selectedWork by remember { mutableStateOf<Work?>(null) }
    val catalogRevision by CatalogSyncWorker.revision.collectAsState()
    val liveScope=rememberCoroutineScope()
    // Background writes must not reset the current foreground cursor.
    val persistPage:suspend (CatalogResult)->Unit={page->
        if(page.status==Status.OK&&page.works.isNotEmpty())withContext(Dispatchers.IO+kotlinx.coroutines.NonCancellable){store.save(page)}
    }
    val feedSession=remember(language,enabledContent){LiveCatalogSession(discoverySources,null,searchWrapper::discoveryPage,onPage=persistPage)}
    var feedBatch by remember(feedSession){mutableStateOf(LiveCatalogSession.Batch(emptyList(),true,0,false))}
    var feedLoading by remember(feedSession){mutableStateOf(false)}
    var expandedFeed by remember(language, enabledContent) { mutableIntStateOf(0) }
    val feedCatalog by produceState(
        FeedCatalog.Page(CatalogLocalIndex(StarterCatalog.works, language, true, enabledContent), false),
        feedSeed, feedBatch.works, searchArchive, bundledFeed, language, correctedMetadata, enabledContent, expandedFeed,
    ) {
        value = withContext(Dispatchers.Default) {
            FeedCatalog.build(applyCorrections(feedSeed + feedBatch.works), searchArchive + bundledFeed,
                language, enabledContent, expandedFeed)
                .also { it.index.shelves }
        }
    }
    val homeIndex = feedCatalog.index
    val requested=if(search&&!groupSearch)query.trim() else ""
    val searchSession=remember(requested,language,enabledContent){LiveCatalogSession(Sources.preferred,requested,searchWrapper::discoveryPage,onPage=persistPage)}
    LaunchedEffect(search,groupSearch,query){
        val active=search&&!groupSearch
        searchResume.edit().putBoolean("active",active).putString("query",if(active)query.take(180)else "").apply()
    }
    LaunchedEffect(requested,language){
        if(CatalogPolicy.titleKey(requested).length>=3){
            delay(2500)
            BackgroundTitleSearch.enqueue(context.applicationContext,requested,language)
        }
    }
    var searchBatch by remember(searchSession){mutableStateOf(LiveCatalogSession.Batch(emptyList(),true,0,false))}
    var searchingSources by remember(searchSession){mutableStateOf(false)}
    val allLanguageIndex by produceState(CatalogLocalIndex(emptyList()),feedSeed,feedBatch.works,searchArchive,language,correctedMetadata){
        value=withContext(Dispatchers.Default){
            CatalogLocalIndex(applyCorrections(feedSeed+feedBatch.works+searchArchive),language).also { it.shelves }
        }
    }
    val archiveIndex = allLanguageIndex
    val searchIndex by produceState(archiveIndex, archiveIndex, searchBatch.works, language, requested, enabledContent) {
        value = if (requested.isBlank()) homeIndex else withContext(Dispatchers.Default) {
            val local = archiveIndex.findTitles(requested).take(180).flatMap { archiveIndex.identity.editions(it) }
            val matched = (local + searchBatch.works).filterNot(PublishedExternalReader::excluded)
            val primary = matched.filterNot { it.source == "MangaVault" }
            CatalogLocalIndex(primary.ifEmpty { matched }, language, false, enabledContent)
        }
    }
    fun isSaved(w:Work)=remote.any{CatalogStore.workKey(it)==CatalogStore.workKey(w)&&DiscoveryLanguage.base(it.language)==DiscoveryLanguage.base(w.language)}
    fun toggleWork(w:Work){
        if(isSaved(w))remote.removeAll{CatalogStore.workKey(it)==CatalogStore.workKey(w)&&DiscoveryLanguage.base(it.language)==DiscoveryLanguage.base(w.language)} else remote.add(w)
        persistRemote()
    }
    LaunchedEffect(catalogRevision,language){
        feedSeed = readLocalData("feed", feedSeed) { StarterCatalog.combine(store.feedWorks()) }
        readLocalData("bundled catalog", Unit) { CatalogCloud(context.applicationContext,store).seedBundled() }
        feedSeed = readLocalData("updated feed", feedSeed) { StarterCatalog.combine(store.feedWorks()) }
        searchArchive = readLocalData("catalog archive", searchArchive, store::searchWorks)
    }
    // Fetch actual rankings for the selected language, including MangaDex's
    // followedCount endpoint, independently of the generic feed directory.
    LaunchedEffect(language,enabledContent){
        rankingLoading=true
        try{
            val rows=discoveryWrapper.discoveryRankings()
            if(rows.isNotEmpty()){
                liveRankings=rows
                readLocalData("rankings", Unit) {
                    rows.groupBy{it.source}.forEach{(name,works)->
                        Sources.all.firstOrNull{it.name==name}?.let{store.save(CatalogResult(it,works,Status.OK))}
                    }
                }
            }
        }finally{rankingLoading=false}
    }
    var previousRankings by remember(language){mutableStateOf<List<Work>>(emptyList())}
    LaunchedEffect(catalogRevision){previousRankings=popularWorks}
    LaunchedEffect(feedSeed,feedBatch.works,searchArchive,liveRankings,language,previousRankings,enabledContent){
        popularWorks=withContext(Dispatchers.Default){
            val pool=DiscoveryRanking.combine(feedSeed+feedBatch.works+searchArchive+liveRankings)
                .filter{ContentVisibility.allows(it,enabledContent)}
            DiscoveryRanking.featuredForLanguage(pool,emptyList(),language,previousRankings,limit=80)
                .ifEmpty{DiscoveryRanking.featuredFallback(pool,language,previousRankings,80)}
        }
    }
    fun moreFeed(){
        if (feedCatalog.hasMoreCached) expandedFeed += FeedCatalog.pageSize
        if(feedLoading||!feedBatch.hasMore)return
        feedLoading=true
        liveScope.launch{
            try{
                feedBatch=feedSession.next{feedBatch=it}

            }finally{feedLoading=false}
        }
    }
    // Requests are tied to the query/session. Changing the text cancels the old effect.
    var searchRequest by remember(searchSession){mutableIntStateOf(0)}
    LaunchedEffect(feedSession,feedLoading,feedBatch.works.size,feedBatch.hasMore,feedCatalog.hasMoreCached,homeIndex.works.size,selectedWork){
        if(selectedWork==null&&!feedLoading&&(feedBatch.hasMore || feedCatalog.hasMoreCached)&&homeIndex.works.size<80){
            delay(900)
            moreFeed()
        }
    }
    fun moreSearch(){if(!searchingSources&&searchBatch.hasMore)searchRequest++}
    LaunchedEffect(searchSession,searchRequest){
        if(CatalogPolicy.titleKey(requested).length<3)return@LaunchedEffect
        if(searchRequest==0)delay(280)
        searchingSources=true
        try{
            searchBatch=searchSession.next{searchBatch=it}
            // A filtered catalog page with zero matches is not a completed search.
            // Automatically inspect up to two more rounds before requiring manual continuation.
            if(searchRequest==0)repeat(2){
                if(searchBatch.works.isEmpty()&&searchBatch.hasMore){
                    delay(650)
                    searchBatch=searchSession.next{searchBatch=it}
                }
            }
        }finally{searchingSources=false}
    }
    val scope = rememberCoroutineScope()
    val readingLog = remember { ReadingLog(context.applicationContext) }
    var deleteHistoryWork by remember{mutableStateOf<Work?>(null)}
    var deletingHistory by remember{mutableStateOf(false)}
    var readingStats by remember { mutableStateOf(ReadingStats()) }
    var gardenReady by remember{mutableStateOf(false)}
    var readingRevision by remember { mutableIntStateOf(0) }
    LaunchedEffect(readingRevision) {
        readingStats = readLocalData("reading statistics", readingStats, readingLog::stats)
        gardenReady = true
    }
    val garden=remember(readingStats.gardenUnits){GardenProgress.from(readingStats.gardenUnits)}
    // Rebuild once when the catalog or actual reading history changes, off the UI thread.
    val personalization by produceState(PersonalizedCatalog(homeIndex.shelves),homeIndex,allLanguageIndex,readingStats.activity,selectedWork==null){
        if(selectedWork==null)value=withContext(Dispatchers.Default){
            PersonalizedCatalog.build(homeIndex,allLanguageIndex,readingStats.activity)
        }
    }
    val tracked = remember(remote.toList(), readingStats.works) { CatalogPolicy.unique(remote.toList() + readingStats.works) }
    var recentChapters by remember { mutableStateOf<List<Pair<Work, ChapterLink>>>(emptyList()) }
    LaunchedEffect(tracked, tab) {
        if (tab != 0) return@LaunchedEffect
        while (true) {
            recentChapters = readLocalData("recent chapters", recentChapters) { store.recent(tracked) }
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
    var chapterResult by remember { mutableStateOf<ChapterResult?>(null) }
    var inspectedWork by remember { mutableStateOf<Work?>(null) }
    var alternateIndex by remember { mutableStateOf<ChapterResult?>(null) }
    var vaultIndexDialog by remember { mutableStateOf<Work?>(null) }
    val editionIndices=remember{mutableMapOf<String,WorkInspection>()}
    suspend fun inspectEdition(edition:Work,force:Boolean=false,onPartial:suspend (ChapterResult)->Unit={}):WorkInspection{
        val key=CatalogPolicy.canonical(edition.url)+"|"+edition.language
        if(!force)editionIndices[key]?.let{return it}
        val result=try{wrapper.inspect(edition,onPartial)}catch(e:kotlinx.coroutines.CancellationException){throw e}
            catch(_:Exception){WorkInspection(edition,ChapterResult(emptyList(),Status.ERROR,false,"Index unavailable"))}
        if(result.chapters.status==Status.OK)editionIndices[key]=result
        withContext(Dispatchers.IO) { runCatching { store.saveInspection(edition, result) } }
        return result
    }
    var actualChapter by remember { mutableStateOf<ChapterLink?>(null) }
    var selectedEditions by remember { mutableStateOf<List<Work>>(emptyList()) }
    var publisherReader by remember{mutableStateOf<PublishedExternalChapter?>(null)}
    var readerLanguage by remember{mutableStateOf<String?>(null)}
    var readerLanguageRequest by remember{mutableIntStateOf(0)}
    val indexLanguage = readerLanguage ?: selectedWork?.let {
        DiscoveryLanguage.base(DiscoveryLanguage.published(it.source, it.url, it.language))
    }?.ifBlank { language } ?: language
    var readerLanguageLoading by remember(selectedWork, indexLanguage) { mutableStateOf(selectedWork != null) }
    var multilingualIndex by remember(selectedWork, indexLanguage) { mutableStateOf<ChapterResult?>(null) }
    var readingChapter by remember { mutableStateOf<ChapterLink?>(null) }
    var readerResult by remember { mutableStateOf<ReaderResult?>(null) }
    var targetNumber by remember { mutableStateOf<String?>(null) }
    var indexAttempt by remember { mutableIntStateOf(0) }
    var readerAttempt by remember { mutableIntStateOf(0) }
    var indexResolving by remember(selectedWork,indexAttempt){mutableStateOf(selectedWork!=null)}
    val chapterReader = remember { ChapterReader() }
    val lastChapter = remember { context.getSharedPreferences("last-chapter", 0) }
    deleteHistoryWork?.let{target->
        AlertDialog(onDismissRequest={if(!deletingHistory)deleteHistoryWork=null},
            title={Text(tr("Borrar del historial"))},
            text={Text(target.title+"\n\n"+tr("Se borrarán el progreso y los datos de lectura de esta obra. Los favoritos se conservarán."))},
            confirmButton={TextButton(enabled=!deletingHistory,onClick={
                deletingHistory=true
                scope.launch{
                    try{
                        withContext(Dispatchers.IO){
                            val id=CatalogStore.workKey(target)
                            val keys=readingLog.deleteWork(target).toMutableSet()
                            keys.addAll(store.chapters(target).map(CatalogPolicy::chapterKey))
                            lastChapter.getString(id,null)?.let{keys.add(it)}
                            lastChapter.edit().remove(id).remove("number:"+id).apply()
                            val progress=context.getSharedPreferences("reading-progress",0)
                            progress.edit().apply{keys.forEach{remove(it)}}.apply()
                        }
                        readingRevision++
                        deleteHistoryWork=null
                    }finally{deletingHistory=false}
                }
            }){Text(tr("Borrar"))}},
            dismissButton={TextButton(enabled=!deletingHistory,onClick={deleteHistoryWork=null}){Text(tr("Cancelar"))}})
    }
    fun selectBook(work: Work, chapter: ChapterLink? = null, number: String? = null) {
        if (chapter == null && work.source == "MangaVault") {
            val alternate = (StarterCatalog.works + allLanguageIndex.identity.editions(work) + searchIndex.identity.editions(work))
                .firstOrNull { it.source != "MangaVault" && DiscoveryLanguage.base(it.language) == DiscoveryLanguage.base(work.language) &&
                    DiscoveryLanguage.samePublishedTitle(work, it) }
            if (alternate != null) { selectBook(alternate, null, number); return }
        }
        if (selectedWork == work && chapter == null) return
        targetNumber = number
        readerLanguage=null
        vaultIndexDialog=null
        editionIndices.clear()
        inspectedWork=null
        alternateIndex=null
        actualChapter=null
        selectedEditions=(listOf(work)+allLanguageIndex.identity.editions(work).flatMap{edition->
            if(edition.source=="MangaDex")edition.availableLanguages.mapNotNull{DiscoveryLanguage.project(edition,it)}.ifEmpty{listOf(edition)}
            else listOf(edition)
        }+searchIndex.identity.editions(work)).distinctBy{CatalogStore.workKey(it)+"|"+it.language}
        chapterResult = null
        readerResult = null
        readingChapter = chapter
        selectedWork = work
    }
    fun readChapter(chapter: ChapterLink) {
        if (chapter == readingChapter) return
        readerResult = null
        actualChapter=null
        alternateIndex=null
        readingChapter = chapter
    }
    fun openExternal(chapter:PublishedExternalChapter){
        if(!PublishedExternalReader.allowed(chapter.url))return
        val native=PublishedExternalReader.nativeChapter(chapter)
        if(native!=null)readChapter(native) else publisherReader=chapter
    }
    // Alias resolution searches independent sources in the selected reading language.
    suspend fun findReaderEditions(seed:Work,target:String):List<Work>{
        val known=(listOf(seed)+selectedEditions+allLanguageIndex.identity.editions(seed))
        val found=WrapperExtractor(discoveryLanguage=target).matchingEditions(seed,known)
        val resolved=found.firstOrNull{CatalogStore.workKey(it)==CatalogStore.workKey(seed)}?:seed
        val candidates=(known+found).filter{
            EditionCompatibility.sameWork(resolved,it)||DiscoveryLanguage.samePublishedTitle(resolved,it)
        }.flatMap{edition->
            DiscoveryLanguage.readerEditions(edition,target).ifEmpty{
                if(edition.source=="MangaDex"&&edition.availableLanguages.isEmpty())
                    listOf(edition.copy(language=if(target=="pt")"pt-br" else target))
                else emptyList()
            }
        }.filterNot(PublishedExternalReader::excluded).distinctBy{CatalogStore.workKey(it)+"|"+it.language}
        selectedEditions=(selectedEditions+candidates).distinctBy{CatalogStore.workKey(it)+"|"+it.language}
        withContext(Dispatchers.IO){
            candidates.groupBy{it.source}.forEach{(name,rows)->
                Sources.all.firstOrNull{it.name==name}?.let{store.save(CatalogResult(it,rows,Status.OK))}
            }
        }
        return candidates
    }
    fun chapterLanguage(rows:List<ChapterLink>,edition:Work,target:String)=rows.mapNotNull{row->
        val actual=row.language?.takeIf{it.isNotBlank()}?:DiscoveryLanguage.published(edition.source,edition.url,edition.language)
        if(DiscoveryLanguage.base(actual)==target)row.copy(language=actual)else null
    }
    LaunchedEffect(selectedWork, indexAttempt) {
        val work = selectedWork ?: return@LaunchedEffect
        indexResolving=true
        try{
        fun start(chapters: List<ChapterLink>,partial:Boolean=false) {
            if (readingChapter != null || chapters.isEmpty()) return
            val previous = lastChapter.getString(CatalogStore.workKey(work), null)
            val requestedNumber=targetNumber?:lastChapter.getString("number:"+CatalogStore.workKey(work),null)
            val requested = ChapterOrder.numeric(requestedNumber)
            val first = chapters.firstOrNull {
                CatalogPolicy.chapterKey(it) == previous && (targetNumber == null || ChapterOrder.numeric(it.number) == requested)
            } ?: if (requested != null) chapters.filter { ChapterOrder.numeric(it.number) == requested }.singleOrNull()
                else ChapterTimeline.merge(chapterLanguage(chapters, work, indexLanguage), indexLanguage, work.source).firstOrNull()
            // A partial newest-first HTML list must never open an arbitrary later chapter.
            if(first!=null&&(!partial||requestedNumber!=null||CatalogPolicy.chapterKey(first)==previous||
                ChapterOrder.numeric(first.number)?.let{it<=java.math.BigDecimal.ONE}==true))readChapter(first)
        }
        val cached = withContext(Dispatchers.IO) { store.chapters(work) }.filter{work.source!="MangaDex"||work.language==null||DiscoveryLanguage.base(it.language)==DiscoveryLanguage.base(work.language)}
        if(cached.isNotEmpty()&&indexAttempt==0){
            chapterResult=ChapterResult(ChapterOrder.sorted(cached),Status.OK,false)
            if (readerLanguage == null) start(cached,partial=true)
        }
        val openedAt=android.os.SystemClock.elapsedRealtime()
        val inspection = inspectEdition(work,force=indexAttempt>0){partial->
            val rows=ChapterOrder.sorted(partial.chapters+cached)
            chapterResult=partial.copy(chapters=rows)
            if (readerLanguage == null) start(rows,partial=true)
            android.util.Log.d("FreeMangaPerf","index partial "+work.source+" ms="+(android.os.SystemClock.elapsedRealtime()-openedAt)+" rows="+rows.size)
        }
        android.util.Log.d("FreeMangaPerf","index complete "+work.source+" ms="+(android.os.SystemClock.elapsedRealtime()-openedAt))
        inspectedWork=inspection.work
        if(PublishedTitle.valid(inspection.work.title)){
            correctedMetadata=(correctedMetadata+ (CatalogPolicy.canonical(work.url) to inspection.work)).entries.toList().takeLast(200).associate{it.toPair()}
        }
        val fresh = inspection.chapters
        // inspectEdition has already saved metadata and the matching index together.
        // Prefer the new index; stale cached rows are only a fallback on technical errors.
        chapterResult=when{
            fresh.chapters.isNotEmpty()->fresh.copy(chapters=ChapterOrder.sorted(
                if(fresh.complete)fresh.chapters else (fresh.chapters+cached)))
            fresh.status in setOf(Status.ERROR,Status.BLOCKED)&&cached.isNotEmpty()->ChapterResult(ChapterOrder.sorted(cached),Status.OK,false,fresh.reason)
            else->fresh
        }
        if (readerLanguage == null) start(chapterResult?.chapters.orEmpty())
        } finally {
            indexResolving = false
        }
    }

    // Load known editions immediately, then add newly discovered editions as each search finishes.
    LaunchedEffect(selectedWork, indexLanguage, readerLanguageRequest, indexAttempt) {
        val work = selectedWork ?: return@LaunchedEffect
        val target = indexLanguage
        val current = actualChapter ?: readingChapter
        readerLanguageLoading = true
        val indexes = linkedMapOf<Pair<String, String?>, ChapterResult>()
        fun editionKey(edition: Work) = CatalogStore.workKey(edition) to edition.language
        fun publish(finished: Boolean = false) {
            val rows = ChapterOrder.sorted(indexes.values.flatMap { it.chapters })
            val external = indexes.values.flatMap { it.externalChapters }.distinctBy { it.url }
            val complete = finished && indexes.values.all { it.complete }
            multilingualIndex = ChapterResult(rows, if (rows.isNotEmpty() || external.isNotEmpty()) Status.OK
                else if (complete) Status.EMPTY else Status.ERROR, complete, externalChapters = external)
        }
        fun record(edition: Work, result: ChapterResult) {
            indexes[editionKey(edition)] = result.copy(
                chapters = chapterLanguage(result.chapters, edition, target),
                externalChapters = result.externalChapters.filter { DiscoveryLanguage.base(it.language) == target },
            )
            publish()
        }

        val otherLanguages = linkedMapOf<Pair<String, String?>, Work>()
        fun editionsFor(edition: Work, code: String): List<Work> =
            DiscoveryLanguage.readerEditions(edition, code).ifEmpty {
                if (edition.source == "MangaDex" && edition.availableLanguages.isEmpty() && code == target)
                    (if (code == "pt") listOf("pt-br", "pt") else listOf(code)).map { edition.copy(language = it) }
                else emptyList()
            }.filterNot(PublishedExternalReader::excluded)

        try {
            val seed = inspectedWork?.takeIf { EditionCompatibility.sameWork(work, it) } ?: work
            val known = (listOf(work, seed) + selectedEditions + allLanguageIndex.identity.editions(work))
                .distinctBy(::editionKey)
            supervisorScope {
                val scheduled = mutableSetOf<Pair<String, String?>>()
                fun enqueue(matches: List<Work>) {
                    val editions = matches.flatMap { editionsFor(it, target) }.distinctBy(::editionKey)
                    val otherEditions = listOf("es", "en", "pt").filter { it != target }
                        .flatMap { code -> matches.flatMap { editionsFor(it, code) } }
                    otherEditions.forEach { otherLanguages.putIfAbsent(editionKey(it), it) }
                    selectedEditions = (selectedEditions + editions + otherEditions).distinctBy(::editionKey)
                    for (edition in editions) {
                        val sameListing = CatalogStore.workKey(edition) == CatalogStore.workKey(work) &&
                            (work.source != "MangaDex" || edition.language == work.language)
                        if (sameListing || !scheduled.add(editionKey(edition))) continue
                        launch {
                            val cached = withContext(Dispatchers.IO) {
                                runCatching { store.chapters(edition) }.getOrDefault(emptyList())
                            }
                            if (cached.isNotEmpty()) record(edition, ChapterResult(cached, Status.OK, false))
                            val fresh = withTimeoutOrNull(35_000) {
                                inspectEdition(edition, force = indexAttempt > 0) { partial ->
                                    record(edition, partial.copy(chapters = ChapterOrder.sorted(partial.chapters + cached)))
                                }.chapters
                            }
                            val previous = indexes[editionKey(edition)]
                            val merged = when {
                                fresh?.complete == true && fresh.status in setOf(Status.OK, Status.EMPTY) -> fresh
                                fresh != null -> fresh.copy(
                                    chapters = ChapterOrder.sorted(fresh.chapters + previous?.chapters.orEmpty()),
                                    externalChapters = (fresh.externalChapters + previous?.externalChapters.orEmpty()).distinctBy { it.url },
                                )
                                else -> previous ?: ChapterResult(emptyList(), Status.ERROR, false)
                            }
                            record(edition, merged)
                        }
                    }
                }
                enqueue(known.filter {
                    EditionCompatibility.sameWork(seed, it) || DiscoveryLanguage.samePublishedTitle(seed, it)
                })
                WrapperExtractor(discoveryLanguage = target)
                    .matchingEditions(seed, known, allSources = true, onMatches = ::enqueue)
            }
            publish(finished = true)

            // Changing languages can continue the same chapter when its volume is unambiguous.
            // A background refresh must leave the currently displayed chapter in place.
            if (readerLanguage != null && current != null && (actualChapter ?: readingChapter) == current &&
                DiscoveryLanguage.base(current.language) != target) {
                val candidates = multilingualIndex?.chapters.orEmpty() + chapterLanguage(chapterResult?.chapters.orEmpty(), work, target)
                val equivalents = candidates.filter {
                    ChapterOrder.numeric(current.number)?.let { number -> number == ChapterOrder.numeric(it.number) } == true &&
                        (current.volume.isNullOrBlank() || it.volume.isNullOrBlank() ||
                            ChapterOrder.numeric(current.volume) == ChapterOrder.numeric(it.volume))
                }
                val matches = ChapterTimeline.merge(equivalents, target, current.source)
                if (matches.size == 1) readChapter(matches.single())
            }
        } finally {
            readerLanguageLoading = false
        }

        // Refresh other translations after the active language. They stay separate and are
        // available from the index cache when the reader switches languages.
        for (edition in otherLanguages.values) {
            withTimeoutOrNull(35_000) { inspectEdition(edition, force = indexAttempt > 0) }
        }
    }

    val visibleIndex = selectedWork?.let { work ->
        remember(work, chapterResult, alternateIndex, multilingualIndex, indexLanguage, actualChapter, readingChapter) {
            val indexes = listOfNotNull(chapterResult, alternateIndex, multilingualIndex)
            val current = actualChapter ?: readingChapter
            val rows = ChapterTimeline.merge(
                chapterLanguage(chapterResult?.chapters.orEmpty(), work, indexLanguage) +
                    alternateIndex?.chapters.orEmpty() + multilingualIndex?.chapters.orEmpty(),
                indexLanguage, work.source, current?.let {
                    it.copy(language = it.language ?: DiscoveryLanguage.published(it.source, it.url, work.language))
                },
            )
            val external = indexes.flatMap { it.externalChapters }
                .filter { DiscoveryLanguage.base(it.language) == indexLanguage }.distinctBy { it.url }
            val status = when {
                rows.isNotEmpty() || external.isNotEmpty() -> Status.OK
                chapterResult?.status == Status.BLOCKED -> Status.BLOCKED
                indexes.any { it.status == Status.ERROR } -> Status.ERROR
                else -> Status.EMPTY
            }
            ChapterResult(rows, status, indexes.isNotEmpty() && indexes.all { it.complete },
                reason = chapterResult?.reason, externalChapters = external)
        }
    }
    LaunchedEffect(selectedWork, visibleIndex, indexResolving, readerLanguageLoading) {
        val work = selectedWork ?: return@LaunchedEffect
        if (readingChapter != null || indexResolving) return@LaunchedEffect
        val rows = visibleIndex?.chapters.orEmpty()
        val saved = lastChapter.getString(CatalogStore.workKey(work), null)
        val requested = ChapterOrder.numeric(targetNumber ?: lastChapter.getString("number:" + CatalogStore.workKey(work), null))
        val matching = rows.filter { ChapterOrder.numeric(it.number) == requested }
        val chapter = rows.firstOrNull { CatalogPolicy.chapterKey(it) == saved && (targetNumber == null || it in matching) }
            ?: matching.singleOrNull()?.takeIf { requested != null }
            ?: rows.firstOrNull()?.takeIf {
                !readerLanguageLoading || (requested == null && ChapterOrder.numeric(it.number)?.let { n -> n <= java.math.BigDecimal.ONE } == true)
            }
        if (chapter != null) readChapter(chapter)
    }
    LaunchedEffect(readingChapter,readerAttempt) {
        val chapter=readingChapter?:return@LaunchedEffect
        val work=selectedWork?:return@LaunchedEffect
        // MangaVault's rendered-page resolver is asynchronous; its failure must enter
        // the very same cross-source fallback as every other reader.
        val startedAt=android.os.SystemClock.elapsedRealtime()
        var result = chapterReader.loadCached(chapter, force = readerAttempt > 0)
        var resolved=chapter
        var replacementIndex:ChapterResult?=null
        if(result.chapter?.pages.isNullOrEmpty()){
            val target=DiscoveryLanguage.base(chapter.language?:DiscoveryLanguage.published(chapter.source,chapter.url,work.language)).ifBlank{readerLanguage?:language}
            val attempted=mutableSetOf<String>()
            suspend fun tryEditions(candidates:List<Work>):Boolean=supervisorScope{
                val candidatesToTry=candidates.filter{candidate->
                    candidate.source!=chapter.source&&!PublishedExternalReader.excluded(candidate)&&
                        attempted.add(CatalogStore.workKey(candidate)+"|"+candidate.language)
                }
                if(candidatesToTry.isEmpty())return@supervisorScope false
                data class Alternative(val edition:Work,val index:ChapterResult,val chapter:ChapterLink,val pages:ReaderResult)
                val results=kotlinx.coroutines.channels.Channel<Alternative?>(candidatesToTry.size)
                val jobs=candidatesToTry.map{candidate->launch{
                    val found=try{
                        // Reuse published cached chapter links before downloading a full index.
                        val cached=withContext(Dispatchers.IO){store.chapters(candidate)}
                        val cachedRows=chapterLanguage(cached,candidate,target)
                        val cachedChapter=ChapterOrder.alternative(chapter.copy(language=target),cachedRows,target)
                        val cachedResult=cachedChapter?.let{chapterReader.loadCached(it)}
                        if(cachedChapter!=null&&cachedResult!=null&&!cachedResult.chapter?.pages.isNullOrEmpty()){
                            Alternative(candidate,ChapterResult(ChapterOrder.sorted(cachedRows),Status.OK,false),cachedChapter,cachedResult)
                        }else{
                            val inspected=inspectEdition(candidate)
                            val eligible=chapterLanguage(inspected.chapters.chapters,candidate,target)
                            val equivalent=ChapterOrder.alternative(chapter.copy(language=target),eligible,target)
                            if(inspected.chapters.status==Status.BLOCKED||equivalent==null)null else{
                                val other=chapterReader.loadCached(equivalent)
                                if(other.chapter?.pages.isNullOrEmpty())null else Alternative(inspected.work,
                                    inspected.chapters.copy(chapters=ChapterOrder.sorted(eligible)),equivalent,other)
                            }
                        }
                    }catch(e:kotlinx.coroutines.CancellationException){throw e}catch(_:Exception){null}
                    results.send(found)
                }}
                try{
                    repeat(candidatesToTry.size){
                        val found=results.receive()
                        if(found!=null){
                            result=found.pages;resolved=found.chapter;replacementIndex=found.index;inspectedWork=found.edition
                            // Publish immediately, even if a cancelled network call is still unwinding.
                            actualChapter=resolved;alternateIndex=replacementIndex;readerResult=result
                            return@supervisorScope true
                        }
                    }
                    false
                }finally{jobs.forEach{it.cancel()};results.cancel()}
            }
            val seed=work
            val known=selectedEditions.filter{
                (EditionCompatibility.sameWork(seed,it)||DiscoveryLanguage.samePublishedTitle(seed,it))&&
                    DiscoveryLanguage.base(DiscoveryLanguage.published(it.source,it.url,it.language))==target
            }
            if(!tryEditions(known))tryEditions(findReaderEditions(seed,target))
        }
        actualChapter=resolved
        alternateIndex=replacementIndex
        readerResult=result
        android.util.Log.d("FreeMangaPerf","pages "+resolved.source+" ms="+(android.os.SystemClock.elapsedRealtime()-startedAt)+" count="+(result.chapter?.pages?.size?:0))
        if(!result.chapter?.pages.isNullOrEmpty()){
            lastChapter.edit().putString(CatalogStore.workKey(work),CatalogPolicy.chapterKey(resolved))
                .putString("number:"+CatalogStore.workKey(work),resolved.number).apply()
        }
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
    val pageBackdrop = if (!compatibilityMode && android.os.Build.VERSION.SDK_INT >= 31) rememberGraphicsLayer() else null
    val showSearchBar=(tab==0&&pager.settledPage in 0..1)||groupSearch
    val searchProgress by animateFloatAsState(if(search)1f else 0f,tween(280,easing=FastOutSlowInEasing),label="search blur")
    Box(Modifier.fillMaxSize()){
    Scaffold(modifier=Modifier.fillMaxSize().then(if(searchProgress>0f)Modifier.then(if (compatibilityMode) Modifier else Modifier.blur((24*searchProgress).dp)).clearAndSetSemantics{} else Modifier),containerColor=Cream,contentWindowInsets=WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal+WindowInsetsSides.Bottom),bottomBar={
        Column(Modifier.fillMaxWidth().background(Paper).navigationBarsPadding()){
            Box(Modifier.fillMaxWidth().height(3.dp).background(LocalReaderTheme.current.band(LocalThemeGradient.current)))
            Row(Modifier.fillMaxWidth().pointerInput(pager){
                var distance=0f
                detectHorizontalDragGestures(onDragStart={distance=0f},onDragEnd={
                    if(kotlin.math.abs(distance)>48.dp.toPx()){
                        val delta=if(distance<0)1 else -1
                        val current=NavigationPages.menu(pager.currentPage)
                        if(current+delta in NavigationPages.starts.indices)
                            navigate(NavigationPages.nextMenu(pager.currentPage,delta))
                    }
                }){change,amount->change.consume();distance+=amount}
            }.padding(horizontal=12.dp,vertical=8.dp),horizontalArrangement=Arrangement.SpaceEvenly){
                tabs.forEachIndexed{i,icon->Symbol(icon,tr(names[i]),tab==i){
                    search=false
                    navigate(NavigationPages.starts[i])
                }}
            }
        }
    }){insets->
        Box(Modifier.padding(insets).fillMaxSize()){
        Box(Modifier.fillMaxSize()){
            val captureBackdrop = if (pageBackdrop != null) Modifier.drawWithContent {
                pageBackdrop.record { this@drawWithContent.drawContent() }
                drawLayer(pageBackdrop)
            } else Modifier
            HorizontalPager(state=pager,modifier=Modifier.fillMaxSize().then(captureBackdrop),
                verticalAlignment=Alignment.Top,beyondViewportPageCount=1,userScrollEnabled=!search){page->
                when(page){
                    0,1->HomeCatalog(homeIndex,false,"",
                        feedLoading&&!feedCatalog.hasMoreCached,hasMore=feedBatch.hasMore||feedCatalog.hasMoreCached,
                        unavailable=feedBatch.unavailable,capped=feedBatch.capped,
                        onMore=::moreFeed,
                        onToggleSearch={search=!search},onQuery={query=it},
                        onRefresh={CatalogSyncWorker.refresh(context.applicationContext)},isSaved=::isSaved,
                        onOpen=::selectBook,onSave=::toggleWork,
                        articles=if(page==0)articles else emptyList(),onArticle={selectedArticle=it},
                        personalized=personalization,garden=garden,mixed=page==0,popularWorks=if(page==0)popularWorks.filter{ContentVisibility.allows(it,enabledContent)} else emptyList(),rankingLoading=rankingLoading,activePage=pager.settledPage==page,animateArtwork=!compatibilityMode,chapters=if(page==0)recentChapters else emptyList(),
                        onChapter={work,chapter->selectBook(work,chapter)},filterIndex=archiveIndex)
                    2->NewsScreen(tracked,recentChapters,articles,newsLoading,{newsRefresh++},
                        onArticle={selectedArticle=it},read={work,chapter->selectBook(work,chapter)})
                    6->ClubsScreen(enabledContent=enabledContent,communitySearch=communitySearch,knownWorks=searchArchive,active=pager.settledPage==6,isSaved=::isSaved,onWork={selectBook(it)},onSave=::toggleWork,onSettings={settings=true})
                    else->Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=16.dp),
                        verticalArrangement=Arrangement.spacedBy(14.dp)){
                        Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars))
                        Spacer(Modifier.height(48.dp))
                        if(page==5||page==6)Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                            if(page==5)ContentPreferenceButtons(enabledContent,::toggleContent)
                            Spacer(Modifier.weight(1f))
                            Symbol(Icons.Outlined.Settings,tr("Ajustes")){settings=true}
                        }
                        when(page){
                            3,4->{
                        val books = (if (page == 3) remote.toList() else readingStats.works).distinctBy{CatalogStore.workKey(it)+"|"+it.language}
                        if (books.isEmpty()) Text(tr(if (page == 3) "Toca el corazón de una obra para guardarla." else "Aquí aparecen las obras que vas leyendo."))
                        books.chunked(3).forEach { group ->
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)){
                                group.forEach{book->WorkCover(book,Modifier.weight(1f).aspectRatio(.70f),isSaved(book),{selectBook(book)},{toggleWork(book)},onLongPress=if(page==4){{deleteHistoryWork=book}}else null)}
                                repeat(3-group.size){Spacer(Modifier.weight(1f))}
                            }
                        }

                            }
                            5->{
                        Box(Modifier.fillMaxWidth().height(168.dp), contentAlignment = Alignment.Center) {
                            CozyArt(9, Modifier.width(210.dp).height(166.dp))
                        }
                        ReadingCalendar(readingStats)
                        ReadingBadges(readingStats)
                        GardenBadges(garden)
                        ThemePreviews(theme,gradient,onGradient,onTheme)
                    
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                }
            }
            ProgressiveTabBackdrop(pageBackdrop,Modifier.align(Alignment.TopCenter))
            AnimatedContent(targetState=tab,label="menu tabs",
                transitionSpec={
                    val direction=if(targetState>initialState)1 else -1
                    val enter=slideInHorizontally(spring(stiffness=Spring.StiffnessMediumLow,dampingRatio=Spring.DampingRatioNoBouncy)){direction*it}
                    val exit=slideOutHorizontally(spring(stiffness=Spring.StiffnessMediumLow,dampingRatio=Spring.DampingRatioNoBouncy)){-direction*it}
                    (enter togetherWith exit).using(SizeTransform(clip=true))
                },modifier=Modifier.align(Alignment.TopCenter).statusBarsPadding().fillMaxWidth()){group->
                val labels=NavigationPages.labels[group]
                val first=NavigationPages.starts[group]
                TabRow(selectedTabIndex=(pager.currentPage-first).coerceIn(0,labels.lastIndex),
                    containerColor=Color.Transparent,contentColor=Green,divider={}){
                    labels.forEachIndexed{i,label->
                        Tab(selected=pager.currentPage==first+i,onClick={navigate(first+i)},
                            text={Text(tr(label),maxLines=1)})
                    }
                }
            }
        }
        AnimatedVisibility(visible=showSearchBar,modifier=Modifier.align(Alignment.BottomCenter),
            enter=slideInVertically(spring(stiffness=Spring.StiffnessMediumLow)){it}+fadeIn(),
            exit=slideOutVertically(spring(stiffness=Spring.StiffnessMediumLow)){it}+fadeOut()){
            BottomSearchBar(backdrop=pageBackdrop,placeholder=if(groupSearch)"Buscar grupos y publicaciones" else "Buscar por título",
                onOpen={query="";visualMatches=emptyList();searchMessage=null;search=true})
        }
        }
    }
    if(search||searchProgress>0f){
        SearchOverlay(
            progress=searchProgress,active=search,query=query,
            onQuery={query=it;visualMatches=emptyList();searchMessage=null},
            index=searchIndex,archive=archiveIndex,history=searchHistory,visualMatches=visualMatches.filter{ContentVisibility.allows(it,enabledContent)},
            busy=searchBusy,remoteLoading=if(groupSearch)communitySearch.loading else searchingSources,hasMore=if(groupSearch)communitySearch.hasMore else searchBatch.hasMore,
            message=searchMessage,onMore={if(groupSearch)communitySearch.requestMore() else moreSearch()},
            onBusy={searchBusy=it},onMessage={searchMessage=it},
            onVisual={text,matches->query=text;visualMatches=matches},
            onClose={search=false;query="";visualMatches=emptyList();searchMessage=null},
            onOpen={work->searchHistory.record(query);search=false;query="";visualMatches=emptyList();selectBook(work)},
            isSaved=::isSaved,onSave=::toggleWork,community=if(groupSearch)communitySearch else null)
    }
    }
    GardenCelebration(garden,enabled=gardenReady&&pager.settledPage==0&&selectedWork==null&&localPages.isEmpty()&&!search)
    selectedArticle?.let{article->ArticleDialog(article){selectedArticle=null}}
    if (localPages.isNotEmpty()) LocalComicReader(localPages,
        onPageRead = { page, total ->
            val localKey = "local:" + localPages.joinToString("|").hashCode()
            scope.launch {
                if (withContext(Dispatchers.IO) { readingLog.record(null, localKey, page, total) }) readingRevision++
            }
        }, onClose = { localPages = emptyList() })
    selectedWork?.let { work ->
        val chapter = readingChapter
        val book = readerResult?.chapter
        val candidates = selectedEditions.map{ReaderEdition(it,it.source+(it.language?.let{lang->" · $lang"}?:""))}
        val imageUris = remember(book) { book?.pages.orEmpty().map(Uri::parse) }
        val indexFallback=work.source=="MangaVault"&&chapter==null&&!indexResolving&&!readerLanguageLoading&&ReaderFallbackPolicy.needsIndex(visibleIndex)
        LocalComicReader(imageUris, book?.credit.orEmpty(), (actualChapter?:chapter)?.let(CatalogPolicy::chapterKey), book?.referer,
            title = (inspectedWork?:work).title, chapter = actualChapter?:chapter, chapters = visibleIndex?.chapters.orEmpty(), editions = candidates,
            selectedReaderLanguage=indexLanguage,
            languageSearching=readerLanguageLoading,languageSearchIncomplete=visibleIndex?.complete==false,onReaderLanguage={target->readerLanguage=target;readerLanguageRequest++},
            work=inspectedWork?:work,onSource=::open,
            externalChapters=visibleIndex?.externalChapters.orEmpty(),onExternalChapter=::openExternal,
            indexNotice=chapterResult?.reason?.takeIf {
                it.startsWith("Incomplete published index:") && visibleIndex?.chapters.orEmpty().size <= chapterResult?.chapters.orEmpty().size
            },
            onRefreshIndex={ indexAttempt++ },
            loading = (chapter == null && (chapterResult == null||indexResolving||readerLanguageLoading)) || (chapter != null && readerResult == null),
            error = when {
                imageUris.isNotEmpty() -> null
                readerResult!=null -> readerResult?.reason?:tr("No hay páginas disponibles")
                chapter == null && chapterResult != null -> if(visibleIndex?.externalChapters?.isNotEmpty()==true)tr("Capítulos disponibles en un lector oficial") else work.source+" · "+tr("No se encontraron capítulos accesibles.")+
                    (chapterResult?.reason?.let{"\n"+it}?:"")
                else -> null
            },
            onOpenPublishedReader = when{
                indexFallback -> { { vaultIndexDialog=inspectedWork?:work } }
                chapter!=null&&ReaderFallbackPolicy.needsPages(readerResult)&&
                    chapter.source in setOf("MangaVault","Manga Oni","KuManga")&&Sources.match(chapter.url)?.name==chapter.source ->
                    { { publisherReader=PublishedExternalChapter(chapter.title,chapter.number,chapter.language,chapter.url,chapter.id,chapter.volume) } }
                chapter==null&&visibleIndex?.chapters.isNullOrEmpty() ->
                    visibleIndex?.externalChapters?.firstOrNull()?.let{published->{openExternal(published)}}
                else -> null
            },
            onChapter = ::readChapter, onEdition = { next -> selectBook(next, number = chapter?.number) },
            onRetry = { if (chapter == null) { chapterResult = null; indexAttempt++ } else { readerResult = null; readerAttempt++ } },
            onReadStarted = {
                scope.launch {
                    val metadata=inspectedWork?.takeIf{it.source==work.source&&CatalogPolicy.canonical(it.url)==CatalogPolicy.canonical(work.url)}?.let{CatalogPolicy.mergeMetadata(work,it)}?:work
                    withContext(Dispatchers.IO) { readingLog.started(metadata) }
                    readingRevision++
                }
            },
            onPageRead = { page, total ->
                val pageChapter=actualChapter?:chapter
                if (pageChapter != null) scope.launch {
                    val metadata=inspectedWork?.takeIf{it.source==work.source&&CatalogPolicy.canonical(it.url)==CatalogPolicy.canonical(work.url)}?.let{CatalogPolicy.mergeMetadata(work,it)}?:work
                    val changed = withContext(Dispatchers.IO) { readingLog.record(metadata, CatalogPolicy.chapterKey(pageChapter), page, total) }
                    if (changed) readingRevision++
                }
            }, onClose = { selectedWork = null; readingChapter = null; readerResult = null;readerLanguage=null })
    }
    publisherReader?.let{published->OfficialCommunityDialog(published.url,publishedReader=true){publisherReader=null}}
    vaultIndexDialog?.takeIf{series->
        selectedWork?.url==series.url&&readingChapter==null&&ReaderFallbackPolicy.needsIndex(
            visibleIndex)
    }?.let{series->
        MangaVaultIndexDialog(series,onClose={vaultIndexDialog=null},onImport={visible->
            val current=chapterResult
            val merged=ChapterOrder.sorted(current?.chapters.orEmpty()+visible)
            val expected=current?.reason?.substringAfterLast(" / ")?.toIntOrNull()
            val complete=expected!=null&&merged.size==expected&&merged.mapNotNull{ChapterOrder.numeric(it.number)}.distinct().size==expected
            val updated=ChapterResult(merged,Status.OK,complete,
                if(complete)null else "Incomplete published index: "+merged.size+" / "+(expected?.toString()?:"?"))
            if(selectedWork?.url==series.url&&selectedWork?.source==series.source){
                chapterResult=updated
                editionIndices[CatalogPolicy.canonical(series.url)]=WorkInspection(series,updated)
                scope.launch{withContext(Dispatchers.IO){store.saveInspection(series,WorkInspection(series,updated))}}
                if(readingChapter==null)ChapterOrder.sorted(merged).firstOrNull()?.let(::readChapter)
            }
            vaultIndexDialog=null
        })
    }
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
@OptIn(ExperimentalFoundationApi::class)
@Composable internal fun WorkCover(w:Work,modifier:Modifier,saved:Boolean,onOpen:()->Unit,onSave:()->Unit,showSave:Boolean=true,onLongPress:(()->Unit)?=null){
    // No per-work detail request on browsing. Only published cover URLs are displayed.
    val cover=coverModel(w,w.cover)
    var failed by remember(cover){mutableStateOf(false)}
    Box(modifier.shadow(3.dp,RoundedCornerShape(13.dp)).border(2.dp,Paper,RoundedCornerShape(13.dp)).clip(RoundedCornerShape(13.dp)).background(Sage).then(if(onLongPress!=null)Modifier.combinedClickable(onClick=onOpen,onLongClick=onLongPress)else Modifier.clickable(onClick=onOpen)).semantics{contentDescription=w.title}){
        if(cover!=null&&!failed){
            AsyncImage(cover,w.title,Modifier.fillMaxSize(),contentScale=ContentScale.Crop,onError={failed=true})
        }else{
            Icon(Icons.Outlined.MenuBook,null,modifier=Modifier.align(Alignment.Center).size(32.dp),tint=Green)
        }
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent,Color(0xCC263D2F)))).padding(start=6.dp,end=if(showSave)35.dp else 6.dp,top=18.dp,bottom=7.dp)){
            Text(w.title,color=Color.White,style=MaterialTheme.typography.labelSmall,maxLines=2)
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
        bundledCover(work) ?: coverUrl?.let { url ->
            coil.request.ImageRequest.Builder(context).data(url).apply {
                Sources.match(work.url)?.let { setHeader("Referer", it.root) }
            }.build()
        }
    }
}

/** Sample the actual moving page, then fade the blurred pixels into the sharp page.
 * No opaque tab surface or rectangular bottom edge. */
@Composable private fun ProgressiveTabBackdrop(backdrop:GraphicsLayer?,modifier:Modifier=Modifier){
    val theme=LocalReaderTheme.current
    val statusHeight=WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Box(modifier.fillMaxWidth().height(84.dp+statusHeight).graphicsLayer{
        compositingStrategy=CompositingStrategy.Offscreen
    }.drawWithContent{
        drawContent()
        drawRect(Brush.verticalGradient(0f to Color.White,.48f to Color.White,
            .76f to Color.White.copy(alpha=.40f),1f to Color.Transparent),blendMode=BlendMode.DstIn)
    }){
        if(backdrop != null){
            Canvas(Modifier.matchParentSize().blur(20.dp)){drawLayer(backdrop)}
            Box(Modifier.matchParentSize().background(theme.background.copy(alpha=.20f)))
        }else{
            // Older Android versions lack the platform backdrop blur; only a soft fade.
            Box(Modifier.matchParentSize().background(theme.background.copy(alpha=.74f)))
        }
    }
}

@Composable private fun HomeCatalog(
    index: CatalogLocalIndex, search: Boolean, query: String, refreshing: Boolean,
    hasMore:Boolean,unavailable:Int,capped:Boolean,onMore:()->Unit,
    onToggleSearch: () -> Unit, onQuery: (String) -> Unit, onRefresh: () -> Unit,
    isSaved: (Work) -> Boolean, onOpen: (Work) -> Unit, onSave: (Work) -> Unit,
    articles:List<Article> = emptyList(),onArticle:(Article)->Unit = {},
    personalized:PersonalizedCatalog=PersonalizedCatalog(emptyMap()),
    garden:GardenProgress=GardenProgress.from(0.0),
    mixed:Boolean=false,popularWorks:List<Work> = emptyList(),rankingLoading:Boolean=false,activePage:Boolean=true,animateArtwork:Boolean=true,chapters:List<Pair<Work,ChapterLink>> = emptyList(),
    onChapter:(Work,ChapterLink)->Unit = {_,_->},filterIndex:CatalogLocalIndex=index
) {
    var expanded by rememberSaveable { mutableStateOf<String?>(null) }
    val language=LocalAppLanguage.current
    val works=index.works
    val requested=if(search)query else ""
    val matches by produceState(emptyList<Work>(),index,requested){
        value=if(requested.isBlank())emptyList() else withContext(Dispatchers.Default){index.findTitles(requested)}
    }
    var genreFilter by rememberSaveable{mutableStateOf("")}
    var tagFilter by rememberSaveable{mutableStateOf("")}
    val baseShelves=if(!search&&personalized.shelves.isNotEmpty())personalized.shelves else index.shelves
    val shelves=remember(baseShelves,filterIndex,mixed,genreFilter,tagFilter){
        if(mixed||(genreFilter.isBlank()&&tagFilter.isBlank()))baseShelves else filterIndex.shelves.mapValues{(_,rows)->
            rows.filter{w->val keys=GenreTags.keys(w.genres)
                (genreFilter.isBlank()||genreFilter in keys)&&(tagFilter.isBlank()||tagFilter in keys)}
        }.filterValues{it.isNotEmpty()}
    }
    val filterKeys=remember(index,filterIndex){(index.shelves.keys+filterIndex.shelves.keys).filterNot{it.startsWith("@")}.sorted()}
    val allLabel=tr("Todas las obras")
    val unknownLabel=tr("Sin género registrado")
    val resultsLabel=tr("Resultados")
    fun label(key:String)=when(key){"@all"->allLabel;"@unknown"->unknownLabel;else->GenreTags.label(key,language)}
    val shelfScroll=rememberLazyListState()
    val gridScroll=rememberLazyGridState()
    val density=LocalDensity.current
    val maximumPull=with(density){160.dp.toPx()}
    var gardenPull by remember{mutableFloatStateOf(0f)}
    val gardenScroll=remember(shelfScroll,maximumPull,mixed){object:NestedScrollConnection{
        override fun onPreScroll(available:Offset,source:NestedScrollSource):Offset{
            if(!mixed||source!=NestedScrollSource.UserInput||available.y>=0f||gardenPull<=0f)return Offset.Zero
            val used=available.y.coerceAtLeast(-gardenPull)
            gardenPull+=used
            return Offset(0f,used)
        }
        override fun onPostScroll(consumed:Offset,available:Offset,source:NestedScrollSource):Offset{
            if(!mixed||source!=NestedScrollSource.UserInput||available.y<=0f||shelfScroll.canScrollBackward)return Offset.Zero
            val used=available.y.coerceAtMost(maximumPull-gardenPull).coerceAtLeast(0f)
            gardenPull+=used
            return Offset(0f,used)
        }
    }}
    val gardenExtra=with(density){gardenPull.toDp()}
    val gardenVisible by remember(shelfScroll){derivedStateOf{shelfScroll.firstVisibleItemIndex==0}}
    // Own the featured data and pager state at screen scope, not inside the
    // recyclable LazyColumn item. Scrolling away must not reset the hero's height.
    val ranked=remember(index,popularWorks,language,mixed){
        if(!mixed)emptyList() else {
            val available=popularWorks.ifEmpty{DiscoveryRanking.featuredForLanguage(works,emptyList(),language)
                .ifEmpty{DiscoveryRanking.featuredFallback(works,language,emptyList(),20)}}
                .mapNotNull{DiscoveryLanguage.discoveryProject(it,language)}
            WorkIdentity(available,language).works.take(20)
        }
    }
    var popularPage by rememberSaveable { mutableIntStateOf(0) }
    val pageCount = ranked.size
    val popularPager = key(pageCount) {
        // A provider from the previous layout can still be reading page keys
        // when an incoming catalog changes the carousel's length.
        val state = rememberPagerState(initialPage = popularPage.coerceIn(0, (pageCount - 1).coerceAtLeast(0))) { pageCount }
        LaunchedEffect(state) {
            if (pageCount > 0) snapshotFlow { state.currentPage }.collect { popularPage = it }
        }
        state
    }
    val coverContext=LocalContext.current
    // Warm the same Coil cache used by WorkCover at the carousel's maximum
    // display size. Limit prefetch to the featured row, never the entire feed.
    val coverWidth=with(density){174.dp.roundToPx()}
    val coverHeight=with(density){205.dp.roundToPx()}
    DisposableEffect(coverContext,ranked,coverWidth,coverHeight,mixed,activePage){
        val requests=if(mixed&&activePage)ranked.take(3).mapNotNull{w->
            val data=bundledCover(w)?:w.cover?:return@mapNotNull null
            val request=coil.request.ImageRequest.Builder(coverContext)
                .data(data).size(coverWidth,coverHeight).scale(coil.size.Scale.FILL)
                .apply{Sources.match(w.url)?.let{setHeader("Referer",it.root)}}
                .build()
            coverContext.imageLoader.enqueue(request)
        }else emptyList()
        onDispose{requests.forEach{it.dispose()}}
    }
    val latestMore by rememberUpdatedState(onMore)
    // A scroll position change, not a recomposition or a size change, triggers the prefetch.
    LaunchedEffect(activePage,requested,expanded){
        if(!activePage)return@LaunchedEffect
        if(expanded!=null){
            snapshotFlow{gridScroll.firstVisibleItemIndex to gridScroll.firstVisibleItemScrollOffset}
                .distinctUntilChanged().collect{(i,offset)->
                    val info=gridScroll.layoutInfo
                    if((i>0||offset>0)&&info.visibleItemsInfo.lastOrNull()?.index?.let{it>=info.totalItemsCount-6}==true)latestMore()
                }
        }else if(requested.isNotBlank()){
            snapshotFlow{shelfScroll.firstVisibleItemIndex to shelfScroll.firstVisibleItemScrollOffset}
                .distinctUntilChanged().collect{(i,offset)->
                    val info=shelfScroll.layoutInfo
                    if((i>0||offset>0)&&info.visibleItemsInfo.lastOrNull()?.index?.let{it>=info.totalItemsCount-3}==true)latestMore()
                }
        }
    }
    BackHandler(activePage&&expanded!=null){expanded=null}
    LaunchedEffect(requested){if(requested.isNotBlank())expanded=null}
    val selected=expanded
    if(selected!=null){
        Column(Modifier.fillMaxSize().padding(top=48.dp).padding(horizontal=16.dp)){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Symbol(Icons.Outlined.ArrowBack,tr("Volver")){expanded=null}
                Text(label(selected),style=MaterialTheme.typography.titleLarge,modifier=Modifier.weight(1f))
                Text((shelves[selected]?.size?:0).toString(),style=MaterialTheme.typography.labelMedium)
            }
            LazyVerticalGrid(columns=GridCells.Adaptive(108.dp),state=gridScroll,modifier=Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement=Arrangement.spacedBy(9.dp),verticalArrangement=Arrangement.spacedBy(12.dp),
                contentPadding=PaddingValues(top=8.dp,bottom=84.dp)){
                gridItems(shelves[selected].orEmpty(),key=CatalogStore::workKey){w->
                    WorkCover(w,Modifier.fillMaxWidth().aspectRatio(.70f),isSaved(w),{onOpen(w)},{onSave(w)})
                }
                if(hasMore)item(span={androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan)}){
                    MoreCatalogButton(refreshing,onMore)
                }
            }
        }
    }else{
        LazyColumn(Modifier.fillMaxSize().then(if(mixed)Modifier.nestedScroll(gardenScroll) else Modifier),
            state=shelfScroll,contentPadding=PaddingValues(top=if(mixed)0.dp else 52.dp+WindowInsets.statusBars.asPaddingValues().calculateTopPadding(),bottom=84.dp),
            verticalArrangement=Arrangement.spacedBy(14.dp)){
            if(!mixed&&!search)item("genre-tag-filters"){
                Column(Modifier.fillMaxWidth().padding(horizontal=16.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                    listOf(true,false).forEach{broad->
                        val selectedKey=if(broad)genreFilter else tagFilter
                        LazyRow(horizontalArrangement=Arrangement.spacedBy(7.dp)){
                            item{FilterChip(selectedKey.isBlank(),{if(broad)genreFilter="" else tagFilter=""},label={Text(tr(if(broad)"Géneros" else "Etiquetas"))})}
                            items(filterKeys.filter{GenreTags.isBroad(it)==broad},key={it}){key->
                                FilterChip(selectedKey==key,{if(broad)genreFilter=if(selectedKey==key)"" else key else tagFilter=if(selectedKey==key)"" else key},label={Text(GenreTags.label(key,language))})
                            }
                        }
                    }
                }
            }
            if(search)item("search"){
                AnimatedVisibility(search,enter=expandVertically()+fadeIn(),exit=shrinkVertically()+fadeOut()){
                    OutlinedTextField(query,onQuery,modifier=Modifier.fillMaxWidth(),singleLine=true,shape=Round,
                        placeholder={Text(tr("Buscar por título"))})
                }
            }
            if(requested.isNotBlank()){
                item("results"){Text("$resultsLabel · ${matches.size}"+if(hasMore)"+" else "",style=MaterialTheme.typography.titleSmall)}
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
                if(mixed)item("featured"){FeedFeatured(ranked,popularPager,garden,isSaved,onOpen,onSave,gardenExtra,animateArtwork&&activePage&&gardenVisible,rankingLoading)}
                if(mixed&&chapters.isNotEmpty())item("recent-chapters"){
                    Column(Modifier.padding(horizontal=16.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                        Text(tr("Capítulos de tu biblioteca"),style=MaterialTheme.typography.titleSmall)
                        LibraryChapterShelf(chapters,onChapter)
                    }
                }
                // Alternate complete genre shelves with illustrated news cards.
                if(!mixed&&shelves.isEmpty())item("filter-empty"){
                    Text(tr("Sin obras disponibles en esta sección"),Modifier.padding(horizontal=16.dp))
                    if(hasMore)MoreCatalogButton(refreshing,onMore)
                }
                val rows=shelves.entries.toList()
                val headlines=if(mixed)articles.take(12) else emptyList()
                val count=maxOf(rows.size,headlines.size)
                for(i in 0 until count){
                    if(i<rows.size)item("shelf:"+rows[i].key){
                        val row=rows[i]
                    Column(Modifier.padding(horizontal=16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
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
                    if(i<headlines.size)item("news:"+headlines[i].url){
                        val article=headlines[i];Box(Modifier.padding(horizontal=16.dp)){NewsArticleCard(article){onArticle(article)}}
                    }
                }
            }
            if(!refreshing)item("refresh"){TextButton(onClick=onRefresh){Text(tr("Actualizar catálogo"))}}
        }
    }
}

@Composable private fun FeedFeatured(ranked:List<Work>,popularPager:PagerState,garden:GardenProgress,
    isSaved:(Work)->Boolean,onOpen:(Work)->Unit,onSave:(Work)->Unit,
    extra:androidx.compose.ui.unit.Dp=0.dp,animateTree:Boolean=true,rankingLoading:Boolean=false){
                Column{
                    Box(Modifier.fillMaxWidth().height((if(ranked.isNotEmpty())430.dp else 300.dp)+extra)){
                        GardenHero(garden,Modifier.fillMaxWidth().height(300.dp+extra).align(Alignment.TopCenter),animateTree)
                        if(ranked.isNotEmpty())Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()){
                            key(ranked.size) { PopularCoverFlow(ranked,popularPager,isSaved,onOpen,onSave) }
                        }
                    }
                    if(ranked.isEmpty()){
                        if(rankingLoading)LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal=16.dp))
                        else Text(tr("No hay rankings disponibles todavía."),modifier=Modifier.padding(horizontal=16.dp),style=MaterialTheme.typography.bodySmall)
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
@Composable private fun PopularCoverFlow(works:List<Work>,state:PagerState,isSaved:(Work)->Boolean,onOpen:(Work)->Unit,onSave:(Work)->Unit){
    BoxWithConstraints(Modifier.fillMaxWidth().height(230.dp)){
        val cardWidth=(maxWidth*.48f).coerceIn(110.dp,174.dp)
        val side=((maxWidth-cardWidth)/2).coerceAtLeast(0.dp)
        HorizontalPager(state=state,pageSize=PageSize.Fixed(cardWidth),contentPadding=PaddingValues(horizontal=side),
            pageSpacing=(-18).dp,beyondViewportPageCount=2,verticalAlignment=Alignment.CenterVertically,
            modifier=Modifier.fillMaxSize(),key={page->works.getOrNull(page)?.let(CatalogStore::workKey) ?: "pending-cover:$page"}){page->
            val w=works.getOrNull(page) ?: return@HorizontalPager
            val offset=(page-state.currentPage)-state.currentPageOffsetFraction
            val distance=kotlin.math.abs(offset).coerceIn(0f,1f)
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

@Composable private fun ContentPreferenceButtons(enabled:Set<String>,onToggle:(String)->Unit){
    Row(horizontalArrangement=Arrangement.spacedBy(5.dp),verticalAlignment=Alignment.CenterVertically){
        listOf("boys love" to "👨‍❤️‍👨","girls love" to "👩‍❤️‍👩","adult" to "🔞","gore" to "🩸").forEach{(category,emoji)->
            val checked=category in enabled
            val label=GenreTags.label(category,LocalAppLanguage.current)
            IconToggleButton(checked=checked,onCheckedChange={onToggle(category)},
                modifier=Modifier.size(46.dp).semantics{contentDescription=label},
                colors=IconButtonDefaults.iconToggleButtonColors(
                    containerColor=Color.Transparent,checkedContainerColor=Green.copy(alpha=.20f))){
                Text(emoji,style=MaterialTheme.typography.titleLarge,modifier=Modifier.alpha(if(checked)1f else .35f))
            }
        }
    }
}

/** Use the same Compose scroll state and physics as a finger swipe. The stock
 * pager can pre-jump for distant targets, so traverse that distance continuously
 * in one scroll mutation instead of teleporting or chaining multiple swipes. */
private suspend fun PagerState.scrollToMenuSmoothly(target:Int){
    if(kotlin.math.abs(target-currentPage)<=1||layoutInfo.pageSize<=0){
        animateScrollToPage(target,animationSpec=spring(dampingRatio=Spring.DampingRatioNoBouncy,
            stiffness=Spring.StiffnessMediumLow))
        return
    }
    scroll{
        val pageStep=(layoutInfo.pageSize+layoutInfo.pageSpacing).toFloat()
        val distance=(target-currentPage-currentPageOffsetFraction)*pageStep
        var previous=0f
        animate(initialValue=0f,targetValue=distance,
            animationSpec=spring(dampingRatio=Spring.DampingRatioNoBouncy,stiffness=Spring.StiffnessMediumLow)){value,_->
            scrollBy(value-previous)
            previous=value
        }
        // Correct subpixel rounding without a visible jump or a new animation.
        val remaining=(target-currentPage-currentPageOffsetFraction)*pageStep
        if(kotlin.math.abs(remaining)>.01f)scrollBy(remaining)
    }
}
