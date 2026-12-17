package com.osorio.freemanga

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.text.Collator
import java.util.Locale

internal fun sortedGenreKeys(labels: Map<String, String>, language: String): List<String> {
    val order = Collator.getInstance(Locale.forLanguageTag(language)).apply { strength = Collator.PRIMARY }
    return labels.keys.sortedWith(compareBy<String, String>(order) { labels.getValue(it) }.thenBy { it })
}

internal fun matchesCatalogGenres(work: Work, selected: List<String>): Boolean {
    if (selected.isEmpty()) return true
    val keys = GenreTags.keys(work.genres)
    return if ("@unknown" in selected) keys.isEmpty() else keys.containsAll(selected)
}

private fun toggleGenre(selected: List<String>, key: String): List<String> = when {
    key in selected -> selected - key
    key == "@unknown" -> listOf(key)
    else -> (selected - "@unknown") + key
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CatalogGenrePicker(labels: Map<String, String>, selected: List<String>, onSelect: (List<String>) -> Unit) {
    val language = LocalAppLanguage.current
    val sorted = remember(labels, language) { sortedGenreKeys(labels, language) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    val scroll = rememberLazyListState()
    val groupLabel = tr("Géneros")
    val arrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
    val button: @Composable (String) -> Unit = { key ->
        CatalogFilterButton(labels.getValue(key), key in selected) { onSelect(toggleGenre(selected, key)) }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = if (expanded) Alignment.Top else Alignment.CenterVertically) {
        val genreArea = Modifier.weight(1f).semantics { contentDescription = groupLabel }
        if (expanded) {
            FlowRow(genreArea, horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                sorted.forEach { button(it) }
            }
        } else {
            LazyRow(genreArea, state = scroll, horizontalArrangement = arrangement) {
                items(sorted, key = { it }) { button(it) }
            }
        }
        IconButton(onClick = { expanded = !expanded }) {
            Icon(Icons.Outlined.MoreHoriz, tr(if (expanded) "Mostrar menos géneros" else "Ver todos los géneros"))
        }
    }
}
