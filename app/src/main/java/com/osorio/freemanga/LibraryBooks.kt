package com.osorio.freemanga

import androidx.compose.foundation.gestures.detectTapGestures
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
    isSaved: (Work) -> Boolean, onOpen: (Work) -> Unit, onSave: (Work) -> Unit, onDelete: (Work) -> Unit,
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
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = topSpace, bottom = bottomSpace),
        horizontalArrangement = Arrangement.spacedBy(9.dp), verticalArrangement = Arrangement.spacedBy(15.dp)) {
        items(books, key = ReadingLanguages::editionKey) { book ->
            val id = ReadingLanguages.editionKey(book)
            WorkCover(book, Modifier.fillMaxWidth().aspectRatio(.71f), isSaved(book),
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
        }
    }
}
