package com.klakcodes.paneru.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.klakcodes.paneru.settings.ColourChoice
import com.klakcodes.paneru.settings.ThemeMode

/** One set of corner radii everywhere: badges 4dp, covers and folder tiles 8dp, cards 12dp, panels 16dp. */
val PaneruShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/** Whether the app is dark with this [theme] setting. */
@Composable
fun ThemeMode.isDark(): Boolean = when (this) {
    ThemeMode.System -> isSystemInDarkTheme()
    ThemeMode.Light -> false
    ThemeMode.Dark -> true
}

/** Wallpaper colours exist from Android 12. */
val wallpaperColoursAvailable: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

/**
 * The app's look outside the reader: Paneru's cream, ink and red ([PaneruColours]), light or dark, or the
 * wallpaper's colours on Android 12+.
 */
@Composable
fun PaneruTheme(dark: Boolean, colours: ColourChoice, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val scheme = when {
        colours == ColourChoice.Wallpaper && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> PaneruColours.dark
        else -> PaneruColours.light
    }
    MaterialTheme(colorScheme = scheme, typography = PaneruTypography, shapes = PaneruShapes, content = content)
}

/**
 * The reader: always Paneru's dark palette, whatever the app's theme, since comics read best on black.
 * Its bars, the end panel, Edit panels and their dialogs use it.
 */
@Composable
fun ReaderTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = PaneruColours.dark, typography = PaneruTypography, shapes = PaneruShapes, content = content)
}
