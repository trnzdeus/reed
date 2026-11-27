package com.trnzdeus.reed.sync.ocr

/**
 * Step 52: the order a person would read a picture's lines in. The same recursive XY-cut as Experiment 3
 * (tools/experiment-3/engines.py `reading_order`, ported to Kotlin in the bench app's Engine.kt and measured there at 97.3):
 * - columns only at a clear gutter (≥ 0.8 line heights) between prose-wide lines (each column's typical line ≥ 5 line
 *   heights wide), so labels and notes side by side are not taken for newspaper columns;
 * - else cut at the widest horizontal gap and read the top part first;
 * - lines that overlap up and down (turned notes, a row of labels) are grouped by their centres and read left to right.
 */
object ReadingOrder {
    fun of(lines: List<OcrLine>): List<OcrLine> {
        if (lines.size <= 1) return lines
        val hs = lines.map { it.box.h }.sorted()
        val lh = maxOf(4f, hs[hs.size / 2])

        fun split(byX: Boolean, minGap: Float): Pair<List<List<OcrLine>>, List<Float>> {
            val lo: (OcrLine) -> Float = { if (byX) it.box.x0 else it.box.y0 }
            val hi: (OcrLine) -> Float = { if (byX) it.box.x1 else it.box.y1 }
            val order = lines.sortedBy(lo)
            val out = mutableListOf<List<OcrLine>>()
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
        val out = mutableListOf<OcrLine>()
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
