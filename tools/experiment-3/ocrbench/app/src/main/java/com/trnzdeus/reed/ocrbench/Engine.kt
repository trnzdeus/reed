package com.trnzdeus.reed.ocrbench

import android.graphics.Bitmap

/** A box in the picture's pixels. */
data class Box(val x0: Float, val y0: Float, val x1: Float, val y1: Float) {
    val h get() = y1 - y0
    val w get() = x1 - x0
}

data class Word(val text: String, val box: Box)
data class Line(val text: String, val box: Box, val conf: Float, val words: List<Word>)

/** One OCR engine: [load] once (timed as the model load), then [read] each picture. */
interface Engine {
    val name: String
    fun load()
    fun read(bitmap: Bitmap): List<Line>
}

/**
 * Reading order: the same recursive XY-cut as tools/experiment-3/engines.py `reading_order` (columns only at a clear
 * gutter between prose-wide lines; else the widest horizontal gap; overlapping lines grouped by their centres).
 */
object ReadingOrder {
    fun of(lines: List<Line>): List<Line> {
        if (lines.size <= 1) return lines
        val hs = lines.map { it.box.h }.sorted()
        val lh = maxOf(4f, hs[hs.size / 2])

        fun split(byX: Boolean, minGap: Float): Pair<List<List<Line>>, List<Float>> {
            val lo: (Line) -> Float = { if (byX) it.box.x0 else it.box.y0 }
            val hi: (Line) -> Float = { if (byX) it.box.x1 else it.box.y1 }
            val order = lines.sortedBy(lo)
            val out = mutableListOf<List<Line>>()
            val gaps = mutableListOf<Float>()
            var cur = mutableListOf(order[0])
            var end = hi(order[0])
            for (l in order.drop(1)) {
                val g = lo(l) - end
                if (g >= minGap) { out += cur; gaps += g; cur = mutableListOf() }
                cur += l
                end = maxOf(end, hi(l))
            }
            out += cur
            return out to gaps
        }

        val (cols, _) = split(true, 0.8f * lh)
        if (cols.size > 1 && cols.all { g -> g.map { it.box.w }.sorted()[g.size / 2] >= 5 * lh }) return cols.flatMap { of(it) }
        val (rows, gaps) = split(false, 0f)
        if (rows.size > 1) {
            val i = gaps.indices.maxBy { gaps[it] }
            return of(rows.take(i + 1).flatten()) + of(rows.drop(i + 1).flatten())
        }
        val byY = lines.sortedBy { (it.box.y0 + it.box.y1) / 2 }
        val out = mutableListOf<Line>()
        var row = mutableListOf(byY[0])
        var last = (byY[0].box.y0 + byY[0].box.y1) / 2
        for (l in byY.drop(1)) {
            val c = (l.box.y0 + l.box.y1) / 2
            if (c - last > 0.6f * lh) { out += row.sortedBy { it.box.x0 }; row = mutableListOf() }
            row += l
            last = c
        }
        return out + row.sortedBy { it.box.x0 }
    }
}
