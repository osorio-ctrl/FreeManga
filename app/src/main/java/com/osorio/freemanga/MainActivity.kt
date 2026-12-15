package com.osorio.freemanga

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.browser.customtabs.CustomTabsIntent
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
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
private val tabs = listOf(Icons.Outlined.Home, Icons.Outlined.MenuBook, Icons.Outlined.Person, Icons.Outlined.Groups, Icons.Outlined.Newspaper)
private val names = listOf("Inicio", "Biblioteca", "Cuenta", "Clubs", "Noticias")

class MainActivity : ComponentActivity() {
    private var newsIntent by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent.getBooleanExtra("open_news", false)) newsIntent++
        CatalogSyncWorker.schedule(applicationContext)
        NewPipeBridge.install(OkHttpClient())
        val preferences = getSharedPreferences("appearance", MODE_PRIVATE)
        setContent {
            var theme by remember { mutableStateOf(readerThemes.firstOrNull { it.id == preferences.getString("theme", null) } ?: readerThemes.first()) }
            var gradient by remember { mutableStateOf(preferences.getBoolean("gradient", false)) }
            var showThemes by rememberSaveable { mutableStateOf(false) }
            SideEffect {
                val background = theme.background.toArgb()
                val bars = if (theme.dark) SystemBarStyle.dark(background) else SystemBarStyle.light(background, background)
                enableEdgeToEdge(bars, bars)
            }
            CompositionLocalProvider(LocalReaderTheme provides theme, LocalThemeGradient provides gradient) {
                MaterialTheme(colorScheme = theme.colorScheme()) {
                    FreeManga(newsIntent, onThemes = { showThemes = true })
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

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra("open_news", false)) newsIntent++
    }
}

