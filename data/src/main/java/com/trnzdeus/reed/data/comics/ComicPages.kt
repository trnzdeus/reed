package com.trnzdeus.reed.data.comics

import com.trnzdeus.reed.archive.EntryName

/**
 * Which files of a comic are pages, and in what order (Step 48). Pure Kotlin: tested on the Mac.
 *
 * Order = natural file-name order, one folder level at a time: "page2" before "page10", "Chapter 2/page1" after
 * "Chapter 1/page9", case ignored. Junk is skipped: macOS's "__MACOSX/" folder and "._" files, ".DS_Store", Windows'
 * "Thumbs.db" / "desktop.ini", hidden files, and anything that isn't a picture (text files, ComicInfo.xml…).
 */
object ComicPages {

    /** The picture types Reed reads as pages (Android decodes all three itself). */
    val PICTURE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp")

    /** [names] (paths inside an archive, "a/b/page1.jpg") that are pages, in reading order. */
    fun order(names: List<String>): List<String> = names.filterNot(::isJunk).sortedWith(NATURAL_PATH)

    /** Whether [name] (a path inside an archive, or a file name) is not a page. */
    fun isJunk(name: String): Boolean {
        // names are tidied first ("./", "\", "//"), so "./Part 1/page1.png" is a page, not a hidden folder
        val parts = EntryName.parts(name)
        if (parts.isEmpty() || name.endsWith("/") || name.endsWith("\\")) return true
        if (parts.any { it == "__MACOSX" } || EntryName.isHidden(name)) return true
        val file = parts.last()
        if (file.lowercase() in JUNK_FILES) return true
        return file.substringAfterLast('.', "").lowercase() !in PICTURE_EXTENSIONS
    }

    /** Natural order of two paths: folder by folder, then the file; numbers inside names compared as numbers. */
    val NATURAL_PATH: Comparator<String> = Comparator { a, b ->
        val pa = EntryName.parts(a)
        val pb = EntryName.parts(b)
        for (i in 0 until minOf(pa.size, pb.size)) {
            // a file in a folder comes before that folder's subfolders only by name, like a file manager sorting a list
            val c = NATURAL.compare(pa[i], pb[i])
            if (c != 0) return@Comparator c
        }
        pa.size.compareTo(pb.size)
    }

    /** Natural order of two names: "page2" < "page10" < "Page11"; ties broken by the plain text so the order is stable. */
    val NATURAL: Comparator<String> = Comparator { a, b ->
        val ta = tokens(a)
        val tb = tokens(b)
        for (i in 0 until minOf(ta.size, tb.size)) {
            val x = ta[i]
            val y = tb[i]
            val c = if (x[0].isDigit() && y[0].isDigit()) compareNumbers(x, y) else x.lowercase().compareTo(y.lowercase())
            if (c != 0) return@Comparator c
        }
        val c = ta.size.compareTo(tb.size)
        if (c != 0) c else a.compareTo(b)
    }

    private fun compareNumbers(x: String, y: String): Int {
        val a = x.trimStart('0')
        val b = y.trimStart('0')
        return if (a.length != b.length) a.length.compareTo(b.length) else a.compareTo(b)
    }

    /** "page10b.jpg" → ["page", "10", "b.jpg"]: runs of digits and runs of everything else. */
    private fun tokens(s: String): List<String> {
        val out = mutableListOf<String>()
        var i = 0
        while (i < s.length) {
            val digit = s[i].isDigit()
            var j = i
            while (j < s.length && s[j].isDigit() == digit) j++
            out += s.substring(i, j)
            i = j
        }
        return out
    }

    private val JUNK_FILES = setOf("thumbs.db", "desktop.ini", ".ds_store")
}

/**
 * What kind of file a picked comic is, by its first bytes, then its name (Step 48). The bytes always win: a ".cbr" that
 * is really a zip is read as a CBZ, a ".cbz" that is really RAR as a CBR (Step 49).
 */
enum class ComicFormat(val label: String, val supported: Boolean) {
    CBZ("CBZ", true),
    PICTURE("picture", true),
    CBR("CBR", true),
    CB7("CB7", true),
    CBT("CBT", true),
    PDF("PDF", true), // Step 50: Android's own PdfRenderer
    UNKNOWN("file", false),
    ;

