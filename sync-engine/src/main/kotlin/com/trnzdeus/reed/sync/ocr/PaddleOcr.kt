package com.trnzdeus.reed.sync.ocr

import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Step 52: PaddleOCR PP-OCRv5 mobile (detector + English recogniser), the pipeline Experiment 3 measured (score 97.3 on the
 * emulator, 97.4 on the Mac; docs/experiment-3-ocr.md), ported line for line from the bench app
 * (tools/experiment-3/ocrbench, paddle flavour), itself the Kotlin form of engines.py `Paddle`. No OpenCV, no Android:
 * - the picture scaled so its long side is 960 px (both sides multiples of 32), normalised as PaddleOCR does (B, G, R);
 * - the detector's map → threshold 0.3 → connected areas (8 neighbours) → the smallest turned box around each area's edge
 *   pixels (convex hull + rotating calipers, as OpenCV's findContours + minAreaRect) → the area's mean score ≥ 0.6 →
 *   grown by area × 1.5 / perimeter (PaddleOCR's unclip) → back to the picture's pixels;
 * - each line cut out straight (bilinear, edges repeated) at 48 px high, turned a quarter if it stands upright → the
 *   recogniser → CTC greedy reading → lines with confidence ≥ 0.5 → [ReadingOrder].
 * The bench's Bitmap parts are plain Kotlin here: pixels are ARGB ints (as Android's Bitmap.getPixels gives them), and
 * Bitmap.createScaledBitmap(filter = true) is [scale], a bilinear resize.
 *
 * A picture whose long side is over [BIG_SIDE] px (a page scan) is first scaled to [BIG_TO] px on its long side (plan §8;
 * Experiment 3 measured the detector at 1,280 px at 97.2, as good as 960 px within noise); boxes are still given in the
 * picture's own pixels. Callers can decode such pictures straight at [workingSize] to save memory.
 */
class PaddleOcr(private val models: OcrModels) {
    private val chars: List<String> = listOf("") + models.chars + listOf(" ")

    /** Every line of text in the picture ([argb]: [w] × [h] ARGB pixels, row by row), in reading order. */
    fun read(argb: IntArray, w: Int, h: Int): List<OcrLine> {
        require(argb.size >= w * h && w > 0 && h > 0) { "picture $w × $h, ${argb.size} pixels" }
        val (ww, wh) = workingSize(w, h)
        val px = if (ww == w && wh == h) argb else scale(argb, w, h, ww, wh)
        val back = w.toFloat() / ww
        val out = mutableListOf<OcrLine>()
        for (q in detect(px, ww, wh)) {
            if (min(dist(q[0], q[1]), dist(q[0], q[3])) < 2f) continue
            val line = recognise(px, ww, wh, q) ?: continue
            out += if (back == 1f) line else line.copy(box = line.box.let {
                OcrBox(it.x0 * back, it.y0 * back, it.x1 * back, it.y1 * back)
            })
        }
        return ReadingOrder.of(out)
    }

    /** The cheap check: the detector alone. True when it finds at least one box a line would be read from. */
    fun hasText(argb: IntArray, w: Int, h: Int): Boolean {
        require(argb.size >= w * h && w > 0 && h > 0) { "picture $w × $h, ${argb.size} pixels" }
        val (ww, wh) = workingSize(w, h)
        val px = if (ww == w && wh == h) argb else scale(argb, w, h, ww, wh)
        return detect(px, ww, wh).any { q -> min(dist(q[0], q[1]), dist(q[0], q[3])) >= 2f }
    }

    // ---------------------------------------------------------------- detection

    private fun detect(px: IntArray, w: Int, h: Int): List<Array<FloatArray>> {
        val r = DET_SIDE.toFloat() / max(w, h)
        val nw = max(32, (w * r / 32).roundToInt() * 32)
        val nh = max(32, (h * r / 32).roundToInt() * 32)
        val p = scale(px, w, h, nw, nh)
        val n = nw * nh
        val input = FloatArray(3 * n)
        for (c in 0 until 3) {
            val sh = c * 8 // B, G, R as PaddleOCR reads pictures
            val mean = MEAN[c]
            val std = STD[c]
            for (i in 0 until n) input[c * n + i] = (((p[i] shr sh) and 0xff) / 255f - mean) / std
        }
        val pred = models.detect(input, nh, nw)
        val label = IntArray(n) { -1 }
        val boxes = mutableListOf<Array<FloatArray>>()
        val stack = IntArray(n)
        var nextLabel = 0
        for (start in 0 until n) {
            if (pred[start] <= THRESH || label[start] >= 0) continue
            // one connected area (8 neighbours)
            val pts = ArrayList<Int>()
            var sp = 0
            stack[sp++] = start
            label[start] = nextLabel
            var sum = 0.0
            while (sp > 0) {
                val i = stack[--sp]
                pts += i
                sum += pred[i]
                val x = i % nw
                val y = i / nw
                for (dy in -1..1) for (dx in -1..1) {
                    val xx = x + dx
                    val yy = y + dy
                    if (xx < 0 || yy < 0 || xx >= nw || yy >= nh) continue
                    val j = yy * nw + xx
                    if (label[j] < 0 && pred[j] > THRESH) { label[j] = nextLabel; stack[sp++] = j }
                }
            }
            nextLabel++
            if (boxes.size >= MAX_BOXES) break
            val rect = minAreaRect(pts, nw, nh, label, nextLabel - 1) ?: continue
            if (min(rect.w, rect.h) < 3f) continue
            if (sum / pts.size < BOX_THRESH) continue // the area's mean score (PaddleOCR: the box's mean)
            val d = rect.w * rect.h * UNCLIP / (2 * (rect.w + rect.h))
            val grown = rect.copy(w = rect.w + 2 * d, h = rect.h + 2 * d)
            if (min(grown.w, grown.h) < 5f) continue
            val q = order(grown.corners())
            for (c in q) {
                c[0] = (c[0] / nw * w).coerceIn(0f, w.toFloat())
                c[1] = (c[1] / nh * h).coerceIn(0f, h.toFloat())
            }
            boxes += q
        }
        return boxes
    }

    private data class RRect(val cx: Float, val cy: Float, val w: Float, val h: Float, val angle: Float) {
        fun corners(): Array<FloatArray> {
            val c = cos(angle)
            val s = sin(angle)
            return arrayOf(-1f to -1f, 1f to -1f, 1f to 1f, -1f to 1f).map { (a, b) ->
                floatArrayOf(cx + a * w / 2 * c - b * h / 2 * s, cy + a * w / 2 * s + b * h / 2 * c)
            }.toTypedArray()
        }
    }

    /**
     * The smallest turned rectangle around an area, by rotating calipers on the convex hull of its EDGE pixels' centres
     * (as OpenCV's findContours + minAreaRect: corners of pixels made the boxes 3–5 px wider than the Mac's, seen 26 Nov).
     */
    private fun minAreaRect(pixels: List<Int>, nw: Int, nh: Int, label: IntArray, me: Int): RRect? {
        val pts = ArrayList<FloatArray>()
        for (i in pixels) {
            val x = i % nw
            val y = i / nw
            val edge = x == 0 || y == 0 || x == nw - 1 || y == nh - 1 ||
                label[i - 1] != me || label[i + 1] != me || label[i - nw] != me || label[i + nw] != me
            if (edge) pts += floatArrayOf(x.toFloat(), y.toFloat())
        }
        val hull = hull(pts)
        if (hull.size < 3) return null
        var best: RRect? = null
        var bestArea = Float.MAX_VALUE
        for (k in hull.indices) {
            val a = hull[k]
            val b = hull[(k + 1) % hull.size]
            val ang = atan2(b[1] - a[1], b[0] - a[0])
            val c = cos(ang)
            val s = sin(ang)
            var minU = Float.MAX_VALUE
            var maxU = -Float.MAX_VALUE
            var minV = Float.MAX_VALUE
            var maxV = -Float.MAX_VALUE
            for (p in hull) {
                val u = p[0] * c + p[1] * s
                val v = -p[0] * s + p[1] * c
                minU = min(minU, u); maxU = max(maxU, u); minV = min(minV, v); maxV = max(maxV, v)
            }
            val area = (maxU - minU) * (maxV - minV)
            if (area < bestArea) {
                bestArea = area
                val mu = (minU + maxU) / 2
                val mv = (minV + maxV) / 2
                best = RRect(mu * c - mv * s, mu * s + mv * c, maxU - minU, maxV - minV, ang)
            }
        }
        return best
    }

    private fun hull(p: List<FloatArray>): List<FloatArray> {
        val s = p.distinctBy { it[0] to it[1] }.sortedWith(compareBy({ it[0] }, { it[1] }))
        if (s.size < 3) return s
        fun cross(o: FloatArray, a: FloatArray, b: FloatArray) = (a[0] - o[0]) * (b[1] - o[1]) - (a[1] - o[1]) * (b[0] - o[0])
        val lower = mutableListOf<FloatArray>()
        for (q in s) {
            while (lower.size >= 2 && cross(lower[lower.size - 2], lower.last(), q) <= 0) lower.removeAt(lower.size - 1)
            lower += q
        }
        val upper = mutableListOf<FloatArray>()
        for (q in s.reversed()) {
            while (upper.size >= 2 && cross(upper[upper.size - 2], upper.last(), q) <= 0) upper.removeAt(upper.size - 1)
            upper += q
        }
        return lower.dropLast(1) + upper.dropLast(1)
    }

    /** [top-left, top-right, bottom-right, bottom-left], as PaddleOCR orders them. */
    private fun order(c: Array<FloatArray>): Array<FloatArray> {
        val byX = c.sortedBy { it[0] }
        val left = byX.take(2).sortedBy { it[1] }
        val right = byX.drop(2).sortedBy { it[1] }
        return arrayOf(left[0], right[0], right[1], left[1])
    }

    private fun dist(a: FloatArray, b: FloatArray) = hypot(a[0] - b[0], a[1] - b[1])

    // ---------------------------------------------------------------- recognition

    private fun recognise(px: IntArray, w: Int, h: Int, q: Array<FloatArray>): OcrLine? {
        val cw = max(dist(q[0], q[1]), dist(q[2], q[3])).toInt()
        val ch = max(dist(q[0], q[3]), dist(q[1], q[2])).toInt()
        if (cw < 1 || ch < 1) return null
        val turned = ch.toFloat() / cw >= 1.5f
        // the line, cut out straight and scaled to 48 px high: each output pixel maps back into the quad
        val outW0 = if (turned) ch else cw
        val outH0 = if (turned) cw else ch
        val nw = max(16, ceil(REC_H.toDouble() * outW0 / outH0).toInt())
        val n = REC_H * nw
        val input = FloatArray(3 * n)
        val c = FloatArray(3)
        for (y in 0 until REC_H) for (x in 0 until nw) {
            var u = (x + 0.5f) / nw
            var v = (y + 0.5f) / REC_H
            if (turned) { val t = u; u = 1 - v; v = t } // np.rot90: the cut line turned a quarter to the left
            val sx = q[0][0] + u * (q[1][0] - q[0][0]) + v * (q[3][0] - q[0][0])
            val sy = q[0][1] + u * (q[1][1] - q[0][1]) + v * (q[3][1] - q[0][1])
            sample(px, w, h, sx, sy, c)
            val i = y * nw + x
            input[i] = (c[0] / 255f - 0.5f) / 0.5f
            input[n + i] = (c[1] / 255f - 0.5f) / 0.5f
            input[2 * n + i] = (c[2] / 255f - 0.5f) / 0.5f
        }
        val (probs, classes) = models.recognise(input, REC_H, nw)
        val frames = probs.size / classes
        // CTC greedy: the best letter per step; repeats and blanks dropped
        val text = StringBuilder()
        var used = 0
        var confSum = 0f
        var last = 0
        for (f in 0 until frames) {
            var bi = 0
            var bv = -Float.MAX_VALUE
            val o = f * classes
            for (k in 0 until classes) { val p = probs[o + k]; if (p > bv) { bv = p; bi = k } }
            if (bi != last && bi != 0) {
                text.append(chars.getOrElse(bi) { "" })
                used++
                confSum += bv
            }
            last = bi
        }
        val s = text.toString()
        if (s.isBlank()) return null
        val conf = confSum / used
        if (conf < DROP_SCORE) return null
        val box = OcrBox(q.minOf { it[0] }, q.minOf { it[1] }, q.maxOf { it[0] }, q.maxOf { it[1] })
        return OcrLine(s.trim(), box, conf)
    }

    /** Bilinear sample at (x, y) (pixel centres at +0.5), edges repeated; writes B, G, R into [out]. */
    private fun sample(px: IntArray, w: Int, h: Int, x: Float, y: Float, out: FloatArray) {
        val fx = (x - 0.5f).coerceIn(0f, w - 1f)
        val fy = (y - 0.5f).coerceIn(0f, h - 1f)
        val x0 = fx.toInt()
        val y0 = fy.toInt()
        val x1 = min(x0 + 1, w - 1)
        val y1 = min(y0 + 1, h - 1)
        val ax = fx - x0
        val ay = fy - y0
        val p00 = px[y0 * w + x0]
        val p01 = px[y0 * w + x1]
        val p10 = px[y1 * w + x0]
        val p11 = px[y1 * w + x1]
        for (c in 0 until 3) {
            val sh = c * 8 // B = bits 0–7, G = 8–15, R = 16–23
            val top = ((p00 shr sh) and 0xff) * (1 - ax) + ((p01 shr sh) and 0xff) * ax
            val bot = ((p10 shr sh) and 0xff) * (1 - ax) + ((p11 shr sh) and 0xff) * ax
            out[c] = top * (1 - ay) + bot * ay
        }
    }

    companion object {
        /** A picture longer than this on its long side (px) is read at [BIG_TO] px (plan §8). */
        const val BIG_SIDE = 4000
        const val BIG_TO = 1280
        /** The detector's long side (Experiment 3's winner, PaddleOCR's default). */
        const val DET_SIDE = 960
        private const val REC_H = 48
        private const val THRESH = 0.3f
        private const val BOX_THRESH = 0.6
        private const val UNCLIP = 1.5f
        private const val DROP_SCORE = 0.5f
        private const val MAX_BOXES = 1000
        private val MEAN = floatArrayOf(0.485f, 0.456f, 0.406f)
        private val STD = floatArrayOf(0.229f, 0.224f, 0.225f)

        /** The size a [w] × [h] picture is read at: itself, or [BIG_TO] px on its long side when it's over [BIG_SIDE]. */
        fun workingSize(w: Int, h: Int): Pair<Int, Int> {
            val long = max(w, h)
            if (long <= BIG_SIDE) return w to h
            val r = BIG_TO.toFloat() / long
            return max(1, (w * r).roundToInt()) to max(1, (h * r).roundToInt())
        }

        /**
         * Bilinear resize of ARGB pixels (pixel centres at +0.5, edges repeated; alpha kept), as Android's
         * Bitmap.createScaledBitmap(filter = true) and OpenCV's INTER_LINEAR do it.
         */
        fun scale(px: IntArray, w: Int, h: Int, nw: Int, nh: Int): IntArray {
            val out = IntArray(nw * nh)
            val sxr = w.toFloat() / nw
            val syr = h.toFloat() / nh
            val xs0 = IntArray(nw)
            val xs1 = IntArray(nw)
            val axs = FloatArray(nw)
            for (x in 0 until nw) {
                val fx = ((x + 0.5f) * sxr - 0.5f).coerceIn(0f, w - 1f)
                xs0[x] = fx.toInt()
                xs1[x] = min(xs0[x] + 1, w - 1)
                axs[x] = fx - xs0[x]
            }
            for (y in 0 until nh) {
                val fy = ((y + 0.5f) * syr - 0.5f).coerceIn(0f, h - 1f)
                val y0 = fy.toInt()
                val y1 = min(y0 + 1, h - 1)
                val ay = fy - y0
                val r0 = y0 * w
                val r1 = y1 * w
                for (x in 0 until nw) {
                    val ax = axs[x]
                    val p00 = px[r0 + xs0[x]]
                    val p01 = px[r0 + xs1[x]]
                    val p10 = px[r1 + xs0[x]]
                    val p11 = px[r1 + xs1[x]]
                    var v = 0
                    for (c in 0 until 4) {
                        val sh = c * 8
                        val top = ((p00 ushr sh) and 0xff) * (1 - ax) + ((p01 ushr sh) and 0xff) * ax
                        val bot = ((p10 ushr sh) and 0xff) * (1 - ax) + ((p11 ushr sh) and 0xff) * ax
                        val b = (top * (1 - ay) + bot * ay).roundToInt().coerceIn(0, 255)
                        v = v or (b shl sh)
                    }
                    out[y * nw + x] = v
                }
            }
            return out
        }
    }
}
