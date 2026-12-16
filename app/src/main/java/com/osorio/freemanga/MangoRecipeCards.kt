package com.osorio.freemanga

import android.content.Context
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.window.DialogWindowProvider
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil.compose.AsyncImage
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.view.WindowCompat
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
    var chosen by remember { mutableStateOf<Pair<MangoRecipe, Rect>?>(null) }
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
            MangoRecipeCard(recipe, progress.levels[recipe.id] ?: 0, recipe.goal.measure(stats), Modifier.width(155.dp), motion, challengeComplete = progress.challengeComplete(recipe, recipe.goal.measure(stats))) { chosen = recipe to it }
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
                        MangoRecipeCard(recipe, progress.levels[recipe.id] ?: 0, recipe.goal.measure(stats), Modifier.fillMaxWidth(), motion, challengeComplete = progress.challengeComplete(recipe, recipe.goal.measure(stats))) { chosen = recipe to it }
                    }
                }
            }
        }
    }
    chosen?.let { (recipe, origin) ->
        MangoRecipePreview(recipe, origin, stats, progress, onDismiss = { chosen = null }, onRedeem = { onRedeem(recipe) })
    }
}

@Composable
private fun MangoRecipePreview(recipe: MangoRecipe, origin: Rect, stats: ReadingStats, progress: MangoProgress,
    onDismiss: () -> Unit, onRedeem: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    var closing by remember { mutableStateOf(false) }
    var target by remember { mutableStateOf(Rect.Zero) }
    var dragX by remember { mutableFloatStateOf(0f) }
    var dragY by remember { mutableFloatStateOf(0f) }
    var alternateAngle by remember { mutableStateOf(false) }
    val tier = progress.levels[recipe.id] ?: 0
    val reading = recipe.goal.measure(stats)
    val challengeComplete = progress.challengeComplete(recipe, reading)
    val unlocked = progress.canUnlock(recipe, reading)
    val next = tier + 1
    val motion = rememberCardLighting(true)
    val entrance by animateFloatAsState(if (expanded && !closing) 1f else 0f, tween(260), label = "recipe-preview")
    val angleX by animateFloatAsState(dragX, tween(80), label = "recipe-angle-x")
    val angleY by animateFloatAsState(dragY, tween(80), label = "recipe-angle-y")
    val rotate = {
        alternateAngle = !alternateAngle
        dragY = if (alternateAngle) 19f else -19f
        dragX = if (alternateAngle) -9f else 9f
    }
    LaunchedEffect(Unit) { expanded = true }
    LaunchedEffect(closing) {
        if (closing) {
            delay(265)
            onDismiss()
        }
    }
    Dialog(onDismissRequest = { closing = true },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val view = LocalView.current
        DisposableEffect(view) {
            val window = (view.parent as? DialogWindowProvider)?.window
            window?.apply {
                WindowCompat.setDecorFitsSystemWindows(this, false)
                WindowCompat.getInsetsController(this, view).isAppearanceLightStatusBars = false
                addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                setGravity(Gravity.TOP or Gravity.CENTER_HORIZONTAL)
                setBackgroundDrawable(ColorDrawable(android.graphics.Color.TRANSPARENT))
                decorView.setPadding(0, 0, 0, 0)
                attributes = attributes.apply {
                    width = WindowManager.LayoutParams.MATCH_PARENT
                    height = WindowManager.LayoutParams.MATCH_PARENT
                    dimAmount = .24f
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                        setFitInsetsTypes(0)
                        setFitInsetsSides(0)
                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    }
                    if (Build.VERSION.SDK_INT >= 31) setBlurBehindRadius(44)
                }
                if (Build.VERSION.SDK_INT >= 31) addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            }
            onDispose { }
        }
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = entrance * .62f))
            .pointerInput(Unit) { detectTapGestures { closing = true } },
            contentAlignment = Alignment.Center) {
            Column(Modifier.fillMaxWidth().safeDrawingPadding().padding(horizontal = 22.dp).heightIn(max = 730.dp)
                .verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.fillMaxWidth(.73f).widthIn(max = 275.dp).aspectRatio(.70f)
                    .onGloballyPositioned { target = it.boundsInWindow() }) {
                    val startScale = if (origin.width > 0 && target.width > 0) (origin.width / target.width).coerceIn(.25f, 1f) else .65f
                    MangoRecipeCard(recipe, tier, reading, Modifier.fillMaxSize()
                        .graphicsLayer {
                            val remaining = 1f - entrance
                            scaleX = startScale + (1f - startScale) * entrance
                            scaleY = scaleX
                            alpha = if (target.width <= 0f) 0f else .4f + .6f * entrance
                            if (origin.width > 0f && target.width > 0f) {
                                translationX = (origin.center.x - target.center.x) * remaining
                                translationY = (origin.center.y - target.center.y) * remaining
                            }
                            rotationX = angleX * entrance
                            rotationY = angleY * entrance
                            cameraDistance = 14f * density
                            shadowElevation = 15.dp.toPx() * entrance
                            shape = RecipeShape
                        }
                        .semantics { role = Role.Button; onClick(action = { rotate(); true }) }
                        .pointerInput(Unit) { detectTapGestures { rotate() } }
                        .pointerInput(Unit) {
                            detectDragGestures { change, offset ->
                                change.consume()
                                dragY = (dragY + offset.x * .24f).coerceIn(-38f, 38f)
                                dragX = (dragX - offset.y * .24f).coerceIn(-34f, 34f)
                            }
                        }, motion, challengeComplete = challengeComplete, previewAngle = { (angleY - angleX * .45f) / 38f })
                }
                Surface(Modifier.fillMaxWidth().graphicsLayer { alpha = entrance }
                    .pointerInput(Unit) { detectTapGestures { } }, shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = .97f)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        Text(tr(if (tier == MangoRecipes.maxTier) "Colección completa" else if (unlocked)
                            "Disponible para comprar" else if (challengeComplete) "Desafío completado" else "Requisitos de la carta"),
                            style = MaterialTheme.typography.titleMedium)
                        Text(recipe.method, style = MaterialTheme.typography.bodyMedium)
                        if (next <= MangoRecipes.maxTier) {
                            val targetCount = recipe.target(next)
                            Text(tr(recipe.goal.label) + " · " + "$reading / $targetCount")
                            LinearProgressIndicator(progress = { (reading.toFloat() / targetCount).coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth())
                            Text("🥭 ${progress.available} / ${recipe.cost(next)}")
                            Button(onClick = onRedeem, enabled = unlocked && !closing, modifier = Modifier.fillMaxWidth()) {
                                Text(tr(if (tier == 0) "Comprar con mangos" else "Subir de nivel"))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MangoRecipeCard(recipe: MangoRecipe, tier: Int, progress: Int, modifier: Modifier,
    lighting: CardLighting, challengeComplete: Boolean = false, previewAngle: (() -> Float)? = null, open: ((Rect) -> Unit)? = null) {
    var position by remember { mutableStateOf(Rect.Zero) }
    val inactive = tier == 0 && !challengeComplete
    val dimmed = remember { ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(.53f) }) }
    val next = (tier + 1).coerceAtMost(MangoRecipes.maxTier)
    val ink = if (tier == 13) Color(0xFFFFEACF) else RecipeInk
    val foil = when (tier) {
        12 -> Color(0xFFB7ACC4)
        13 -> Color(0xFFC4ACF5)
        10, 11 -> Color(0xFF9BCDE4)
        8, 9 -> Color(0xFFFFD979)
        7 -> Color(0xFFD4CFDB)
        6 -> Color(0xFFD99B67)
        else -> Color(0xFFF0C784)
    }
    val paper = if (tier == 13) Color(0xFF282044) else RecipeCream
    Box(modifier.aspectRatio(.70f).clip(RecipeShape)
        .background(Brush.verticalGradient(listOf(paper, foil, paper)))
        .then(if (open != null) Modifier.onGloballyPositioned { position = it.boundsInWindow() }
            .clickable(role = Role.Button) { open(position) } else Modifier)) {
        AsyncImage(recipeArt[recipe.id - 1], null,
            Modifier.align(Alignment.Center).fillMaxWidth(.91f).aspectRatio(1f),
            contentScale = ContentScale.Fit, alpha = if (inactive) .66f else 1f,
            colorFilter = if (inactive) dimmed else null)
        Canvas(Modifier.matchParentSize()) {
            drawLine(ink.copy(alpha = .29f), Offset(size.width * .07f, size.height * .88f),
                Offset(size.width * .93f, size.height * .88f), 1.dp.toPx())
        }
        Column(Modifier.align(Alignment.TopStart).fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Receta"), Modifier.weight(1f), color = ink.copy(alpha = .78f),
                    style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                Text(if (inactive) "🔒" else if (tier == 0) "◈" else tr("Nivel %s").format(tier),
                    color = ink.copy(alpha = .84f), style = MaterialTheme.typography.labelSmall)
            }
            Text(recipe.title, color = ink, style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, paper.copy(alpha = .95f), paper)))
            .padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(tr(recipe.goal.label), color = ink, style = MaterialTheme.typography.labelSmall)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("${progress.coerceAtMost(recipe.target(next))}/${recipe.target(next)}", Modifier.weight(1f),
                    color = ink, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                Text("🥭 ${recipe.cost(next)}", color = ink, style = MaterialTheme.typography.labelSmall)
            }
        }
        if (tier >= 2) MangoFrame(tier, recipe.id, lighting, previewAngle)
        if (previewAngle != null) Canvas(Modifier.matchParentSize()) {
            val beam = (.5f + previewAngle() * .33f + lighting.tilt * .10f).coerceIn(.12f, .88f)
            val intensity = if (tier >= 6) .33f else .12f
            drawRect(Brush.linearGradient(0f to Color.Transparent, beam - .10f to Color.Transparent,
                beam to Color.White.copy(alpha = intensity), beam + .10f to Color.Transparent, 1f to Color.Transparent,
                start = Offset(0f, size.height), end = Offset(size.width, 0f)))
        }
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
private fun BoxScope.MangoFrame(tier: Int, seed: Int, lighting: CardLighting, previewAngle: (() -> Float)?) {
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
            val beam = (.49f + lighting.tilt * .20f + (previewAngle?.invoke() ?: 0f) * .27f + sin(t * 1.25f + seed) * .14f).coerceIn(.14f, .86f)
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

