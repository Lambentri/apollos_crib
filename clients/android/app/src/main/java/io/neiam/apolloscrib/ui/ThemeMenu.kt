package io.neiam.apolloscrib.ui

import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import io.neiam.apolloscrib.ui.theme.ALL_THEMES
import io.neiam.apolloscrib.ui.theme.SYSTEM_THEME_KEY
import org.neiam.backdrop.BackgroundEffectsDialog
import org.neiam.backdrop.BackgroundMenuItems

/**
 * party²'s theme picker: System, then each palette; then the background
 * patterns, and the way into their effects.
 *
 * A bare dropdown rather than party²'s palette button, because this app has
 * no icon set to draw one from -- whoever shows it puts it in a Box beside
 * the thing that opens it.
 */
@Composable
fun ThemeMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    themeKey: String,
    onPick: (String) -> Unit
) {
    var effects by remember { mutableStateOf(false) }
    fun ticked(on: Boolean, label: String) = if (on) "• $label" else label

    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(
            text = { Text(ticked(themeKey == SYSTEM_THEME_KEY, "System")) },
            onClick = { onDismiss(); onPick(SYSTEM_THEME_KEY) },
        )
        ALL_THEMES.forEach { theme ->
            DropdownMenuItem(
                text = { Text(ticked(theme.key == themeKey, theme.name)) },
                onClick = { onDismiss(); onPick(theme.key) },
            )
        }
        BackgroundMenuItems(onDone = onDismiss, onEffects = { effects = true })
    }

    if (effects) BackgroundEffectsDialog(onDismiss = { effects = false })
}

