package com.trnzdeus.reed.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// "Oxblood & Cream" palette from CLAUDE.md
val Oxblood = Color(0xFF5A1E24)
val Cream = Color(0xFFE9D8B4)
val Paper = Color(0xFFF6ECD8)

private val ReedDarkColors = darkColorScheme(
    primary = Cream,
    onPrimary = Oxblood,
    background = Oxblood,
    onBackground = Cream,
    surface = Oxblood,
    onSurface = Cream,
)

/** Wraps every screen so they all share Reed's colours. Light theme comes later. */
@Composable
fun ReedTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = ReedDarkColors, content = content)
}
