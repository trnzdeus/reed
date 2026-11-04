package com.trnzdeus.reed.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import com.trnzdeus.reed.data.ReadingTheme

// "primary" is the accent: use it sparingly (current-sentence highlight, play button, progress).
// Every colour role is set on purpose, so no default Material lavender sneaks in.

private val ReedLightColors = lightColorScheme(
    primary = Oxblood,
    onPrimary = Cream,
    primaryContainer = Oxblood,
    onPrimaryContainer = Cream,
    inversePrimary = Cream,
    secondary = Tan,
    onSecondary = InkBrown,
    tertiary = CoverRed,
    onTertiary = Paper,
    background = Paper,
    onBackground = InkBrown,
    surface = Paper,
    onSurface = InkBrown,
    surfaceVariant = PaperShade,
    onSurfaceVariant = InkBrown.copy(alpha = 0.72f),
    surfaceTint = Paper,
    surfaceContainerLowest = PaperLowest,
    surfaceContainerLow = PaperLow,
    surfaceContainer = PaperShade,
    surfaceContainerHigh = PaperHigh,
    surfaceContainerHighest = PaperHighest,
    inverseSurface = InkBrown,
    inverseOnSurface = Paper,
    outline = PageLine,
    outlineVariant = PageLine,
)

private val ReedDarkColors = darkColorScheme(
    primary = Cream,
    onPrimary = Oxblood,
    primaryContainer = Cream,
    onPrimaryContainer = Oxblood,
    inversePrimary = Oxblood,
    secondary = Tan,
    onSecondary = InkOxblood,
    tertiary = CoverRed,
    onTertiary = Cream,
    background = InkOxblood,
    onBackground = Cream,
    surface = InkOxblood,
    onSurface = Cream,
    surfaceVariant = DeepOxblood,
    onSurfaceVariant = Cream.copy(alpha = 0.72f),
    surfaceTint = InkOxblood,
    surfaceContainerLowest = InkLowest,
    surfaceContainerLow = InkLow,
    surfaceContainer = DeepOxblood,
    surfaceContainerHigh = InkHigh,
    surfaceContainerHighest = InkHighest,
    inverseSurface = Cream,
    inverseOnSurface = InkOxblood,
    outline = Oxblood,
    outlineVariant = InkHighest,
)

/**
 * Wraps every screen so they all share Reed's colours.
 * Follows the phone's light/dark setting automatically.
 */
@Composable
fun ReedTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) ReedDarkColors else ReedLightColors,
        content = content,
    )
}

// ---- Reading themes (the Reader only) ----

/** Sepia: a warmer, deeper cream page with dark-brown text. */
private val SepiaColors = ReedLightColors.copy(
    background = Cream,
    surface = Cream,
    onBackground = CoverDarkBrown,
    onSurface = CoverDarkBrown,
    onSurfaceVariant = CoverDarkBrown.copy(alpha = 0.72f),
    surfaceTint = Cream,
    surfaceContainerLowest = PaperShade,
    surfaceContainerLow = SepiaLow,
    surfaceContainer = SepiaContainer,
    surfaceContainerHigh = SepiaHigh,
    surfaceContainerHighest = SepiaHighest,
    outline = SepiaLine,
    outlineVariant = SepiaLine,
)

/**
 * The colours for a reading theme: Paper (= Reed's light scheme), Sepia, or Night (= Reed's dark scheme).
 * The "primary" accent stays oxblood on the light pages and cream at night.
 */
fun readingColorScheme(theme: ReadingTheme): ColorScheme = when (theme) {
    ReadingTheme.PAPER -> ReedLightColors
    ReadingTheme.SEPIA -> SepiaColors
    ReadingTheme.NIGHT -> ReedDarkColors
}
