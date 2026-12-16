package com.osorio.freemanga

import android.app.Activity
import android.content.SharedPreferences
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.text.font.FontFamily
import android.content.Intent
import android.net.Uri
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

internal fun readSearchHistory(prefs: SharedPreferences, key: String): List<String> = runCatching {
    val array = org.json.JSONArray(prefs.getString(key, "[]"))
    (0 until array.length()).map(array::getString)
}.getOrDefault(emptyList())

@Composable
internal fun SearchLauncher(backdrop: PageBackdrop, placeholder: String, open: () -> Unit,
    modifier: Modifier = Modifier, live: Boolean = true) {
    val theme = LocalReaderTheme.current
    Box(modifier.fillMaxWidth().padding(vertical = 7.dp)
        .height(54.dp).clip(RoundedCornerShape(28.dp)).clickable(onClick = open)) {
        BlurredPage(backdrop, Modifier.matchParentSize(), tint = .55f, live = live)
        Row(Modifier.fillMaxSize().padding(horizontal = 15.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Search, null, tint = theme.ink)
            Spacer(Modifier.width(12.dp))
            Text(tr(placeholder), color = theme.ink.copy(alpha = .82f), maxLines = 1)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SearchOverlay(
    backdrop: PageBackdrop,
    placeholder: String,
    text: String,
    batchSize: Int,
    active: Boolean,
    knownWorks: List<Work>,
    history: List<String>,
    onText: (String) -> Unit,
    onBatch: (List<String>) -> Unit,
    onSubmit: (String) -> Unit,
    onPick: (String) -> Unit,
    onRemove: (String) -> Unit,
    onClear: () -> Unit,
    onClose: () -> Unit,
    content: @Composable () -> Unit,
) {
    val theme = LocalReaderTheme.current
    val context = LocalContext.current
    val language = LocalAppLanguage.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = remember { FocusRequester() }
    var chooser by remember { mutableStateOf(false) }
    var pendingPhoto by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var suggestions by rememberSaveable { mutableStateOf<String?>(null) }
    val photoError = tr("No se pudo abrir la cámara.")
    val imageError = tr("No se pudo leer un título en las imágenes.")
    val voiceError = tr("El servicio de voz de Android no está disponible.")
    val albumError = tr("No se pudo abrir la galería.")
    val partialError = tr("Imágenes sin títulos detectados: %s")
    val latestScopeWorks by rememberUpdatedState(knownWorks)

    LaunchedEffect(active) {
        if (active) {
            delay(255)
            focus.requestFocus()
            keyboard?.show()
        } else {
            keyboard?.hide()
            focusManager.clearFocus()
        }
    }

    fun hideKeyboard() {
        keyboard?.hide()
        focusManager.clearFocus()
    }

    fun analyze(uris: List<Uri>, photo: File? = null) {
        if (uris.isEmpty() || busy) {
            photo?.delete()
            return
        }
        hideKeyboard()
        busy = true
        val works = latestScopeWorks
        scope.launch {
            try {
                val result = VisualTitleSearch.analyze(context, uris, language, works)
                suggestions = result.titles.take(SearchQueries.maxEntries).joinToString("\n")
                if (result.titles.isEmpty()) Toast.makeText(context, imageError, Toast.LENGTH_SHORT).show()
                else if (result.unreadable > 0) Toast.makeText(context, partialError.format(result.unreadable), Toast.LENGTH_SHORT).show()
            } finally {
                photo?.delete()
                busy = false
            }
        }
    }

    val album = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(SearchQueries.maxEntries)) {
        analyze(it)
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { accepted ->
        val photo = pendingPhoto?.let(::File)
        pendingPhoto = null
        if (accepted && photo != null) {
            val uri = runCatching { FileProvider.getUriForFile(context, context.packageName + ".updates", photo) }.getOrNull()
            if (uri != null) analyze(listOf(uri), photo)
            else {
                photo.delete()
                Toast.makeText(context, photoError, Toast.LENGTH_SHORT).show()
            }
        } else photo?.delete()
    }
    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull(String::isNotBlank)?.let { onText(it); onSubmit(it) }
        }
    }

    val hint = if (batchSize > 0) tr("%s títulos en búsqueda").format(batchSize) else tr(placeholder)
    val searchStyle = MaterialTheme.typography.bodyLarge.copy(color = theme.ink, fontFamily = FontFamily.SansSerif)
    Box(Modifier.fillMaxSize()) {
        BlurredPage(backdrop, Modifier.matchParentSize(), tint = .82f)
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
            Row(Modifier.fillMaxWidth().height(58.dp).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { hideKeyboard(); onClose() }) {
                    Icon(Icons.Outlined.ArrowBack, tr("Cerrar búsqueda"), tint = theme.ink)
                }
                BasicTextField(text, onValueChange = onText, singleLine = true,
                    modifier = Modifier.weight(1f).focusRequester(focus).semantics { contentDescription = hint },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSubmit(text); hideKeyboard() }),
                    textStyle = searchStyle, cursorBrush = SolidColor(theme.accent),
                    decorationBox = { field ->
                        Box(Modifier.padding(vertical = 12.dp)) {
                            if (text.isEmpty()) Text(hint, style = searchStyle, color = theme.ink.copy(alpha = .70f), maxLines = 1)
                            field()
                        }
                    })
                if (text.isNotBlank() || batchSize > 0) IconButton(onClick = onClear) {
                    Icon(Icons.Outlined.Close, tr("Limpiar búsqueda"), tint = theme.ink)
                }
                IconButton(enabled = !busy, onClick = {
                    hideKeyboard()
                    val tag = when (language) {
                        "pt" -> "pt-BR"
                        "zh" -> "cmn-Hans-CN"
                        else -> language
                    }
                    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, tag)
                        .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                    runCatching { voice.launch(intent) }
                        .onFailure { Toast.makeText(context, voiceError, Toast.LENGTH_SHORT).show() }
                }) { Icon(Icons.Outlined.Mic, tr("Buscar por voz"), tint = theme.ink) }
                IconButton(enabled = !busy, onClick = { hideKeyboard(); chooser = true }) {
                    if (busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    else Icon(Icons.Outlined.PhotoCamera, tr("Buscar con imágenes"), tint = theme.ink)
                }
            }
            HorizontalDivider(color = theme.ink.copy(alpha = .19f))
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (text.isNotBlank() || batchSize > 0) content()
                else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 5.dp)) {
                    items(history, key = { it }) { term ->
                        val dismiss = rememberSwipeToDismissBoxState()
                        LaunchedEffect(dismiss.currentValue) {
                            if (dismiss.currentValue != SwipeToDismissBoxValue.Settled) onRemove(term)
                        }
                        SwipeToDismissBox(state = dismiss, backgroundContent = {}, modifier = Modifier.animateItem()) {
                            Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).clickable {
                                onPick(term)
                                hideKeyboard()
                            }, verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Outlined.History, null, tint = theme.ink.copy(alpha = .62f),
                                    modifier = Modifier.padding(horizontal = 12.dp).size(24.dp))
                                Text(term, Modifier.weight(1f).padding(vertical = 12.dp), style = searchStyle)
                            }
                        }
                    }
                }
            }
        }
    }

    if (chooser) AlertDialog(onDismissRequest = { chooser = false }, title = { Text(tr("Buscar con imágenes")) },
        text = {
            Column {
                TextButton(onClick = {
                    chooser = false
                    runCatching {
                        val directory = File(context.cacheDir, "search-input").apply { mkdirs() }
                        directory.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 3_600_000 }
                            ?.forEach { it.delete() }
                        val file = File.createTempFile("search-", ".jpg", directory)
                        pendingPhoto = file.absolutePath
                        camera.launch(FileProvider.getUriForFile(context, context.packageName + ".updates", file))
                    }.onFailure {
                        pendingPhoto?.let { File(it).delete() }
                        pendingPhoto = null
                        Toast.makeText(context, photoError, Toast.LENGTH_SHORT).show()
                    }
                }) { Icon(Icons.Outlined.PhotoCamera, null); Spacer(Modifier.width(10.dp)); Text(tr("Tomar foto")) }
                TextButton(onClick = {
                    chooser = false
                    runCatching { album.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                        .onFailure { Toast.makeText(context, albumError, Toast.LENGTH_SHORT).show() }
                }) { Icon(Icons.Outlined.PhotoLibrary, null); Spacer(Modifier.width(10.dp)); Text(tr("Elegir imágenes")) }
            }
        },
        confirmButton = { TextButton(onClick = { chooser = false }) { Text(tr("Cerrar")) } })

    suggestions?.let { draft ->
        val terms = SearchQueries.entries(draft.lines())
        AlertDialog(onDismissRequest = { suggestions = null }, title = { Text(tr("Títulos para buscar")) },
            text = {
                OutlinedTextField(draft, { suggestions = it }, modifier = Modifier.fillMaxWidth(),
                    minLines = 2, maxLines = 7, label = { Text(tr("Una búsqueda por línea, hasta 8")) })
            },
            confirmButton = {
                TextButton(enabled = terms.isNotEmpty(), onClick = { suggestions = null; onBatch(terms) }) {
                    Text(tr("Buscar"))
                }
            },
            dismissButton = { TextButton(onClick = { suggestions = null }) { Text(tr("Cerrar")) } })
    }
}
