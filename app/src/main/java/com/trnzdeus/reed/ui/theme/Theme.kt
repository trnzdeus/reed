package com.trnzdeus.reed.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.trnzdeus.reed.data.ReadingTheme

/**
 * Turns a theme's five tokens into Material's colour roles. Every role is set on purpose, so no default Material
 * lavender sneaks in. "primary" is the accent: use it sparingly (current-sentence highlight, play button, progress).
 * The panel steps (surfaceContainer…) are the page nudged a few percent towards the ink, so panels sit just off the
 * page in every theme.
 */
private fun ThemeTokens.toColorScheme(dark: Boolean): ColorScheme {
    fun step(fraction: Float) = lerp(background, ink, fraction)
    val lighter = lerp(background, Color.White, 0.4f) // a step brighter than the page (light themes)
    val darker = lerp(background, Color.Black, 0.2f) // a step deeper than the page (Night)
    val onAccent = if (dark) background else Cream
    val base = if (dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = accent,
        onPrimary = onAccent,
        primaryContainer = accent,
        onPrimaryContainer = onAccent,
        inversePrimary = if (dark) Oxblood else Cream,
        secondary = Tan,
        onSecondary = PaperTokens.ink,
        secondaryContainer = tint,
        onSecondaryContainer = ink,
        tertiary = CoverRed,
        onTertiary = Paper,
        tertiaryContainer = tint,
        onTertiaryContainer = ink,
        background = background,
        onBackground = ink,
        surface = background,
        onSurface = ink,
        surfaceVariant = tint,
        onSurfaceVariant = secondary,
        surfaceTint = background,
        surfaceBright = if (dark) step(0.12f) else lighter,
        surfaceDim = if (dark) darker else step(0.08f),
        surfaceContainerLowest = if (dark) darker else lighter,
        surfaceContainerLow = step(0.03f),
        surfaceContainer = step(0.05f),
        surfaceContainerHigh = step(0.08f),
        surfaceContainerHighest = step(0.11f),
        inverseSurface = ink,
        inverseOnSurface = background,
        outline = step(0.25f),
        outlineVariant = step(0.14f),
        scrim = Color.Black,
    )
}

private val PaperColors = PaperTokens.toColorScheme(dark = false)
private val SepiaColors = SepiaTokens.toColorScheme(dark = false)
private val NightColors = NightTokens.toColorScheme(dark = true)

/** The colours of a theme: Paper and Sepia (light pages, oxblood accent) or Night (dark page, cream accent). */
fun readingColorScheme(theme: ReadingTheme): ColorScheme = when (theme) {
    ReadingTheme.PAPER -> PaperColors
    ReadingTheme.SEPIA -> SepiaColors
    ReadingTheme.NIGHT -> NightColors
}

/** The theme in use: the one chosen in Aa, or (none chosen yet) Paper when the phone is light and Night when it's dark. */
@Composable
fun resolvedTheme(chosen: ReadingTheme?): ReadingTheme =
    chosen ?: if (isSystemInDarkTheme()) ReadingTheme.NIGHT else ReadingTheme.PAPER

/**
 * Wraps the whole app, so every screen (Library, book, player) shares the theme, its fonts and its colours.
 * Also sets the status-bar and navigation-bar icons: dark on Paper and Sepia, light on Night.
 */
@Composable
fun ReedTheme(theme: ReadingTheme? = null, content: @Composable () -> Unit) {
    val resolved = resolvedTheme(theme)
    SystemBarIcons(lightIcons = resolved == ReadingTheme.NIGHT)
    MaterialTheme(colorScheme = readingColorScheme(resolved), typography = ReedTypography, content = content)
}

@Composable
private fun SystemBarIcons(lightIcons: Boolean) {
    val view = LocalView.current
    if (view.isInEditMode) return // previews in Android Studio have no window
    DisposableEffect(lightIcons) {
        val window = (view.context as? Activity)?.window
        val bars = window?.let { WindowCompat.getInsetsController(it, view) }
        bars?.isAppearanceLightStatusBars = !lightIcons
        bars?.isAppearanceLightNavigationBars = !lightIcons
        onDispose { }
    }
}
