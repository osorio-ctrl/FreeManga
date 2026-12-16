package com.osorio.freemanga

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable
internal fun ProfileContentToggles(enabled: Set<String>, onToggle: (String) -> Unit) {
    val theme = LocalReaderTheme.current
    val language = LocalAppLanguage.current
    val icons = listOf(null, Icons.Outlined.DarkMode, Icons.Outlined.WaterDrop, Icons.Outlined.Male, Icons.Outlined.Female)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
        ContentPreferences.categories.forEachIndexed { index, key ->
            val on = key in enabled
            val label = if (key == "adult") "+18" else GenreTags.label(key, language)
            val color = if (on) theme.accent else theme.ink.copy(alpha = .38f)
            Box(Modifier.size(48.dp).toggleable(value = on, role = Role.Switch, onValueChange = { onToggle(key) })
                .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
                val icon = icons[index]
                if (icon == null) Text("+18", color = color, style = MaterialTheme.typography.titleSmall)
                else Icon(icon, null, tint = color, modifier = Modifier.size(24.dp))
            }
        }
    }
}
