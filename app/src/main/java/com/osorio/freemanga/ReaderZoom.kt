package com.osorio.freemanga

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput

internal class ReaderZoom {
    var scale by mutableFloatStateOf(1f)
        private set
    var offset by mutableStateOf(Offset.Zero)
        private set

    fun transform(factor: Float, focus: Offset, pan: Offset, width: Float, height: Float) {
        val next = (scale * factor).coerceIn(1f,4f)
        if (next == 1f) {
            scale = 1f
            offset = Offset.Zero
            return
        }
        val ratio = next / scale
        val projected = focus + (offset - focus) * ratio + pan
        val x = width * (next - 1f) / 2
        val y = height * (next - 1f) / 2
        offset = Offset(projected.x.coerceIn(-x,x),projected.y.coerceIn(-y,y))
        scale = next
    }
}

internal fun Modifier.readerZoom(state: ReaderZoom, enabled: Boolean) = pointerInput(state,enabled) {
    if (!enabled) return@pointerInput
    var lastTap = -1L
    var tapPosition = Offset.Zero
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed=false,pass=PointerEventPass.Initial)
        var tap = true
        var captured = state.scale > 1f
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val count = event.changes.count { it.pressed }
            val first = event.changes.first()
            if (count >= 2 || (first.position - down.position).getDistance() > viewConfiguration.touchSlop) tap = false
            if (count >= 2) captured = true
            if (captured) {
                val focus = event.calculateCentroid(useCurrent=false)
                if (focus != Offset.Unspecified) state.transform(event.calculateZoom(),
                    focus - Offset(size.width / 2f,size.height / 2f),event.calculatePan(),
                    size.width.toFloat(),size.height.toFloat())
                event.changes.forEach { it.consume() }
            }
            if (count == 0) {
                if (tap && first.uptimeMillis - down.uptimeMillis < viewConfiguration.longPressTimeoutMillis) {
                    val elapsed = down.uptimeMillis - lastTap
                    if (lastTap >= 0 && elapsed in viewConfiguration.doubleTapMinTimeMillis..viewConfiguration.doubleTapTimeoutMillis &&
                        (first.position - tapPosition).getDistance() <= viewConfiguration.touchSlop * 3) {
                        val factor = if (state.scale > 1f) 1f / state.scale else 2f
                        state.transform(factor,first.position - Offset(size.width/2f,size.height/2f),Offset.Zero,
                            size.width.toFloat(),size.height.toFloat())
                        lastTap = -1L
                        first.consume()
                    } else {
                        lastTap = first.uptimeMillis
                        tapPosition = first.position
                    }
                } else lastTap = -1L
            }
        } while (event.changes.any { it.pressed })
    }
}
