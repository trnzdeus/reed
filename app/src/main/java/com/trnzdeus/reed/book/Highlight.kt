package com.trnzdeus.reed.book

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.TextLayoutResult
import com.trnzdeus.reed.data.HighlightStyle
import com.trnzdeus.reed.epub.Sentence

/** A row not marked at all (no narrator place known, or the highlight is Off): plain full ink. */
const val NO_MARK = -2

/**
 * The listening highlight ("eye flow", docs/design.md): where the narrator is and how that's shown. Everything here is
 * READ WHILE DRAWING, so a change repaints only the rows that read it, without rebuilding or re-measuring the page:
 * - [place] changes once per sentence (every row reads it: which sentences are past, current, upcoming);
 * - [sweep] changes every frame, but only the row holding the current sentence reads it;
 * - [fade] runs for 250 ms after a sentence change, read only by the rows of the new and the old sentence.
 */
@Stable
class Highlight {
    /** The style shown: the chosen one, Flow becoming Sentence when the phone's "Remove animations" is on. */
    var style by mutableStateOf(HighlightStyle.FLOW)
    var animate = true

    /** The sentence being spoken: (row, sentence in the row), or null when unknown. */
    var place by mutableStateOf<Pair<Int, Int>?>(null)
        private set

    /** The sentence before it, whose tint is fading out. */
    var previous by mutableStateOf<Pair<Int, Int>?>(null)
        private set

    /** 0 → 1 over 250 ms after a sentence change: the new tint fades in, the old one out. */
    val fade = Animatable(1f)

    /** How far through the current sentence the voice is, as a character position inside it (Flow only). */
    val sweep = mutableFloatStateOf(0f)

    /** Moves to the sentence now spoken; returns after the tint's fade. */
    suspend fun moveTo(p: Pair<Int, Int>?) {
        if (p == place) return
        previous = place
        place = p
        sweep.floatValue = 0f
        if (!animate || p == null) {
            fade.snapTo(1f)
            return
        }
        // The first sentence (the sync just arrived, or the page just opened) fades in a little slower, so the switch
        // from following at chapter level to the sentence highlight is calm, never a sudden flash (Step 30)
        fade.snapTo(0f)
        fade.animateTo(1f, tween(if (previous == null) FollowMath.SYNC_ARRIVES_FADE_MS else FADE_MS))
    }

    /** How [row] is drawn: [NO_MARK], [ALL_SPOKEN], [NOT_YET], or the index of the sentence in it being spoken. */
    fun mark(row: Int): Int {
        if (style == HighlightStyle.OFF) return NO_MARK
        val p = place ?: return NO_MARK
        return when {
            row < p.first -> ALL_SPOKEN
            row == p.first -> p.second
            else -> NOT_YET
        }
    }

    /** The sentence of [row] whose tint is fading out, or −1. */
    fun fadingOut(row: Int): Int {
        if (style == HighlightStyle.OFF) return -1
        val p = previous ?: return -1
        return if (p.first == row && fade.value < 1f) p.second else -1
    }

    companion object {
        const val FADE_MS = 250

        /** Upcoming sentences, and the part of the current one not said yet (Flow). */
        const val UPCOMING_INK = 0.7f
        const val AHEAD_INK = 0.6f

        /** The soft edge of the sweep, in characters. */
        const val BAND = 4f

        /** The sweep sits this far ahead of the voice, as eyes do (the prototype's LEAD). */
        const val LEAD_MS = 120L

        /** The tint's strength: light pages vs Night. */
        const val TINT_LIGHT = 0.34f
        const val TINT_NIGHT = 0.55f
    }
}

/**
 * The shapes the highlight draws over one paragraph, worked out from its text layout. Cached per layout and sentence,
 * so repainting a frame costs a handful of rectangles.
 */
class HighlightShapes {
    private var layout: TextLayoutResult? = null
    private val tints = HashMap<Int, Path>()
    private var upcomingFrom = -1
    private var upcoming: Path? = null

    private fun reset(l: TextLayoutResult) {
        if (l === layout) return
        layout = l
        tints.clear()
        upcomingFrom = -1
        upcoming = null
    }

