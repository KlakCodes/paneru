package com.klakcodes.paneru.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

/** Every text colour in Paneru's schemes must read at 4.5:1 or more on everything it's drawn on (WCAG AA). */
class PaneruColoursTest {

    private fun channel(c: Float): Double = if (c <= 0.04045f) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)

    private fun luminance(c: Color): Double {
        require(c.alpha == 1f) { "composite translucent colours first" }
        return 0.2126 * channel(c.red) + 0.7152 * channel(c.green) + 0.0722 * channel(c.blue)
    }

    private fun contrast(a: Color, b: Color): Double {
        val (hi, lo) = luminance(a).let { la -> luminance(b).let { lb -> if (la > lb) la to lb else lb to la } }
        return (hi + 0.05) / (lo + 0.05)
    }

    private val failures = mutableListOf<String>()

    private fun check(name: String, text: Color, background: Color, minimum: Double = 4.5) {
        val ratio = contrast(text, background)
        if (ratio < minimum) failures += "$name: %.2f:1 (needs %.1f)".format(ratio, minimum)
    }

    private fun checkScheme(label: String, s: ColorScheme) {
        // Each "on" colour on its own container.
        check("$label onPrimary/primary (buttons, New badge)", s.onPrimary, s.primary)
        check("$label onPrimaryContainer", s.onPrimaryContainer, s.primaryContainer)
        check("$label onSecondary", s.onSecondary, s.secondary)
        check("$label onSecondaryContainer (selected chips)", s.onSecondaryContainer, s.secondaryContainer)
        check("$label onTertiary", s.onTertiary, s.tertiary)
        check("$label onTertiaryContainer", s.onTertiaryContainer, s.tertiaryContainer)
        check("$label onError", s.onError, s.error)
        check("$label onErrorContainer", s.onErrorContainer, s.errorContainer)
        check("$label onBackground", s.onBackground, s.background)
        check("$label inverseOnSurface", s.inverseOnSurface, s.inverseSurface)
        check("$label inversePrimary on inverseSurface (snackbar action)", s.inversePrimary, s.inverseSurface)

        // Text that sits on any surface: body text, secondary labels (folder tile counts, cover titles
        // without a cover), text buttons and error text.
        val surfaces = mapOf(
            "surface" to s.surface,
            "surfaceVariant" to s.surfaceVariant,
            "surfaceBright" to s.surfaceBright,
            "surfaceDim" to s.surfaceDim,
            "containerLowest" to s.surfaceContainerLowest,
            "containerLow" to s.surfaceContainerLow,
            "container" to s.surfaceContainer,
            "containerHigh" to s.surfaceContainerHigh,
            "containerHighest" to s.surfaceContainerHighest,
        )
        for ((name, bg) in surfaces) {
            check("$label onSurface on $name", s.onSurface, bg)
            check("$label onSurfaceVariant on $name", s.onSurfaceVariant, bg)
            check("$label primary text on $name", s.primary, bg)
            check("$label error text on $name", s.error, bg)
            // Lines and progress bars: 3:1 for parts of the interface that aren't text.
            check("$label outline on $name", s.outline, bg, minimum = 3.0)
        }
        // On a selected chip, text and the red of the container's neighbour must still read.
        check("$label primary on primaryContainer", s.primary, s.primaryContainer, minimum = 3.0)
    }

    @Test
    fun lightSchemeTextReads() {
        checkScheme("light", PaneruColours.light)
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    @Test
    fun darkSchemeTextReads() {
        checkScheme("dark", PaneruColours.dark)
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    @Test
    fun readerControlsReadOverAnyPage() {
        // The reader's bars are slightly see-through, over a page that may be black or white.
        val scheme = PaneruColours.dark
        for ((page, under) in listOf("black" to Color.Black, "white" to Color.White)) {
            val bar = PaneruColours.ReaderBar.compositeOver(under)
            check("reader bar text over $page", scheme.onSurface, bar)
            check("reader bar secondary text over $page", scheme.onSurfaceVariant, bar)
            check("reader bar red text over $page", scheme.primary, bar)
            check("reader selected chip over $page", scheme.onSecondaryContainer, scheme.secondaryContainer.compositeOver(bar))
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    @Test
    fun badgesOnCoversRead() {
        // "New" on a cover: white on the red badge. Panel numbers on the page: white on the icon's red.
        check("New badge (light)", PaneruColours.light.onPrimary, PaneruColours.light.primary)
        check("New badge (dark)", PaneruColours.dark.onPrimary, PaneruColours.dark.primary)
        check("panel number badge", Color.White, PaneruColours.Red)
        // The folder badge's label colour on its ink chip, whatever the cover underneath.
        for (under in listOf(Color.Black, Color.White)) {
            check("folder badge", PaneruColours.Cream, PaneruColours.Ink.copy(alpha = 0.8f).compositeOver(under), minimum = 3.0)
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }
}
