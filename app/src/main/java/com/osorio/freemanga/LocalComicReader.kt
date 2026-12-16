package com.osorio.freemanga

import android.net.Uri
import android.os.Build
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.ViewTreeObserver
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.semantics.clearAndSetSemantics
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
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

internal data class ReaderEdition(val work: Work, val label: String)

@Composable
internal fun LocalComicReader(
    pages: List<Uri>, credit: String = "", progressKey: String? = null, referer: String? = null,
    title: String = "", chapter: ChapterLink? = null, chapters: List<ChapterLink> = emptyList(),
    editions: List<ReaderEdition> = emptyList(), work: Work? = null, onSource: (String) -> Unit = {},
    loading: Boolean = false, error: String? = null, indexNotice: String? = null, onRefreshIndex:(()->Unit)?=null,
    onChapter: (ChapterLink) -> Unit = {}, onEdition: (Work) -> Unit = {}, onRetry: () -> Unit = {}, onOpenPublishedReader: (() -> Unit)? = null,
    externalChapters:List<PublishedExternalChapter> = emptyList(),
    onExternalChapter:(PublishedExternalChapter)->Unit={},
    selectedReaderLanguage:String?=null,languageSearching:Boolean=false,languageSearchIncomplete:Boolean=false,onReaderLanguage:(String)->Unit={},
    loadingContent: (@Composable () -> Unit)? = null,
    onReadStarted: () -> Unit = {}, onPageRead: (Int, Int) -> Unit = { _, _ -> }, onClose: () -> Unit
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("reading-progress", 0) }
    var mode by remember { mutableStateOf(prefs.getString("view-mode", "vertical") ?: "vertical") }
    var menuOpen by remember { mutableStateOf(false) }
    var commentsTarget by remember(work?.url){mutableStateOf<Work?>(null)}
    val progress by animateFloatAsState(if(menuOpen)1f else 0f,
        animationSpec=tween(280,easing=FastOutSlowInEasing),label="reader-menu")
    val menuActionLabel=tr("Abrir menú de lectura")
    val openMenu = { menuOpen=true }
    val closeMenu = { menuOpen=false }
    val nextChapter=remember(chapter,chapters){ChapterTimeline.next(chapter,chapters)}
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
        BackHandler(menuOpen || commentsTarget != null) {
            if (commentsTarget != null) commentsTarget = null else closeMenu()
        }
        val menuVisible=menuOpen||progress>0f
        Box(Modifier.fillMaxSize().background(Color(0xFF171511))
            .readerMenuGesture(menuOpen,mode,openMenu,closeMenu)
            .semantics {
                customActions=listOf(CustomAccessibilityAction(menuActionLabel){openMenu();true})
            }) {
            // Blur only the manga layer. Controls remain sharp, with no drawer surface.
            Box(Modifier.fillMaxSize()
                .then(if(menuVisible)Modifier.clearAndSetSemantics{} else Modifier)
                .blur((24f*progress).dp),contentAlignment=Alignment.Center) {
                when {
                    loading -> {
                        loadingContent?.invoke()
                        Box(Modifier.fillMaxSize().background(Color(0xFF171511)), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                    error != null -> Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(20.dp)) {
                        if(title.isNotBlank())Text(title,color=Color.White,style=MaterialTheme.typography.titleLarge)
                        Text(error, color = Color.White,modifier=Modifier.padding(vertical=12.dp))
                        if(editions.isNotEmpty()||chapters.isNotEmpty())TextButton(onClick=openMenu){Text(tr("Elegir fuente o capítulo"),color=Color.White)}
                        if (onOpenPublishedReader != null) TextButton(onClick = onOpenPublishedReader) {
                            Text(tr("Abrir lector original"), color = Color.White)
                        }
                        TextButton(onClick = onRetry) { Text(tr("Reintentar"), color = Color.White) }
                        TextButton(onClick = onClose) { Text(tr("Salir"), color = Color.White) }
                    }
                    pages.isEmpty() -> Text(tr("No hay páginas disponibles"),color=Color.White)
                    pages.isNotEmpty() -> key(progressKey, pages) {
                        ReaderPages(pages, referer, progressKey, mode, !menuVisible&&commentsTarget==null, onReadStarted, onPageRead, nextChapter, onChapter)
                    }
                }
            }
            if(menuVisible){
                // Full-screen scrim is uniform, not a rectangular or rounded menu container.
                Box(Modifier.matchParentSize()
                    .background(Color.Black.copy(alpha=.78f*progress))
                    .clickable(interactionSource=remember{MutableInteractionSource()},indication=null,onClick=closeMenu))
                val ink=Color(0xFFF8F5EF)
                val accent=Color(0xFFF0D9BC)
                MaterialTheme(colorScheme=MaterialTheme.colorScheme.copy(
                    primary=accent,onSurface=ink,onBackground=ink,onSurfaceVariant=ink.copy(alpha=.82f),
                    secondaryContainer=Color(0xFF45413D),onSecondaryContainer=ink,
                    surface=Color(0xFF292725),outline=ink.copy(alpha=.45f))){
                    CompositionLocalProvider(LocalContentColor provides ink){
                        Box(Modifier.fillMaxSize().graphicsLayer {
                            alpha=progress
                            translationX=-18.dp.toPx()*(1f-progress)
                        }){
                            ReaderMenu(title,credit,mode,chapter,chapters,editions,work,onSource,indexNotice,onRefreshIndex,externalChapters,onExternalChapter,selectedReaderLanguage,languageSearching,languageSearchIncomplete,onReaderLanguage,{
                                mode=it
                                prefs.edit().putString("view-mode",it).apply()
                                closeMenu()
                            },{onChapter(it);closeMenu()},{onEdition(it);closeMenu()},closeMenu,onClose,
                                onComments={target->commentsTarget=target})
                        }
                    }
                }
            }
            commentsTarget?.let { target ->
                Box(Modifier.matchParentSize().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}) {
                    WorkCommentsPanel(target, editions.map { it.work }, onClose = { commentsTarget = null })
                }
            }
        }
    }
}

