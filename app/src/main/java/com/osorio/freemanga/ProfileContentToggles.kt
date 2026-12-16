package com.osorio.freemanga

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable
internal fun ProfileContentToggles(enabled: Set<String>, onToggle: (String) -> Unit) {
    val theme = LocalReaderTheme.current
    val language = LocalAppLanguage.current
    val hideLabel = tr("Ocultar %s")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally)) {
        ContentPreferences.emoji.forEach { (key, emoji) ->
            val hidden = key !in enabled
            val label = if (key == "adult") "+18" else GenreTags.label(key, language)
            Box(Modifier.size(48.dp).background(if (hidden) theme.accent.copy(alpha = .24f) else Color.Transparent, CircleShape)
                .toggleable(value = hidden, role = Role.Switch, onValueChange = { onToggle(key) })
                .semantics { contentDescription = hideLabel.format(label) }, contentAlignment = Alignment.Center) {
                Text(emoji, Modifier.alpha(if (hidden) 1f else .52f), style = MaterialTheme.typography.titleLarge)
            }
        }
    }
}
