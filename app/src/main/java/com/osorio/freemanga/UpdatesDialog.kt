package com.osorio.freemanga

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.io.File

@Composable internal fun UpdatesDialog(
    automatic: Boolean,
    status: UpdateStatus?,
    onAutomatic: (Boolean) -> Unit,
    onCheck: () -> Unit,
    onInstall: (File) -> Unit,
    onClose: () -> Unit
) {
    AlertDialog(onDismissRequest = onClose, title = { Text("Actualizaciones de FreeManga") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Buscar y descargar automáticamente", Modifier.weight(1f))
                Switch(checked = automatic, onCheckedChange = onAutomatic)
            }
            when (status) {
                UpdateStatus.Checking -> {
                    Text("Consultando la versión publicada…")
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                UpdateStatus.Current -> Text("Ya tienes la versión publicada más reciente.")
                UpdateStatus.Unavailable -> Text("No se pudo comprobar o verificar la actualización. Puedes reintentar.")
                is UpdateStatus.Ready -> Text("Compilación ${status.version} lista para instalar.")
                null -> Unit
            }
            TextButton(onClick = onCheck, enabled = status != UpdateStatus.Checking) { Text("Comprobar") }
        }
    }, confirmButton = {
        if (status is UpdateStatus.Ready) TextButton(onClick = { onInstall(status.apk) }) { Text("Instalar") }
        else TextButton(onClick = onClose) { Text("Cerrar") }
    }, dismissButton = {
        if (status is UpdateStatus.Ready) TextButton(onClick = onClose) { Text("Cerrar") }
    })
}