/** Open from anywhere with a right swipe in vertical reading. In paged modes a
 * two-finger horizontal swipe preserves the one-finger page-turn gesture. */
private fun Modifier.readerMenuGesture(open:Boolean,mode:String,onOpen:()->Unit,onClose:()->Unit)=
    pointerInput(open,mode){
        awaitEachGesture {
            val first=awaitFirstDown(requireUnconsumed=false,pass=PointerEventPass.Initial)
            var dx=0f;var dy=0f;var multi=false;var handled=false;var vertical=false
            val edge=first.position.x<=28.dp.toPx()
            do{
                val event=awaitPointerEvent(PointerEventPass.Initial)
                val active=event.changes.filter{it.pressed}
                if(active.size>=2)multi=true
                val change=event.changes.firstOrNull{it.id==first.id}
                if(change!=null&&!handled&&!vertical){
                    val delta=change.positionChange()
                    dx+=delta.x;dy+=delta.y
                    if(abs(dy)>20.dp.toPx()&&abs(dy)>abs(dx)*1.3f)vertical=true
                    val allowed=open||mode=="vertical"||edge||multi
                    if(allowed&&abs(dx)>32.dp.toPx()&&abs(dx)>abs(dy)*1.65f&&
                        ((open&&dx<0)||(!open&&dx>0))){
                        event.changes.forEach{it.consume()}
                        handled=true
                        if(open)onClose() else onOpen()
                    }
                }else if(handled)event.changes.forEach{it.consume()}
            }while(event.changes.any{it.pressed})
        }
    }

