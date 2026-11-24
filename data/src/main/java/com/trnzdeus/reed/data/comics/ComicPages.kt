package com.trnzdeus.reed.data.comics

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
        val parts = name.replace('\\', '/').split('/').filter(String::isNotEmpty)
        if (parts.isEmpty() || name.endsWith("/")) return true
        if (parts.any { it == "__MACOSX" || it.startsWith(".") }) return true
        val file = parts.last()
        if (file.lowercase() in JUNK_FILES) return true
        return file.substringAfterLast('.', "").lowercase() !in PICTURE_EXTENSIONS
    }

    /** Natural order of two paths: folder by folder, then the file; numbers inside names compared as numbers. */
    val NATURAL_PATH: Comparator<String> = Comparator { a, b ->
        val pa = a.replace('\\', '/').split('/').filter(String::isNotEmpty)
        val pb = b.replace('\\', '/').split('/').filter(String::isNotEmpty)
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

/** What kind of file a picked comic is, by its first bytes, then its name (Step 48). */
enum class ComicFormat(val label: String, val supported: Boolean) {
    CBZ("CBZ", true),
    PICTURE("picture", true),
    CBR("CBR", false),
    CB7("CB7", false),
    CBT("CBT", false),
    PDF("PDF", false),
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
                head.startsWith(0x25, 0x50, 0x44, 0x46) -> PDF // "%PDF"
                ImageSize.of(head) != null -> PICTURE
                head.size > 262 && String(head, 257, 5, Charsets.US_ASCII) == "ustar" -> CBT
                ext == "cbr" || ext == "rar" -> CBR
                ext == "cb7" || ext == "7z" -> CB7
                ext == "cbt" || ext == "tar" -> CBT
                ext == "pdf" -> PDF
                else -> UNKNOWN
            }
        }

        private fun ByteArray.startsWith(vararg b: Int): Boolean = size >= b.size && b.indices.all { this[it] == b[it].toByte() }
    }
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
