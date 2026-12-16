package com.osorio.freemanga

import android.net.Uri
import android.os.Build
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.ViewTreeObserver
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.foundation.systemGestureExclusion
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Dimension
import coil.size.Size
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

@Composable
internal fun LocalComicReader(
    pages: List<Uri>, progressKey: String? = null, referer: String? = null,
    title: String = "", chapter: ChapterLink? = null, chapters: List<ChapterLink> = emptyList(),
    sources: List<String> = emptyList(), readerLanguage: String? = null, searchingChapters: Boolean = false,
    loading: Boolean = false, error: String? = null, onChapter: (ChapterLink) -> Unit = {},
    onLanguage: (String) -> Unit = {}, onSource: (String) -> Unit = {}, onRetry: () -> Unit = {},
    onReadStarted: () -> Unit = {}, onPageRead: (Int, Int) -> Unit = { _, _ -> },
    fallbackPages: List<Uri> = emptyList(), onClose: () -> Unit
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("reading-progress", 0) }
    var mode by remember { mutableStateOf(prefs.getString("view-mode", "vertical") ?: "vertical") }
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val edgeHeight = with(LocalDensity.current) { 90.dp.toPx() }
    val openMenu = { scope.launch { drawer.open() }; Unit }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val view = LocalView.current
        DisposableEffect(view) {
            val window = (view.parent as? DialogWindowProvider)?.window
            val controller = window?.let { WindowCompat.getInsetsController(it, view) }
            if (window != null) {
                WindowCompat.setDecorFitsSystemWindows(window, false)
                window.addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN)
                window.setGravity(Gravity.TOP or Gravity.CENTER_HORIZONTAL)
                window.setBackgroundDrawable(ColorDrawable(android.graphics.Color.BLACK))
                window.decorView.setPadding(0, 0, 0, 0)
                window.attributes = window.attributes.apply {
                    width = WindowManager.LayoutParams.MATCH_PARENT
                    height = WindowManager.LayoutParams.MATCH_PARENT
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                        setFitInsetsTypes(0)
                        setFitInsetsSides(0)
                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    }
                }
            }
            fun immerse() {
                controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller?.hide(WindowInsetsCompat.Type.systemBars())
            }
            val focusListener = ViewTreeObserver.OnWindowFocusChangeListener { focused ->
                if (focused) immerse()
            }
            view.viewTreeObserver.addOnWindowFocusChangeListener(focusListener)
            immerse()
            onDispose {
                if (view.viewTreeObserver.isAlive) view.viewTreeObserver.removeOnWindowFocusChangeListener(focusListener)
                controller?.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        BackHandler(drawer.isOpen) { scope.launch { drawer.close() } }
        ModalNavigationDrawer(drawerState = drawer, gesturesEnabled = drawer.isOpen, scrimColor = Color.Black.copy(alpha = .46f),
            drawerContent = {
                ModalDrawerSheet(
                    modifier = Modifier.fillMaxHeight().widthIn(max = 340.dp).fillMaxWidth(.87f),
                    drawerContainerColor = MaterialTheme.colorScheme.surface.copy(alpha = .95f)
                ) {
                    ReaderMenu(title, mode, chapter, chapters, sources, readerLanguage, searchingChapters, {
                        mode = it
                        prefs.edit().putString("view-mode", it).apply()
                        scope.launch { drawer.close() }
                    }, {
                        onChapter(it)
                        scope.launch { drawer.close() }
                    }, onLanguage, onSource, onClose)
                }
            }) {
            Box(Modifier.fillMaxSize().background(Color(0xFF171511)).semantics {
                customActions = listOf(CustomAccessibilityAction("Abrir menú de lectura") { openMenu(); true })
            }, contentAlignment = Alignment.Center) {
                when {
                    loading -> {
                        Box(Modifier.fillMaxSize().background(Color(0xFF171511)), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                    error != null -> Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(20.dp)) {
                        if(title.isNotBlank())Text(title,color=Color.White,style=MaterialTheme.typography.titleLarge)
                        Text(error, color = Color.White,modifier=Modifier.padding(vertical=12.dp))
                        if(readerLanguage!=null||chapters.isNotEmpty())TextButton(onClick=openMenu){Text(tr("Elegir fuente o capítulo"),color=Color.White)}
                        TextButton(onClick = onRetry) { Text(tr("Reintentar"), color = Color.White) }
                        TextButton(onClick = onClose) { Text(tr("Salir"), color = Color.White) }
                    }
                    pages.isEmpty() -> Text(tr("No hay páginas disponibles"),color=Color.White)
                    pages.isNotEmpty() -> key(progressKey, pages) {
                        Box(Modifier.fillMaxSize().blur(if (drawer.isOpen) 12.dp else 0.dp)) {
                            ReaderPages(pages, referer, progressKey, mode, drawer.isClosed, onReadStarted, onPageRead,
                                fallbackPages, chapter?.source == "MangaDex", onRetry)
                        }
                    }
                }
                Box(Modifier.align(Alignment.CenterStart).width(25.dp).fillMaxHeight()
                    .systemGestureExclusion { coordinates ->
                        val center = coordinates.size.height / 2f
                        val half = edgeHeight
                        Rect(0f, (center - half).coerceAtLeast(0f), coordinates.size.width.toFloat(),
                            (center + half).coerceAtMost(coordinates.size.height.toFloat()))
                    }
                    .pointerInput(drawer) {
                        var distance = 0f
                        detectHorizontalDragGestures(onDragStart = { distance = 0f },
                            onHorizontalDrag = { change, amount ->
                                change.consume()
                                distance += amount
                                if (distance >= 44.dp.toPx() && drawer.isClosed) openMenu()
                            })
                    })
            }
        }
    }
}

