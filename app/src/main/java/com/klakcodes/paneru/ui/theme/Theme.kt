package com.klakcodes.paneru.ui.theme

import android.os.Build
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

/** Comics read best on a dark surround, so the app is always dark. It uses wallpaper colours on Android 12+. */
@Composable
fun PaneruTheme(content: @Composable () -> Unit) {
    val scheme = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        dynamicDarkColorScheme(LocalContext.current)
    } else {
        darkColorScheme(primary = Color(0xFFFFC94D), onPrimary = Color(0xFF3A2A00), surface = Color(0xFF1E1B2E))
    }
    MaterialTheme(colorScheme = scheme, content = content)
}
