package com.osorio.freemanga

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Composable internal fun ReadingSettingsDialog(onClose: () -> Unit, onLocal: () -> Unit, onUpdates: () -> Unit, onLanguage: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("reading-alerts", 0) }
    var chapters by remember { mutableStateOf(prefs.getBoolean("chapters", false)) }
    var news by remember { mutableStateOf(prefs.getBoolean("news", false)) }
    var pending by remember { mutableStateOf("") }
    var denied by remember { mutableStateOf(false) }
    fun set(key: String, enabled: Boolean) {
        prefs.edit().putBoolean(key, enabled).apply()
        if (key == "chapters") chapters = enabled else news = enabled
        ReadingNotifications.configure(context)
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        denied = !granted
        if (granted && pending.isNotEmpty()) set(pending, true)
        pending = ""
    }
    fun toggle(key: String, enabled: Boolean) {
        if (enabled && Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            pending = key
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else set(key, enabled)
    }
    AlertDialog(onDismissRequest = onClose, title = { Text(tr("Ajustes")) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Nuevos capítulos de mi biblioteca"), Modifier.weight(1f))
                Switch(chapters, { toggle("chapters", it) })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Noticias sobre mis obras"), Modifier.weight(1f))
                Switch(news, { toggle("news", it) })
            }
            if (denied) Text(tr("Permite las notificaciones de FreeManga en Android para activar los avisos."))
            HorizontalDivider()
            TextButton(onClick = onLocal) { Text(tr("Abrir imágenes locales")) }
            TextButton(onClick = onLanguage) { Text(tr("Idioma de la aplicación")) }
            TextButton(onClick = onUpdates) { Text(tr("Actualizaciones de la APK")) }
        }
    }, confirmButton = { TextButton(onClick = onClose) { Text(tr("Cerrar")) } })
}