@Composable private fun ReaderPages(
    pages: List<Uri>, referer: String?, progressKey: String?, mode: String, qualify: Boolean, onReadStarted: () -> Unit, onPageRead: (Int, Int) -> Unit,
    nextChapter:ChapterLink?,onNext:(ChapterLink)->Unit
) {
    val context = LocalContext.current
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
                    if(pages[i].scheme=="https")context.imageLoader.execute(readerRequest(context,pages[i],referer,displayWidth,0))
                }
            }
    }
    if (vertical) {
        // Track the real touch gesture. Filling the ring only arms the action.
        // No navigation from nested scroll, inertia, or a cancelled gesture.
        val threshold=with(LocalDensity.current){136.dp.toPx()}
        val maxStretch=with(LocalDensity.current){112.dp.toPx()}
        var pulled by remember(nextChapter){mutableFloatStateOf(0f)}
        var touching by remember(nextChapter){mutableStateOf(false)}
        var multiTouch by remember(nextChapter){mutableStateOf(false)}
        var dispatched by remember(nextChapter){mutableStateOf(false)}
        val canContinue by rememberUpdatedState(qualify&&lifecycleState.isAtLeast(Lifecycle.State.RESUMED)&&nextChapter!=null)
        val advance by rememberUpdatedState(onNext)
        val connection=remember(scroll,nextChapter,threshold){
            object:NestedScrollConnection{
                override fun onPreScroll(available:Offset,source:NestedScrollSource):Offset{
                    if(source!=NestedScrollSource.UserInput||!touching||dispatched||multiTouch)return Offset.Zero
                    if(available.y>0f&&pulled>0f){
                        val back=minOf(available.y,pulled)
                        pulled-=back
                        return Offset(0f,back)
                    }
                    return Offset.Zero
                }
                override fun onPostScroll(consumed:Offset,available:Offset,source:NestedScrollSource):Offset{
                    if(source!=NestedScrollSource.UserInput||!touching||multiTouch||!canContinue||dispatched||
                        scroll.canScrollForward||pages.lastIndex !in loaded||available.y>=0f)return Offset.Zero
                    // Resist further travel once armed, while allowing reversal before release.
                    pulled=(pulled-available.y).coerceAtMost(threshold)
                    return Offset(0f,available.y)
                }
                override suspend fun onPreFling(available:Velocity):Velocity{
                    // The finger-release observer owns confirmation; never commit on a fling.
                    return if(pulled>0f||dispatched)Velocity(0f,available.y)else Velocity.Zero
                }
            }
        }
        LaunchedEffect(canContinue){if(!canContinue){pulled=0f;touching=false}}
        val fraction=(pulled/threshold).coerceIn(0f,1f)
        val fill by animateFloatAsState(fraction,
            if(touching)snap() else tween(160),label="next chapter pull")
        // A damped edge stretch follows the finger, then springs back if the
        // reader lets go before the ring is full. At other edges LazyColumn keeps
        // its normal Android overscroll behavior.
        val stretch by animateFloatAsState(maxStretch*(1f-(1f-fraction)*(1f-fraction)),
            if(touching)snap() else spring(dampingRatio=Spring.DampingRatioNoBouncy,
                stiffness=Spring.StiffnessMediumLow),label="reader edge stretch")
        Box(Modifier.fillMaxSize().clipToBounds().nestedScroll(connection)
            .pointerInput(nextChapter,threshold){
                try{
                    awaitEachGesture{
                        val down=awaitFirstDown(requireUnconsumed=false,pass=PointerEventPass.Initial)
                        touching=true;multiTouch=false;pulled=0f
                        do{
                            val event=awaitPointerEvent(PointerEventPass.Final)
                            if(event.changes.count{it.pressed||it.previousPressed}>1){
                                multiTouch=true;pulled=0f
                            }
                            val finger=event.changes.firstOrNull{it.id==down.id}
                            if(finger!=null&&finger.previousPressed&&!finger.pressed){
                                val target=nextChapter
                                val confirmed=!multiTouch&&canContinue&&!dispatched&&target!=null&&
                                    !scroll.canScrollForward&&pages.lastIndex in loaded&&pulled>=threshold
                                touching=false;pulled=0f
                                if(confirmed&&target!=null){
                                    dispatched=true
                                    advance(target)
                                }
                            }
                        }while(event.changes.any{it.pressed})
                        touching=false;pulled=0f
                    }
                }finally{touching=false;pulled=0f}
            }){
            LazyColumn(Modifier.fillMaxSize().graphicsLayer{translationY=-stretch}, state = scroll) {
                itemsIndexed(pages) { index, uri ->
                    ComicPanel(uri, index, referer, displayWidth, Modifier.fillMaxWidth().aspectRatio(loaded[index] ?: .7f),
                        onLoaded = { loaded[index] = it })
                }
            }
            if(fill>0f&&nextChapter!=null){
                val theme=LocalReaderTheme.current
                Surface(modifier=Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom=30.dp),
                    color=Color(0xE6171511),shape=androidx.compose.foundation.shape.RoundedCornerShape(24.dp)){
                    Column(Modifier.padding(horizontal=24.dp,vertical=16.dp),horizontalAlignment=Alignment.CenterHorizontally,
                        verticalArrangement=Arrangement.spacedBy(8.dp)){
                        Box(Modifier.size(54.dp),contentAlignment=Alignment.Center){
                            CircularProgressIndicator(progress={fill},modifier=Modifier.fillMaxSize(),color=theme.accent,
                                trackColor=Color.White.copy(alpha=.18f),strokeWidth=4.dp)
                            Icon(Icons.Outlined.KeyboardArrowDown,null,tint=Color.White)
                        }
                        Text(tr(if(fraction>=1f)"Suelta para continuar" else "Siguiente capítulo"),color=Color.White,style=MaterialTheme.typography.labelLarge)
                        Text(nextChapter.title.ifBlank{tr("Capítulo")+" "+nextChapter.number.orEmpty()},
                            color=Color.White.copy(alpha=.8f),style=MaterialTheme.typography.labelSmall,maxLines=1)
                    }
                }
            }
        }
    } else {
        HorizontalPager(state = pager, reverseLayout = mode == "rtl", beyondViewportPageCount = 1,
            modifier = Modifier.fillMaxSize()) { index ->
            ComicPanel(pages[index], index, referer, displayWidth, Modifier.fillMaxSize(), onLoaded = { loaded[index] = it })
        }
    }
}