    companion object {
        /** The format of a file called [name] that starts with [head] (its first 512 bytes or so). */
        fun of(name: String, head: ByteArray): ComicFormat {
            val ext = name.substringAfterLast('.', "").lowercase()
            return when {
                head.startsWith(0x50, 0x4B, 0x03, 0x04) || head.startsWith(0x50, 0x4B, 0x05, 0x06) -> CBZ
                head.startsWith(0x52, 0x61, 0x72, 0x21) -> CBR // "Rar!"
                head.startsWith(0x37, 0x7A, 0xBC, 0xAF, 0x27, 0x1C) -> CB7
                head.startsWith(0x25, 0x50, 0x44, 0x46, 0x2D) -> PDF // "%PDF-"
                ImageSize.of(head) != null -> PICTURE
                head.size > 262 && String(head, 257, 5, Charsets.US_ASCII) == "ustar" -> CBT
                ext == "cbr" || ext == "rar" -> CBR
                ext == "cb7" || ext == "7z" -> CB7
                ext == "cbt" || ext == "tar" -> CBT
                ext == "pdf" -> PDF
                else -> UNKNOWN
            }
        }

        /** CBR, CB7 and CBT: opened by libarchive in the ":archive" helper process (Step 49). */
        val ARCHIVES = setOf(CBR, CB7, CBT)

        /** Whether [name] is one part of a comic split into several files: "x.part2.rar", "x.r00", "x.7z.001", "x.cbr.002". */
        fun isSplitName(name: String): Boolean {
            val n = name.lowercase()
            return Regex("""\.part\d+\.(rar|cbr)$""").containsMatchIn(n) ||
                Regex("""\.r\d{2}$""").containsMatchIn(n) ||
                Regex("""\.(7z|cb7|rar|cbr|zip|cbz|tar|cbt)\.\d{3}$""").containsMatchIn(n)
        }

        private fun ByteArray.startsWith(vararg b: Int): Boolean = size >= b.size && b.indices.all { this[it] == b[it].toByte() }
    }
}

/**
 * What a RAR file's first header says (Step 49), read by Reed itself before libarchive sees the file, so a split or
 * fully locked comic gets its own message at once. Pure Kotlin, tested on the Mac.
 */
object RarHead {
    enum class Kind { RAR4, RAR5, NOT_RAR }

    /** RAR4 = "Rar!\x1A\x07\x00", RAR5 = "Rar!\x1A\x07\x01\x00". */
    fun kind(head: ByteArray): Kind = when {
        head.size >= 7 && head.sliceEq(0, 0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x00) -> Kind.RAR4
        head.size >= 8 && head.sliceEq(0, 0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x01, 0x00) -> Kind.RAR5
        else -> Kind.NOT_RAR
    }

    /** The archive is one part of several ("volume" flag in its main header). */
    fun isVolume(head: ByteArray): Boolean = when (kind(head)) {
        // RAR4: after the 7-byte mark, the main header: CRC (2), type 0x73 (1), flags (2, little-endian); 0x0001 = volume
        Kind.RAR4 -> head.size >= 12 && (head[9].toInt() and 0xFF) == 0x73 && (head.u8(10) and 0x01) != 0
        Kind.RAR5 -> rar5Main(head)?.let { (it.archiveFlags and 0x01L) != 0L } ?: false
        Kind.NOT_RAR -> false
    }

    /** Even the file list is locked with a password (RAR4 main flag 0x0080; RAR5 starts with an encryption header). */
    fun isLocked(head: ByteArray): Boolean = when (kind(head)) {
        Kind.RAR4 -> head.size >= 12 && (head[9].toInt() and 0xFF) == 0x73 && (head.u8(10) and 0x80) != 0
        Kind.RAR5 -> firstRar5Type(head) == 4L
        Kind.NOT_RAR -> false
    }

    private class Rar5Main(val archiveFlags: Long)

    /** RAR5 header: CRC32 (4), size (vint), type (vint), flags (vint), [extra size], [data size], then the main header's flags. */
    private fun rar5Main(head: ByteArray): Rar5Main? {
        var p = 8 + 4
        val (_, a) = vint(head, p) ?: return null; p = a
        val (type, b) = vint(head, p) ?: return null; p = b
        if (type != 1L) return null
        val (flags, c) = vint(head, p) ?: return null; p = c
        if (flags and 0x01L != 0L) { val (_, d) = vint(head, p) ?: return null; p = d }
        if (flags and 0x02L != 0L) { val (_, e) = vint(head, p) ?: return null; p = e }
        val (archiveFlags, _) = vint(head, p) ?: return null
        return Rar5Main(archiveFlags)
    }

    private fun firstRar5Type(head: ByteArray): Long? {
        var p = 8 + 4
        val (_, a) = vint(head, p) ?: return null; p = a
        return vint(head, p)?.first
    }

    /** RAR5's variable-length number: 7 bits per byte, low first, top bit = more. (value, position after it) */
    private fun vint(b: ByteArray, start: Int): Pair<Long, Int>? {
        var v = 0L
        var shift = 0
        var p = start
        while (p < b.size && shift < 63) {
            val x = b[p++].toInt() and 0xFF
            v = v or ((x and 0x7F).toLong() shl shift)
            if (x and 0x80 == 0) return v to p
            shift += 7
        }
        return null
    }

