package io.neiam.apolloscrib.ui.theme

import android.content.Context
import android.content.res.Configuration
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import io.neiam.apolloscrib.data.Settings
import org.neiam.theme.AppTheme
import org.neiam.theme.NeiamTheme
import org.neiam.theme.SYSTEM_THEME_KEY
import org.neiam.theme.appThemeByKey
import org.neiam.theme.appThemeForKey

/**
 * The app's own pieces over neiam-theme-android: the palettes, B612 and the
 * corners are the library's ([NeiamTheme]).
 */

/**
 * A stored theme key's palette, given whether the OS is in night mode: the
 * library's appThemeForKey for the home screen widgets, which build
 * RemoteViews from a Context with no composition to read.
 */
fun appThemeForKey(key: String?, systemInDark: Boolean): AppTheme =
    if (key == null || key == SYSTEM_THEME_KEY) {
        appThemeByKey(if (systemInDark) "dark" else "light")
    } else {
        appThemeByKey(key)
    }

/** Night mode off a Context, for the widgets' non-Compose resolution. */
fun Context.systemInDarkMode(): Boolean =
    resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
        Configuration.UI_MODE_NIGHT_YES

/** The theme the user picked, read from settings (the configuration activity). */
@Composable
fun CribTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val settings = remember { Settings(context) }
    NeiamTheme(theme = appThemeForKey(settings.themeKey), content = content)
}

/**
 * NeiamTheme's `adjust` for a page over the shader: Material's background
 * transparent, so a Scaffold lets the field through; whoever asks for it
 * paints the ground themselves, behind everything (MainActivity does, as
 * party² does).
 */
val ClearBackground: ColorScheme.() -> ColorScheme = { copy(background = Color.Transparent) }