@Composable private fun ComicPanel(uri: Uri, index: Int, referer: String?, width: Int, modifier: Modifier, onLoaded: (Float) -> Unit) {
    val context = LocalContext.current
    var attempt by remember(uri) { mutableIntStateOf(0) }
    var failed by remember(uri) { mutableStateOf(false) }
    var loadingPage by remember(uri){mutableStateOf(true)}
    val model = remember(uri, referer, width, attempt) {
        readerRequest(context,uri,referer,width,attempt)
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        AsyncImage(model, "Página ${index + 1}", Modifier.fillMaxSize(), contentScale = ContentScale.Fit,
            onLoading = {loadingPage=true;failed=false}, onError = { failed = true;loadingPage=false }, onSuccess = {
                failed = false
                loadingPage=false
                val image = it.result.drawable
                if (image.intrinsicWidth > 0 && image.intrinsicHeight > 0)
                    onLoaded((image.intrinsicWidth.toFloat() / image.intrinsicHeight).coerceIn(.01f, 10f))
            })
        if(loadingPage&&!failed)Column(horizontalAlignment=Alignment.CenterHorizontally){
            CircularProgressIndicator(Modifier.size(26.dp),color=Color.White,strokeWidth=2.dp)
            Text(tr("Cargando página")+" "+(index+1),color=Color.White)
        }
        if (failed) TextButton(onClick = { failed = false;loadingPage=true; attempt++ }) { Text(tr("Reintentar página")+" "+(index+1), color = Color.White) }
    }
}