    /** One rounded strip per line of [s], the height of the letters (not the whole line spacing), so lines stay apart. */
    fun tint(l: TextLayoutResult, s: Sentence, k: Int, radiusPx: Float, padPx: Float): Path {
        reset(l)
        return tints.getOrPut(k) {
            val path = Path()
            val em = with(l.layoutInput.density) { l.layoutInput.style.fontSize.toPx() }
            forEachLine(l, s.start, s.end) { line, a, b ->
                val base = l.getLineBaseline(line)
                val rect = Rect(left(l, a) - padPx, base - 0.98f * em, right(l, b) + padPx, base + 0.30f * em)
                path.addRoundRect(RoundRect(rect, CornerRadius(radiusPx)))
            }
            path
        }
    }

    /** The line boxes of everything after offset [from] in the paragraph (the upcoming sentences). */
    fun upcoming(l: TextLayoutResult, from: Int): Path? {
        reset(l)
        val length = l.layoutInput.text.length
        if (from >= length) return null
        if (from != upcomingFrom) {
            upcomingFrom = from
            upcoming = l.getPathForRange(from, length)
        }
        return upcoming
    }

    companion object {
        /** Calls [each] with every line [start, end) covers and the part of it on that line, without trailing spaces. */
        inline fun forEachLine(l: TextLayoutResult, start: Int, end: Int, each: (line: Int, a: Int, b: Int) -> Unit) {
            val text = l.layoutInput.text
            val last = end.coerceAtMost(text.length)
            if (start >= last) return
            for (line in l.getLineForOffset(start)..l.getLineForOffset(last - 1)) {
                val a = maxOf(start, l.getLineStart(line))
                var b = minOf(last, l.getLineEnd(line, visibleEnd = true))
                while (b > a && text[b - 1].isWhitespace()) b--
                if (b > a) each(line, a, b)
            }
        }

        fun left(l: TextLayoutResult, offset: Int): Float = l.getBoundingBox(offset).left
        fun right(l: TextLayoutResult, endExclusive: Int): Float = l.getBoundingBox(endExclusive - 1).right
    }
}

/**
 * Lowers the ink of the part of sentence [s] not said yet: characters ahead of the voice at [Highlight.AHEAD_INK],
 * joined to the spoken ones by a soft edge [Highlight.BAND] characters wide (the prototype's smoothstep). [front] is the
 * voice's position inside the sentence (characters). Drawn with DstIn inside the row's own layer: it keeps the letters
 * and multiplies their opacity, so the tint behind them shows through as in the prototype.
 */
fun DrawScope.drawSweepMask(l: TextLayoutResult, s: Sentence, front: Float) {
    val f = s.start + front // the voice's position in the paragraph's text
    HighlightShapes.forEachLine(l, s.start, s.end) { line, a, b ->
        val bandStart = f - Highlight.BAND / 2
        if (b <= bandStart) return@forEachLine // all of this line already said: full ink
        val xa = HighlightShapes.left(l, a)
        val xb = HighlightShapes.right(l, b)
        val perChar = (xb - xa) / (b - a)
        // x of a (fractional) character position, measured on this line; outside it, extended with the line's average
        fun x(u: Float): Float = when {
            u <= a -> xa - (a - u) * perChar
            u >= b -> xb + (u - b) * perChar
            else -> {
                val k = u.toInt()
                val box = l.getBoundingBox(k)
                box.left + (u - k) * box.width
            }
        }
        val x0 = x(bandStart)
        val x1 = x(f + Highlight.BAND / 2)
        val top = l.getLineTop(line)
        val bottom = l.getLineBottom(line)
        val left = maxOf(xa, x0)
        if (xb <= left) return@forEachLine
        drawRect(
            brush = Brush.horizontalGradient(*SWEEP_STOPS, startX = x0, endX = maxOf(x1, x0 + 1f)),
            topLeft = Offset(left, top),
            size = Size(xb - left, bottom - top),
            blendMode = BlendMode.DstIn,
        )
    }
}

/** The soft edge: full ink → 60% ink along the smoothstep curve f²(3 − 2f), in 9 steps (smooth to the eye). */
private val SWEEP_STOPS: Array<Pair<Float, Color>> = Array(9) { i ->
    val t = i / 8f
    val f = 1f - t // full ink at the spoken side
    val smooth = f * f * (3 - 2 * f)
    t to Color.Black.copy(alpha = Highlight.AHEAD_INK + (1f - Highlight.AHEAD_INK) * smooth)
}
