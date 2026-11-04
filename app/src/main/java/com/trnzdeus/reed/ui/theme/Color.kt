package com.trnzdeus.reed.ui.theme

import androidx.compose.ui.graphics.Color

// "Oxblood & Cream" palette from CLAUDE.md
val Oxblood = Color(0xFF5A1E24)   // brand background, light-theme accent
val Cream = Color(0xFFE9D8B4)     // wave bars, dark-theme accent and text
val Paper = Color(0xFFF6ECD8)     // light-theme background
val PageLine = Color(0xFFDCCAA8)  // thin lines / dividers
val Tan = Color(0xFFC08A5B)       // cover accent
val CoverRed = Color(0xFF9C3D3F)  // cover accent

// Extra shades for comfortable reading (not in the logo itself)
val InkOxblood = Color(0xFF1F0F11)    // dark-theme background: near-black with a hint of oxblood
val DeepOxblood = Color(0xFF2B1619)   // dark-theme cards / panels, a step lighter than the background
val InkBrown = Color(0xFF2B1A1A)      // light-theme text: softer than pure black on paper
val PaperShade = Color(0xFFEDE0C6)    // light-theme cards / panels, a step darker than paper

// "Container" steps: Material 3 uses these for bars, menus and panels (lowest = closest to background)
val PaperLowest = Color(0xFFFBF5E9)
val PaperLow = Color(0xFFF3E7D0)
val PaperHigh = Color(0xFFE8DABD)
val PaperHighest = Color(0xFFE2D3B4)
val InkLowest = Color(0xFF180B0D)
val InkLow = Color(0xFF261315)
val InkHigh = Color(0xFF341C1F)
val InkHighest = Color(0xFF3D2226)

// Generated book covers (until real cover images are imported).
// Each pair is (cover colour, text colour) with good contrast.
val CoverDarkBrown = Color(0xFF3B2A22)
val CoverSlate = Color(0xFF3E4A59)
val CoverOlive = Color(0xFF5B6236)

// Sepia reading theme: deeper creams for panels and lines on the Cream page
val SepiaLow = Color(0xFFE3D0A9)
val SepiaContainer = Color(0xFFDDC89E)
val SepiaHigh = Color(0xFFD6C094)
val SepiaHighest = Color(0xFFCFB889)
val SepiaLine = Color(0xFFCDB78E)
