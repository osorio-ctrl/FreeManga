package com.osorio.freemanga

import android.net.Uri
import android.os.Build
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.ViewTreeObserver
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalOverscrollConfiguration
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size as DrawSize
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import kotlin.math.abs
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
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
import coil.size.Scale
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

private val horizontalReaderGutter = 24.dp

internal fun horizontalReaderArtwork(width: Float, height: Float, gutter: Float, aspect: Float?): Rect {
    val availableHeight = (height - 2 * gutter).coerceAtLeast(0f)
    val imageWidth = if (aspect == null) width else minOf(width, availableHeight * aspect)
    val imageHeight = if (aspect == null) availableHeight else minOf(availableHeight, width / aspect)
    val left = (width - imageWidth) / 2
    val top = (height - imageHeight) / 2
    return Rect(left, top, left + imageWidth, top + imageHeight)
}

@Composable
internal fun LocalComicReader(
    pages: List<Uri?>, progressKey: String? = null, referer: String? = null,
    title: String = "", chapter: ChapterLink? = null, chapterChoices: List<ChapterChoice> = emptyList(),
    sources: List<String> = emptyList(), readerLanguage: String? = null, searchingChapters: Boolean = false,
    incompleteIndex: Boolean = false, onRefreshIndex: () -> Unit = {},
    loading: Boolean = false, error: String? = null, onChapter: (ChapterLink) -> Unit = {},
    onLanguage: (String) -> Unit = {}, onSource: (String) -> Unit = {}, onRetry: () -> Unit = {},
    onReadStarted: () -> Unit = {}, onPageRead: (Int, Int) -> Unit = { _, _ -> },
    fallbackPages: List<Uri?> = emptyList(), work: Work? = null, discussionEditions: List<Work> = emptyList(),
    availableLanguages: List<String> = emptyList(), episodeCounts: Map<String, Int> = emptyMap(), onPublisher: (() -> Unit)? = null,
    pageDocuments: Boolean = false, similarContent: @Composable () -> Unit = {},
    onRefreshPages: (() -> Unit)? = null, onAlternateCopy: (() -> Unit)? = null, onClose: () -> Unit
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("reading-progress", 0) }
    var mode by remember { mutableStateOf(prefs.getString("view-mode", "vertical") ?: "vertical") }
    var menuOpen by remember(work?.url) { mutableStateOf(false) }
    var menuTab by remember(work?.url) { mutableIntStateOf(0) }
    val zoom = remember(progressKey, mode, pages.isEmpty()) { ReaderZoom() }
    var horizontalAspect by remember(progressKey, mode) { mutableStateOf<Float?>(null) }
    var lastManifestRefresh by remember(progressKey) { mutableLongStateOf(-30_000L) }
    val refreshManifest = onRefreshPages?.let { refresh ->
        {
            val now = android.os.SystemClock.elapsedRealtime()
            if (now - lastManifestRefresh > 25_000L) {
                lastManifestRefresh = now
                refresh()
            }
        }
    }
    val openMenu = { menuTab = 0; menuOpen = true }
    val closeMenu = { menuTab = 0; menuOpen = false }
    val changeMenu by rememberUpdatedState(if (menuOpen) closeMenu else openMenu)
    val layer = rememberGraphicsLayer()
    val backdrop = remember(layer) { PageBackdrop(layer) }
    val chapterIndex = remember(chapter, chapterChoices) { chapterChoices.indexOfFirst { it.contains(chapter) } }
    val previous = chapterChoices.getOrNull(chapterIndex - 1)
    val next = if (chapterIndex >= 0) chapterChoices.getOrNull(chapterIndex + 1) else null
    val turnChapter: (ChapterLink) -> Unit = { target ->
        val choice = chapterChoices.firstOrNull { it.contains(target) }
        if (choice?.preferred == null) openMenu() else onChapter(choice.preferred)
    }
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
        BackHandler(menuOpen) {
            if (menuTab != 0) menuTab = 0 else menuOpen = false
        }
        val horizontalReading = mode != "vertical" && pages.isNotEmpty() && error == null && !loading
        val readerGesture = Modifier.pointerInput(mode, menuOpen, horizontalReading, zoom) {
            awaitEachGesture {
                val first = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                if (!menuOpen && zoom.scale > 1f) return@awaitEachGesture
                val outsideArtwork = !menuOpen && horizontalReading
                if (outsideArtwork) {
                    val artwork = horizontalReaderArtwork(size.width.toFloat(), size.height.toFloat(),
                        horizontalReaderGutter.toPx(), horizontalAspect)
                    if (artwork.contains(first.position)) return@awaitEachGesture
                    first.consume()
                }
                val threshold = if (menuOpen) (size.width * .28f).coerceAtLeast(56.dp.toPx()) else 56.dp.toPx()
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.changes.size > 1 || (!menuOpen && zoom.scale > 1f)) break
                    val change = event.changes.firstOrNull { it.id == first.id } ?: break
                    val dx = (change.position.x - first.position.x) * if (menuOpen) -1 else 1
                    val dy = change.position.y - first.position.y
                    val accepted = dx >= threshold && dx > abs(dy) * 1.55f
                    if (change.isConsumed && !outsideArtwork) break
                    if (outsideArtwork || accepted) change.consume()
                    if (!change.pressed) {
                        if (accepted) changeMenu()
                        break
                    }
                } while (true)
            }
        }
        Box(Modifier.fillMaxSize().background(Color.Black).clipToBounds().readerZoom(zoom,!menuOpen && pages.isNotEmpty()).then(readerGesture).semantics {
            customActions = listOf(CustomAccessibilityAction(
                if (menuOpen) "Cerrar menú de lectura" else "Abrir menú de lectura") { changeMenu(); true })
        }) {
            Box(backdrop.source(Modifier.fillMaxSize(), frozen = true, capture = menuOpen),
                contentAlignment = Alignment.Center) {
                when {
                    loading -> CircularProgressIndicator()
                    error != null -> Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                        if (title.isNotBlank()) Text(title, color = Color.White, style = MaterialTheme.typography.titleLarge)
                        Text(error, color = Color.White, modifier = Modifier.padding(vertical = 12.dp))
                        if (readerLanguage != null) TextButton(onClick = openMenu) {
                            Text(tr("Elegir fuente o capítulo"), color = Color.White)
                        }
                        if (onPublisher != null) TextButton(onClick = onPublisher) {
                            Text(tr("Abrir página oficial"), color = Color.White)
                        }
                        TextButton(onClick = onRetry) { Text(tr("Reintentar"), color = Color.White) }
                        TextButton(onClick = onClose) { Text(tr("Salir"), color = Color.White) }
                    }
                    pages.isEmpty() -> Text(tr("No hay páginas disponibles"), color = Color.White)
                    else -> key(progressKey ?: pages) {
                        Box(Modifier.fillMaxSize().graphicsLayer {
                            scaleX = zoom.scale; scaleY = zoom.scale
                            translationX = zoom.offset.x; translationY = zoom.offset.y
                        }) { ReaderPages(pages, referer, progressKey, mode, !menuOpen, onReadStarted, onPageRead,
                            fallbackPages, chapter?.source, refreshManifest, onAlternateCopy,
                            previous?.displayed, next?.displayed, turnChapter, onHorizontalAspect = { horizontalAspect = it }, pageDocuments = pageDocuments) }
                    }
                }
            }
            AnimatedVisibility(menuOpen, enter = fadeIn(), exit = fadeOut()) {
                Box(Modifier.fillMaxSize()) {
                    BlurredPage(backdrop, Modifier.matchParentSize())
                    Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(
                        Color.Black.copy(alpha = .80f), Color.Black.copy(alpha = .62f), Color.Black.copy(alpha = .38f)
                    ))))
                    CompositionLocalProvider(LocalContentColor provides Color.White) {
                        ReaderMenu(title, work, mode, chapter, chapterChoices, sources, readerLanguage, availableLanguages,
                            episodeCounts, searchingChapters, incompleteIndex, onRefreshIndex, menuTab, { menuTab = it }, similarContent, discussionEditions, {
                                mode = it
                                prefs.edit().putString("view-mode", it).apply()
                                menuOpen = false
                            }, {
                                onChapter(it)
                                menuOpen = false
                            }, onLanguage, onSource, closeMenu, onClose)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable private fun ReaderPages(
    pages: List<Uri?>, referer: String?, progressKey: String?, mode: String, qualify: Boolean,
    onReadStarted: () -> Unit, onPageRead: (Int, Int) -> Unit, fallbackPages: List<Uri?>,
    source: String?, onRefresh: (() -> Unit)?, onAlternateCopy: (() -> Unit)?, previous: ChapterLink?, next: ChapterLink?,
    onChapter: (ChapterLink) -> Unit, onHorizontalAspect: (Float?) -> Unit, pageDocuments: Boolean,
) {
    val context = LocalContext.current
    val loader = remember(context, source) {
        CoverCache.images(context,source)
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
    val rtl = mode == "rtl"
    if (!vertical) {
        val artworkAspect = loaded[pager.settledPage]
        SideEffect { onHorizontalAspect(artworkAspect) }
    }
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
    LaunchedEffect(pages,vertical,displayWidth,qualify){
        if (!qualify || pageDocuments) return@LaunchedEffect
        snapshotFlow{if(vertical)scroll.layoutInfo.visibleItemsInfo.lastOrNull()?.index?:initial else pager.settledPage}
            .collectLatest{last->
                for(i in last+1..minOf(last+2,pages.lastIndex)){
                    pages[i]?.takeIf { it.scheme == "https" }?.let { page ->
                        loader.execute(readerRequest(context, page, referer, displayWidth, 0))
                    }
                }
            }
    }
    val threshold = with(LocalDensity.current) { 118.dp.toPx() }
    val pull = remember(threshold, mode) { ChapterPull(threshold) }
    val sidePull = remember(threshold, mode) { ChapterPull(threshold) }
    val go = rememberUpdatedState<(Int) -> Unit> { direction ->
        (if (direction < 0) previous else next)?.let(onChapter)
    }
    val before by rememberUpdatedState(previous != null)
    val after by rememberUpdatedState(next != null)
    val nested = remember(pull) {
        pull.connection({ before && !scroll.canScrollBackward }, { after && !scroll.canScrollForward }, { go.value(it) })
    }
    val horizontalNested = remember(sidePull, rtl) {
        sidePull.connection({ before && !pager.canScrollBackward }, { after && !pager.canScrollForward },
            { go.value(it) }, horizontal = true, reverse = rtl)
    }
    val physicalSidePull = sidePull.distance * if (rtl) -1f else 1f
    val easedSideDistance by animateFloatAsState(physicalSidePull * .46f, label = "Horizontal chapter pull")
    val easedDistance by animateFloatAsState(pull.distance * .46f, label = "Chapter pull")
    val pulled = Modifier.fillMaxSize().graphicsLayer {
        val stretch = (abs(easedDistance) / threshold).coerceAtMost(.55f)
        translationX = easedSideDistance
        translationY = easedDistance
        scaleY = 1f + stretch * .09f
        scaleX = 1f + (abs(easedSideDistance) / threshold).coerceAtMost(.55f) * .09f
        transformOrigin = TransformOrigin(if (easedSideDistance >= 0f) 0f else 1f, if (easedDistance >= 0f) 0f else 1f)
    }
    Box(Modifier.fillMaxSize()) {
        if (vertical) {
            CompositionLocalProvider(LocalOverscrollConfiguration provides null) {
                LazyColumn(pulled.nestedScroll(nested), state = scroll, userScrollEnabled = qualify) {
                    itemsIndexed(pages) { index, uri ->
                        ComicPanel(uri, index, referer, displayWidth, Modifier.fillMaxWidth().aspectRatio(loaded[index] ?: .7f)
                            .chapterEdgeFade(index == 0, index == pages.lastIndex, horizontal = false),
                            loader, fallbackPages.getOrNull(index), onRefresh, onAlternateCopy, pageDocuments, onLoaded = { loaded[index] = it })
                    }
                }
            }
        } else {
            CompositionLocalProvider(LocalOverscrollConfiguration provides null) {
                HorizontalPager(state = pager, reverseLayout = rtl, beyondViewportPageCount = 1,
                    userScrollEnabled = qualify, modifier = pulled.nestedScroll(horizontalNested).pointerInput(pull, qualify) {
                        if (!qualify) return@pointerInput
                        detectVerticalDragGestures(onDragEnd = {
                            val direction = pull.release()
                            if (direction != 0) go.value(direction)
                        }, onDragCancel = pull::cancel) { change, delta ->
                            if (pull.push(delta, before && pager.currentPage == 0, after && pager.currentPage == pages.lastIndex) != 0f)
                                change.consume()
                        }
                    }) { index ->
                    ComicPanel(pages[index], index, referer, displayWidth, Modifier.fillMaxSize()
                        .padding(vertical = horizontalReaderGutter).chapterEdgeFade(first = index == (if (rtl) pages.lastIndex else 0),
                            last = index == (if (rtl) 0 else pages.lastIndex), horizontal = true,
                            aspectRatio = loaded[index]),
                        loader, fallbackPages.getOrNull(index), onRefresh, onAlternateCopy, pageDocuments, onLoaded = { loaded[index] = it })
                }
            }
        }
        val chapterPullAlignment = when {
            physicalSidePull > 0f -> Alignment.CenterStart
            physicalSidePull < 0f -> Alignment.CenterEnd
            pull.distance > 0f -> Alignment.TopCenter
            pull.distance < 0f -> Alignment.BottomCenter
            else -> null
        }
        if (chapterPullAlignment != null) {
            CircularProgressIndicator(progress = { if (physicalSidePull != 0f) sidePull.fraction else pull.fraction },
                modifier = Modifier.align(chapterPullAlignment).padding(11.dp).size(31.dp),
                strokeWidth = 3.dp, color = Color.White, trackColor = Color.White.copy(alpha = .24f))
        }
    }
}

private fun Modifier.chapterEdgeFade(first: Boolean, last: Boolean, horizontal: Boolean, aspectRatio: Float? = null): Modifier {
    if (!first && !last) return this
    return drawWithContent {
        drawContent()
        // Anchor the gradient to the artwork so it moves with the scroll and stretch.
        val width = if (horizontal && aspectRatio != null) minOf(size.width, size.height * aspectRatio) else size.width
        val left = (size.width - width) * .5f
        val depth = 96.dp.toPx().coerceAtMost((if (horizontal) width else size.height) * .37f)
        if (depth <= 0f) return@drawWithContent
        val clear = Color.Black.copy(alpha = 0f)
        val dark = Color.Black
        val middle = Color.Black.copy(alpha = .24f)
        if (horizontal) {
            if (first) drawRect(Brush.horizontalGradient(0f to dark, .5f to middle, 1f to clear,
                startX = left, endX = left + depth), topLeft = Offset(left, 0f), size = DrawSize(depth, size.height))
            if (last) {
                val right = left + width
                drawRect(Brush.horizontalGradient(0f to clear, .5f to middle, 1f to dark,
                    startX = right - depth, endX = right), topLeft = Offset(right - depth, 0f),
                    size = DrawSize(depth, size.height))
            }
        } else {
            if (first) drawRect(Brush.verticalGradient(0f to dark, .5f to middle, 1f to clear,
                startY = 0f, endY = depth), size = DrawSize(size.width, depth))
            if (last) {
                val bottom = size.height
                drawRect(Brush.verticalGradient(0f to clear, .5f to middle, 1f to dark,
                    startY = bottom - depth, endY = bottom), topLeft = Offset(0f, bottom - depth),
                    size = DrawSize(size.width, depth))
            }
        }
    }
}

@Composable private fun ComicPanel(
    uri: Uri?, index: Int, referer: String?, width: Int, modifier: Modifier, loader: coil.ImageLoader,
    fallback: Uri?, refreshChapter: (() -> Unit)?, onAlternateCopy: (() -> Unit)?, pageDocuments: Boolean, onLoaded: (Float) -> Unit,
) {
    val context = LocalContext.current
    var attempt by remember(uri) { mutableIntStateOf(0) }
    var failed by remember(uri) { mutableStateOf(false) }
    var restricted by remember(uri) { mutableStateOf(false) }
    var stale by remember(uri) { mutableStateOf(false) }
    var usingFallback by remember(uri, fallback) { mutableStateOf(false) }
    var loadingPage by remember(uri){mutableStateOf(true)}
    val selected = if (usingFallback) fallback ?: uri else uri
    var documentLoading by remember(selected) { mutableStateOf(pageDocuments) }
    val resolved by produceState(if (pageDocuments) null else selected, selected, pageDocuments, attempt) {
        if (!pageDocuments || selected == null) value = selected
        else {
            documentLoading = true
            value = WebComics.pageImage(selected.toString())?.let(Uri::parse)
            documentLoading = false
        }
    }
    val model = remember(resolved, referer, width, attempt) {
        resolved?.let { readerRequest(context, it, if (pageDocuments) selected.toString() else referer, width, attempt) }
    }
    LaunchedEffect(failed, restricted, attempt) {
        if (failed && !restricted && attempt < 2) {
            delay(if (attempt == 0) 450 else 950)
            loadingPage = true
            failed = false
            attempt++
        } else if (failed && !restricted && stale) {
            refreshChapter?.invoke()
        }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        if (model != null) AsyncImage(model, "Página ${index + 1}", loader, Modifier.fillMaxSize(), contentScale = ContentScale.Fit,
            onLoading = { loadingPage = true; failed = false },
            onError = {
                val status = (it.result.throwable as? coil.network.HttpException)?.response?.code
                restricted = status != null && CatalogPolicy.status(status) == Status.BLOCKED
                stale = status in setOf(404, 410, 502, 503, 504, 520)
                if (!restricted && !usingFallback && fallback != null && fallback != uri) usingFallback = true
                else { failed = true; loadingPage = false }
            }, onSuccess = {
                failed = false
                loadingPage = false
                val image = it.result.drawable
                if (image.intrinsicWidth > 0 && image.intrinsicHeight > 0)
                    onLoaded((image.intrinsicWidth.toFloat() / image.intrinsicHeight).coerceIn(.01f, 10f))
            })
        if (documentLoading || (model != null && loadingPage && !failed)) Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(Modifier.size(26.dp),color=Color.White,strokeWidth=2.dp)
            Text(tr("Cargando página")+" "+(index+1),color=Color.White)
        }
        if ((!documentLoading && model == null) || (failed && (restricted || attempt >= 2))) Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (restricted || model == null) Text(tr("Página no disponible"), color = Color.White)
            if (!restricted && (model != null || refreshChapter != null)) TextButton(onClick = {
                if (stale || model == null) refreshChapter?.invoke()
                if (model != null || pageDocuments) {
                    failed = false
                    loadingPage = true
                    attempt++
                }
            }) { Text(tr("Reintentar página") + " " + (index + 1), color = Color.White) }
            onAlternateCopy?.let { show ->
                TextButton(onClick = show) { Text(tr("Probar otra edición del capítulo"), color = Color.White) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable private fun ReaderMenu(
    title: String, work: Work?, mode: String, chapter: ChapterLink?, chapters: List<ChapterChoice>,
    sources: List<String>, language: String?, availableLanguages: List<String>, episodeCounts: Map<String, Int>, searching: Boolean,
    incompleteIndex: Boolean, onRefreshIndex: () -> Unit, tab: Int, onTab: (Int) -> Unit, similarContent: @Composable () -> Unit, editions: List<Work>, onMode: (String) -> Unit,
    onChapter: (ChapterLink) -> Unit, onLanguage: (String) -> Unit,
    onSource: (String) -> Unit, onDismiss: () -> Unit, onClose: () -> Unit,
) {
    val list = rememberLazyListState()
    val index = remember(chapter, chapters) { chapters.indexOfFirst { it.contains(chapter) } }
    LaunchedEffect(chapter, language, tab) {
        if (index >= 0 && tab == 0) list.scrollToItem(index)
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 18.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (work?.cover != null) {
                AsyncImage(dataForReaderCover(work), null, CoverCache.images(LocalContext.current,work.source.takeIf { it.startsWith("Web · ") }), Modifier.size(58.dp, 82.dp).clipToBounds(),
                    contentScale = ContentScale.Crop)
                Spacer(Modifier.width(12.dp))
            }
            Text(title.ifBlank { tr("Lectura local") }, Modifier.weight(1f),
                style = MaterialTheme.typography.titleLarge, maxLines = 3, color = Color.White)
            IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, tr("Cerrar"), tint = Color.White) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            if (work != null) {
                listOf("Capítulos","Comentarios","Obras semejantes").forEachIndexed { index, label ->
                    Box(Modifier.weight(1f).selectable(tab == index,role = Role.Tab,onClick = { onTab(index) })
                        .heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                        Text(tr(label),color=Color.White.copy(alpha = if (tab == index) 1f else .62f),
                            textAlign=androidx.compose.ui.text.style.TextAlign.Center)
                    }
                }
            }
        }
        if (tab == 2 && work != null) {
            Box(Modifier.weight(1f)) { similarContent() }
        } else if (tab == 1 && work != null) {
            Box(Modifier.weight(1f)) { ReaderComments(work, chapter, editions) }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                listOf(Triple("vertical", "Vertical", Icons.Outlined.ViewDay),
                    Triple("ltr", "Por página", Icons.Outlined.ViewCarousel),
                    Triple("rtl", "Manga", Icons.Outlined.MenuBook)).forEach { (id, label, icon) ->
                    Box(Modifier.size(48.dp).selectable(mode == id, role = Role.Button, onClick = { onMode(id) }),
                        contentAlignment = Alignment.Center) {
                        Icon(icon, tr(label), tint = if (mode == id) Color(0xFFACE5BE) else Color.White)
                    }
                }
            }
            if (language != null) LazyRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                items((ReadingLanguages.labels.keys + availableLanguages).distinct()) { code ->
                    val flag = ReadingLanguages.flag(code)
                    Column(Modifier.size(45.dp, 60.dp).selectable(ReadingLanguages.same(language, code), role = Role.Tab,
                        onClick = { onLanguage(code) }).semantics {
                        contentDescription = ReadingLanguages.label(code)
                    }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Text(flag, color = Color.White.copy(alpha = if (ReadingLanguages.same(language, code)) 1f else .60f),
                            style = MaterialTheme.typography.titleLarge)
                        ReadingLanguages.base(code)?.let(episodeCounts::get)?.let { count ->
                            Text(count.toString(), color = Color.White.copy(alpha = .7f), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
            if (sources.size > 1) {
                var expanded by remember { mutableStateOf(false) }
                Box {
                    TextButton(onClick = { expanded = true }) {
                        Text(tr("Fuente") + " · " + (chapter?.source ?: sources.first()), color = Color.White)
                    }
                    DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                        sources.forEach { source ->
                            DropdownMenuItem(text = { Text(source) }, onClick = { expanded = false; onSource(source) })
                        }
                    }
                }
            }
            if (searching) LinearProgressIndicator(Modifier.fillMaxWidth())
            else if (incompleteIndex && chapters.isNotEmpty()) TextButton(onClick = onRefreshIndex) {
                Text(tr("Lista parcial · Actualizar capítulos"), color = Color.White)
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list) {
                items(chapters, key = ChapterChoice::key) { row ->
                    val item = row.displayed
                    val name = item.title.ifBlank { tr("Capítulo") + " " + item.number.orEmpty() }
                    if (row.preferred != null) {
                        TextButton(onClick = { onChapter(row.preferred) }, modifier = Modifier.fillMaxWidth()) {
                            Text("$name · ${item.source}" + if (row.contains(chapter)) "  ✓" else "",
                                color = Color.White, modifier = Modifier.weight(1f))
                        }
                    } else {
                        val fallbackDescription = tr("Disponible en otros idiomas") + " · $name"
                        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp)) {
                            Text("⚠  $name" + if (row.contains(chapter)) "  ✓" else "",
                                color = Color(0xFFFFC66D), style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.semantics { contentDescription = fallbackDescription })
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                row.translations.forEach { alternative ->
                                    val lang = alternative.language
                                    TextButton(onClick = { onChapter(alternative) }) {
                                        Text(if (lang == null) tr("Idioma sin identificar") else
                                            ReadingLanguages.flag(lang) + " " + ReadingLanguages.label(lang), color = Color.White)
                                    }
                                }
                            }
                        }
                    }
                }
                if (chapters.isEmpty() && !searching && language != null) item { EndOfResults(color = Color.White) }
            }
        }
        TextButton(onClick = onClose) { Text(tr("Salir del lector"), color = Color.White) }
    }
}

@Composable
private fun dataForReaderCover(work: Work): Any? {
    val context = LocalContext.current
    return remember(work.url, work.cover) {
        ImageRequest.Builder(context).data(work.cover)
            .apply { Sources.match(work.url)?.root?.let { setHeader("Referer", it) } }.build()
    }
}

private fun readerRequest(context:android.content.Context,uri:Uri,referer:String?,width:Int,attempt:Int)=
    ImageRequest.Builder(context).data(uri).apply{
        referer?.let{setHeader("Referer",it)}
        if (uri.scheme == "https") {
            diskCachePolicy(CachePolicy.DISABLED)
            setHeader("Accept", "image/webp,image/png,image/jpeg,image/*;q=0.8")
        }
        size(Size(Dimension.Pixels(width), Dimension.Pixels(8192)))
        scale(Scale.FIT)
        if(attempt>0)memoryCachePolicy(CachePolicy.WRITE_ONLY)
    }.build()

@Composable internal fun SimilarWorkList(rows: List<SimilarWork>?, onSelect: (Work) -> Unit) {
    if (rows == null) { CircularProgressIndicator(); return }
    if (rows.isEmpty()) { Text(tr("Sin obras semejantes por ahora"),color=Color.White); return }
    val language = LocalAppLanguage.current
    LazyColumn { items(rows, key = { it.work.url }) { row ->
        Row(Modifier.fillMaxWidth().clickable { onSelect(row.work) }.padding(vertical=6.dp),
            verticalAlignment=Alignment.CenterVertically) {
            AsyncImage(dataForReaderCover(row.work),null,CoverCache.images(LocalContext.current,row.work.source.takeIf { it.startsWith("Web · ") }),Modifier.size(52.dp,72.dp),contentScale=ContentScale.Crop)
            Column(Modifier.padding(start=12.dp)) {
                Text(row.work.title,color=Color.White)
                Text((listOfNotNull(row.artist, if (row.recommended) tr("Lectores de AniList") else null) + row.genres.map { GenreTags.label(it,language) }).joinToString(" · "),
                    color=Color.LightGray,style=MaterialTheme.typography.bodySmall)
            }
        }
    } }
}
