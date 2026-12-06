package com.trnzdeus.reed.book

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/**
 * W8 / Step 52b, "Pictures read aloud" (docs/design.md, prototype v14 `picUpdate()` / `picTap()`): EVERY look value of the
 * picture moment in one place, so changing the look later is a one-file change (Terry hasn't confirmed it yet: a CHOICE).
 * Turning the whole feature off: `ReedApplication.PICTURES_ON` (no lines are read, so no moment ever shows).
 */
object PictureMomentStyle {
    /** The moment starts this long before the picture's first timed word and ends this long after its last (eye time). */
    const val BEFORE_MS = 700L
    const val AFTER_MS = 900L
    /** The band shows from this long before the first word until the last word, then fades out over [BAND_FADE_MS]. */
    const val BAND_EARLY_MS = 150L
    const val BAND_FADE_MS = 350L
    /** The band: tan #C08A5B at 12% (Paper, Sepia) or 20% (Night). */
    const val BAND_RGB = 0xC08A5B
    const val BAND_ALPHA_LIGHT = 0.12f
    const val BAND_ALPHA_NIGHT = 0.20f
    /** The band's padding around the read lines, as shares of the picture's width (left/right) and height... (prototype:
     *  5 and 3 units on a 300-wide picture). */
    const val BAND_PAD_X = 5f / 300f
    const val BAND_PAD_Y = 3f / 300f
    /** Corner radius = this × the line height. */
    const val BAND_RADIUS = 0.4f
    /** The sweep's wash over words still to come: the picture's own paper colour at 68%. */
    const val WASH_ALPHA = 0.68f
    /** The wash's soft edge: this share of the picture's width, centred on the sweep point (prototype: 12 of 300). */
    const val WASH_EDGE = 12f / 300f
    /** A fallback wash colour when the picture can't be sampled (the prototype's made-up paper). */
    const val WASH_FALLBACK_RGB = 0xECDFC2
    /** The gentle zoom: only when a read line is smaller on screen than the reading text × [ZOOM_TEXT_FACTOR]; at most [ZOOM_MAX]. */
    const val ZOOM_TEXT_FACTOR = 1.15f
    const val ZOOM_MAX = 2.2f
    /** Small margins round a line when zoomed (prototype: 8 and 16 units on 300), as shares of the picture's width. */
    const val LINE_MARGIN = 8f / 300f
    /** Where the sweep point sits in the zoomed view when the line is wider than the view: this share right of centre. */
    const val SWEEP_AHEAD = 0.12f
    /** Camera easing: the share left after t seconds is exp(−[EASE_RATE] × t) (~63% of the way every 0.2 s). */
    const val EASE_RATE = 5f
    /** With no end time for the last word: it counts as this long. */
    const val LAST_WORD_MS = 400L
}

/**
 * One picture's read lines and their timed words (from Step 52's `picture_line_timings`), in the picture's own units:
 * the OCR frame the boxes were measured in ([frameW] × [frameH] px). Pure Kotlin, tested on the Mac.
 */
class PictureMoment(val file: Int, val picture: Int, val frameW: Float, val frameH: Float, lines: List<Line>) {
    /** A read line: its box, its words' starts (whole-book audio ms, sorted) and its text (for the character spread). */
    class Line(val x0: Float, val y0: Float, val x1: Float, val y1: Float, val text: String, val words: LongArray) {
        val w get() = x1 - x0
        val h get() = y1 - y0
    }

    val lines: List<Line> = lines.filter { it.words.isNotEmpty() }

    /** Where each line starts and ends in the run of characters (a line break counts as one character, as the prototype). */
    private val lineStart = IntArray(this.lines.size)
    private val lineEnd = IntArray(this.lines.size)
    val chars: Int
    /** (time, character) points of the sweep, rising. */
    private val pointT: LongArray
    private val pointC: FloatArray

    val startMs: Long
    /** When the last word is done (its start + [PictureMomentStyle.LAST_WORD_MS]). */
    val endMs: Long