@Composable private fun ReaderPages(
    pages: List<Uri>, referer: String?, progressKey: String?, mode: String, qualify: Boolean,
    onReadStarted: () -> Unit, onPageRead: (Int, Int) -> Unit, fallbackPages: List<Uri>,
    isMangaDex: Boolean, onRefresh: () -> Unit,
) {
    val context = LocalContext.current
    val loader = remember(context, isMangaDex) {
        if (isMangaDex) CoverCache.mangaDexImages(context) else context.imageLoader
    }
    val prefs = remember { context.getSharedPreferences("reading-progress", 0) }
    val initial = remember { (progressKey?.let { prefs.getInt(it, 0) } ?: 0).coerceIn(0, pages.lastIndex) }
    val pager = rememberPagerState(initialPage = initial) { pages.size }
    val scroll = rememberLazyListState(initialFirstVisibleItemIndex = initial)
    val loaded = remember { mutableStateMapOf<Int, Float>() }
    val callback by rememberUpdatedState(onPageRead)
    val startedCallback by rememberUpdatedState(onReadStarted)
    var started by remember { mutableStateOf(false) }
    val vertical = mode == "vertical"
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val lifecycleState by lifecycle.currentStateFlow.collectAsState()
    val displayWidth = with(LocalDensity.current) { LocalConfiguration.current.screenWidthDp.dp.roundToPx() }.coerceAtLeast(1)
    LaunchedEffect(vertical) {
        val saved = progressKey?.let { prefs.getInt(it, initial) }?.coerceIn(0, pages.lastIndex) ?: initial
        if (vertical) scroll.scrollToItem(saved) else pager.scrollToPage(saved)
        snapshotFlow { if (vertical) scroll.firstVisibleItemIndex else pager.settledPage }.collect { page ->
            progressKey?.let { prefs.edit().putInt(it, page).apply() }
        }
    }
    LaunchedEffect(vertical, lifecycleState, qualify) {
        if (!qualify || !lifecycleState.isAtLeast(Lifecycle.State.RESUMED) || started) return@LaunchedEffect
        snapshotFlow {
            if (vertical) scroll.layoutInfo.visibleItemsInfo.any { it.index in loaded }
            else pager.settledPage in loaded && !pager.isScrollInProgress
        }.collectLatest { visible ->
            if (visible && !started) {
                delay(1200)
                started = true
                startedCallback()
            }
        }
    }
    LaunchedEffect(vertical, lifecycleState, qualify) {
        if (!qualify || !lifecycleState.isAtLeast(Lifecycle.State.RESUMED)) return@LaunchedEffect
        snapshotFlow {
            if (!vertical) listOf(pager.settledPage).filter { !pager.isScrollInProgress && it in loaded }
            else with(scroll.layoutInfo) {
                visibleItemsInfo.filter { item ->
                    val bottom = item.offset + item.size
                    item.index in loaded && bottom in (viewportStartOffset + minOf(40, item.size / 2))..viewportEndOffset &&
                        item.offset < viewportEndOffset - minOf(40, item.size / 2)
                }.map { it.index }
            }
        }.collectLatest { visible ->
            if (visible.isNotEmpty()) {
                delay(1200)
                visible.forEach { callback(it, pages.size) }
            }
        }
    }
    // Warm just the next two visible pages in memory, not the entire series.
    LaunchedEffect(pages,vertical,displayWidth){
        snapshotFlow{if(vertical)scroll.layoutInfo.visibleItemsInfo.lastOrNull()?.index?:initial else pager.settledPage}
            .collectLatest{last->
                for(i in last+1..minOf(last+2,pages.lastIndex)){
                    if(pages[i].scheme=="https")loader.execute(readerRequest(context,pages[i],referer,displayWidth,0))
                }
            }
    }
    if (vertical) {
        LazyColumn(Modifier.fillMaxSize(), state = scroll) {
            itemsIndexed(pages) { index, uri ->
                ComicPanel(uri, index, referer, displayWidth, Modifier.fillMaxWidth().aspectRatio(loaded[index] ?: .7f),
                    loader, fallbackPages.getOrNull(index), onRefresh.takeIf { isMangaDex }, onLoaded = { loaded[index] = it })
            }
        }
    } else {
        HorizontalPager(state = pager, reverseLayout = mode == "rtl", beyondViewportPageCount = 1,
            modifier = Modifier.fillMaxSize()) { index ->
            ComicPanel(pages[index], index, referer, displayWidth, Modifier.fillMaxSize(),
                loader, fallbackPages.getOrNull(index), onRefresh.takeIf { isMangaDex }, onLoaded = { loaded[index] = it })
        }
    }
}

