package com.osorio.freemanga

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

@Composable
internal fun AutoPage(active: Boolean, ready: Boolean, pageKey: Any?, closeToEnd: () -> Boolean, load: () -> Unit) {
    val atEnd by rememberUpdatedState(closeToEnd)
    val next by rememberUpdatedState(load)
    LaunchedEffect(active, ready, pageKey) {
        if (active && ready) {
            do {
                snapshotFlow { atEnd() }.first { it }
                delay(130)
            } while (!atEnd())
            next()
        }
    }
}

internal fun LazyListState.nearEnd(buffer: Int = 5): Boolean = with(layoutInfo) {
    totalItemsCount == 0 || (visibleItemsInfo.lastOrNull()?.index ?: -1) >= totalItemsCount - buffer
}

internal fun LazyGridState.nearEnd(buffer: Int = 15): Boolean = with(layoutInfo) {
    totalItemsCount == 0 || (visibleItemsInfo.lastOrNull()?.index ?: -1) >= totalItemsCount - buffer
}

@Composable
internal fun EndOfResults(color: Color = LocalContentColor.current) {
    Box(Modifier.fillMaxWidth().padding(vertical = 22.dp), contentAlignment = Alignment.Center) {
        val label = tr("Fin de los resultados")
        Canvas(Modifier.size(32.dp).semantics { contentDescription = label }) {
            val d = size.width / 32f
            val tint = color.copy(alpha = .62f)
            fun point(x: Float, y: Float) = Offset(x * d, y * d)
            drawPath(Path().apply { moveTo(16 * d, 2 * d); lineTo(30 * d, 29 * d); lineTo(2 * d, 29 * d); close() },
                tint, style = Stroke(1.8f * d, join = StrokeJoin.Round))
            drawCircle(tint, 1.75f * d, point(17.8f, 11.1f))
            drawPath(Path().apply {
                moveTo(20.7f * d, 16.8f * d)
                lineTo(15.0f * d, 14.1f * d)
                lineTo(11.2f * d, 17.0f * d)
                moveTo(15.0f * d, 14.1f * d)
                lineTo(17.0f * d, 19.3f * d)
                lineTo(21.0f * d, 22.4f * d)
                moveTo(17.0f * d, 19.3f * d)
                lineTo(12.0f * d, 22.1f * d)
            }, tint, style = Stroke(1.65f * d, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawLine(tint, point(10f, 25f), point(23f, 25f), 1.2f * d, StrokeCap.Round)
        }
    }
}
