package com.klakcodes.paneru.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.klakcodes.paneru.R

// Headings use Roboto Flex (SIL Open Font License, bundled in res/font, never downloaded), cut narrow and
// heavy for a bit of comic-lettering character. Everything else uses the system's own sans.

/** Narrower than normal (100), for a slightly condensed heading. */
private const val HEADING_WIDTH = 84f

@OptIn(ExperimentalTextApi::class)
private fun robotoFlex(weight: FontWeight) = Font(
    R.font.roboto_flex,
    weight = weight,
    variationSettings = FontVariation.Settings(
        FontVariation.weight(weight.weight),
        FontVariation.width(HEADING_WIDTH),
    ),
)

val HeadingFamily = FontFamily(
    robotoFlex(FontWeight.Bold),
    robotoFlex(FontWeight.ExtraBold),
    robotoFlex(FontWeight.Black),
)

private val Base = Typography()

private fun TextStyle.heading(weight: FontWeight) = copy(fontFamily = HeadingFamily, fontWeight = weight)

/** Display and headline styles, and the large title (the top bar's), are headings; the rest is plain. */
val PaneruTypography = Typography(
    displayLarge = Base.displayLarge.heading(FontWeight.Black),
    displayMedium = Base.displayMedium.heading(FontWeight.Black),
    displaySmall = Base.displaySmall.heading(FontWeight.Black),
    headlineLarge = Base.headlineLarge.heading(FontWeight.Black),
    headlineMedium = Base.headlineMedium.heading(FontWeight.ExtraBold),
    headlineSmall = Base.headlineSmall.heading(FontWeight.ExtraBold),
    titleLarge = Base.titleLarge.heading(FontWeight.ExtraBold).copy(fontSize = 24.sp, letterSpacing = 0.sp),
)
