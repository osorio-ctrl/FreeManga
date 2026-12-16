package com.osorio.freemanga

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import kotlin.math.abs

internal class ChapterPull(private val threshold: Float) {
    var distance by mutableFloatStateOf(0f)
        private set

    val fraction get() = (abs(distance) / threshold).coerceIn(0f, 1f)

    fun push(delta: Float, previous: Boolean, next: Boolean): Float {
        val before = distance
        distance = if (before * delta < 0f) {
            if (before > 0f) (before + delta).coerceAtLeast(0f) else (before + delta).coerceAtMost(0f)
        } else when {
            delta > 0f && previous -> (before + delta).coerceAtMost(threshold * 1.35f)
            delta < 0f && next -> (before + delta).coerceAtLeast(-threshold * 1.35f)
            else -> before
        }
        return distance - before
    }

    fun release(): Int {
        val direction = when {
            distance >= threshold -> -1
            distance <= -threshold -> 1
            else -> 0
        }
        distance = 0f
        return direction
    }

    fun cancel() { distance = 0f }

    fun connection(previous: () -> Boolean, next: () -> Boolean, onChapter: (Int) -> Unit) =
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
                if (source == NestedScrollSource.UserInput && distance * available.y < 0f)
                    Offset(0f, push(available.y, previous(), next())) else Offset.Zero

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
                if (source == NestedScrollSource.UserInput) Offset(0f, push(available.y, previous(), next()))
                else Offset.Zero

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (distance == 0f) return Velocity.Zero
                val move = release()
                if (move != 0) onChapter(move)
                return available
            }
        }
}