@Composable private fun ComicPanel(
    uri: Uri, index: Int, referer: String?, width: Int, modifier: Modifier, loader: coil.ImageLoader,
    fallback: Uri?, refreshChapter: (() -> Unit)?, onLoaded: (Float) -> Unit,
) {
    val context = LocalContext.current
    var attempt by remember(uri) { mutableIntStateOf(0) }
    var failed by remember(uri) { mutableStateOf(false) }
    var restricted by remember(uri) { mutableStateOf(false) }
    var usingFallback by remember(uri, fallback) { mutableStateOf(false) }
    var loadingPage by remember(uri){mutableStateOf(true)}
    val selected = if (usingFallback) fallback ?: uri else uri
    val model = remember(selected, referer, width, attempt) {
        readerRequest(context, selected, referer, width, attempt)
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        AsyncImage(model, "Página ${index + 1}", loader, Modifier.fillMaxSize(), contentScale = ContentScale.Fit,
            onLoading = { loadingPage = true; failed = false },
            onError = {
                val status = (it.result.throwable as? coil.network.HttpException)?.response?.code
                restricted = status != null && CatalogPolicy.status(status) == Status.BLOCKED
                if (!restricted && !usingFallback && fallback != null) usingFallback = true
                else { failed = true; loadingPage = false }
            }, onSuccess = {
                failed = false
                loadingPage = false
                val image = it.result.drawable
                if (image.intrinsicWidth > 0 && image.intrinsicHeight > 0)
                    onLoaded((image.intrinsicWidth.toFloat() / image.intrinsicHeight).coerceIn(.01f, 10f))
            })
        if (loadingPage && !failed) Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(Modifier.size(26.dp),color=Color.White,strokeWidth=2.dp)
            Text(tr("Cargando página")+" "+(index+1),color=Color.White)
        }
        if (failed) {
            if (restricted && refreshChapter != null) Text(tr("Página no disponible"), color = Color.White)
            else TextButton(onClick = {
                if (refreshChapter != null) refreshChapter()
                else { failed = false; loadingPage = true; attempt++ }
            }) { Text(tr("Reintentar página")+" "+(index+1), color = Color.White) }
        }
    }
}