@Composable private fun FreeManga(newsIntent: Int, onThemes: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(if (newsIntent > 0) 4 else 0) }
    var search by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var shelf by rememberSaveable { mutableIntStateOf(0) }
    var insights by rememberSaveable { mutableIntStateOf(-1) }
    var settings by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(newsIntent) { if (newsIntent > 0) tab = 4 }
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("library", 0) }
    val remote = remember { mutableStateListOf<Work>().apply {
        runCatching { val a = org.json.JSONArray(prefs.getString("remote", "[]")); for (i in 0 until a.length()) { val o=a.getJSONObject(i); add(CatalogStore.decodeWork(o)) } }
    } }
    fun persistRemote() { val a=org.json.JSONArray(); remote.forEach { a.put(CatalogStore.encodeWork(it)) }; prefs.edit().putString("remote",a.toString()).apply() }
    fun isSaved(w:Work)=remote.any{CatalogPolicy.canonical(it.url)==CatalogPolicy.canonical(w.url)}
    fun toggleWork(w:Work){
        if(isSaved(w))remote.removeAll{CatalogPolicy.canonical(it.url)==CatalogPolicy.canonical(w.url)} else remote.add(w)
        persistRemote()
    }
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
    val importer = remember { CatalogImport(context.applicationContext, store, wrapper) }
    var homeWorks by remember { mutableStateOf(StarterCatalog.works) }
    var refreshingHome by remember { mutableStateOf(true) }
    var refresh by rememberSaveable { mutableIntStateOf(0) }
    var selectedWork by remember { mutableStateOf<Work?>(null) }
    LaunchedEffect(refresh, selectedWork == null) {
        if (selectedWork != null) return@LaunchedEffect
        suspend fun reloadCatalog() {
            homeWorks = withContext(Dispatchers.IO) { StarterCatalog.combine(store.search("")) }
        }
        reloadCatalog()
        refreshingHome = true
        try {
            do {
                val more = withContext(Dispatchers.IO) { importer.advance { reloadCatalog() }.hasMore }
                if (more) delay(20_000)
            } while (more)
        } finally {
            refreshingHome = false
        }
    }
    LaunchedEffect(query, search) {
        if (!search || query.trim().length < 3) return@LaunchedEffect
        delay(600)
        val requested = query.trim()
        val found = withContext(Dispatchers.IO) {
            val adapter = wrapper.adapters.first { it is MangaDexExtractor }
            val result = importer.accept(adapter, adapter.search(requested))
            store.save(result)
            result.works
        }
        if (found.isNotEmpty()) homeWorks = StarterCatalog.combine(homeWorks + found)
    }
    val scope = rememberCoroutineScope()
    val readingLog = remember { ReadingLog(context.applicationContext) }
    var readingStats by remember { mutableStateOf(ReadingStats()) }
    var readingRevision by remember { mutableIntStateOf(0) }
    LaunchedEffect(readingRevision) { readingStats = withContext(Dispatchers.IO) { readingLog.stats() } }
    val tracked = remember(remote.toList(), readingStats.works) { CatalogPolicy.unique(remote.toList() + readingStats.works) }
    var recentChapters by remember { mutableStateOf<List<Pair<Work, ChapterLink>>>(emptyList()) }
    LaunchedEffect(tracked, tab) {
        if (tab != 4) return@LaunchedEffect
        while (true) {
            recentChapters = withContext(Dispatchers.IO) { store.recent(tracked) }
            delay(30_000)
        }
    }
    var chapterResult by remember { mutableStateOf<ChapterResult?>(null) }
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
        chapterResult = null
        readerResult = null
        readingChapter = chapter
        selectedWork = work
    }
    fun readChapter(chapter: ChapterLink) {
        if (chapter == readingChapter) return
        readerResult = null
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
        if (cached.isNotEmpty()) {
            chapterResult = ChapterResult(cached, Status.OK, false)
            start(cached)
            delay(650)
        } else if (readingChapter == null) {
            start(wrapper.firstChapters(work))
        }
        val fresh = wrapper.chapters(work)
        val combined = withContext(Dispatchers.IO) {
            store.saveChapters(work, fresh)
            store.chapters(work)
        }
        chapterResult = if (fresh.complete || combined.isEmpty()) fresh else fresh.copy(chapters = combined)
        start(chapterResult?.chapters.orEmpty())
    }
    LaunchedEffect(readingChapter, readerAttempt) {
        val chapter = readingChapter ?: return@LaunchedEffect
        val work = selectedWork ?: return@LaunchedEffect
        val result = chapterReader.loadCached(chapter)
        readerResult = result
        if (result.chapter != null) {
            lastChapter.edit().putString(CatalogStore.workKey(work), CatalogPolicy.chapterKey(chapter)).apply()
        }
    }

    val updater = remember { AppUpdate(context.applicationContext) }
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
    Scaffold(containerColor=Cream, bottomBar={
        Column(Modifier.fillMaxWidth().background(Paper).navigationBarsPadding()) {
            Box(Modifier.fillMaxWidth().height(3.dp).background(LocalReaderTheme.current.band(LocalThemeGradient.current)))
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                tabs.forEachIndexed { i, icon -> Symbol(icon, names[i], tab == i) { tab = i; search = false } }
            }
        }
    }) { insets ->
        AnimatedContent(targetState=tab,modifier=Modifier.padding(insets).fillMaxSize(),
            transitionSpec={ (fadeIn(tween(240))+slideInHorizontally(tween(300)){it/10}) togetherWith (fadeOut(tween(180))+slideOutHorizontally(tween(250)){-it/12}) },label="navigation") { page ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=16.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
                Spacer(Modifier.height(4.dp))
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Icon(tabs[page],names[page],tint=Ink,modifier=Modifier.size(27.dp))
                    Spacer(Modifier.weight(1f))
                    when (page) {
                        0 -> Symbol(Icons.Outlined.Search, "Buscar", search) { search = !search }
                        2 -> Symbol(Icons.Outlined.Settings, "Ajustes") { settings = true }
                    }
                }
                when(page) {
                    0 -> {
                        AnimatedVisibility(search, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                            OutlinedTextField(query, { query = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                                shape = Round, placeholder = { Text("Buscar por obra, género o artista") })
                        }
                        Box(Modifier.fillMaxWidth().height(300.dp)){
                            CozyArt(8,Modifier.fillMaxWidth().height(205.dp))
                            Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal=10.dp),horizontalArrangement=Arrangement.spacedBy(7.dp),verticalAlignment=Alignment.Bottom){
                                homeWorks.filter { it.ranks.isNotEmpty() }.ifEmpty { homeWorks }.take(3).forEachIndexed{i,w->
                                    WorkCover(w,Modifier.weight(1f).height(if(i==1)166.dp else 142.dp),isSaved(w),{selectBook(w)},{toggleWork(w)})
                                }
                            }
                        }
                        CatalogShelves(homeWorks, if (search) query else "", refreshingHome,
                            onRefresh = { refresh++ }, isSaved = ::isSaved, onOpen = ::selectBook, onSave = ::toggleWork)
                    }
                    1 -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(shelf == 0, { shelf = 0 }, label = { Text("Favoritos") })
                            FilterChip(shelf == 1, { shelf = 1 }, label = { Text("Historial") })
                        }
                        val books = if (shelf == 0) remote.toList() else readingStats.works
                        if (books.isEmpty()) Text(if (shelf == 0) "Toca el corazón de una obra para guardarla." else "Aquí aparecen las obras que vas leyendo.")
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
                                Symbol(Icons.Outlined.PieChart, "Géneros favoritos") { insights = 0 }
                                Symbol(Icons.Outlined.BarChart, "Progreso de lectura") { insights = 1 }
                                Symbol(Icons.Outlined.TrendingUp, "Actividad de lectura") { insights = 2 }
                            }
                        }
                    }
                    2 -> {
                        Box(Modifier.fillMaxWidth().height(168.dp), contentAlignment = Alignment.Center) {
                            CozyArt(9, Modifier.width(210.dp).height(166.dp))
                        }
                        ReadingCalendar(readingStats)
                        ReadingBadges(readingStats)
                        Panel {
                            TextButton(onClick = onThemes) {
                                Icon(Icons.Outlined.Palette, null)
                                Spacer(Modifier.width(9.dp))
                                Text("Temas")
                            }
                        }
                    }
                    3 -> ClubsScreen(::open)
                    4 -> NewsScreen(tracked, recentChapters, ::open) { work, chapter -> selectBook(work, chapter) }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }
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
        val candidates = remember(homeWorks, work) {
            fun titles(item: Work) = (listOf(item.title) + item.aliases).map(CatalogPolicy::normalize).filter { it.length >= 4 }.toSet()
            val keys = titles(work)
            CatalogPolicy.unique(listOf(work) + homeWorks.filter { candidate ->
                candidate.source != work.source && titles(candidate).any(keys::contains)
            }).map { ReaderEdition(it, it.source + (it.language?.let { language -> " · $language" } ?: "")) }
        }
        val imageUris = remember(book) { book?.pages.orEmpty().map(Uri::parse) }
        LocalComicReader(imageUris, book?.credit.orEmpty(), chapter?.let(CatalogPolicy::chapterKey), book?.referer,
            title = work.title, chapter = chapter, chapters = chapterResult?.chapters.orEmpty(), editions = candidates,
            loading = (chapter == null && chapterResult == null) || (chapter != null && readerResult == null),
            error = when {
                readerResult?.reason != null -> readerResult?.reason
                chapter == null && chapterResult != null -> "No se encontraron capítulos accesibles."
                else -> null
            },
            onChapter = ::readChapter, onEdition = { next -> selectBook(next, number = chapter?.number) },
            onRetry = { if (chapter == null) { chapterResult = null; indexAttempt++ } else { readerResult = null; readerAttempt++ } },
            onReadStarted = {
                scope.launch {
                    withContext(Dispatchers.IO) { readingLog.started(work) }
                    readingRevision++
                }
            },
            onPageRead = { page, total ->
                if (chapter != null) scope.launch {
                    val changed = withContext(Dispatchers.IO) { readingLog.record(work, CatalogPolicy.chapterKey(chapter), page, total) }
                    if (changed) readingRevision++
                }
            }, onClose = { selectedWork = null; readingChapter = null; readerResult = null })
    }
    if (insights >= 0) InsightsDialog(insights, readingStats) { insights = -1 }
    if (settings) ReadingSettingsDialog(
        onClose = { settings = false },
        onLocal = { settings = false; pickLocalPages.launch(arrayOf("image/*")) },
        onUpdates = { settings = false; updateSettings = true }
    )
    if (updateSettings) UpdatesDialog(
        automatic = automatic, status = updateStatus,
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
            title = { Text("Actualización disponible") },
            text = { Text("FreeManga ${ready.version} está lista. Android te pedirá confirmar la instalación.") },
            confirmButton = { TextButton(onClick = { if (updater.install(ready.apk)) showUpdate = false }) { Text("Instalar") } },
            dismissButton = { TextButton(onClick = { showUpdate = false }) { Text("Más tarde") } }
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
    var lookup by remember(w) { mutableStateOf(w.cover == null) }
    val published by produceState<String?>(null, w, lookup) {
        if (lookup && bundledCover(w) == null) value = PublishedImages.publishedCover(w)
    }
    val cover = coverModel(w, published ?: w.cover)
    var failed by remember(cover){mutableStateOf(false)}
    Box(modifier.shadow(3.dp,RoundedCornerShape(13.dp)).border(2.dp,Paper,RoundedCornerShape(13.dp)).clip(RoundedCornerShape(13.dp)).background(Sage).clickable(onClick=onOpen).semantics{contentDescription=w.title}){
        if(cover!=null&&!failed){
            AsyncImage(cover,w.title,Modifier.fillMaxSize(),contentScale=ContentScale.Crop,onError={failed=true;lookup=true})
        }else{
            Icon(Icons.Outlined.MenuBook,null,modifier=Modifier.align(Alignment.Center).size(32.dp),tint=Green)
        }
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent,Color(0xCC263D2F)))).padding(start=6.dp,end=if(showSave)35.dp else 6.dp,top=18.dp,bottom=7.dp)){
            Text(w.title,color=Color.White,style=MaterialTheme.typography.labelSmall,maxLines=2)
        }
        if(showSave)IconButton(onClick=onSave,modifier=Modifier.align(Alignment.BottomEnd).padding(4.dp).size(31.dp).background(Paper,CircleShape)){
            Icon(if(saved)Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder,if(saved)"Quitar de favoritos: "+w.title else "Añadir a favoritos: "+w.title,tint=if(saved)Coral else Green,modifier=Modifier.size(17.dp))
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

@Composable private fun CatalogShelves(
    works: List<Work>, query: String, refreshing: Boolean, onRefresh: () -> Unit,
    isSaved: (Work) -> Boolean, onOpen: (Work) -> Unit, onSave: (Work) -> Unit
) {
    var section by rememberSaveable { mutableIntStateOf(0) }
    val matches = remember(works, query) { works.filter { CatalogPolicy.matches(it, query) } }
    val shelves = remember(matches, section) {
        when (section) {
            1 -> groupedShelves(matches.map { it.category.ifBlank { "Sin categoría" } to it })
            2 -> groupedShelves(matches.flatMap { work -> work.genres.map { it to work } })
            3 -> groupedShelves(matches.flatMap { work -> work.artists.map { it to work } })
            4 -> matches.flatMap { work -> work.ranks.map { (period, rank) -> Triple("${work.source} · $period", rank, work) } }
                .groupBy { it.first }.mapValues { (_, ranked) -> ranked.sortedBy { it.second }.map { it.third } }
            else -> mapOf("Todas las obras" to matches.sortedBy { CatalogPolicy.normalize(it.title) })
        }
    }
    val sections = listOf("Catálogo", "Categorías", "Géneros", "Artistas", "Populares")
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(sections.size) { index ->
            val name = sections[index]
            FilterChip(section == index, { section = index }, label = { Text(name) })
        }
    }
    if (shelves.isNotEmpty()) {
        key(section, query) {
            if (section == 1 || section == 2) {
                // The enclosing Home column scrolls vertically through groups.
                // Each group's works retain their independent horizontal scroll.
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    shelves.forEach { (label, books) ->
                        key(label) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("$label · ${books.size}", modifier = Modifier.fillMaxWidth(),
                                    style = MaterialTheme.typography.titleSmall)
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                    items(books, key = CatalogStore::workKey) { book ->
                                        WorkCover(book, Modifier.width(112.dp).height(156.dp), isSaved(book), { onOpen(book) }, { onSave(book) })
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                ShelfPager(shelves, isSaved, onOpen, onSave)
            }
        }
    } else {
        Text(if (refreshing) "Buscando obras disponibles…" else "Sin obras disponibles en esta sección")
    }
    if (refreshing) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Green)
    else TextButton(onClick = onRefresh) { Text("Actualizar catálogo") }
}

@Composable private fun ShelfPager(
    shelves: Map<String, List<Work>>, isSaved: (Work) -> Boolean, onOpen: (Work) -> Unit, onSave: (Work) -> Unit
) {
    val names = shelves.keys.toList()
    val state = rememberPagerState { names.size }
    val scope = rememberCoroutineScope()
    if (names.size > 1) {
        val chips = androidx.compose.foundation.lazy.rememberLazyListState()
        LaunchedEffect(state.currentPage) { chips.animateScrollToItem(state.currentPage) }
        LazyRow(state = chips, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(names.size) { index ->
                FilterChip(index == state.currentPage, { scope.launch { state.animateScrollToPage(index) } },
                    label = { Text(names[index]) })
            }
        }
    }
    HorizontalPager(state = state, key = { names[it] }, pageSpacing = 12.dp, modifier = Modifier.fillMaxWidth()) { index ->
        val label = names[index]
        val books = shelves.getValue(label)
        Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("$label · ${books.size}", modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            if (index > 0) Symbol(Icons.Outlined.ChevronLeft, "Anterior") { scope.launch { state.animateScrollToPage(index - 1) } }
            if (index + 1 < names.size) Symbol(Icons.Outlined.ChevronRight, "Siguiente") { scope.launch { state.animateScrollToPage(index + 1) } }
        }
    }
    val label = names.getOrNull(state.currentPage) ?: return
    key(label) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            items(shelves.getValue(label), key = CatalogStore::workKey) { book ->
                WorkCover(book, Modifier.width(112.dp).height(156.dp), isSaved(book), { onOpen(book) }, { onSave(book) })
            }
        }
    }
}

private fun groupedShelves(rows: List<Pair<String, Work>>): Map<String, List<Work>> =
    rows.groupBy { CatalogPolicy.normalize(it.first) }.toSortedMap().values.associate { group ->
        val label = group.first().first.replaceFirstChar { it.titlecase() }
        label to CatalogPolicy.unique(group.map { it.second })
    }
