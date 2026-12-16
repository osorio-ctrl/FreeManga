package com.osorio.freemanga

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlin.math.abs

internal class PageBackdrop(private val layer: GraphicsLayer) {
    var origin by mutableStateOf(Offset.Zero)
        private set

    private var recorded = false

    fun source(modifier: Modifier, frozen: Boolean = false, capture: Boolean = true) = modifier
        .onGloballyPositioned { origin = it.positionInRoot() }
        .drawWithContent {
            if (!capture) {
                recorded = false
                drawContent()
            } else {
                if (!frozen || !recorded) {
                    layer.record { this@drawWithContent.drawContent() }
                    recorded = true
                }
                drawLayer(layer)
            }
        }

    fun draw(scope: androidx.compose.ui.graphics.drawscope.DrawScope, position: Offset) = with(scope) {
        translate(origin.x - position.x, origin.y - position.y) { drawLayer(layer) }
    }
}

/** Draws the recorded page at the same screen coordinates underneath this control. */
@Composable
internal fun BlurredPage(backdrop: PageBackdrop, modifier: Modifier = Modifier, tint: Float = 0f, live: Boolean = true) {
    val background = LocalReaderTheme.current.background
    if (live && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        var position by remember { mutableStateOf(Offset.Zero) }
        Canvas(modifier.onGloballyPositioned { position = it.positionInRoot() }.blur(18.dp)) {
            backdrop.draw(this, position)
            if (tint > 0f) drawRect(background.copy(alpha = tint))
        }
    } else {
        Box(modifier.background(background.copy(alpha = (.22f + tint).coerceAtMost(1f))))
    }
}

@Composable
internal fun PageTabs(
    backdrop: PageBackdrop,
    labels: List<String>,
    icons: List<ImageVector>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    live: Boolean = true,
) {
    val background = LocalReaderTheme.current.background
    Box(modifier.fillMaxWidth()) {
        if (live) {
            Box(Modifier.matchParentSize().graphicsLayer {
                compositingStrategy = CompositingStrategy.Offscreen
            }.drawWithContent {
                drawContent()
                drawRect(Brush.verticalGradient(0f to Color.White, .50f to Color.White,
                    .83f to Color.White.copy(alpha = .40f), 1f to Color.Transparent), blendMode = BlendMode.DstIn)
            }) {
                BlurredPage(backdrop, Modifier.fillMaxSize(), tint = .14f)
            }
        } else {
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(
                0f to background.copy(alpha = .84f), .65f to background.copy(alpha = .35f),
                1f to Color.Transparent)))
        }
        Row(Modifier.statusBarsPadding().fillMaxWidth().height(60.dp).selectableGroup(),
            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            labels.forEachIndexed { index, label ->
                GlassIcon(icons[index], tr(label), selected == index, Role.Tab) { onSelect(index) }
            }
        }
    }
}

@Composable
internal fun MenuBubble(
    backdrop: PageBackdrop,
    labels: List<String>,
    icons: List<ImageVector>,
    selected: Int,
    onSelect: (Int) -> Unit,
    onStep: (Int) -> Unit,
    modifier: Modifier = Modifier,
    live: Boolean = true,
) {
    val step by rememberUpdatedState(onStep)
    Box(modifier.padding(end = 5.dp).clip(RoundedCornerShape(28.dp))
        .pointerInput(Unit) {
            var distance = 0f
            detectVerticalDragGestures(onDragStart = { distance = 0f }, onDragEnd = {
                if (abs(distance) >= 24.dp.toPx()) step(if (distance < 0f) 1 else -1)
            }) { change, amount ->
                change.consume()
                distance += amount
            }
        }) {
        BlurredPage(backdrop, Modifier.matchParentSize(), live = live)
        Column(Modifier.selectableGroup().padding(vertical = 3.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            labels.forEachIndexed { index, label ->
                GlassIcon(icons[index], tr(label), selected == index, Role.Tab) { onSelect(index) }
            }
        }
    }
}

@Composable
private fun GlassIcon(icon: ImageVector, label: String, selected: Boolean, role: Role, onClick: () -> Unit) {
    val theme = LocalReaderTheme.current
    val color by animateColorAsState(if (selected) theme.accent else theme.ink.copy(alpha = .74f), label = "icon color")
    val halo by animateFloatAsState(if (selected) .32f else 0f, label = "icon glow")
    Box(Modifier.size(48.dp).selectable(selected, role = role, onClick = onClick), contentAlignment = Alignment.Center) {
        if (halo > 0f) Canvas(Modifier.matchParentSize()) {
            val radius = size.minDimension * .49f
            drawCircle(Brush.radialGradient(listOf(theme.accent.copy(alpha = halo), Color.Transparent),
                center = center, radius = radius), radius = radius)
        }
        Icon(icon, label, tint = color, modifier = Modifier.size(24.dp))
    }
}
