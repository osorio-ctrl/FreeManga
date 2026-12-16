package com.osorio.freemanga

import androidx.compose.foundation.background
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

internal data class ReaderTheme(
    val id: String, val name: String, val colors: List<Color>, val background: Color,
    val paper: Color, val ink: Color, val accent: Color, val dark: Boolean
) {
    fun colorScheme(): ColorScheme {
        val scheme = if (dark) darkColorScheme() else lightColorScheme()
        return scheme.copy(background = background, surface = paper, onBackground = ink,
            onSurface = ink, primary = accent, onPrimary = if (dark) Color(0xFF252022) else Color.White,
            secondaryContainer = accent.copy(alpha = .18f), onSecondaryContainer = ink,
            surfaceVariant = paper, onSurfaceVariant = ink)
    }
}

// Palette definitions shared with Move!Chess-Move!'s Explore carousel.
internal val readerThemes = listOf(
    ReaderTheme("cozy", "FreeManga", listOf(Color(0xFF39754F), Color(0xFFDFE8CD), Color(0xFFF3B956), Color(0xFFE88360), Color(0xFFD7C9E3)),
        Color(0xFFFBF3E7), Color(0xFFFFFAF1), Color(0xFF534E40), Color(0xFF39754F), false),
    ReaderTheme("album", "Album Stripe Queen", listOf(Color(0xFFB5523A), Color(0xFFD9733F), Color(0xFFE3A33E), Color(0xFFF2C987), Color(0xFF557C70)), Color(0xFFF6E8D5), Color(0xFFFFF4E4), Color(0xFF49291D), Color(0xFFB5523A), false),
    ReaderTheme("midnight", "Midnight Jazz", listOf(Color(0xFF34425E), Color(0xFF556B91), Color(0xFF8C739B), Color(0xFFC49579), Color(0xFF547E82)), Color(0xFF20232D), Color(0xFF2C303D), Color(0xFFE9D9BE), Color(0xFFD8B092), true),
    ReaderTheme("forest", "Forest Journal", listOf(Color(0xFF354F3B), Color(0xFF58734C), Color(0xFF8D9B65), Color(0xFFC4B987), Color(0xFFB48057)), Color(0xFFECECDD), Color(0xFFF6F5E9), Color(0xFF354331), Color(0xFF58734C), false),
    ReaderTheme("cherry", "Cherry Blossom", listOf(Color(0xFF9A4C60), Color(0xFFC87688), Color(0xFFE3A6A8), Color(0xFFEACCB9), Color(0xFF8A859F)), Color(0xFFFFF0EA), Color(0xFFFFF7F3), Color(0xFF693D4C), Color(0xFF9A4C60), false),
    ReaderTheme("ocean", "Ocean Vinyl", listOf(Color(0xFF254F70), Color(0xFF397D9B), Color(0xFF65A7A5), Color(0xFFB7D1BC), Color(0xFFDAAB73)), Color(0xFFEAF1EB), Color(0xFFF7FBF7), Color(0xFF294854), Color(0xFF397D9B), false),
    ReaderTheme("mono", "Monochrome", listOf(Color(0xFF292929), Color(0xFF555555), Color(0xFF888888), Color(0xFFB6B6B6), Color(0xFFDDDDDD)), Color(0xFFF0EFEA), Color(0xFFFAFAF8), Color(0xFF252525), Color(0xFF555555), false),
)
internal val LocalThemeGradient = staticCompositionLocalOf { false }
internal val LocalReaderTheme = compositionLocalOf { readerThemes.first() }

internal fun ReaderTheme.band(gradient: Boolean): Brush {
    if (gradient) return Brush.horizontalGradient(colors)
    val stops = colors.flatMapIndexed { index, color ->
        listOf(index.toFloat() / colors.size to color, (index + 1f) / colors.size to color)
    }.toTypedArray()
    return Brush.horizontalGradient(*stops)
}

@Composable internal fun ThemePreviews(theme:ReaderTheme,gradient:Boolean,onGradient:(Boolean)->Unit,onTheme:(ReaderTheme)->Unit){
    val pager=rememberPagerState(readerThemes.indexOfFirst{it.id==theme.id}.coerceAtLeast(0)){readerThemes.size}
    LaunchedEffect(pager.settledPage){onTheme(readerThemes[pager.settledPage])}
    Text(tr("Temas"),style=MaterialTheme.typography.titleMedium)
    HorizontalPager(state=pager,modifier=Modifier.fillMaxWidth(),contentPadding=PaddingValues(horizontal=18.dp),pageSpacing=10.dp){i->
        val candidate=readerThemes[i]
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(candidate.background).padding(12.dp)){
            Text(candidate.name,color=candidate.ink,style=MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            Box(Modifier.fillMaxWidth().height(4.dp).background(candidate.band(gradient)))
            Row(Modifier.fillMaxWidth().padding(vertical=12.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                repeat(3){
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(candidate.paper).padding(8.dp)){
                        Box(Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(6.dp)).background(candidate.colors[it]))
                        Spacer(Modifier.height(6.dp))
                        Box(Modifier.fillMaxWidth(.7f).height(4.dp).background(candidate.ink.copy(alpha=.75f)))
                    }
                }
            }
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(candidate.paper).padding(8.dp),
                horizontalArrangement=Arrangement.SpaceEvenly){
                candidate.colors.take(3).forEach{Box(Modifier.size(20.dp).clip(RoundedCornerShape(10.dp)).background(it))}
            }
        }
    }
    Text("${pager.currentPage+1} / ${readerThemes.size}",style=MaterialTheme.typography.labelSmall)
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
        Text(tr("Degradado"),Modifier.weight(1f));Switch(gradient,onGradient)
    }
}

@Composable internal fun animatedReaderTheme(target:ReaderTheme):ReaderTheme{
    val spec=tween<Color>(380,easing=FastOutSlowInEasing)
    val bg by animateColorAsState(target.background,spec,label="background")
    val paper by animateColorAsState(target.paper,spec,label="paper")
    val ink by animateColorAsState(target.ink,spec,label="ink")
    val accent by animateColorAsState(target.accent,spec,label="accent")
    val c0 by animateColorAsState(target.colors[0],spec,label="band0")
    val c1 by animateColorAsState(target.colors[1],spec,label="band1")
    val c2 by animateColorAsState(target.colors[2],spec,label="band2")
    val c3 by animateColorAsState(target.colors[3],spec,label="band3")
    val c4 by animateColorAsState(target.colors[4],spec,label="band4")
    return target.copy(background=bg,paper=paper,ink=ink,accent=accent,colors=listOf(c0,c1,c2,c3,c4))
}
