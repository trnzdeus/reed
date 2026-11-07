package com.trnzdeus.reed.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.trnzdeus.reed.R

// Reed's five typefaces (docs/design.md "Typography"). All are bundled in res/font (SIL Open Font License; the licences
// are in assets/licenses), so they work offline and look the same on every phone.
//
// Most are "variable" fonts: ONE file holds every weight (and, for Fraunces and Literata, every optical size: letter
// shapes tuned for big or small text). Each Font(...) below picks a point on those axes with FontVariation.

@OptIn(ExperimentalTextApi::class)
private fun variable(res: Int, weight: Int, style: FontStyle = FontStyle.Normal, vararg extra: FontVariation.Setting) =
    Font(res, FontWeight(weight), style, variationSettings = FontVariation.Settings(FontVariation.weight(weight), *extra))

/** Headings and display: Fraunces at a large optical size (crisp, high-contrast letters for big text). */
@OptIn(ExperimentalTextApi::class)
val FrauncesDisplay = FontFamily(
    listOf(400, 500, 600).map { variable(R.font.fraunces, it, FontStyle.Normal, FontVariation.Setting("opsz", 144f)) },
)

/** Fraunces for smaller titles (22 sp and below): a middle optical size, sturdier at that size. */
@OptIn(ExperimentalTextApi::class)
val FrauncesTitle = FontFamily(
    listOf(400, 500, 600).map { variable(R.font.fraunces, it, FontStyle.Normal, FontVariation.Setting("opsz", 36f)) },
)

/** Book text: Literata, upright and italic (books use italics for emphasis and titles). */
val Literata = FontFamily(
    listOf(400, 500, 700).flatMap {
        listOf(variable(R.font.literata, it), variable(R.font.literata_italic, it, FontStyle.Italic))
    },
)

/** Buttons, labels and other UI text. */
val Manrope = FontFamily(listOf(400, 500, 600, 700).map { variable(R.font.manrope, it) })

/** Technical labels: dates, chapter codes, times, percentages. */
val PlexMono = FontFamily(
    Font(R.font.ibm_plex_mono_regular, FontWeight.Normal),
    Font(R.font.ibm_plex_mono_medium, FontWeight.Medium),
    Font(R.font.ibm_plex_mono_semibold, FontWeight.SemiBold),
)

/** Big dot-matrix numerals (time left, progress %). */
val Doto = FontFamily(variable(R.font.doto, 700))

private val defaults = Typography()
private val tight = (-0.02).em

/**
 * Material's text roles with Reed's fonts. Sizes stay Material's defaults (what the screens were designed with);
 * only the typefaces change: Fraunces for display, headlines and large titles, Manrope for everything else.
 */
val ReedTypography = Typography(
    displayLarge = defaults.displayLarge.copy(fontFamily = FrauncesDisplay, fontWeight = FontWeight.Medium, letterSpacing = tight),
    displayMedium = defaults.displayMedium.copy(fontFamily = FrauncesDisplay, fontWeight = FontWeight.Medium, letterSpacing = tight),
    displaySmall = defaults.displaySmall.copy(fontFamily = FrauncesDisplay, fontWeight = FontWeight.Medium, letterSpacing = tight),
    headlineLarge = defaults.headlineLarge.copy(fontFamily = FrauncesDisplay, fontWeight = FontWeight.Medium, letterSpacing = tight),
    headlineMedium = defaults.headlineMedium.copy(fontFamily = FrauncesDisplay, fontWeight = FontWeight.Medium, letterSpacing = tight),
    headlineSmall = defaults.headlineSmall.copy(fontFamily = FrauncesTitle, fontWeight = FontWeight.Medium, letterSpacing = tight),
    titleLarge = defaults.titleLarge.copy(fontFamily = FrauncesTitle, fontWeight = FontWeight.Medium, letterSpacing = tight),
    titleMedium = defaults.titleMedium.copy(fontFamily = Manrope, fontWeight = FontWeight.SemiBold),
    titleSmall = defaults.titleSmall.copy(fontFamily = Manrope, fontWeight = FontWeight.SemiBold),
    bodyLarge = defaults.bodyLarge.copy(fontFamily = Manrope),
    bodyMedium = defaults.bodyMedium.copy(fontFamily = Manrope),
    bodySmall = defaults.bodySmall.copy(fontFamily = Manrope),
    labelLarge = defaults.labelLarge.copy(fontFamily = Manrope, fontWeight = FontWeight.SemiBold),
    labelMedium = defaults.labelMedium.copy(fontFamily = Manrope, fontWeight = FontWeight.SemiBold),
    labelSmall = defaults.labelSmall.copy(fontFamily = Manrope, fontWeight = FontWeight.SemiBold),
)

/** The spec's text levels that aren't Material roles. */
object ReedText {
    /** Book text in Literata at [sizeSp] (line height as the Reader uses today). */
    fun reading(sizeSp: Int) = TextStyle(fontFamily = Literata, fontSize = sizeSp.sp, lineHeight = (sizeSp * 1.55f).sp)

    /** Mono labels: "CHAPTER 07", "1:24:05", "42%". Spaced out, figures all the same width; write the text in capitals. */
    val mono = TextStyle(
        fontFamily = PlexMono,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        letterSpacing = 0.14.em,
        fontFeatureSettings = "tnum",
    )

    /** Big dot-matrix numerals (22–64 sp in the spec; pick the size where used). */
    val numerals = TextStyle(fontFamily = Doto, fontWeight = FontWeight.Bold, fontSize = 24.sp)
}
