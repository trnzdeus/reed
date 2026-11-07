package com.trnzdeus.reed.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.trnzdeus.reed.data.ReadingTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** docs/design.md: body text at least WCAG AA (4.5:1) in every theme, aiming for 7:1. */
class ThemeContrastTest {

    /** WCAG contrast ratio: (lighter + 0.05) / (darker + 0.05), from 1:1 (same) to 21:1 (black on white). */
    private fun contrast(a: Color, b: Color): Double {
        val (hi, lo) = listOf(a.luminance().toDouble(), b.luminance().toDouble()).sortedDescending()
        return (hi + 0.05) / (lo + 0.05)
    }

    @Test
    fun bodyTextReaches7To1InEveryTheme() {
        for (theme in ReadingTheme.entries) {
            val c = readingColorScheme(theme)
            val ratio = contrast(c.onBackground, c.background)
            println("$theme: ink on page %.1f:1, secondary %.1f:1".format(ratio, contrast(c.onSurfaceVariant, c.background)))
            assertTrue("$theme body text only %.1f:1".format(ratio), ratio >= 7.0)
            // Secondary text (captions, authors) must still pass AA
            assertTrue("$theme secondary text", contrast(c.onSurfaceVariant, c.background) >= 4.5)
        }
    }

    @Test
    fun theThemesUseTheSpecsTokens() {
        assertEquals(Color(0xFFF6ECD8), readingColorScheme(ReadingTheme.PAPER).background)
        assertEquals(Color(0xFFEAD9BC), readingColorScheme(ReadingTheme.SEPIA).background)
        assertEquals(Color(0xFF1C1214), readingColorScheme(ReadingTheme.NIGHT).background)
        assertEquals(Oxblood, readingColorScheme(ReadingTheme.PAPER).primary)
        assertEquals(Cream, readingColorScheme(ReadingTheme.NIGHT).primary)
    }
}
