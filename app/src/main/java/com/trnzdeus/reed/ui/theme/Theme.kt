package com.trnzdeus.reed.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

// "primary" is the accent: use it sparingly (current-sentence highlight, play button, progress).

private val ReedLightColors = lightColorScheme(
    primary = Oxblood,
    onPrimary = Cream,
    secondary = Tan,
    onSecondary = InkBrown,
    tertiary = CoverRed,
    onTertiary = Paper,
    background = Paper,
    onBackground = InkBrown,
    surface = Paper,
    onSurface = InkBrown,
    surfaceVariant = PaperShade,
    onSurfaceVariant = InkBrown,
    outline = PageLine,
)

private val ReedDarkColors = darkColorScheme(
    primary = Cream,
    onPrimary = Oxblood,
    secondary = Tan,
    onSecondary = InkOxblood,
    tertiary = CoverRed,
    onTertiary = Cream,
    background = InkOxblood,
    onBackground = Cream,
    surface = InkOxblood,
    onSurface = Cream,
    surfaceVariant = DeepOxblood,
    onSurfaceVariant = Cream,
    outline = Oxblood,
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
