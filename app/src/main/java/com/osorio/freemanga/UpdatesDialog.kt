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
    installed: InstalledVersion,
    onAutomatic: (Boolean) -> Unit,
    onCheck: () -> Unit,
    onInstall: (File) -> Unit,
    onClose: () -> Unit
) {
    AlertDialog(onDismissRequest = onClose, title = { Text(tr("Actualizaciones de FreeManga")) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Surface(color=MaterialTheme.colorScheme.surfaceVariant,shape=MaterialTheme.shapes.medium,
                modifier=Modifier.fillMaxWidth()){
                Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                    Text(tr("Versión instalada"),style=MaterialTheme.typography.labelMedium)
                    Text("FreeManga "+installed.name,style=MaterialTheme.typography.titleMedium)
                    Text(tr("Compilación instalada: %s").format(installed.code),style=MaterialTheme.typography.bodyMedium)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Buscar y descargar automáticamente"), Modifier.weight(1f))
                Switch(checked = automatic, onCheckedChange = onAutomatic)
            }
            when (status) {
                UpdateStatus.Checking -> {
                    Text(tr("Consultando la versión publicada…"))
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                UpdateStatus.Current -> Text(tr("Ya tienes la versión publicada más reciente."))
                UpdateStatus.Unavailable -> Text(tr("No se pudo comprobar o verificar la actualización. Puedes reintentar."))
                is UpdateStatus.Ready -> Text(tr("Compilación %s lista para instalar.").format(status.version))
                null -> Text(tr("Todavía no se ha comprobado la versión publicada."))
            }
            TextButton(onClick = onCheck, enabled = status != UpdateStatus.Checking) { Text(tr("Comprobar")) }
        }
    }, confirmButton = {
        if (status is UpdateStatus.Ready) TextButton(onClick = { onInstall(status.apk) }) { Text(tr("Instalar")) }
        else TextButton(onClick = onClose) { Text(tr("Cerrar")) }
    }, dismissButton = {
        if (status is UpdateStatus.Ready) TextButton(onClick = onClose) { Text(tr("Cerrar")) }
    })
}
