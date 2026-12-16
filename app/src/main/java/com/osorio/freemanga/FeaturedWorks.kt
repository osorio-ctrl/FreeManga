package com.osorio.freemanga

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.imageLoader
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlin.math.abs

internal object PopularLoop {
    const val count = 20_001
    const val midpoint = count / 2
    fun index(page: Int, size: Int): Int = Math.floorMod(page - midpoint, size)
    fun center(index: Int): Int = midpoint + index
}

@Composable
internal fun FeaturedWorks(
    ranked: List<Work>, active: Boolean, enabled: Set<String>, pagesRead: Int, harvested: Int, showHarvest: Boolean, onHarvestShown: () -> Unit, isSaved: (Work) -> Boolean, onOpen: (Work) -> Unit, onSave: (Work) -> Unit,
) {
    var works by remember(enabled) { mutableStateOf(emptyList<Work>()) }
    val available = remember(ranked, enabled) { ranked.filter { ContentPreferences.allows(it, enabled) } }
    val current = remember(available) { available.associateBy(CatalogStore::workKey) }
    LaunchedEffect(available, active) {
        works = if (!active) available else
            (works.mapNotNull { current[CatalogStore.workKey(it)] } + available).distinctBy(CatalogStore::workKey)
    }
    val deck = remember(current, works, available) {
        val ordered = if (works.isEmpty()) available else works
        ordered.mapNotNull { current[CatalogStore.workKey(it)] }
    }
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    Box(Modifier.fillMaxWidth().height(if (deck.isEmpty()) 305.dp else 447.dp)) {
        MangoCanopy(Modifier.fillMaxWidth().height(342.dp).graphicsLayer {
                compositingStrategy = CompositingStrategy.Offscreen
            }.drawWithContent {
                drawContent()
                drawRect(Brush.verticalGradient(
                    0f to Color.White, .54f to Color.White,
                    .87f to Color.White.copy(alpha = .42f), 1f to Color.Transparent,
                ), blendMode = BlendMode.DstIn)
            }, active && lifecycle.isAtLeast(Lifecycle.State.RESUMED), harvested, pagesRead, showHarvest, onHarvestShown)
        if (deck.isNotEmpty()) Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
            val state = key(deck.size > 1) { rememberPagerState(initialPage = if (deck.size > 1) PopularLoop.midpoint else 0) {
                if (deck.size > 1) PopularLoop.count else 1
            } }
            val dragged by state.interactionSource.collectIsDraggedAsState()
            val context = LocalContext.current
            val layoutDensity = LocalDensity.current
            BoxWithConstraints(Modifier.fillMaxWidth().height(224.dp)) {
                val width = (maxWidth * .46f).coerceIn(105.dp, 174.dp)
                val size = with(layoutDensity) { width.roundToPx() to 203.dp.roundToPx() }
                LaunchedEffect(deck, state.settledPage, size, active) {
                    if (!active) return@LaunchedEffect
                    val page = state.settledPage
                    val preload = (-2..3).map { deck[PopularLoop.index(page + it, deck.size)] }.distinctBy(Work::url)
                    preload.chunked(3).forEach { batch ->
                        coroutineScope {
                            batch.map { work -> async {
                                val model = workCoverRequest(context, work, size) ?: return@async
                                val loader = if (work.source == "MangaDex" && work.cover != null)
                                    CoverCache.mangaDexImages(context) else context.imageLoader
                                loader.execute(model)
                            } }.awaitAll()
                        }
                    }
                }
                LaunchedEffect(active, dragged, deck, lifecycle) {
                    if (!active || dragged || deck.size < 2 || !lifecycle.isAtLeast(Lifecycle.State.RESUMED)) return@LaunchedEffect
                    while (true) {
                        delay(4_600)
                        if (state.isScrollInProgress) continue
                        val page = state.settledPage
                        if (page < deck.size * 2 || page >= PopularLoop.count - deck.size * 2) {
                            state.scrollToPage(PopularLoop.center(PopularLoop.index(page, deck.size)))
                        }
                        state.animateScrollToPage(state.settledPage + 1, animationSpec = tween(760, easing = FastOutSlowInEasing))
                    }
                }
                HorizontalPager(state = state, pageSize = PageSize.Fixed(width),
                    contentPadding = PaddingValues(horizontal = ((maxWidth - width) / 2).coerceAtLeast(0.dp)),
                    pageSpacing = (-8).dp, beyondViewportPageCount = 2, userScrollEnabled = deck.size > 1,
                    flingBehavior = PagerDefaults.flingBehavior(state, snapAnimationSpec = tween(320, easing = FastOutSlowInEasing)),
                    modifier = Modifier.fillMaxSize()) { page ->
                    val work = deck[PopularLoop.index(page, deck.size)]
                    Box(Modifier.fillMaxWidth().height(203.dp).zIndex(if (page == state.currentPage) 1f else 0f)
                        .graphicsLayer {
                            val offset = ((page - state.currentPage) - state.currentPageOffsetFraction).coerceIn(-1.6f, 1.6f)
                            val distance = abs(offset).coerceIn(0f, 1f)
                            scaleX = 1f - .17f * distance
                            scaleY = scaleX
                            rotationZ = offset * 4f
                            rotationY = -offset * 13f
                            cameraDistance = 14f * density
                            translationY = 10.dp.toPx() * distance
                        }) {
                        WorkCover(work, Modifier.fillMaxSize(), isSaved(work), { onOpen(work) }, { onSave(work) }, imageSize = size)
                    }
                }
            }
            PopularTrophy(harvested)
        }
    }
}

@Composable
private fun PopularTrophy(harvested: Int) {
    val gold = Color(0xFFC19039)
    Row(Modifier.fillMaxWidth().height(43.dp), horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically) {
        Palm(gold)
        Icon(Icons.Outlined.EmojiEvents, tr("Obras populares"), Modifier.size(31.dp), tint = gold)
        Palm(gold, mirror = true)
        androidx.compose.material3.Text("🥭 $harvested", Modifier.padding(start = 13.dp),
            color = LocalReaderTheme.current.ink, style = androidx.compose.material3.MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun Palm(color: Color, mirror: Boolean = false) {
    Canvas(Modifier.size(33.dp, 30.dp).graphicsLayer { scaleX = if (mirror) -1f else 1f }) {
        val d = size.width / 33f
        val stem = Path().apply { moveTo(28 * d, 25 * d); quadraticTo(9 * d, 24 * d, 7 * d, 4 * d) }
        drawPath(stem, color, style = androidx.compose.ui.graphics.drawscope.Stroke(1.15f * d))
        listOf(7f to 8f, 10f to 13f, 14f to 19f, 20f to 23f).forEachIndexed { i, (x, y) ->
            val point = Offset(x * d, y * d)
            rotate(-40f - i * 2f, point) {
                drawOval(color, Offset(point.x - 7f * d, point.y - 1.8f * d),
                    androidx.compose.ui.geometry.Size(7f * d, 3.6f * d))
            }
            rotate(40f - i * 2f, point) {
                drawOval(color, Offset(point.x, point.y - 1.7f * d),
                    androidx.compose.ui.geometry.Size(7f * d, 3.4f * d))
            }
        }
    }
}