    init {
        var acc = 0
        val ts = ArrayList<Long>()
        val cs = ArrayList<Float>()
        this.lines.forEachIndexed { i, l ->
            val n = l.text.length + if (i < this.lines.size - 1) 1 else 0
            lineStart[i] = acc
            // each word's start time at its first character when the words and the timings match one to one, else spread
            val tokens = wordStarts(l.text)
            for ((k, t) in l.words.withIndex()) {
                val c = if (tokens.size == l.words.size) tokens[k].toFloat() else k.toFloat() * l.text.length / l.words.size
                if (ts.isEmpty() || t >= ts.last()) { ts += t; cs += acc + c }
            }
            acc += n
            lineEnd[i] = acc
        }
        chars = acc
        startMs = ts.firstOrNull() ?: 0L
        endMs = (ts.lastOrNull() ?: 0L) + PictureMomentStyle.LAST_WORD_MS
        ts += endMs
        cs += acc.toFloat()
        pointT = ts.toLongArray()
        pointC = cs.toFloatArray()
    }

    val isEmpty get() = lines.isEmpty()

    /** Is [eyeMs] (the highlight's clock: audio time + lead, Timing applied) inside the moment? */
    fun isActive(eyeMs: Long): Boolean = !isEmpty && eyeMs > startMs - PictureMomentStyle.BEFORE_MS && eyeMs < endMs + PictureMomentStyle.AFTER_MS

    /** Are the words being read (band shown, sweep running)? */
    fun isReading(eyeMs: Long): Boolean = !isEmpty && eyeMs >= startMs - PictureMomentStyle.BAND_EARLY_MS && eyeMs < endMs

    /** The last word's start (whole-book audio ms). */
    val lastWordMs: Long get() = endMs - PictureMomentStyle.LAST_WORD_MS

    /**
     * W8b: does a sentence that starts at [sentenceStartMs] start AMONG this picture's words (from the band's early start
     * to the last word's start)? The narrator is reading the picture there, so such a sentence (an unread caption the
     * aligner laid over the picture's words) isn't being spoken and gets no tint while the picture is read.
     */
    fun startsAmongWords(sentenceStartMs: Long): Boolean =
        !isEmpty && sentenceStartMs >= startMs - PictureMomentStyle.BAND_EARLY_MS && sentenceStartMs <= lastWordMs

    /** The band's strength 0..1: in over [PictureMomentStyle.BAND_FADE_MS] before it shows fully, out over the same after the last word. */
    fun bandAlpha(eyeMs: Long): Float {
        if (isEmpty) return 0f
        val fade = PictureMomentStyle.BAND_FADE_MS.toFloat()
        val rise = (eyeMs - (startMs - PictureMomentStyle.BAND_EARLY_MS - PictureMomentStyle.BAND_FADE_MS)) / fade
        val fall = (endMs + PictureMomentStyle.BAND_FADE_MS - eyeMs) / fade
        return min(rise, fall).coerceIn(0f, 1f)
    }

    /** How many characters of the read lines have been read at [eyeMs] (0..[chars]). */
    fun position(eyeMs: Long): Float {
        if (isEmpty || eyeMs <= pointT[0]) return 0f
        if (eyeMs >= pointT.last()) return chars.toFloat()
        var i = 1
        while (pointT[i] < eyeMs) i++
        val t0 = pointT[i - 1]
        val t1 = pointT[i]
        val f = if (t1 == t0) 1f else (eyeMs - t0).toFloat() / (t1 - t0)
        return pointC[i - 1] + (pointC[i] - pointC[i - 1]) * f
    }

    /** For line [i]: how much of it is read at character position [pos], 0..1. */
    fun lineDone(i: Int, pos: Float): Float {
        val a = lineStart[i]
        val n = lines[i].text.length + if (i < lines.size - 1) 1 else 0
        return if (n <= 0) 1f else ((pos - a) / n).coerceIn(0f, 1f)
    }

