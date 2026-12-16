package com.osorio.freemanga

import android.app.Activity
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
import kotlinx.coroutines.launch
import java.io.File

@Composable
internal fun GlassSearchBar(
    backdrop: PageBackdrop,
    placeholder: String,
    text: String,
    batchSize: Int,
    editing: Boolean,
    knownWorks: List<Work>,
    onEdit: () -> Unit,
    onText: (String) -> Unit,
    onBatch: (List<String>) -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val theme = LocalReaderTheme.current
    val context = LocalContext.current
    val language = LocalAppLanguage.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = remember { FocusRequester() }
    var askForFocus by remember { mutableStateOf(false) }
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

    LaunchedEffect(editing, askForFocus) {
        if (editing && askForFocus) {
            focus.requestFocus()
            keyboard?.show()
            askForFocus = false
        }
        if (!editing && !askForFocus) focusManager.clearFocus()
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
                ?.firstOrNull(String::isNotBlank)?.let(onText)
        }
    }

    Box(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 7.dp)
        .height(54.dp).clip(RoundedCornerShape(28.dp))) {
        BlurredPage(backdrop, Modifier.matchParentSize(), tint = .46f)
        Row(Modifier.fillMaxSize().padding(start = 6.dp, end = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = {
                askForFocus = true
                onEdit()
            }) { Icon(Icons.Outlined.Search, tr("Buscar"), tint = theme.ink) }
            val hint = when {
                batchSize > 0 -> tr("%s títulos en búsqueda").format(batchSize)
                else -> tr(placeholder)
            }
            if (editing) {
                BasicTextField(text, onValueChange = onText, singleLine = true,
                    modifier = Modifier.weight(1f).focusRequester(focus).semantics { contentDescription = hint },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { hideKeyboard() }),
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = theme.ink),
                    cursorBrush = SolidColor(theme.accent),
                    decorationBox = { field ->
                        Box {
                            if (text.isEmpty()) Text(hint, color = theme.ink.copy(alpha = .72f), maxLines = 1)
                            field()
                        }
                    })
            } else {
                Text(hint, Modifier.weight(1f).clickable {
                    askForFocus = true
                    onEdit()
                }.padding(vertical = 12.dp), color = theme.ink.copy(alpha = .82f), maxLines = 1)
            }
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
