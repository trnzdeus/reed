package com.trnzdeus.reed.ui.theme

import androidx.compose.ui.graphics.Color

// Colour tokens from docs/design.md ("Colour tokens"). One shared theme for the Library AND the book.

// ---- The brand palette "Oxblood & Cream" ----
val Oxblood = Color(0xFF5A1E24)
val Cream = Color(0xFFE9D8B4)
val Paper = Color(0xFFF6ECD8)
val PageLine = Color(0xFFDCCAA8)
val Tan = Color(0xFFC08A5B)
val CoverRed = Color(0xFF9C3D3F)

/** Dark surfaces (player pill, sheets, Import pill, glyph circle): the same in every theme, with [Cream] text. */
val DarkSurface = Color(0xFF2A1A1D)

/** On dark panels: quieter text (captions) and the secondary colour of mono labels, dots and thin lines. */
val PanelMuted = Color(0xFFB8A68E)
val PanelKey = Color(0xFFA08B77)
/** On dark panels: the darker track of a segmented choice or a switch, and a thin line's empty part. */
val PanelTrack = Color(0xFF1C1214)
val PanelLine = Color(0xFF4A3236)

/** One reading theme's tokens: page, text (ink), quieter text (secondary), the one accent, and a soft tint. */
data class ThemeTokens(
    val background: Color,
    val ink: Color,
    val secondary: Color,
    val accent: Color,
    val tint: Color,
)

val PaperTokens = ThemeTokens(
    background = Paper,
    ink = Color(0xFF2B1A17),
    secondary = Color(0xFF6B5A52),
    accent = Oxblood,
    tint = Cream,
)

val SepiaTokens = ThemeTokens(
    background = Color(0xFFEAD9BC),
    ink = Color(0xFF3B2A1E),
    secondary = Color(0xFF6E5A47),
    accent = Oxblood,
    tint = Color(0xFFD9C29A),
)

val NightTokens = ThemeTokens(
    background = Color(0xFF1C1214),
    ink = Cream,
    secondary = Color(0xFFB8A68E),
    accent = Cream,
    tint = Oxblood,
)

/**
 * The surround around a comic's page (F1, Terry's choice 8 Dec 2026, design.md "Comics"): plain black in every theme, as
 * if the screen were off around the page. The controls on it are cream.
 */
val ComicSurround = Color(0xFF000000)

/**
 * The surround around a full-screen picture in a book (`PictureFullScreen`; Step 48's comic colours, kept there): a
 * little darker than the theme's background, so the picture stands out.
 */
fun pictureSurround(theme: com.trnzdeus.reed.data.ReadingTheme): Color = when (theme) {
    com.trnzdeus.reed.data.ReadingTheme.PAPER -> Color(0xFFE4D9C3)
    com.trnzdeus.reed.data.ReadingTheme.SEPIA -> Color(0xFFD8C6A4)
    com.trnzdeus.reed.data.ReadingTheme.NIGHT -> Color(0xFF110B0C)
}

/** The Continue deck's card colours (background, text), by the slot a book got: oxblood, tan, dark. */
val DeckCardColors = listOf(Oxblood to Cream, Tan to PaperTokens.ink, DarkSurface to Cream)

// ---- Generated book covers (until real cover images exist): each pair is (cover colour, text colour) ----
val CoverDarkBrown = Color(0xFF3B2A22)
val CoverSlate = Color(0xFF3E4A59)
val CoverOlive = Color(0xFF5B6236)
/** Dark text for light covers (tan, cream). */
val InkBrown = PaperTokens.ink
