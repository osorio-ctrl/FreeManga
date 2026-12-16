package com.osorio.freemanga

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

private val recipeArt = intArrayOf(
    R.drawable.mango_recipe_01, R.drawable.mango_recipe_02, R.drawable.mango_recipe_03, R.drawable.mango_recipe_04, R.drawable.mango_recipe_05,
    R.drawable.mango_recipe_06, R.drawable.mango_recipe_07, R.drawable.mango_recipe_08, R.drawable.mango_recipe_09, R.drawable.mango_recipe_10,
    R.drawable.mango_recipe_11, R.drawable.mango_recipe_12, R.drawable.mango_recipe_13, R.drawable.mango_recipe_14, R.drawable.mango_recipe_15,
    R.drawable.mango_recipe_16, R.drawable.mango_recipe_17, R.drawable.mango_recipe_18, R.drawable.mango_recipe_19, R.drawable.mango_recipe_20,
    R.drawable.mango_recipe_21, R.drawable.mango_recipe_22, R.drawable.mango_recipe_23, R.drawable.mango_recipe_24, R.drawable.mango_recipe_25,
    R.drawable.mango_recipe_26, R.drawable.mango_recipe_27, R.drawable.mango_recipe_28, R.drawable.mango_recipe_29, R.drawable.mango_recipe_30,
)

private val RecipeCream = Color(0xFFFFF0D0)
private val RecipeInk = Color(0xFF653414)
private val RecipeGold = Color(0xFFB66B17)
private val RecipeShape = RoundedCornerShape(18.dp)

@Composable
internal fun MangoRecipeShelf(stats: ReadingStats, progress: MangoProgress, onRedeem: (MangoRecipe) -> Unit) {
    var collection by remember { mutableStateOf(false) }
    var chosen by remember { mutableStateOf<MangoRecipe?>(null) }
    Row(Modifier.fillMaxWidth().padding(start = 15.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(tr("Recetas de mango"), style = MaterialTheme.typography.titleLarge)
            Text("🥭 " + tr("%s disponibles").format(progress.available), style = MaterialTheme.typography.bodyMedium)
        }
        TextButton(onClick = { collection = true }) { Text(tr("Ver todas")) }
    }
    val list = remember(progress.levels) {
        MangoRecipes.all.sortedByDescending { progress.levels[it.id] ?: 0 }
    }
    val motion = rememberCardLighting(progress.levels.values.any { it >= 6 })
    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(horizontal = 9.dp)) {
        items(list, key = MangoRecipe::id) { recipe ->
            MangoRecipeCard(recipe, progress.levels[recipe.id] ?: 0, Modifier.width(140.dp), motion) { chosen = recipe }
        }
    }
    if (collection) Dialog(onDismissRequest = { collection = false },
        properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = LocalReaderTheme.current.background) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Recetas de mango"), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = { collection = false }) { Text(tr("Cerrar")) }
                }
                LazyVerticalGrid(GridCells.Adaptive(145.dp), contentPadding = PaddingValues(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(list, key = MangoRecipe::id) { recipe ->
                        MangoRecipeCard(recipe, progress.levels[recipe.id] ?: 0, Modifier.fillMaxWidth(), motion) { chosen = recipe }
                    }
                }
            }
        }
    }
    chosen?.let { recipe ->
        val tier = progress.levels[recipe.id] ?: 0
        val goal = recipe.goal.measure(stats)
        val next = tier + 1
        val maxed = tier == MangoRecipes.maxTier
        val eligible = !maxed && goal >= recipe.target(next) && progress.available >= recipe.cost(next)
        AlertDialog(onDismissRequest = { chosen = null }, title = { Text(recipe.title) }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (tier > 0) Text(tr("Nivel %s").format(tier) + " · " + tr(MangoRecipes.tiers[tier - 1]),
                    style = MaterialTheme.typography.labelLarge)
                Text(recipe.method, style = MaterialTheme.typography.bodyMedium)
                if (!maxed) {
                    val target = recipe.target(next)
                    Text(tr(recipe.goal.label) + "  " + "$goal / $target")
                    LinearProgressIndicator(progress = { (goal.toFloat() / target).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth())
                    Text("🥭 ${progress.available} / ${recipe.cost(next)}")
                }
            }
        }, confirmButton = {
            if (!maxed) Button(onClick = { onRedeem(recipe) }, enabled = eligible) {
                Text(tr(if (tier == 0) "Preparar receta" else "Subir de nivel"))
            }
        }, dismissButton = { TextButton(onClick = { chosen = null }) { Text(tr("Cerrar")) } })
    }
}

@Composable
private fun MangoRecipeCard(recipe: MangoRecipe, tier: Int, modifier: Modifier,
    lighting: CardLighting, open: () -> Unit) {
    val dimmed = remember { ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(.44f) }) }
    Box(modifier.clip(RecipeShape).background(RecipeCream).clickable(onClick = open)) {
        Column {
            Image(painterResource(recipeArt[recipe.id - 1]), null, Modifier.fillMaxWidth().aspectRatio(1f).clip(RecipeShape),
                contentScale = ContentScale.Crop, alpha = if (tier == 0) .66f else 1f,
                colorFilter = if (tier == 0) dimmed else null)
            Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 7.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(recipe.title, color = RecipeInk, style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 2,
                    modifier = Modifier.heightIn(min = 38.dp))
                Text(if (tier == 0) tr("Por preparar") else tr("Nivel %s").format(tier),
                    color = RecipeGold, style = MaterialTheme.typography.labelSmall)
            }
        }
        if (tier >= 2) MangoFrame(tier, recipe.id, lighting)
    }
}

