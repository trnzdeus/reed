package com.trnzdeus.reed.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import com.trnzdeus.reed.ui.theme.Cream
import com.trnzdeus.reed.ui.theme.CoverRed
import com.trnzdeus.reed.ui.theme.PageLine
import com.trnzdeus.reed.ui.theme.Paper
import com.trnzdeus.reed.ui.theme.Tan

/**
 * Reed's logo: a row of books seen from their page edges that turns into sound-wave bars, all on one centre line.
 * Drawn from the same numbers as the design prototype's `drawLogo` (a 220 × 120 box), so it's crisp at any size.
 * Give it a size with the width : height ratio 220 : 120 (it scales to the width).
 */
@Composable
fun ReedGlyph(modifier: Modifier = Modifier, alpha: Float = 1f) {
    Canvas(modifier) { drawGlyph(alpha) }
}

/** One item of the row: where it starts, how wide and tall it is, and how far it has turned from book (0) into bar (1). */
private class GlyphItem(val x: Float, val w: Float, val h: Float, val k: Float)

/** Worked out once (the prototype's maths), not on every draw. */
private val ITEMS: List<GlyphItem> = run {
    val heights = floatArrayOf(96f, 84f, 100f, 88f, 92f, 74f, 82f, 58f, 78f, 46f, 30f, 52f, 36f)
    val n = heights.size
    var x = 6f
    val items = ArrayList<GlyphItem>(n)
    for (i in 0 until n) {
        val t = i / (n - 1f)
        val e = minOf(1f, t * 1.9f)
        val k = e * e * (3 - 2 * e) // smoothstep: the book → bar change speeds up, then settles
        val w = 22 * (1 - k) + 6 * k
        items += GlyphItem(x, w, heights[i], k)
        x += w + 5
    }
    val offset = (220 - (x - 5)) / 2 // centre the row
    items.map { GlyphItem(it.x + offset, it.w, it.h, it.k) }
}

private val COVER_COLORS = listOf(Cream, Tan, Cream, CoverRed)

private fun DrawScope.drawGlyph(alpha: Float) {
    val s = size.width / 220f
    val top = (size.height - 120 * s) / 2 // keep the 220:120 box centred if the space is taller
    fun X(v: Float) = v * s
    fun Y(v: Float) = top + v * s
    ITEMS.forEachIndexed { i, it ->
        val y = 60 - it.h / 2
        val book = maxOf(0f, 1 - it.k / 0.55f)
        if (book > 0f) {
            val b = 3f
            // The page block, then fine page lines, then a cover strip on each side
            drawRect(Paper, Offset(X(it.x + b), Y(y + 3)), Size(X(it.w - 2 * b), (it.h - 6) * s), alpha = alpha * (0.4f + 0.6f * book))
            if (book > 0.4f) {
                val pw = it.w - 2 * b
                val lines = maxOf(3, (pw / 2.6f).toInt())
                for (j in 1 until lines) {
                    val lx = it.x + b + j * pw / lines
                    drawLine(PageLine, Offset(X(lx), Y(y + 4)), Offset(X(lx), Y(y + it.h - 4)), strokeWidth = 0.6f * s, alpha = alpha)
                }
            }
            val cover = COVER_COLORS[i % 4]
            val r = CornerRadius(1 * s)
            drawRoundRect(cover, Offset(X(it.x), Y(y)), Size(b * s, it.h * s), r, alpha = alpha)
            drawRoundRect(cover, Offset(X(it.x + it.w - b), Y(y)), Size(b * s, it.h * s), r, alpha = alpha)
        } else {
            drawRoundRect(Cream, Offset(X(it.x), Y(y)), Size(it.w * s, it.h * s), CornerRadius(it.w / 2 * s), alpha = alpha)
        }
    }
}
