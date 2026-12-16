package com.osorio.freemanga

import android.content.Intent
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
import kotlinx.coroutines.Dispatchers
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
                // A menu tap selects the destination, not a series of simulated swipes.
                // Manual dragging still uses HorizontalPager's normal interactive animation.
                pager.scrollToPage(target)
            }finally{if(navigationDestination==target)navigationDestination=null}
        }
    }
    var search by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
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
        if (host == null || (host != "animenewsnetwork.com" && Sources.match(url) == null)) return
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
    var searchArchive by remember{mutableStateOf<List<Work>>(emptyList())}
    var popularWorks by remember{mutableStateOf<List<Work>>(emptyList())}
    var correctedMetadata by remember{mutableStateOf<Map<String,Work>>(emptyMap())}
    fun applyCorrections(works:List<Work>)=works.map{w->correctedMetadata[CatalogPolicy.canonical(w.url)]?:w}
    var selectedWork by remember { mutableStateOf<Work?>(null) }
    val catalogRevision by CatalogSyncWorker.revision.collectAsState()
    val liveScope=rememberCoroutineScope()
    val feedSession=remember(catalogRevision){LiveCatalogSession(Sources.preferred,null,wrapper::discoveryPage)}
    var feedBatch by remember(feedSession){mutableStateOf(LiveCatalogSession.Batch(emptyList(),true,0,false))}
    var feedLoading by remember(feedSession){mutableStateOf(false)}
    val homeIndex by produceState(CatalogLocalIndex(StarterCatalog.works,language),feedSeed,feedBatch.works,language,correctedMetadata){
        value=withContext(Dispatchers.Default){CatalogLocalIndex(applyCorrections(feedSeed+feedBatch.works),language)}
    }
    val requested=if(search)query.trim() else ""
    val searchSession=remember(requested){LiveCatalogSession(Sources.preferred,requested,wrapper::discoveryPage)}
    var searchBatch by remember(searchSession){mutableStateOf(LiveCatalogSession.Batch(emptyList(),true,0,false))}
    var searchingSources by remember(searchSession){mutableStateOf(false)}
    val archiveIndex by produceState(homeIndex,feedSeed,feedBatch.works,searchArchive,language,correctedMetadata){
        val input=applyCorrections(feedSeed+feedBatch.works+searchArchive)
        value=withContext(Dispatchers.Default){CatalogLocalIndex(input,language)}
    }
    val searchIndex by produceState(archiveIndex,archiveIndex,searchBatch.works,language,requested){
        value=if(requested.isBlank())homeIndex else withContext(Dispatchers.Default){
            val local=archiveIndex.findTitles(requested).flatMap{archiveIndex.identity.editions(it)}
            CatalogLocalIndex(local+searchBatch.works,language)
        }
    }
    fun isSaved(w:Work)=remote.any{homeIndex.identity.same(it,w)||searchIndex.identity.same(it,w)}
    fun toggleWork(w:Work){
        if(isSaved(w))remote.removeAll{homeIndex.identity.same(it,w)||searchIndex.identity.same(it,w)} else remote.add(w)
        persistRemote()
    }
    LaunchedEffect(catalogRevision,language){
        feedSeed=withContext(Dispatchers.IO){
            CatalogCloud(context.applicationContext,store).seedBundled()
            StarterCatalog.combine(store.feedWorks())
        }
        searchArchive=withContext(Dispatchers.IO){store.searchWorks()}
    }
    LaunchedEffect(catalogRevision){
        val ranked=wrapper.publicRankings()
        if(ranked.isNotEmpty())popularWorks=ranked
    }
    fun moreFeed(){
        if(feedLoading||!feedBatch.hasMore)return
        feedLoading=true
        liveScope.launch{
            try{
                feedBatch=feedSession.next{feedBatch=it}
                val batch=feedBatch.works
                withContext(Dispatchers.IO){batch.groupBy{it.source}.forEach{(name,rows)->
                    Sources.all.firstOrNull{it.name==name}?.let{store.save(CatalogResult(it,rows,Status.OK))}
                }}
                searchArchive=withContext(Dispatchers.IO){store.searchWorks()}
            }finally{feedLoading=false}
        }
    }
    // Requests are tied to the query/session. Changing the text cancels the old effect.
    var searchRequest by remember(searchSession){mutableIntStateOf(0)}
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
            val found=searchBatch.works
            if(found.isNotEmpty()){
                withContext(Dispatchers.IO){found.groupBy{it.source}.forEach{(name,rows)->
                    Sources.all.firstOrNull{it.name==name}?.let{store.save(CatalogResult(it,rows,Status.OK))}
                }}
                searchArchive=withContext(Dispatchers.IO){store.searchWorks()}
            }
        }finally{searchingSources=false}
    }
    val scope = rememberCoroutineScope()
    val readingLog = remember { ReadingLog(context.applicationContext) }
    var readingStats by remember { mutableStateOf(ReadingStats()) }
    var readingRevision by remember { mutableIntStateOf(0) }
    LaunchedEffect(readingRevision) { readingStats = withContext(Dispatchers.IO) { readingLog.stats() } }
    // Rebuild once when the catalog or actual reading history changes, off the UI thread.
    val personalization by produceState(PersonalizedCatalog(homeIndex.shelves),homeIndex,archiveIndex,readingStats.activity,selectedWork==null){
        if(selectedWork==null)value=withContext(Dispatchers.Default){
            PersonalizedCatalog.build(homeIndex,archiveIndex,readingStats.activity)
        }
    }
    val tracked = remember(remote.toList(), readingStats.works) { CatalogPolicy.unique(remote.toList() + readingStats.works) }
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
    var chapterResult by remember { mutableStateOf<ChapterResult?>(null) }
    var inspectedWork by remember { mutableStateOf<Work?>(null) }
    var alternateIndex by remember { mutableStateOf<ChapterResult?>(null) }
    var vaultIndexDialog by remember { mutableStateOf<Work?>(null) }
    val editionIndices=remember{mutableMapOf<String,WorkInspection>()}
    suspend fun inspectEdition(edition:Work,force:Boolean=false):WorkInspection{
        val key=CatalogPolicy.canonical(edition.url)
        if(!force)editionIndices[key]?.let{return it}
        val result=try{wrapper.inspect(edition)}catch(e:kotlinx.coroutines.CancellationException){throw e}
            catch(_:Exception){WorkInspection(edition,ChapterResult(emptyList(),Status.ERROR,false,"Index unavailable"))}
        if(result.chapters.status==Status.OK)editionIndices[key]=result
        withContext(Dispatchers.IO){store.saveInspection(edition,result)}
        return result
    }
    var actualChapter by remember { mutableStateOf<ChapterLink?>(null) }
    var selectedEditions by remember { mutableStateOf<List<Work>>(emptyList()) }
    var readingChapter by remember { mutableStateOf<ChapterLink?>(null) }
    var readerResult by remember { mutableStateOf<ReaderResult?>(null) }
    var targetNumber by remember { mutableStateOf<String?>(null) }
    var indexAttempt by remember { mutableIntStateOf(0) }
    var readerAttempt by remember { mutableIntStateOf(0) }
    val chapterReader = remember { ChapterReader() }
    val lastChapter = remember { context.getSharedPreferences("last-chapter", 0) }
    fun selectBook(work: Work, chapter: ChapterLink? = null, number: String? = null) {
        if (selectedWork == work && chapter == null) return
        targetNumber = number
        vaultIndexDialog=null
        editionIndices.clear()
        inspectedWork=null
        alternateIndex=null
        actualChapter=null
        selectedEditions=CatalogPolicy.unique(listOf(work)+homeIndex.identity.editions(work)+searchIndex.identity.editions(work))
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
    LaunchedEffect(selectedWork, indexAttempt) {
        val work = selectedWork ?: return@LaunchedEffect
        fun start(chapters: List<ChapterLink>) {
            if (readingChapter != null || chapters.isEmpty()) return
            val previous = lastChapter.getString(CatalogStore.workKey(work), null)
            val first = chapters.firstOrNull { targetNumber != null && it.number == targetNumber }
                ?: chapters.firstOrNull { CatalogPolicy.chapterKey(it) == previous }
                ?: chapters.minByOrNull { it.number?.toBigDecimalOrNull() ?: java.math.BigDecimal("999999") }
            if (first != null) readChapter(first)
        }
        val cached = withContext(Dispatchers.IO) { store.chapters(work) }
        val inspection = inspectEdition(work,force=indexAttempt>0)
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
            fresh.status==Status.ERROR&&cached.isNotEmpty()->ChapterResult(ChapterOrder.sorted(cached),Status.OK,false,fresh.reason)
            else->fresh
        }
        start(chapterResult?.chapters.orEmpty())
        if(work.source=="MangaVault" && fresh.reason.orEmpty().startsWith("Incomplete published index:") && !fresh.complete){
            vaultIndexDialog=inspection.work
        }
        // An empty index can offer known matching editions without guessing chapter URLs.
        if(readingChapter==null&&fresh.status!=Status.BLOCKED&&chapterResult?.chapters.isNullOrEmpty()){
            for(edition in selectedEditions.filter{it.source!=work.source}.take(5)){
                val alternate=inspectEdition(edition)
                if(!EditionCompatibility.sameWork(inspection.work,alternate.work))continue
                if(alternate.chapters.status==Status.BLOCKED||alternate.chapters.chapters.isEmpty())continue
                val eligible=alternate.chapters.chapters.filter{row->
                    val lang=work.language
                    lang==null||row.language==lang
                }
                if(eligible.isEmpty())continue
                val candidate=if(targetNumber!=null)eligible.firstOrNull{ChapterOrder.numeric(it.number)==ChapterOrder.numeric(targetNumber)}
                    else ChapterOrder.sorted(eligible).firstOrNull()
                if(candidate!=null){
                    chapterResult=alternate.chapters.copy(chapters=ChapterOrder.sorted(eligible))
                    readChapter(candidate)
                    break
                }
            }
        }
    }
    LaunchedEffect(readingChapter, readerAttempt) {
        val chapter = readingChapter ?: return@LaunchedEffect
        val work = selectedWork ?: return@LaunchedEffect
        if (isMangaVaultChapter(chapter)) return@LaunchedEffect
        var result=chapterReader.loadCached(chapter,force=readerAttempt>0)
        var resolved=chapter
        var replacementIndex:ChapterResult?=null
        // Do not route around explicit access restrictions. On technical errors only,
        // check independently accessible editions of the same work/chapter/language.
        if(result.chapter==null&&result.status!=Status.BLOCKED){
            for(candidate in selectedEditions.filter{it.source!=chapter.source}.take(5)){
                val inspected=inspectEdition(candidate)
                if(!EditionCompatibility.sameWork(inspectedWork?:work,inspected.work)||inspected.chapters.status==Status.BLOCKED)continue
                val equivalent=inspected.chapters.chapters.firstOrNull{ChapterOrder.sameChapter(chapter,it)}?:continue
                val other=chapterReader.loadCached(equivalent)
                if(other.chapter!=null){result=other;resolved=equivalent;replacementIndex=inspected.chapters;break}
            }
        }
        actualChapter=resolved
        alternateIndex=replacementIndex
        readerResult=result
        if(result.chapter!=null){
            lastChapter.edit().putString(CatalogStore.workKey(work),CatalogPolicy.chapterKey(chapter)).apply()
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
    Scaffold(containerColor=Cream,bottomBar={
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
        Column(Modifier.padding(insets).fillMaxSize()){
            Crossfade(targetState=tab,animationSpec=tween(180),label="menu tabs"){group->
                val labels=NavigationPages.labels[group]
                val first=NavigationPages.starts[group]
                TabRow(selectedTabIndex=(pager.currentPage-first).coerceIn(0,labels.lastIndex),
                    containerColor=Cream,contentColor=Green,divider={}){
                    labels.forEachIndexed{i,label->
                        Tab(selected=pager.currentPage==first+i,onClick={navigate(first+i)},
                            text={Text(tr(label),maxLines=1)})
                    }
                }
            }
            HorizontalPager(state=pager,modifier=Modifier.weight(1f).fillMaxWidth(),verticalAlignment=Alignment.Top,beyondViewportPageCount=1){page->
                when(page){
                    0,1->HomeCatalog(if(requested.isNotBlank())searchIndex else homeIndex,search,query,
                        if(requested.isNotBlank())searchingSources else feedLoading,
                        hasMore=if(requested.isNotBlank())searchBatch.hasMore else feedBatch.hasMore,
                        unavailable=if(requested.isNotBlank())searchBatch.unavailable else feedBatch.unavailable,
                        capped=if(requested.isNotBlank())searchBatch.capped else feedBatch.capped,
                        onMore={if(requested.isNotBlank())moreSearch() else moreFeed()},
                        onToggleSearch={search=!search},onQuery={query=it},
                        onRefresh={CatalogSyncWorker.refresh(context.applicationContext)},isSaved=::isSaved,
                        onOpen=::selectBook,onSave=::toggleWork,
                        articles=if(page==0)articles else emptyList(),onArticle={selectedArticle=it},
                        personalized=personalization,mixed=page==0,popularWorks=if(page==0)popularWorks else emptyList(),activePage=pager.settledPage==page,chapters=if(page==0)recentChapters else emptyList(),
                        onChapter={work,chapter->selectBook(work,chapter)})
                    2->NewsScreen(tracked,recentChapters,articles,newsLoading,{newsRefresh++},
                        onArticle={selectedArticle=it},read={work,chapter->selectBook(work,chapter)})
                    else->Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=16.dp),
                        verticalArrangement=Arrangement.spacedBy(14.dp)){
                        Spacer(Modifier.height(4.dp))
                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                            val menu=NavigationPages.menu(page)
                            Icon(tabs[menu],tr(names[menu]),tint=Ink,modifier=Modifier.size(27.dp))
                            Spacer(Modifier.weight(1f))
                            if(page==5||page==6)Symbol(Icons.Outlined.Settings,tr("Ajustes")){settings=true}
                        }
                        when(page){
                            3,4->{
                        val books = homeIndex.identity.distinct(if (page == 3) remote.toList() else readingStats.works)
                        if (books.isEmpty()) Text(tr(if (page == 3) "Toca el corazón de una obra para guardarla." else "Aquí aparecen las obras que vas leyendo."))
                        books.chunked(3).forEach { group ->
                            Column {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                    group.forEach { book ->
                                        WorkCover(book, Modifier.weight(1f).height(155.dp), isSaved(book), { selectBook(book) }, { toggleWork(book) })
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
                            6->ClubsScreen(::open)
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                }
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
        val chapter = readingChapter
        val book = readerResult?.chapter
        val candidates = selectedEditions.map{ReaderEdition(it,it.source+(it.language?.let{lang->" · $lang"}?:""))}
        val imageUris = remember(book) { book?.pages.orEmpty().map(Uri::parse) }
        LocalComicReader(imageUris, book?.credit.orEmpty(), (actualChapter?:chapter)?.let(CatalogPolicy::chapterKey), book?.referer,
            title = (inspectedWork?:work).title, chapter = actualChapter?:chapter, chapters = (alternateIndex?:chapterResult)?.chapters.orEmpty(), editions = candidates,
            work=inspectedWork?:work,onSource=::open,
            indexNotice=(alternateIndex?:chapterResult)?.reason?.takeIf{it.startsWith("Incomplete published index:")},
            onRefreshIndex=if(work.source=="MangaVault"){{vaultIndexDialog=inspectedWork?:work}}else null,
            loading = (chapter == null && chapterResult == null) || (chapter != null && readerResult == null),
            error = when {
                readerResult?.reason != null -> readerResult?.reason
                chapter == null && chapterResult != null -> work.source+" · "+tr("No se encontraron capítulos accesibles.")+
                    (chapterResult?.reason?.let{"\n"+it}?:"")
                else -> null
            },
            onOpenPublishedReader = chapter?.takeIf {
                it.source in setOf("MangaVault","Manga Oni") && Sources.match(it.url)?.name == it.source
            }?.let { published -> { open(published.url) } },
            onChapter = ::readChapter, onEdition = { next -> selectBook(next, number = chapter?.number) },
            onRetry = { if (chapter == null) { chapterResult = null; indexAttempt++ } else { readerResult = null; readerAttempt++ } },
            loadingContent = if (chapter != null && isMangaVaultChapter(chapter)) {
                {
                    key(chapter, readerAttempt) {
                        MangaVaultPageResolver(chapter) { result ->
                            actualChapter = chapter
                            readerResult = result
                            if (result.chapter != null) {
                                lastChapter.edit().putString(CatalogStore.workKey(work), CatalogPolicy.chapterKey(chapter)).apply()
                            }
                        }
                    }
                }
            } else null,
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
            }, onClose = { selectedWork = null; readingChapter = null; readerResult = null })
    }
    vaultIndexDialog?.let{series->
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
@Composable private fun WorkCover(w:Work,modifier:Modifier,saved:Boolean,onOpen:()->Unit,onSave:()->Unit,showSave:Boolean=true){
    // No per-work detail request on browsing. Only published cover URLs are displayed.
    val cover=coverModel(w,w.cover)
    var failed by remember(cover){mutableStateOf(false)}
    Box(modifier.shadow(3.dp,RoundedCornerShape(13.dp)).border(2.dp,Paper,RoundedCornerShape(13.dp)).clip(RoundedCornerShape(13.dp)).background(Sage).clickable(onClick=onOpen).semantics{contentDescription=w.title}){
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

@Composable private fun HomeCatalog(
    index: CatalogLocalIndex, search: Boolean, query: String, refreshing: Boolean,
    hasMore:Boolean,unavailable:Int,capped:Boolean,onMore:()->Unit,
    onToggleSearch: () -> Unit, onQuery: (String) -> Unit, onRefresh: () -> Unit,
    isSaved: (Work) -> Boolean, onOpen: (Work) -> Unit, onSave: (Work) -> Unit,
    articles:List<Article> = emptyList(),onArticle:(Article)->Unit = {},
    personalized:PersonalizedCatalog=PersonalizedCatalog(emptyMap()),
    mixed:Boolean=false,popularWorks:List<Work> = emptyList(),activePage:Boolean=true,chapters:List<Pair<Work,ChapterLink>> = emptyList(),
    onChapter:(Work,ChapterLink)->Unit = {_,_->}
) {
    var expanded by rememberSaveable { mutableStateOf<String?>(null) }
    val language=LocalAppLanguage.current
    val works=index.works
    val requested=if(search)query else ""
    val matches by produceState(emptyList<Work>(),index,requested){
        value=if(requested.isBlank())emptyList() else withContext(Dispatchers.Default){index.findTitles(requested)}
    }
    val shelves=if(!search&&personalized.shelves.isNotEmpty())personalized.shelves else index.shelves
    val priority=if(!search)personalized.priorityCount else 0
    val personalLabel=tr("Para ti")
    val artistLabel=tr("Artista")
    val allLabel=tr("Todas las obras")
    val unknownLabel=tr("Sin género registrado")
    val resultsLabel=tr("Resultados")
    fun label(key:String)=when(key){"@all"->allLabel;"@unknown"->unknownLabel;"@personal"->personalLabel
        else->personalized.artistLabels[key]?.let{"$artistLabel · $it"}?:GenreTags.label(key,language)}
    val shelfScroll=rememberLazyListState()
    val gridScroll=rememberLazyGridState()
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
        Column(Modifier.fillMaxSize().padding(horizontal=16.dp)){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Symbol(Icons.Outlined.ArrowBack,tr("Volver")){expanded=null}
                Text(label(selected),style=MaterialTheme.typography.titleLarge,modifier=Modifier.weight(1f))
                Text((shelves[selected]?.size?:0).toString(),style=MaterialTheme.typography.labelMedium)
            }
            LazyVerticalGrid(columns=GridCells.Adaptive(108.dp),state=gridScroll,modifier=Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement=Arrangement.spacedBy(9.dp),verticalArrangement=Arrangement.spacedBy(12.dp),
                contentPadding=PaddingValues(top=8.dp,bottom=16.dp)){
                gridItems(shelves[selected].orEmpty(),key=CatalogStore::workKey){w->
                    WorkCover(w,Modifier.fillMaxWidth().aspectRatio(.70f),isSaved(w),{onOpen(w)},{onSave(w)})
                }
                if(hasMore)item(span={androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan)}){
                    MoreCatalogButton(refreshing,onMore)
                }
            }
        }
    }else{
        LazyColumn(Modifier.fillMaxSize().padding(horizontal=16.dp),state=shelfScroll,contentPadding=PaddingValues(top=4.dp,bottom=16.dp),
            verticalArrangement=Arrangement.spacedBy(14.dp)){
            item("header"){
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                    Icon(tabs[0],tr(names[0]),tint=Ink,modifier=Modifier.size(27.dp))
                    Spacer(Modifier.weight(1f));Symbol(Icons.Outlined.Search,tr("Buscar"),search,onToggleSearch)
                }
            }
            item("search"){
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
                if(mixed&&priority==0)item("featured"){FeedFeatured(index,popularWorks,language,isSaved,onOpen,onSave)}
                if(mixed&&chapters.isNotEmpty()&&priority==0)item("recent-chapters"){
                    Column(verticalArrangement=Arrangement.spacedBy(6.dp)){
                        Text(tr("Capítulos de tu biblioteca"),style=MaterialTheme.typography.titleSmall)
                        chapters.take(3).forEach{(work,chapter)->ChapterNewsCard(work,chapter){onChapter(work,chapter)}}
                    }
                }
                // Alternate complete genre shelves with illustrated news cards.
                val rows=shelves.entries.toList()
                val headlines=if(mixed)articles.take(12) else emptyList()
                val count=maxOf(rows.size,priority+headlines.size,if(mixed&&priority>0)priority+1 else 0)
                for(i in 0 until count){
                    if(mixed&&priority>0&&i==priority)item("featured"){FeedFeatured(index,popularWorks,language,isSaved,onOpen,onSave)}
                    if(mixed&&priority>0&&i==priority&&chapters.isNotEmpty())item("recent-chapters"){
                        Column(verticalArrangement=Arrangement.spacedBy(6.dp)){
                            Text(tr("Capítulos de tu biblioteca"),style=MaterialTheme.typography.titleSmall)
                            chapters.take(3).forEach{(work,chapter)->ChapterNewsCard(work,chapter){onChapter(work,chapter)}}
                        }
                    }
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
                    if(i>=priority && i-priority<headlines.size)item("news:"+headlines[i-priority].url){
                        val article=headlines[i-priority];NewsArticleCard(article){onArticle(article)}
                    }
                }
            }
            if(!refreshing)item("refresh"){TextButton(onClick=onRefresh){Text(tr("Actualizar catálogo"))}}
        }
    }
}

@Composable private fun FeedFeatured(index:CatalogLocalIndex,popularWorks:List<Work>,language:String,
    isSaved:(Work)->Boolean,onOpen:(Work)->Unit,onSave:(Work)->Unit){
    val works=index.works
                val ranked by produceState(emptyList<Work>(),index,popularWorks,language){
                    value=withContext(Dispatchers.Default){
                        val available=popularWorks+works.filter{it.ranks.isNotEmpty()}
                        WorkIdentity(available,language).works.filter{it.ranks.isNotEmpty()&&it.cover!=null}
                            .sortedBy{it.ranks.values.minOrNull()?:Int.MAX_VALUE}.take(20)
                    }
                }
                Column(verticalArrangement=Arrangement.spacedBy(5.dp)){
                    CozyArt(8,Modifier.fillMaxWidth().height(205.dp))
                    Text(tr("Populares por fuente"),style=MaterialTheme.typography.titleMedium,color=Green)
                    if(ranked.isNotEmpty())PopularCoverFlow(ranked,isSaved,onOpen,onSave)
                    else Text(tr("No hay rankings disponibles todavía."),style=MaterialTheme.typography.bodySmall)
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
