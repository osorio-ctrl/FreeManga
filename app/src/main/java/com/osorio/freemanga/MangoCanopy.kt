package com.osorio.freemanga

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import java.time.LocalTime
import kotlin.math.*
import kotlin.random.Random
import kotlinx.coroutines.delay

private data class Leaf(val x: Float, val y: Float, val length: Float, val angle: Float, val shade: Int, val phase: Float)
private data class Fruit(val x: Float, val y: Float, val width: Float, val angle: Float, val shade: Float)
private data class Gleam(val x: Float, val y: Float, val size: Float, val phase: Float)

private val orchardLeaf = Path().apply {
    moveTo(0f, 0f); cubicTo(11f, -10f, 41f, -15f, 67f, -2f)
    cubicTo(75f, 2f, 83f, 3f, 100f, -1f)
    cubicTo(87f, 3f, 81f, 13f, 58f, 16f)
    cubicTo(35f, 19f, 13f, 10f, 0f, 0f); close()
}
private val orchardMango = Path().apply {
    moveTo(5f, 3f); cubicTo(23f, 7f, 47f, 25f, 49f, 53f)
    cubicTo(55f, 78f, 31f, 120f, 3f, 127f)
    cubicTo(-15f, 133f, -38f, 114f, -46f, 94f)
    cubicTo(-58f, 64f, -43f, 28f, -26f, 13f)
    cubicTo(-14f, 3f, -9f, 0f, 5f, 3f); close()
}
private val branch = Path().apply {
    moveTo(423f, -20f); cubicTo(400f, 56f, 356f, 96f, 322f, 146f)
    cubicTo(297f, 184f, 284f, 228f, 264f, 285f)
    cubicTo(244f, 329f, 198f, 360f, 125f, 391f)
}
private val branchFork = Path().apply {
    moveTo(316f, 154f); cubicTo(254f, 138f, 229f, 100f, 193f, 68f)
    cubicTo(171f, 52f, 131f, 44f, 102f, 36f)
    moveTo(289f, 221f); cubicTo(333f, 216f, 370f, 252f, 437f, 266f)
    moveTo(260f, 285f); cubicTo(210f, 263f, 165f, 246f, 96f, 261f)
    moveTo(389f, 44f); cubicTo(431f, 65f, 453f, 81f, 478f, 100f)
}
private val branchesBehind = Path().apply {
    moveTo(-21f, 379f); cubicTo(88f, 343f, 91f, 295f, 126f, 235f)
    moveTo(469f, 364f); cubicTo(423f, 285f, 464f, 194f, 421f, 155f)
    moveTo(220f, 392f); cubicTo(151f, 324f, 108f, 314f, 37f, 315f)
}
private val cloud = Path().apply {
    moveTo(2f, 29f); cubicTo(13f, 18f, 30f, 17f, 39f, 21f); cubicTo(49f, 2f, 70f, 2f, 83f, 14f)
    cubicTo(88f, 7f, 101f, 8f, 108f, 18f); cubicTo(118f, 13f, 134f, 20f, 140f, 32f)
    cubicTo(109f, 39f, 82f, 35f, 60f, 38f); cubicTo(45f, 41f, 13f, 39f, 2f, 29f); close()
}
private val palette = listOf(
    0xFF274C25 to 0xFF6E8A36, 0xFF315627 to 0xFF94A945, 0xFF183F35 to 0xFF548348,
    0xFF466224 to 0xFFABAC4A, 0xFF204A32 to 0xFF607F42, 0xFF3C672F to 0xFFB1AE52
).map { Color(it.first) to Color(it.second) }