@Composable private fun ReaderMenu(
    title: String, mode: String, chapter: ChapterLink?, chapters: List<ChapterLink>,
    sources: List<String>, language: String?, searching: Boolean, onMode: (String) -> Unit,
    onChapter: (ChapterLink) -> Unit, onLanguage: (String) -> Unit,
    onSource: (String) -> Unit, onClose: () -> Unit,
) {
    val list = rememberLazyListState()
    val index = chapter?.let { ChapterTimeline.position(it, chapters) } ?: -1
    LaunchedEffect(chapter, language, index) {
        if (index >= 0) list.scrollToItem(index)
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Text(title.ifBlank { tr("Lectura local") }, style = MaterialTheme.typography.titleLarge, maxLines = 3)
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            listOf("vertical" to "Vertical", "ltr" to "Por página", "rtl" to "Manga").forEach { (id, label) ->
                FilterChip(mode == id, onClick = { onMode(id) }, label = { Text(tr(label)) })
            }
        }
        if (language != null) {
            var expanded by remember { mutableStateOf(false) }
            Box {
                OutlinedButton(onClick = { expanded = true }) { Text(tr("Idioma") + " · " + ReadingLanguages.label(language)) }
                DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                    ReadingLanguages.labels.forEach { (code, label) ->
                        DropdownMenuItem(text = { Text(if (code == language) "✓  $label" else label) },
                            onClick = { expanded = false; onLanguage(code) })
                    }
                }
            }
        }
        if (sources.size > 1) {
            var expanded by remember { mutableStateOf(false) }
            Box {
                OutlinedButton(onClick = { expanded = true }) {
                    Text(tr("Fuente") + " · " + (chapter?.source ?: sources.first()))
                }
                DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                    sources.forEach { source ->
                        DropdownMenuItem(text = { Text(source) }, onClick = { expanded = false; onSource(source) })
                    }
                }
            }
        }
        if (searching) Text(tr("Buscando capítulos en otras fuentes…"), style = MaterialTheme.typography.bodySmall)
        if (chapters.isNotEmpty()) {
            Text(tr("Capítulos"), style = MaterialTheme.typography.titleMedium)
            if (index >= 0 && chapters.size > 1) {
                Row {
                    TextButton(enabled = index > 0, onClick = { chapters.getOrNull(index - 1)?.let(onChapter) }) {
                        Text("‹  " + tr("Capítulo anterior"))
                    }
                    TextButton(enabled = index < chapters.lastIndex, onClick = { chapters.getOrNull(index + 1)?.let(onChapter) }) {
                        Text(tr("Capítulo siguiente") + "  ›")
                    }
                }
            }
            LazyColumn(Modifier.weight(1f), state = list) {
                items(chapters, key = CatalogPolicy::chapterKey) { item ->
                    TextButton(onClick = { onChapter(item) }, modifier = Modifier.fillMaxWidth()) {
                        val name = item.title.ifBlank { tr("Capítulo") + " " + item.number.orEmpty() }
                        Text("$name · ${item.source}" + if (item == chapter) "  ✓" else "", modifier = Modifier.weight(1f))
                    }
                }
            }
        } else {
            if (!searching && language != null) Text(tr("No hay capítulos de esta obra en este idioma."))
            Spacer(Modifier.weight(1f))
        }
        TextButton(onClick = onClose) { Text(tr("Salir del lector")) }
    }
}

private fun readerRequest(context:android.content.Context,uri:Uri,referer:String?,width:Int,attempt:Int)=
    ImageRequest.Builder(context).data(uri).apply{
        referer?.let{setHeader("Referer",it)}
        if(uri.scheme=="https")diskCachePolicy(CachePolicy.DISABLED)
        size(Size(Dimension.Pixels(width),Dimension.Undefined))
        if(attempt>0)memoryCachePolicy(CachePolicy.WRITE_ONLY)
    }.build()
