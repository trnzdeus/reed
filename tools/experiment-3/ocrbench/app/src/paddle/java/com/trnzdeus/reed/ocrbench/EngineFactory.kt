package com.trnzdeus.reed.ocrbench

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import java.nio.FloatBuffer
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * B: PaddleOCR PP-OCRv5 mobile on onnxruntime, the same steps as tools/experiment-3/engines.py `Paddle`, in plain Kotlin
 * (no OpenCV): the detector's map → threshold 0.3 → connected areas → smallest turned box (convex hull + rotating
 * calipers) → score ≥ 0.6 → grown by area × 1.5 / perimeter → the line cut out straight → the recogniser (CTC, greedy)
 * → lines with conf ≥ 0.5 → ReadingOrder.
 */
fun makeEngine(context: Context): Engine = Paddle(context)

private class Paddle(private val context: Context) : Engine {
    override val name = "paddle"
    private val env = OrtEnvironment.getEnvironment()
    private lateinit var det: OrtSession
    private lateinit var rec: OrtSession
    private lateinit var chars: List<String>

    override fun load() {
        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(4)
            // memory (26 Nov): no growing pool kept between pictures (404 MB peak with it)
            setCPUArenaAllocator(false)
            setMemoryPatternOptimization(false)
        }
        det = env.createSession(context.assets.open("det.onnx").readBytes(), opts)
        rec = env.createSession(context.assets.open("rec.onnx").readBytes(), opts)
        chars = listOf("") + context.assets.open("rec_dict.txt").bufferedReader().readLines() + listOf(" ")
    }

    override fun read(bitmap: Bitmap): List<Line> {
        val w = bitmap.width
        val h = bitmap.height
        val px = IntArray(w * h).also { bitmap.getPixels(it, 0, w, 0, 0, w, h) }
        val out = mutableListOf<Line>()
        for (q in detect(bitmap)) {
            if (min(dist(q[0], q[1]), dist(q[0], q[3])) < 2f) continue
            val line = recognise(px, w, h, q) ?: continue
            out += line
        }
        return ReadingOrder.of(out)
    }

    // ---------------------------------------------------------------- detection

    private fun detect(bitmap: Bitmap): List<Array<FloatArray>> {
        val w = bitmap.width
        val h = bitmap.height
        val r = 960f / max(w, h)
        val nw = max(32, (w * r / 32).roundToInt() * 32)
        val nh = max(32, (h * r / 32).roundToInt() * 32)
        val small = Bitmap.createScaledBitmap(bitmap, nw, nh, true)
        val p = IntArray(nw * nh).also { small.getPixels(it, 0, nw, 0, 0, nw, nh) }
        val buf = FloatBuffer.allocate(3 * nw * nh)
        val mean = floatArrayOf(0.485f, 0.456f, 0.406f)
        val std = floatArrayOf(0.229f, 0.224f, 0.225f)
        for (c in 0 until 3) for (i in 0 until nw * nh) {
            val v = p[i]
            val ch = when (c) { 0 -> v and 0xff; 1 -> (v shr 8) and 0xff; else -> (v shr 16) and 0xff }  // B, G, R as PaddleOCR
            buf.put((ch / 255f - mean[c]) / std[c])
        }
        buf.rewind()
        val pred: FloatArray = OnnxTensor.createTensor(env, buf, longArrayOf(1, 3, nh.toLong(), nw.toLong())).use { t ->
            det.run(mapOf(det.inputNames.first() to t)).use { res ->
                // straight from onnxruntime's buffer (no nested Java arrays)
                FloatArray(nw * nh).also { o -> (res[0] as OnnxTensor).floatBuffer.get(o) }
            }
        }
        val label = IntArray(nw * nh) { -1 }
        val boxes = mutableListOf<Array<FloatArray>>()
        val stack = IntArray(nw * nh)
        var nextLabel = 0
        for (start in 0 until nw * nh) {
            if (pred[start] <= 0.3f || label[start] >= 0) continue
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
                    if (label[j] < 0 && pred[j] > 0.3f) { label[j] = nextLabel; stack[sp++] = j }
                }
            }
            nextLabel++
            if (boxes.size >= 1000) break
            val rect = minAreaRect(pts, nw, label, nextLabel - 1, nh) ?: continue
            if (min(rect.w, rect.h) < 3f) continue
            if (sum / pts.size < 0.6) continue  // the area's mean score (PaddleOCR: the box's mean)
            val d = rect.w * rect.h * 1.5f / (2 * (rect.w + rect.h))
            val grown = rect.copy(w = rect.w + 2 * d, h = rect.h + 2 * d)
            if (min(grown.w, grown.h) < 5f) continue
            val q = order(grown.corners())
            for (c in q) { c[0] = (c[0] / nw * w).coerceIn(0f, w.toFloat()); c[1] = (c[1] / nh * h).coerceIn(0f, h.toFloat()) }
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
    private fun minAreaRect(pixels: List<Int>, nw: Int, label: IntArray, me: Int, nh: Int): RRect? {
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
            var minU = Float.MAX_VALUE; var maxU = -Float.MAX_VALUE; var minV = Float.MAX_VALUE; var maxV = -Float.MAX_VALUE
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
        for (q in s) { while (lower.size >= 2 && cross(lower[lower.size - 2], lower.last(), q) <= 0) lower.removeAt(lower.size - 1); lower += q }
        val upper = mutableListOf<FloatArray>()
        for (q in s.reversed()) { while (upper.size >= 2 && cross(upper[upper.size - 2], upper.last(), q) <= 0) upper.removeAt(upper.size - 1); upper += q }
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

    private fun recognise(px: IntArray, w: Int, h: Int, q: Array<FloatArray>): Line? {
        val cw = max(dist(q[0], q[1]), dist(q[2], q[3])).toInt()
        val ch = max(dist(q[0], q[3]), dist(q[1], q[2])).toInt()
        if (cw < 1 || ch < 1) return null
        val turned = ch.toFloat() / cw >= 1.5f
        // the line, cut out straight and scaled to 48 px high: each output pixel maps back into the quad
        val outW0 = if (turned) ch else cw
        val outH0 = if (turned) cw else ch
        val nw = max(16, ceil(48.0 * outW0 / outH0).toInt())
        val buf = FloatBuffer.allocate(3 * 48 * nw)
        val vals = Array(3) { FloatArray(48 * nw) }
        for (y in 0 until 48) for (x in 0 until nw) {
            var u = (x + 0.5f) / nw
            var v = (y + 0.5f) / 48
            if (turned) { val t = u; u = 1 - v; v = t }  // np.rot90: the cut line turned a quarter to the left
            val sx = q[0][0] + u * (q[1][0] - q[0][0]) + v * (q[3][0] - q[0][0])
            val sy = q[0][1] + u * (q[1][1] - q[0][1]) + v * (q[3][1] - q[0][1])
            val c = sample(px, w, h, sx, sy)
            vals[0][y * nw + x] = (c[0] / 255f - 0.5f) / 0.5f
            vals[1][y * nw + x] = (c[1] / 255f - 0.5f) / 0.5f
            vals[2][y * nw + x] = (c[2] / 255f - 0.5f) / 0.5f
        }
        for (c in 0 until 3) buf.put(vals[c])
        buf.rewind()
        val (ids, probs) = OnnxTensor.createTensor(env, buf, longArrayOf(1, 3, 48, nw.toLong())).use { t ->
            rec.run(mapOf(rec.inputNames.first() to t)).use { res ->
                val tensor = res[0] as OnnxTensor
                val shape = tensor.info.shape  // [1, frames, classes]
                val frames = shape[1].toInt()
                val classes = shape[2].toInt()
                val fb = tensor.floatBuffer
                val ids = IntArray(frames)
                val best = FloatArray(frames)
                for (f in 0 until frames) {
                    var bi = 0
                    var bv = -Float.MAX_VALUE
                    for (c in 0 until classes) { val v = fb.get(f * classes + c); if (v > bv) { bv = v; bi = c } }
                    ids[f] = bi
                    best[f] = bv
                }
                ids to best
            }
        }
        val T = ids.size
        val text = StringBuilder()
        val frames = mutableListOf<Int>()
        var confSum = 0f
        var last = 0
        for (f in 0 until T) {
            val i = ids[f]
            if (i != last && i != 0) { text.append(chars[i]); frames += f; confSum += probs[f] }
            last = i
        }
        val s = text.toString()
        if (s.isBlank()) return null
        val conf = confSum / frames.size
        if (conf < 0.5f) return null
        // words: from just before a word's first letter's frame to just after its last's, along the line
        val words = mutableListOf<Word>()
        var startIdx = -1
        fun addWord(a: Int, b: Int) {
            val wt = s.substring(a, b + 1)
            var x0 = max(0f, (frames[a] - 0.5f) / T)
            var x1 = min(1f, (frames[b] + 1.5f) / T)
            if (turned) { x0 = 0f; x1 = 1f }
            val pts = listOf(x0 to 0f, x1 to 0f, x1 to 1f, x0 to 1f).map { (u, v) ->
                floatArrayOf(q[0][0] + u * (q[1][0] - q[0][0]) + v * (q[3][0] - q[0][0]), q[0][1] + u * (q[1][1] - q[0][1]) + v * (q[3][1] - q[0][1]))
            }
            words += Word(wt, Box(pts.minOf { it[0] }, pts.minOf { it[1] }, pts.maxOf { it[0] }, pts.maxOf { it[1] }))
        }
        for (k in s.indices) {
            if (s[k] == ' ') { if (startIdx >= 0) addWord(startIdx, k - 1); startIdx = -1 } else if (startIdx < 0) startIdx = k
        }
        if (startIdx >= 0) addWord(startIdx, s.length - 1)
        val box = Box(q.minOf { it[0] }, q.minOf { it[1] }, q.maxOf { it[0] }, q.maxOf { it[1] })
        return Line(s.trim(), box, conf, words)
    }

    /** Bilinear sample at (x, y) (pixel centres at +0.5), edges repeated; returns B, G, R. */
    private fun sample(px: IntArray, w: Int, h: Int, x: Float, y: Float): FloatArray {
        val fx = (x - 0.5f).coerceIn(0f, w - 1f)
        val fy = (y - 0.5f).coerceIn(0f, h - 1f)
        val x0 = fx.toInt(); val y0 = fy.toInt()
        val x1 = min(x0 + 1, w - 1); val y1 = min(y0 + 1, h - 1)
        val ax = fx - x0; val ay = fy - y0
        val out = FloatArray(3)
        for (c in 0 until 3) {
            val sh = c * 8  // B = bits 0–7, G = 8–15, R = 16–23
            fun v(i: Int) = ((px[i] shr sh) and 0xff).toFloat()
            val top = v(y0 * w + x0) * (1 - ax) + v(y0 * w + x1) * ax
            val bot = v(y1 * w + x0) * (1 - ax) + v(y1 * w + x1) * ax
            out[c] = top * (1 - ay) + bot * ay
        }
        return out
    }
}
