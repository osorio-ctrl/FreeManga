package com.osorio.freemanga

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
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

@Composable
internal fun CatalogGenrePicker(labels: Map<String, String>, selected: List<String>, onSelect: (List<String>) -> Unit) {
    val language = LocalAppLanguage.current
    val sorted = remember(labels, language) { sortedGenreKeys(labels, language) }
    val preview = remember(sorted, selected) {
        if (selected.isEmpty()) sorted.take(4) else sorted.filter { it in selected }
    }
    var expanded by rememberSaveable { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(preview, key = { it }) { key ->
                FilterChip(selected = key in selected, onClick = { onSelect(toggleGenre(selected, key)) },
                    label = { Text(labels.getValue(key), maxLines = 1) })
            }
        }
        IconButton(onClick = { expanded = true }) {
            Icon(Icons.Outlined.MoreHoriz, tr("Ver todos los géneros"))
        }
    }
    if (expanded) {
        var draft by rememberSaveable { mutableStateOf(ArrayList(selected)) }
        AlertDialog(onDismissRequest = { expanded = false }, title = { Text(tr("Géneros")) },
            text = {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                    items(sorted, key = { it }) { key ->
                        val checked = key in draft
                        Row(Modifier.fillMaxWidth().toggleable(value = checked, role = Role.Checkbox,
                            onValueChange = { draft = ArrayList(toggleGenre(draft, key)) })
                            .heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked, onCheckedChange = null)
                            Text(labels.getValue(key), Modifier.padding(start = 12.dp))
                        }
                    }
                }
            },
            dismissButton = {
                TextButton(enabled = draft.isNotEmpty(), onClick = { draft = arrayListOf() }) { Text(tr("Limpiar selección")) }
            },
            confirmButton = {
                TextButton(onClick = {
                    onSelect(draft.filter { it in labels })
                    expanded = false
                }) { Text(tr("Listo")) }
            })
    }
}