private class CardLighting {
    var tilt by mutableFloatStateOf(0f)
    var time by mutableFloatStateOf(0f)
}

@Composable
private fun rememberCardLighting(enabled: Boolean): CardLighting {
    val context = LocalContext.current
    val light = remember { CardLighting() }
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val active = enabled && lifecycle.isAtLeast(Lifecycle.State.RESUMED)
    DisposableEffect(context, active) {
        val manager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val listener = object : SensorEventListener {
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            override fun onSensorChanged(event: SensorEvent) {
                light.tilt += ((event.values[0] / 8).coerceIn(-1f, 1f) - light.tilt) * .18f
            }
        }
        if (active) manager?.getDefaultSensor(Sensor.TYPE_GRAVITY)?.let {
            manager.registerListener(listener, it, SensorManager.SENSOR_DELAY_UI)
        }
        onDispose { manager?.unregisterListener(listener) }
    }
    LaunchedEffect(active) {
        if (active) while (true) {
            light.time = (android.os.SystemClock.elapsedRealtime() % 60_000L) / 1000f
            delay(48)
        }
    }
    return light
}

private val solidFrames = listOf(Color(0xFF95613C), Color(0xFF517F47), Color(0xFF3D6AA7), Color(0xFFDEAD26))
private val bronze = listOf(0xFF562918, 0xFFAD6634, 0xFFFFDFB3, 0xFF9B512B)
private val silver = listOf(0xFF4F5364, 0xFFABB7CC, 0xFFF6FCFF, 0xFF748193)
private val gold = listOf(0xFF805314, 0xFFE5AA28, 0xFFFFF4B4, 0xFFB27619)
private val diamond = listOf(0xFF345481, 0xFF89CFE6, 0xFFFCFAFF, 0xFF9798DC)
private val obsidian = listOf(0xFF11121C, 0xFF454457, 0xFFABB1DC, 0xFF0D1017)
private val cosmic = listOf(0xFF21153F, 0xFF734CC5, 0xFFFFD5FE, 0xFF24305F)

@Composable
private fun BoxScope.MangoFrame(tier: Int, seed: Int, lighting: CardLighting) {
    val particles = remember(seed) {
        val rng = Random(seed * 557)
        List(42) { Triple(rng.nextFloat(), rng.nextFloat(), rng.nextFloat()) }
    }
    Canvas(Modifier.matchParentSize()) {
        val stroke = (if (tier >= 6) 5.dp else 3.dp).toPx()
        val inset = stroke * .5f
        val frameSize = Size(size.width - stroke, size.height - stroke)
        val corner = CornerRadius(16.dp.toPx())
        if (tier <= 5) {
            drawRoundRect(solidFrames[tier - 2], Offset(inset, inset), frameSize, corner, style = Stroke(stroke))
        } else {
            val metal = when (tier) {
                6 -> bronze
                7 -> silver
                8, 9 -> gold
                10, 11 -> diamond
                12 -> obsidian
                else -> cosmic
            }.map { Color(it) }
            // The highlight crosses the actual frame as the device tilts, with a gentle light sweep at rest.
            val t = lighting.time
            val beam = (.49f + lighting.tilt * .27f + sin(t * 1.25f + seed) * .14f).coerceIn(.14f, .86f)
            val reflected = Brush.linearGradient(0f to metal[0], beam - .12f to metal[1], beam to metal[2],
                beam + .09f to metal[1], 1f to metal[3], start = Offset(0f, size.height), end = Offset(size.width, 0f))
            drawRoundRect(reflected, Offset(inset, inset), frameSize, corner, style = Stroke(stroke))
            drawRoundRect(metal[2].copy(alpha = .28f), Offset(stroke, stroke),
                Size(size.width - stroke * 2, size.height - stroke * 2), corner, style = Stroke(1.dp.toPx()))
            if (tier == 9 || tier == 11 || tier == 13) particles.forEachIndexed { index, (x, y, energy) ->
                val edge = if (tier == 13) 12.dp.toPx() else stroke
                val drift = if (tier == 13) ((x + t * (.025f + energy * .015f)) % 1f) else x
                val point = when (index % 4) {
                    0 -> Offset(drift * size.width, y * edge)
                    1 -> Offset(size.width - y * edge, drift * size.height)
                    2 -> Offset(drift * size.width, size.height - y * edge)
                    else -> Offset(y * edge, drift * size.height)
                }
                val glow = (.5f + .5f * sin(t * (1.6f + energy) + x * (PI * 2).toFloat())).coerceIn(.07f, 1f)
                val radius = (.45f + energy * if (tier == 13) 2.5f else 1.15f).dp.toPx()
                drawCircle(metal[2].copy(alpha = glow), radius, point)
                if (tier == 13 && index % 7 == 0) {
                    val star = Path().apply {
                        moveTo(point.x, point.y - radius * 3)
                        lineTo(point.x + radius, point.y)
                        lineTo(point.x, point.y + radius * 3)
                        lineTo(point.x - radius, point.y)
                        close()
                    }
                    drawPath(star, Color.White.copy(alpha = glow))
                }
            }
        }
    }
}