@Composable
internal fun MangoCanopy(modifier: Modifier, active: Boolean, harvested: Int, pages: Int,
    showHarvest: Boolean, onHarvestShown: () -> Unit) {
    var frame by remember { mutableFloatStateOf(0f) }
    var time by remember { mutableStateOf(LocalTime.now()) }
    var fallStart by remember { mutableFloatStateOf(-10f) }
    val light = remember(time) { lightAt(time) }
    val fruit = remember { listOf(
        Fruit(329f, 108f, .81f, -23f, .18f), Fruit(255f, 175f, .69f, 11f, .6f),
        Fruit(321f, 194f, .91f, -15f, .35f), Fruit(412f, 225f, .65f, 27f, .7f),
        Fruit(109f, 283f, .49f, 7f, .85f), Fruit(50f, 300f, .48f, 39f, .4f),
        Fruit(207f, 283f, .41f, -12f, .8f)
    ) }
    val leaves = remember { makeLeaves() }
    val stars = remember {
        val rng = Random(93)
        List(56) { Gleam(rng.nextFloat() * 430, rng.nextFloat() * 280, .4f + rng.nextFloat() * 1.6f, rng.nextFloat() * 6f) }
    }
    val texture = remember {
        val rng = Random(193)
        List(90) { Gleam(rng.nextFloat() * 87f - 44f, 14f + rng.nextFloat() * 108f, .25f + rng.nextFloat() * 1.15f, rng.nextFloat()) }
            .filter { ((it.x + 2) / 43).pow(2) + ((it.y - 65) / 58).pow(2) < .87f }
    }
    LaunchedEffect(active) {
        if (active) while (true) {
            frame += .033f
            if (frame % 2f < .034f) time = LocalTime.now()
            delay(33)
        }
    }
    LaunchedEffect(showHarvest, active) {
        if (active && showHarvest) {
            fallStart = frame
            onHarvestShown()
        }
    }
    val description = tr("Árbol de mango") + " · " + tr("%s mangos cosechados").format(harvested)
    Canvas(modifier.semantics { contentDescription = description }) {
        val progress = (pages % PagesPerMango).toFloat() / PagesPerMango
        val f = frame
        val falling = (f - fallStart) / 1.4f
        drawRect(Brush.verticalGradient(light.sky))
        scale(size.width / 430f, size.height / 350f, Offset.Zero) {
            if (light.night > .06f) stars.forEach {
                drawCircle(Color(0xFFFFF3CD).copy(alpha = light.night * (.6f + .4f * sin(f * 2 + it.phase))),
                    it.size, Offset(it.x, it.y))
            }
            drawClouds(f, light.night)
            val lit = (.48f + light.day * .52f)
            drawPath(branchesBehind, Color(0xFF456734).copy(alpha = .48f), style = Stroke(6f, cap = StrokeCap.Round))
            leaves.take(27).forEach { leaf(it, f, lit * .86f) }
            drawPath(branch, Color(0xFF372416), style = Stroke(14f, cap = StrokeCap.Round))
            drawPath(branch, Brush.linearGradient(listOf(Color(0xFF997344), Color(0xFF4B2B1D), Color(0xFF87603E))),
                style = Stroke(8f, cap = StrokeCap.Round))
            drawPath(branchFork, Color(0xFF563720), style = Stroke(5f, cap = StrokeCap.Round))
            drawPath(branchFork, Color(0xFFB99554).copy(alpha = .54f), style = Stroke(1.3f, cap = StrokeCap.Round))
            leaves.drop(27).take(20).forEach { leaf(it, f, lit) }
            fruit.forEachIndexed { index, item ->
                val growth = if (index <= 2) ((progress + index * .31f) / 1.32f).coerceIn(0f, 1f) else .2f + progress * .48f
                val isFalling = index == 2 && falling in 0f..1f
                mango(item, growth, f, if (isFalling) falling else 0f, lit, texture, isFalling, index < 4)
            }
            leaves.drop(47).forEach { leaf(it, f, lit) }
        }
    }
}

private data class OrchardLight(val sky: List<Color>, val day: Float, val night: Float)

private fun lightAt(time: LocalTime): OrchardLight {
    val hour = time.hour + time.minute / 60f
    val keys = listOf(
        0f to listOf(0xFF101732, 0xFF26375A, 0xFF4C5470), 5.5f to listOf(0xFF324671, 0xFF8A7098, 0xFFFFC685),
        7.5f to listOf(0xFF3899DB, 0xFF83D2F7, 0xFFB9E8F9), 16f to listOf(0xFF318DCD, 0xFF8AD2EE, 0xFFFFE7AF),
        18.5f to listOf(0xFF504C88, 0xFFDA8594, 0xFFFFBE7D), 21f to listOf(0xFF161D3D, 0xFF343E66, 0xFF57567B),
        24f to listOf(0xFF101732, 0xFF26375A, 0xFF4C5470)
    )
    val i = keys.indexOfLast { it.first <= hour }.coerceAtMost(keys.lastIndex - 1)
    val (begin, a) = keys[i]
    val (end, b) = keys[i + 1]
    val blend = ((hour - begin) / (end - begin)).coerceIn(0f, 1f)
    val day = sin(((hour - 5f) / 15f * PI).coerceIn(0.0, PI)).toFloat().coerceIn(0f, 1f)
    return OrchardLight(a.zip(b).map { (left, right) -> lerp(Color(left), Color(right), blend) }, day,
        (1f - day * 3.2f).coerceIn(0f, .94f))
}

private fun makeLeaves(): List<Leaf> {
    val rng = Random(673)
    val anchors = listOf(400f to 20f, 355f to 66f, 318f to 125f, 272f to 130f, 235f to 99f,
        204f to 77f, 152f to 51f, 117f to 46f, 314f to 163f, 296f to 222f,
        250f to 258f, 195f to 253f, 157f to 261f, 403f to 207f, 432f to 265f, 88f to 319f, 40f to 343f)
    val background = List(27) { i ->
        val x = if (i < 12) 222f + rng.nextFloat() * 235f else rng.nextFloat() * 460f
        val y = if (i < 12) rng.nextFloat() * 150f else 253f + rng.nextFloat() * 120f
        Leaf(x, y, 30f + rng.nextFloat() * 50f, -200f + rng.nextFloat() * 270f, i % palette.size, rng.nextFloat() * 6)
    }
    val foreground = List(42) { i ->
        val (x, y) = anchors[i % anchors.size]
        Leaf(x + rng.nextFloat() * 19 - 10, y + rng.nextFloat() * 18 - 8, 39f + rng.nextFloat() * 80f,
            if (i % 3 == 0) -165f - rng.nextFloat() * 63f else -135f + rng.nextFloat() * 190f,
            (i * 5) % palette.size, rng.nextFloat() * 6)
    }
    return background + foreground
}