    private fun ByteArray.u8(i: Int) = this[i].toInt() and 0xFF
    private fun ByteArray.sliceEq(from: Int, vararg b: Int) = b.indices.all { this[from + it] == b[it].toByte() }
}

/** A comic's title from the names it came with (Step 48). */
object ComicTitle {

    /** From a CBZ's or folder's name: "Harbour_Lights-01.cbz" → "Harbour Lights 01". */
    fun fromName(name: String): String {
        val base = name.substringAfterLast('/').let { if (it.contains('.') && it.substringAfterLast('.').length in 2..4) it.substringBeforeLast('.') else it }
        return base.replace('_', ' ').replace(Regex("\\s*-\\s*"), " ").replace(Regex("\\s+"), " ").trim().ifEmpty { FALLBACK }
    }

    /**
     * From several picked pictures' names: the words they all start with ("harbour-01.jpg", "harbour-02.jpg" → "Harbour"),
     * else "Comic".
     */
    fun fromPictures(names: List<String>): String {
        val words = names.map { fromName(it).split(' ').filter(String::isNotEmpty) }
        val first = words.firstOrNull() ?: return FALLBACK
        val shared = first.indices.takeWhile { i -> words.all { it.getOrNull(i)?.equals(first[i], ignoreCase = true) == true } }
            .map { first[it] }.filterNot { w -> w.all(Char::isDigit) || w.lowercase() in PAGE_WORDS }
        return shared.joinToString(" ").replaceFirstChar(Char::uppercaseChar).ifEmpty { FALLBACK }
    }

    const val FALLBACK = "Comic"
    private val PAGE_WORDS = setOf("page", "pages", "p", "pg", "img", "image", "scan")
}

/**
 * A PDF comic's page sizes in Reed's units (Step 50). A PDF page is drawing instructions measured in points (1/72 inch),
 * so it can be drawn sharp at any size. Reed stores each page's size in units, as if it were a very detailed picture:
 * the reader's fit and zoom maths (written for pictures) then ask for sharp detail up to 4× on any screen. One scale per
 * PDF ([scale]: its biggest page is [LONG_SIDE] units on its long side, whatever its size in points: a 2-inch scan and a
 * poster both get room for 4× on the Fold8's inner screen), so a landscape spread keeps its real shape next to the
 * single pages. Drawing reads the scale back from a page's units and points. Pure Kotlin: tested on the Mac.
 */
object PdfUnits {
    const val LONG_SIDE = 16_384

    /** The largest page Reed accepts (14,400 pt = 200 inches, PDF's own limit): beyond it a "page" is broken. */
    const val MAX_POINTS = 14_400f

    /** Units per point for a PDF whose pages are [widthsPt] × [heightsPt]; null if a page's size is broken. */
    fun scale(widthsPt: FloatArray, heightsPt: FloatArray): Float? {
        if (widthsPt.isEmpty() || widthsPt.size != heightsPt.size) return null
        var longest = 0f
        for (i in widthsPt.indices) {
            val w = widthsPt[i]
            val h = heightsPt[i]
            if (!(w > 0f && h > 0f) || w > MAX_POINTS || h > MAX_POINTS) return null
            longest = maxOf(longest, w, h)
        }
        return LONG_SIDE / longest
    }

    /** A page of [widthPt] × [heightPt] points in units at [scale] units per point (at least 1 × 1). */
    fun size(widthPt: Float, heightPt: Float, scale: Float): Pair<Int, Int> =
        kotlin.math.round(widthPt * scale).toInt().coerceAtLeast(1) to kotlin.math.round(heightPt * scale).toInt().coerceAtLeast(1)

    /**
     * How to draw the part of a page from unit ([left], [top]) at [pxPerUnit] bitmap pixels a unit, the page being
     * [unitsPerPoint] units a point, into a bitmap whose top-left corner is that point: page points are scaled by
     * [Transform.scale] and moved by ([Transform.dx], [Transform.dy]) bitmap pixels (Android's PdfRenderer takes this as
     * a Matrix and draws only what lands on the bitmap).
     */
    fun piece(left: Int, top: Int, pxPerUnit: Float, unitsPerPoint: Float): Transform =
        Transform(unitsPerPoint * pxPerUnit, -left * pxPerUnit, -top * pxPerUnit)

    /** The whole page of [widthPt] × [heightPt] points into a bitmap of [w] × [h] pixels. */
    fun whole(widthPt: Float, heightPt: Float, w: Int, h: Int): Transform = Transform(w / widthPt, 0f, 0f, h / heightPt)

    /** Page points → bitmap pixels: x' = x · [scale] + [dx], y' = y · [scaleY] + [dy]. */
    data class Transform(val scale: Float, val dx: Float, val dy: Float, val scaleY: Float = scale) {
        fun x(pt: Float) = pt * scale + dx
        fun y(pt: Float) = pt * scaleY + dy
    }
}
