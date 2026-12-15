package com.osorio.freemanga

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable internal fun ReadingCalendar(stats: ReadingStats) {
    var monthOffset by remember { mutableIntStateOf(0) }
    val current = YearMonth.now()
    val month = current.plusMonths(monthOffset.toLong())
    val byDate = remember(stats.days) { stats.days.associateBy(ReadingDay::date) }
    var selected by remember(month) { mutableStateOf(if (month == current) LocalDate.now() else month.atDay(1)) }
    val first = month.atDay(1)
    val offset = first.dayOfWeek.value - 1
    val title = month.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.forLanguageTag(LocalAppLanguage.current)))
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { monthOffset-- }) { Icon(Icons.Outlined.ChevronLeft, "Mes anterior") }
            Text(title.replaceFirstChar { it.titlecase() }, Modifier.weight(1f), textAlign = TextAlign.Center)
            IconButton(onClick = { monthOffset++ }, enabled = monthOffset < 0) { Icon(Icons.Outlined.ChevronRight, "Mes siguiente") }
        }
        Row(Modifier.fillMaxWidth()) {
            (1..7).map { java.time.DayOfWeek.of(it).getDisplayName(java.time.format.TextStyle.NARROW, Locale.forLanguageTag(LocalAppLanguage.current)) }.forEach { Text(it, Modifier.weight(1f), textAlign = TextAlign.Center) }
        }
        repeat((offset + month.lengthOfMonth() + 6) / 7) { week ->
            Row(Modifier.fillMaxWidth()) {
                repeat(7) { day ->
                    val date = first.plusDays((week * 7 + day - offset).toLong())
                    Box(Modifier.weight(1f).height(40.dp), contentAlignment = Alignment.Center) {
                        if (YearMonth.from(date) == month) {
                            val pages = byDate[date]?.pages ?: 0
                            val accent = MaterialTheme.colorScheme.primary
                            val color = accent.copy(alpha = if (pages == 0) .06f else (.24f + pages.coerceAtMost(50) / 100f))
                            Surface(onClick = { selected = date }, enabled = !date.isAfter(LocalDate.now()),
                                shape = RoundedCornerShape(9.dp), color = color,
                                border = if (selected == date) androidx.compose.foundation.BorderStroke(1.dp, accent) else null) {
                                Box(Modifier.size(35.dp), contentAlignment = Alignment.Center) {
                                    Text(date.dayOfMonth.toString(), style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }
            }
        }
        val day = byDate[selected]
        Text(tr("%s/%s · %s páginas · %s capítulos leídos").format(selected.dayOfMonth,selected.monthValue,day?.pages?:0,day?.chapters?:0),
            style = MaterialTheme.typography.bodySmall)
    }
}

@Composable internal fun ReadingBadges(stats: ReadingStats) {
    val days = stats.days.map(ReadingDay::date).toSet()
    val streak = days.maxOfOrNull { date -> generateSequence(date) { it.minusDays(1) }.takeWhile(days::contains).count() } ?: 0
    val badges = listOf(
        Triple("Primera página", stats.pages, 1),
        Triple("Primer capítulo completo", stats.completed, 1),
        Triple("100 páginas", stats.pages, 100),
        Triple("Tres días seguidos", streak, 3),
        Triple("Explora tres géneros", stats.genres.size, 3),
        Triple("Diez capítulos completos", stats.completed, 10)
    )
    Panel {
        Text(tr("Insignias"), style = MaterialTheme.typography.titleMedium)
        badges.forEach { (name, progress, goal) ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(if (progress >= goal) Icons.Outlined.EmojiEvents else Icons.Outlined.Lock,
                    if (progress >= goal) "Conseguida" else "Pendiente", tint = MaterialTheme.colorScheme.primary)
                Column(Modifier.weight(1f)) {
                    Text(tr(name), style = MaterialTheme.typography.bodyMedium)
                    LinearProgressIndicator(progress = { progress.coerceAtMost(goal).toFloat() / goal }, modifier = Modifier.fillMaxWidth())
                }
                Text("${progress.coerceAtMost(goal)}/$goal", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable internal fun InsightsDialog(section: Int, stats: ReadingStats, onClose: () -> Unit) {
    val titles = listOf("Géneros favoritos", "Progreso de lectura", "Actividad de los últimos 7 días")
    AlertDialog(onDismissRequest = onClose, title = { Text(tr(titles[section])) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val bars = when (section) {
                0 -> stats.genres.take(8)
                1 -> listOf("Páginas leídas" to stats.pages, "Capítulos completos" to stats.completed, "Obras iniciadas" to stats.works.size)
                else -> {
                    val days = stats.days.associateBy(ReadingDay::date)
                    (6L downTo 0L).map { LocalDate.now().minusDays(it) }.map {
                        "${it.dayOfMonth}/${it.monthValue}" to (days[it]?.pages ?: 0)
                    }
                }
            }
            if (bars.isEmpty()) Text(tr("Aún no hay lecturas con géneros registrados."))
            val max = bars.maxOfOrNull { it.second }?.coerceAtLeast(1) ?: 1
            bars.forEach { (label, amount) ->
                Row(Modifier.fillMaxWidth()) { Text(if(section==0)GenreTags.label(label,LocalAppLanguage.current) else tr(label), Modifier.weight(1f)); Text(amount.toString()) }
                LinearProgressIndicator(progress = { amount.toFloat() / max }, modifier = Modifier.fillMaxWidth())
            }
        }
    }, confirmButton = { TextButton(onClick = onClose) { Text(tr("Cerrar")) } })
}
