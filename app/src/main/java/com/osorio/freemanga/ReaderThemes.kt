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
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import java.util.Locale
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
    val scope=rememberCoroutineScope()
    val candidate=readerThemes[pager.currentPage]
    LaunchedEffect(pager.settledPage){
        val selected=readerThemes[pager.settledPage]
        if(selected.id!=theme.id)onTheme(selected)
    }
    Text(tr("Tu manga, tus colores."),style=MaterialTheme.typography.headlineSmall,
        fontFamily=FontFamily.Serif,fontStyle=FontStyle.Italic)
    Text(tr("Dale a cada lectura su propia atmósfera."),style=MaterialTheme.typography.bodyMedium,
        color=theme.ink.copy(alpha=.72f))
    HorizontalPager(state=pager,modifier=Modifier.fillMaxWidth(),pageSpacing=12.dp){i->
        val palette=readerThemes[i]
        Box(Modifier.fillMaxWidth().aspectRatio(1.58f).clip(RoundedCornerShape(22.dp))){
            Row(Modifier.fillMaxSize()){
                palette.colors.forEach{color->Box(Modifier.weight(1f).fillMaxHeight().background(color))}
            }
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(
                listOf(Color.Black.copy(alpha=.34f),Color.Black.copy(alpha=.15f),Color.Transparent))))
            Column(Modifier.align(Alignment.CenterStart).padding(18.dp)){
                Text(tr("TEMA DE LECTURA"),color=Color(0xFFFFF5E5),fontSize=11.sp,
                    fontWeight=FontWeight.SemiBold,letterSpacing=2.6.sp)
                Spacer(Modifier.height(8.dp))
                Text(palette.name,color=Color(0xFFFFF5E5),fontFamily=FontFamily.Serif,
                    fontStyle=FontStyle.Italic,fontSize=29.sp,lineHeight=33.sp)
            }
        }
    }
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically){
        Checkbox(checked=gradient,onCheckedChange=onGradient)
        Text(tr("Degradado"),style=MaterialTheme.typography.titleMedium)
    }
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
        IconButton(onClick={scope.launch{pager.animateScrollToPage((pager.currentPage-1).coerceAtLeast(0))}},
            enabled=pager.currentPage>0){Icon(Icons.Outlined.ChevronLeft,tr("Tema anterior"))}
        Row(Modifier.weight(1f),horizontalArrangement=Arrangement.spacedBy(8.dp,Alignment.CenterHorizontally),
            verticalAlignment=Alignment.CenterVertically){
            repeat(readerThemes.size){i->
                val selected=i==pager.currentPage
                Box(Modifier.width(if(selected)24.dp else 8.dp).height(8.dp)
                    .clip(RoundedCornerShape(10.dp)).background(if(selected)theme.accent else theme.ink.copy(alpha=.25f)))
            }
        }
        IconButton(onClick={scope.launch{pager.animateScrollToPage((pager.currentPage+1).coerceAtMost(readerThemes.lastIndex))}},
            enabled=pager.currentPage<readerThemes.lastIndex){Icon(Icons.Outlined.ChevronRight,tr("Siguiente tema"))}
    }
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(7.dp)){
        candidate.colors.forEach{color->
            Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally){
                Box(Modifier.fillMaxWidth().height(34.dp).clip(RoundedCornerShape(8.dp)).background(color))
                Spacer(Modifier.height(6.dp))
                Text(String.format(Locale.ROOT,"#%06X",color.toArgb() and 0xFFFFFF),
                    fontSize=9.sp,maxLines=1,color=theme.ink.copy(alpha=.75f))
            }
        }
    }
    Text(tr("Desliza para descubrir tu próximo tema."),Modifier.fillMaxWidth(),
        fontFamily=FontFamily.Serif,fontStyle=FontStyle.Italic,
        textAlign=androidx.compose.ui.text.style.TextAlign.Center,color=theme.ink.copy(alpha=.72f))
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