    /** The line being read at [pos] (the last one once all are read). */
    fun currentLine(pos: Float): Int {
        for (i in lines.indices) if (pos < lineEnd[i]) return i
        return lines.size - 1
    }

    /** The sweep point's x on line [i] (picture units). */
    fun sweepX(i: Int, pos: Float): Float = lines[i].x0 + lines[i].w * lineDone(i, pos)

    /** The band: the read lines' combined box, padded (picture units). */
    fun band(): Box {
        val px = frameW * PictureMomentStyle.BAND_PAD_X
        val py = frameW * PictureMomentStyle.BAND_PAD_Y
        return Box(lines.minOf { it.x0 } - px, lines.first().y0 - py, lines.maxOf { it.x1 } + px, lines.last().y1 + py)
    }

    data class Box(val x0: Float, val y0: Float, val x1: Float, val y1: Float)

    /** One line's wash at [pos]: null = none (already read, or not reading); else the solid part from [Wash.solidFrom] and the edge. */
    data class Wash(val edgeFrom: Float, val solidFrom: Float, val to: Float, val y0: Float, val y1: Float, val withEdge: Boolean)

    fun wash(i: Int, pos: Float): Wash? {
        val l = lines[i]
        val done = lineDone(i, pos)
        if (done >= 1f) return null
        val pad = frameW / 300f // the prototype's 1–2 units of slack round the line
        val y0 = l.y0 - pad
        val y1 = l.y1 + pad
        if (done <= 0f) return Wash(l.x0 - pad, l.x0 - pad, l.x1 + 2 * pad, y0, y1, withEdge = false)
        val half = frameW * PictureMomentStyle.WASH_EDGE / 2
        val sx = sweepX(i, pos)
        return Wash(sx - half, sx + half, max(sx + half, l.x1 + 2 * pad), y0, y1, withEdge = true)
    }

    /** Where the camera should look: a zoom ([scale] ≥ 1) and the point at the centre (picture units). */
    data class Camera(val scale: Float, val cx: Float, val cy: Float)

    fun whole() = Camera(1f, frameW / 2, frameH / 2)

    /**
     * The gentle zoom's target. [displayW] = the picture's width on screen (px), [textPx] = the reading text's size on
     * screen (px). [zoomAllowed]: following, "Remove animations" off, and the reader hasn't asked for the whole picture.
     */
    fun target(eyeMs: Long, displayW: Float, textPx: Float, zoomAllowed: Boolean): Camera {
        if (!zoomAllowed || !isActive(eyeMs) || displayW <= 0f) return whole()
        val fit = displayW / frameW
        val pos = position(eyeMs)
        val k = currentLine(pos)
        val l = lines[k]
        val lineH = l.h * fit
        val readH = textPx * PictureMomentStyle.ZOOM_TEXT_FACTOR
        if (lineH <= 0f || lineH >= readH) return whole()
        val s = min(PictureMomentStyle.ZOOM_MAX, readH / lineH)
        val vw = frameW / s
        val m = frameW * PictureMomentStyle.LINE_MARGIN
        val cx = if (l.w + 2 * m <= vw) l.x0 + l.w / 2
        else (sweepX(k, pos) + vw * PictureMomentStyle.SWEEP_AHEAD).coerceIn(min(l.x0 - m + vw / 2, l.x1 + m - vw / 2), l.x1 + m - vw / 2)
        return Camera(s, cx, l.y0 + l.h / 2)
    }

    /** One easing step from [now] toward [to] after [dtSeconds] (at most 50 ms counted), kept inside the picture. */
    fun ease(now: Camera, to: Camera, dtSeconds: Float): Camera {
        val k = 1 - exp(-min(0.05f, max(0f, dtSeconds)) * PictureMomentStyle.EASE_RATE)
        val s = now.scale + (to.scale - now.scale) * k
        val hw = frameW / 2 / s
        val hh = frameH / 2 / s
        val cx = (now.cx + (to.cx - now.cx) * k).coerceIn(hw, max(hw, frameW - hw))
        val cy = (now.cy + (to.cy - now.cy) * k).coerceIn(hh, max(hh, frameH - hh))
        return Camera(s, cx, cy)
    }