@Composable private fun ReaderMenu(
    title: String, credit: String, mode: String, chapter: ChapterLink?, chapters: List<ChapterLink>,
    editions: List<ReaderEdition>, work: Work?, onSource: (String) -> Unit, indexNotice:String?,onRefreshIndex:(()->Unit)?,
    externalChapters:List<PublishedExternalChapter>,onExternalChapter:(PublishedExternalChapter)->Unit,
    selectedReaderLanguage:String?,languageSearching:Boolean,languageSearchIncomplete:Boolean,onReaderLanguage:(String)->Unit,
    onMode: (String) -> Unit, onChapter: (ChapterLink) -> Unit,
    onEdition: (Work) -> Unit, onDismiss: () -> Unit, onClose: () -> Unit,
    onComments:(Work)->Unit
) {
    val language=selectedReaderLanguage?:DiscoveryLanguage.base(chapter?.language)
    val choices=chapters.filter{language.isBlank()||DiscoveryLanguage.base(it.language)==language}
    val externalChoices=externalChapters.filter{language.isBlank()||DiscoveryLanguage.base(it.language)==language}
    var details by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    LaunchedEffect(chapter, language, choices.size,details) {
        val index = choices.indexOf(chapter)
        if (!details && index > 0) list.scrollToItem(index)
    }
    val ink=LocalContentColor.current
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal=24.dp,vertical=16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically){
            Text(title.ifBlank { tr("Lectura local") }, Modifier.weight(1f),color=ink,style=MaterialTheme.typography.titleLarge)
            IconButton(onClick=onDismiss){Icon(Icons.Outlined.Close,tr("Cerrar"),tint=ink)}
        }
        val sourceWork=work?.takeIf{chapter==null||it.source==chapter.source}?:editions.firstOrNull{it.work.source==chapter?.source}?.work?:work
        val sourceName=sourceWork?.source?:chapter?.source
        if(sourceWork!=null&&Sources.match(sourceWork.url)?.name==sourceWork.source){
            Text(sourceName.orEmpty()+" ↗",Modifier.clickable{onSource(sourceWork.url)}.padding(vertical=5.dp),
                color=ink,textDecoration=TextDecoration.Underline,style=MaterialTheme.typography.bodyMedium)
        }else if(credit.isNotBlank())Text(credit,color=ink,style=MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement=Arrangement.spacedBy(12.dp)){
            listOf(Triple("vertical","Vertical",Icons.Outlined.SwapVert),
                Triple("ltr","Por página",Icons.Outlined.ArrowForward),
                Triple("rtl","Manga",Icons.Outlined.ArrowBack)).forEach{(id,label,icon)->
                IconButton(onClick={onMode(id)},colors=IconButtonDefaults.iconButtonColors(
                    containerColor=if(mode==id)ink.copy(alpha=.17f)else Color.Transparent,
                    contentColor=if(mode==id)MaterialTheme.colorScheme.primary else ink)){
                    Icon(icon,tr(label))
                }
            }
        }
        if(work!=null)Row(horizontalArrangement=Arrangement.spacedBy(18.dp)){
            TextButton(onClick={details=false}){Text(tr("Capítulos"),color=if(!details)MaterialTheme.colorScheme.primary else ink)}
            TextButton(onClick={details=true}){Text(tr("Detalles"),color=if(details)MaterialTheme.colorScheme.primary else ink)}
            sourceWork?.let{target->
                TextButton(onClick={onComments(target)}){Text(tr("Comentarios"),color=ink)}
            }
        }
        if (editions.size > 1) {
            var expanded by remember { mutableStateOf(false) }
            Box {
                OutlinedButton(onClick = { expanded = true }) { Text(tr("Fuente")+" · "+(chapter?.source ?: editions.first().work.source)) }
                DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                    editions.forEach { edition ->
                        DropdownMenuItem(text = { Text(edition.label) }, onClick = { expanded = false; onEdition(edition.work) })
                    }
                }
            }
        }
        if(!details&&indexNotice!=null){
            Text(tr("Listado incompleto")+" · "+indexNotice.substringAfter(": "),color=ink,style=MaterialTheme.typography.bodySmall)
        }
        if(work!=null){
            Row(horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically){
                listOf("en" to "🇺🇸","es" to "🇻🇪","pt" to "🇧🇷").forEach{(code,flag)->
                    val selected=language==code
                    val accessibility=tr(when(code){"en"->"Inglés";"pt"->"Portugués";else->"Español"})
                    IconButton(onClick={details=false;onReaderLanguage(code)},
                        modifier=Modifier.size(48.dp).semantics{contentDescription=accessibility;this.selected=selected},
                        colors=IconButtonDefaults.iconButtonColors(containerColor=if(selected)ink.copy(alpha=.20f)else Color.Transparent)){
                        Text(flag,style=MaterialTheme.typography.headlineSmall)
                    }
                }
                if(languageSearching)CircularProgressIndicator(Modifier.size(18.dp),strokeWidth=2.dp)
                else if (!details && onRefreshIndex != null) TextButton(onClick = onRefreshIndex) {
                    Text(tr("Actualizar capítulos"))
                }
            }
        }
        if(details&&sourceWork!=null){
            LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(12.dp)){
                item{
                    Row(horizontalArrangement=Arrangement.spacedBy(14.dp)){
                        sourceWork.cover?.takeIf(PublishedImages::validUrl)?.let{cover->
                            AsyncImage(cover,tr("Portada"),Modifier.width(112.dp).aspectRatio(2f/3f),contentScale=ContentScale.Fit)
                        }
                        Column(Modifier.weight(1f)){
                            if(sourceWork.artists.isNotEmpty()){
                                Text(tr("Autor / artista"),color=ink,style=MaterialTheme.typography.labelMedium)
                                Text(sourceWork.artists.joinToString(", "),color=ink)
                            }
                            if(sourceWork.category.isNotBlank())Text(sourceWork.category,color=ink)
                            sourceWork.language?.let{Text(tr("Idioma")+" · "+it,color=ink)}
                        }
                    }
                }
                item{Text(tr("Sinopsis"),color=ink,style=MaterialTheme.typography.titleMedium)
                    Text(sourceWork.synopsis?.takeIf{it.isNotBlank()}?:tr("Sin información publicada"),color=ink)}
                item{Text(tr("Géneros y etiquetas"),color=ink,style=MaterialTheme.typography.titleMedium)
                    Text(sourceWork.genres.joinToString(" · ").ifBlank{tr("Sin información publicada")},color=ink)}
            }
        }else if (choices.isNotEmpty()||externalChoices.isNotEmpty()) {
            Text(tr("Capítulos"),color=ink,style=MaterialTheme.typography.titleMedium)
            LazyColumn(Modifier.weight(1f), state = list) {
                // Sort all editions together by published chapter number, then by source.
                val entries=(choices.map{it to null}+externalChoices.map{null to it}).sortedWith(
                    compareBy<Pair<ChapterLink?,PublishedExternalChapter?>>{
                        ChapterOrder.numeric(it.first?.number?:it.second?.number)==null
                    }.thenBy{ChapterOrder.numeric(it.first?.number?:it.second?.number)?:java.math.BigDecimal.ZERO}
                        .thenBy{ChapterOrder.numeric(it.first?.volume?:it.second?.volume)?:java.math.BigDecimal.ZERO}
                        .thenBy{it.first?.source?:PublishedExternalReader.provider(it.second!!.url)})
                items(entries,key={entry->entry.first?.let{CatalogPolicy.chapterKey(it)}?:"external:"+entry.second!!.url}){entry->
                    val item=entry.first
                    val external=entry.second
                    if(item!=null){
                        TextButton(onClick={onChapter(item)},modifier=Modifier.fillMaxWidth()){
                            Column(Modifier.weight(1f)){
                                Text(item.number?.let{tr("Capítulo")+" "+it}?:item.title,
                                    color=if(item==chapter)MaterialTheme.colorScheme.primary else ink)
                                Text(listOfNotNull(item.source, item.volume?.let { tr("Volumen") + " " + it }, item.title.takeIf { it.isNotBlank() }).joinToString(" · "),
                                    style=MaterialTheme.typography.labelSmall,color=ink.copy(alpha=.75f))
                            }
                        }
                    }else if(external!=null){
                        TextButton(onClick={onExternalChapter(external)},modifier=Modifier.fillMaxWidth()){
                            Column(Modifier.weight(1f)){
                                Text(external.number?.let{tr("Capítulo")+" "+it}?:external.title,color=ink)
                                Text(PublishedExternalReader.provider(external.url)+" ↗",style=MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }else{
            if(work!=null&&!languageSearching)Text(tr(if(languageSearchIncomplete)"Búsqueda incompleta. Toca la bandera para reintentar." else "No se encontraron capítulos en las fuentes consultadas"),color=ink,style=MaterialTheme.typography.bodySmall)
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
