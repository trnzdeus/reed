package com.trnzdeus.reed.library

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import com.trnzdeus.reed.ui.theme.Paper
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * W9a, badge legibility (docs/phone-checklist.md "Badge legibility"): the kind badge's cream icons on its see-through dark
 * pill must read on ANY cover. The pill lets 22% of the cover through, so the lightest cover (white) is the worst case.
 * Bar: 4.5:1 (WCAG's bar for text; icons only need 3:1, but these strokes are thin, ~1.9 dp).
 */
class KindBadgeContrastTest {

    private fun contrast(a: Color, b: Color): Double {
        val (hi, lo) = listOf(a.luminance().toDouble(), b.luminance().toDouble()).sortedDescending()
        return (hi + 0.05) / (lo + 0.05)
    }

    @Test
    fun theIconsReadOnLightAndDarkCovers() {
        val covers = mapOf(
            "white" to Color.White,
            "paper cream" to Color(0xFFF6ECD8),
            "bright yellow" to Color(0xFFFFEB3B),
            "sky blue" to Color(0xFF8FD3FF),
            "mid grey" to Color(0xFF808080),
            "oxblood" to Color(0xFF5A1E24),
            "black" to Color.Black,
        )
        for ((name, cover) in covers) {
            val pill = BadgeColor.compositeOver(cover)
            val ratio = contrast(Paper, pill)
            println("Badge on a $name cover: icons %.1f:1".format(ratio))
            assertTrue("$name cover: %.1f:1".format(ratio), ratio >= 4.5)
        }
    }
}