    /** The spoken description for TalkBack: "Picture: <caption>. Words in the picture: <the found words>". */
    fun describe(caption: String?): String = describe(caption, lines.map { it.text })

    companion object {
        /** Where each word of [text] starts (character index). */
        fun wordStarts(text: String): List<Int> {
            val out = ArrayList<Int>()
            var inWord = false
            text.forEachIndexed { i, ch ->
                val w = !ch.isWhitespace()
                if (w && !inWord) out += i
                inWord = w
            }
            return out
        }

        fun describe(caption: String?, words: List<String>): String = buildString {
            append("Picture")
            caption?.trim()?.takeIf { it.isNotEmpty() }?.let { append(": ").append(it.trimEnd('.')) }
            append('.')
            val found = words.map { it.trim() }.filter { it.isNotEmpty() }
            if (found.isNotEmpty()) append(" Words in the picture: ").append(found.joinToString(" "))
        }

        /**
         * The OCR frame's size for a picture of [w] × [h] px (PicturePass.decode: over [bigPx] on the long side it was read at
         * [scaledPx]), so line boxes can be placed on the picture shown.
         */
        fun frameFor(w: Int, h: Int, bigPx: Int = 4000, scaledPx: Int = 1280): Pair<Float, Float> {
            val long = max(w, h)
            if (long <= bigPx) return w.toFloat() to h.toFloat()
            // inSampleSize first (powers of two), then scaled to exactly scaledPx on the long side (integer px, as Android)
            var sample = 1
            while (long / (sample * 2) >= scaledPx) sample *= 2
            val sw = w / sample
            val sh = h / sample
            val r = scaledPx.toFloat() / max(sw, sh)
            return (sw * r).toInt().coerceAtLeast(1).toFloat() to (sh * r).toInt().coerceAtLeast(1).toFloat()
        }

        /**
         * The picture's paper colour round a line: the pixels in [x0]..[x1] × [y0]..[y1] of an ARGB picture [px] ([w] × [h])
         * split into a lighter and a darker group (two-means on brightness); the paper is the group covering more of the box
         * (the letters cover less), dark letters on light paper or light letters on a dark poster alike. Its mean colour;
         * null when the box is empty.
         */
        fun paperColor(px: IntArray, w: Int, h: Int, x0: Int, y0: Int, x1: Int, y1: Int): Int? {
            val a = x0.coerceIn(0, w)
            val b = x1.coerceIn(0, w)
            val c = y0.coerceIn(0, h)
            val d = y1.coerceIn(0, h)
            if (b <= a || d <= c) return null
            val all = IntArray((b - a) * (d - c))
            var n = 0
            for (y in c until d) for (x in a until b) all[n++] = px[y * w + x]
            fun lum(p: Int) = 0.299f * ((p shr 16) and 255) + 0.587f * ((p shr 8) and 255) + 0.114f * (p and 255)
            val l = FloatArray(n) { lum(all[it]) }
            var lo = l.min()
            var hi = l.max()
            var light = BooleanArray(n)
            repeat(8) {
                val cut = (lo + hi) / 2
                light = BooleanArray(n) { l[it] > cut }
                val lights = l.indices.filter { light[it] }
                val darks = l.indices.filter { !light[it] }
                if (lights.isNotEmpty()) hi = lights.map { l[it] }.average().toFloat()
                if (darks.isNotEmpty()) lo = darks.map { l[it] }.average().toFloat()
            }
            val lightCount = light.count { it }
            val paperIsLight = lightCount * 2 >= n
            val paper = all.indices.filter { light[it] == paperIsLight }.ifEmpty { all.indices.toList() }
            val r = paper.sumOf { (all[it] shr 16) and 255 } / paper.size
            val g = paper.sumOf { (all[it] shr 8) and 255 } / paper.size
            val bl = paper.sumOf { all[it] and 255 } / paper.size
            return (r shl 16) or (g shl 8) or bl
        }
    }
}
