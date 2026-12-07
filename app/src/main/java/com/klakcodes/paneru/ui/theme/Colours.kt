package com.klakcodes.paneru.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/**
 * Paneru's palette, from the app icon ("Paper spotlight"): cream paper, ink and one red panel.
 *
 * Every text colour here is checked against the backgrounds it's drawn on (4.5:1 or more) in
 * `PaneruColoursTest`. Change a value there and the test says whether it still reads.
 */
object PaneruColours {
    val Cream = Color(0xFFF7F3EA)
    val Ink = Color(0xFF141413)
    /** The icon's red. Fills only (badges, outlines on the page): as text on cream it's just under 4.5:1. */
    val Red = Color(0xFFD7263D)

    /** The red as text and button colour on cream: a shade deeper than the icon's, so it passes 4.5:1. */
    private val RedOnPaper = Color(0xFFB81D33)

    /** A softer red for dark surfaces. */
    private val SoftRed = Color(0xFFFF8088)

    val light: ColorScheme = lightColorScheme(
        primary = RedOnPaper,
        onPrimary = Color.White,
        primaryContainer = Color(0xFFFFDAD9),
        onPrimaryContainer = Color(0xFF5C0012),
        inversePrimary = SoftRed,
        // Warm greys from the ink, for the quieter controls.
        secondary = Color(0xFF5E5850),
        onSecondary = Color.White,
        // Selected chips: a red-tinted paper.
        secondaryContainer = Color(0xFFF6D8D4),
        onSecondaryContainer = Ink,
        tertiary = Color(0xFF3D5568),
        onTertiary = Color.White,
        tertiaryContainer = Color(0xFFD6E4EF),
        onTertiaryContainer = Color(0xFF0F2230),
        background = Cream,
        onBackground = Ink,
        surface = Cream,
        onSurface = Ink,
        surfaceVariant = Color(0xFFE9E3D6),
        onSurfaceVariant = Color(0xFF4A463F),
        surfaceTint = RedOnPaper,
        inverseSurface = Color(0xFF2B2A27),
        inverseOnSurface = Color(0xFFF4F0E7),
        error = Color(0xFFBA1A1A),
        onError = Color.White,
        errorContainer = Color(0xFFFFDAD6),
        onErrorContainer = Color(0xFF410002),
        outline = Color(0xFF7B756B),
        outlineVariant = Color(0xFFCEC7B9),
        scrim = Color.Black,
        surfaceBright = Color(0xFFFBF8F2),
        surfaceDim = Color(0xFFE1DBCE),
        surfaceContainerLowest = Color.White,
        surfaceContainerLow = Color(0xFFF2EEE4),
        surfaceContainer = Color(0xFFEDE8DD),
        surfaceContainerHigh = Color(0xFFE8E2D6),
        surfaceContainerHighest = Color(0xFFE2DCCF),
    )

    val dark: ColorScheme = darkColorScheme(
        primary = SoftRed,
        onPrimary = Ink,
        primaryContainer = Color(0xFF8E1A2C),
        onPrimaryContainer = Color(0xFFFFDAD9),
        inversePrimary = RedOnPaper,
        secondary = Color(0xFFD3C9BC),
        onSecondary = Color(0xFF2A2620),
        // Selected chips: a dark red tint.
        secondaryContainer = Color(0xFF4F2429),
        onSecondaryContainer = Color(0xFFFFDAD9),
        tertiary = Color(0xFFA9C7DA),
        onTertiary = Color(0xFF0F2230),
        tertiaryContainer = Color(0xFF2C4252),
        onTertiaryContainer = Color(0xFFD6E4EF),
        background = Ink,
        onBackground = Cream,
        surface = Ink,
        onSurface = Cream,
        surfaceVariant = Color(0xFF3A3833),
        onSurfaceVariant = Color(0xFFD2CBBE),
        surfaceTint = SoftRed,
        inverseSurface = Color(0xFFE8E3D9),
        inverseOnSurface = Color(0xFF2B2A27),
        error = Color(0xFFFFB4AB),
        onError = Color(0xFF690005),
        errorContainer = Color(0xFF93000A),
        onErrorContainer = Color(0xFFFFDAD6),
        outline = Color(0xFF9A948A),
        outlineVariant = Color(0xFF4A4741),
        scrim = Color.Black,
        // Ink-black surfaces, with the containers lifted a little each step.
        surfaceBright = Color(0xFF3A3936),
        surfaceDim = Ink,
        surfaceContainerLowest = Color(0xFF0E0E0D),
        surfaceContainerLow = Color(0xFF1C1C1A),
        surfaceContainer = Color(0xFF21201E),
        surfaceContainerHigh = Color(0xFF2B2A27),
        surfaceContainerHighest = Color(0xFF363532),
    )

    /** The reader's bars and panels over the black page: ink, slightly see-through. */
    val ReaderBar = Ink.copy(alpha = 0.92f)
}