private fun DrawScope.drawClouds(t: Float, night: Float) {
    val clouds = listOf(Triple(-56f, 14f, 1.31f), Triple(34f, 49f, .94f), Triple(-51f, 100f, 1.07f),
        Triple(53f, 139f, .72f), Triple(132f, 29f, .58f), Triple(10f, 201f, 1.08f))
    clouds.forEachIndexed { i, (x, y, factor) ->
        translate(x + sin(t * .09f + i) * 11, y) {
            scale(factor, factor, Offset.Zero) {
                drawPath(cloud, Brush.verticalGradient(listOf(Color.White.copy(alpha = .77f - night * .59f),
                    Color(0xFFD5E3EA).copy(alpha = .30f - night * .19f)), 9f, 41f))
                translate(15f, -5f) { scale(.76f, .70f, Offset.Zero) {
                    drawPath(cloud, Color(0xFFF0F7FF).copy(alpha = .29f - night * .22f))
                } }
            }
        }
    }
}

private fun DrawScope.leaf(model: Leaf, t: Float, light: Float) {
    val scale = model.length / 100f
    val (dark, pale) = palette[model.shade]
    val wind = sin(t * 1.8f + model.phase) * 5f + sin(t * .54f) * 3f
    translate(model.x, model.y) {
        rotate(model.angle + wind, Offset.Zero) {
            scale(scale, scale * (.96f + sin(t * 1.1f + model.phase) * .08f), Offset.Zero) {
                val shadow = lerp(Color(0xFF111F35), dark, light)
                val sun = lerp(Color(0xFF243A42), pale, light)
                drawPath(orchardLeaf, Brush.linearGradient(listOf(shadow, sun, shadow), Offset(1f, -11f), Offset(94f, 18f)))
                val vein = Path().apply {
                    moveTo(-8f, 0f); cubicTo(21f, 2f, 55f, 3f, 98f, 0f)
                    for (i in 1..6) {
                        val x = i * 12f
                        moveTo(x, 1f); quadraticTo(x + 6f, -3f, x + 13f, -9f + i * .75f)
                        moveTo(x, 1f); quadraticTo(x + 5f, 8f, x + 14f, 14f - i * .83f)
                    }
                }
                drawPath(vein, sun.copy(alpha = .66f), style = Stroke(.9f, cap = StrokeCap.Round))
                drawPath(orchardLeaf, shadow.copy(alpha = .49f), style = Stroke(.7f))
            }
        }
    }
}

private fun DrawScope.mango(model: Fruit, growth: Float, t: Float, fall: Float, light: Float,
    freckles: List<Gleam>, falling: Boolean, face: Boolean) {
    val proportion = model.width * (.47f + growth * .54f)
    val ripe = if (falling) 1f else growth
    val sunlit = lerp(Color(0xFF7C9D35), Color(0xFFFFC14C), ripe)
    val blush = lerp(Color(0xFF3E832F), Color(0xFFEC7148), ripe)
    val shadow = lerp(Color(0xFF234C2A), Color(0xFFB04D24), ripe)
    translate(model.x + fall * 18f, model.y + fall * fall * 207f) {
        rotate(model.angle + sin(t * 1.9f + model.shade * 6) * 4f + fall * 29f, Offset.Zero) {
            scale(proportion, proportion, Offset.Zero) {
                val stem = Path().apply { moveTo(0f, 10f); quadraticTo(-3f, -14f, 10f, -23f) }
                if (!falling) drawPath(stem, Color(0xFF66522F), style = Stroke(3.5f, cap = StrokeCap.Round))
                drawPath(orchardMango, Brush.radialGradient(listOf(
                    lerp(Color(0xFF687455), sunlit, light), lerp(Color(0xFF3F5263), blush, light),
                    lerp(Color(0xFF252E43), shadow, light)), Offset(-17f, 43f), 89f))
                drawPath(orchardMango, shadow.copy(alpha = .44f), style = Stroke(1.25f))
                freckles.forEach { dot ->
                    drawCircle(sunlit.copy(alpha = (.13f + dot.phase * .39f) * light), dot.size, Offset(dot.x, dot.y))
                }
                if (face) {
                    val blink = ((t + model.shade * 4) % 6.8f) > 6.57f
                    val ink = Color(0xFF583321).copy(alpha = .86f)
                    for (x in listOf(-10f, 13f)) {
                        drawOval(ink, Offset(x, if (blink) 88f else 84f), Size(4.1f, if (blink) 1.5f else 5.7f))
                        if (!blink) drawCircle(Color(0xFFFFE7A9), 1f, Offset(x + 1f, 85f))
                    }
                    drawPath(Path().apply { moveTo(-2f, 94f); quadraticTo(5f, 100f, 12f, 94f) },
                        ink, style = Stroke(1.4f, cap = StrokeCap.Round))
                }
            }
        }
    }
}
