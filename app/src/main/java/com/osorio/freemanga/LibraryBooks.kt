package com.osorio.freemanga

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.Icon
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
internal fun LibraryBooks(
    books: List<Work>, history: Boolean, topSpace: Dp, bottomSpace: Dp,
    isSaved: (Work) -> Boolean, onOpen: (Work) -> Unit, onSave: (Work) -> Unit,
    warnings: Map<String, HistoryWarning> = emptyMap(), onDelete: (Work) -> Unit,
) {
    var target by remember { mutableStateOf<String?>(null) }
    if (books.isEmpty()) {
        Text(tr(if (history) "Aquí aparecen las obras que vas leyendo." else "Toca el corazón de una obra para guardarla."),
            Modifier.padding(start = 16.dp, end = 16.dp, top = topSpace))
        return
    }
    LazyVerticalGrid(GridCells.Adaptive(105.dp),
        modifier = Modifier.fillMaxSize().pointerInput(target) {
            if (target != null) detectTapGestures { target = null }
        },
        contentPadding = PaddingValues(top = topSpace, bottom = bottomSpace),
        horizontalArrangement = Arrangement.spacedBy(9.dp), verticalArrangement = Arrangement.spacedBy(15.dp)) {
        items(books, key = ReadingLanguages::editionKey) { book ->
            val id = ReadingLanguages.editionKey(book)
            Box(Modifier.fillMaxWidth().aspectRatio(.71f)) {
            WorkCover(book, Modifier.fillMaxSize(), isSaved(book),
                onOpen = {
                    when (target) {
                        null -> onOpen(book)
                        id -> { target = null; onDelete(book) }
                        else -> target = null
                    }
                },
                onSave = { if (target == null) onSave(book) else target = null },
                showLanguage = true, onLongPress = if (history) ({ target = id }) else null,
                deleting = id == target)
                val warning = warnings[id]
                if (id != target && warning != null && warning != HistoryWarning.Expired) {
                    val urgent = warning == HistoryWarning.OneDay
                    val icon = if (urgent) Icons.Outlined.Warning else Icons.Outlined.Schedule
                    Icon(icon, tr(if (urgent) "Caduca en menos de 24 horas" else "Caduca en tres días"),
                        Modifier.align(Alignment.TopStart).padding(5.dp).size(29.dp)
                            .background(Color(0xE6251D15), CircleShape).padding(5.dp),
                        tint = if (urgent) Color(0xFFFF665E) else Color(0xFFFFAB57))
                }
            }
        }
    }
}
