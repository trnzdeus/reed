package com.trnzdeus.reed.data.comics

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipFile

/** One picture a comic's pages may come from: its name (a path inside an archive, or a file name) and how to read it. */
class PageSource(val name: String, val open: () -> InputStream)

/**
 * One page written into Reed's storage: its file and size (from its header), and [sourceIndex], its place among the
 * comic's pictures in reading order before any unreadable one was skipped (a ComicInfo.xml's Image="n" counts those).
 */
data class WrittenPage(val file: File, val width: Int, val height: Int, val sourceIndex: Int = 0)

/** What [ComicPageWriter.write] did: the pages, how many pictures were skipped, and a fingerprint of the pages in order. */
data class WrittenPages(val pages: List<WrittenPage>, val skipped: Int, val sha256: String)

/**
 * Copies a comic's pages into Reed's storage (Step 48). Pure JVM (java.util.zip, no Android): tested on the Mac.
 *
 * - Pages are the [ComicPages.order] of the names; each must really be a picture (its header read, not just its name).
 * - Reed names the copies itself ("0001.jpg", "0002.png"…), so a name like "../../x" in an archive can't write outside
 *   [dir].
 * - Limits against broken or hostile files: at most [MAX_PAGES] pages, [MAX_PAGE_BYTES] per picture, and
 *   [MAX_PIXELS] per picture (larger ones are skipped and counted).
 */
object ComicPageWriter {

    const val MAX_PAGES = 2_000
    const val MAX_PAGE_BYTES = 150L * 1024 * 1024
    const val MAX_PIXELS = 200_000_000L

    /** Header bytes read to find a picture's size (a JPEG's size can come after a big EXIF block). */
    private const val HEAD_BYTES = 256 * 1024

    /** The pages of a CBZ: every picture inside it, in natural order; its ComicInfo.xml (if any) is copied beside them. */
    fun writeCbz(cbz: File, dir: File, onPage: (Int, Int) -> Unit = { _, _ -> }): WrittenPages = ZipFile(cbz).use { zip ->
        val entries = zip.entries().asSequence().filterNot { it.isDirectory }.toList()
        entries.firstOrNull { com.trnzdeus.reed.archive.EntryName.fileName(it.name).equals("ComicInfo.xml", ignoreCase = true) && it.size in 0..1_000_000 }
            ?.let { e -> dir.mkdirs(); zip.getInputStream(e).use { input -> File(dir, "ComicInfo.xml").outputStream().use { input.copyTo(it) } } }
        val sources = entries.filter { it.size <= MAX_PAGE_BYTES }.map { e -> PageSource(e.name) { zip.getInputStream(e) } }
        write(sources, File(dir, PAGES_FOLDER), onPage)
    }

    /**
     * Writes [sources]' pages into [pagesDir] in reading order. [onPage] is told (done, total) after each page. Throws
     * [NoPagesException] if none is a picture Reed can show.
     */
    fun write(sources: List<PageSource>, pagesDir: File, onPage: (Int, Int) -> Unit = { _, _ -> }): WrittenPages {
        val byName = sources.associateBy { it.name }
        val ordered = ComicPages.order(sources.map { it.name }).take(MAX_PAGES)
        pagesDir.mkdirs()
        val pages = mutableListOf<WrittenPage>()
        val all = MessageDigest.getInstance("SHA-256")
        var skipped = 0
        for ((i, name) in ordered.withIndex()) {
            val page = copyOne(byName.getValue(name), pagesDir, pages.size + 1)
            if (page == null) skipped++ else {
                pages += page.first.copy(sourceIndex = i)
                all.update(page.second)
            }
            onPage(i + 1, ordered.size)
        }
        if (pages.isEmpty()) throw NoPagesException()
        return WrittenPages(pages, skipped, all.digest().toHex())
    }

    /**
     * Pages already unpacked by the archive helper (Step 49): [raw] = (name inside the archive, its unpacked file).
     * They're put in reading order ([ComicPages.order]) and MOVED into [pagesDir] as "0001.jpg"… (never copied again),
     * each checked like [write]'s (a real picture, within the limits); the rest are deleted and counted as skipped. The
     * fingerprint is computed exactly like [write]'s, so the same pages give the same fingerprint in every format.
     */
    fun adopt(raw: List<Pair<String, File>>, pagesDir: File, onPage: (Int, Int) -> Unit = { _, _ -> }): WrittenPages {
        val byName = raw.toMap()
        val ordered = ComicPages.order(raw.map { it.first }).take(MAX_PAGES)
        pagesDir.mkdirs()
        val pages = mutableListOf<WrittenPage>()
        val all = MessageDigest.getInstance("SHA-256")
        var skipped = 0
        for ((i, name) in ordered.withIndex()) {
            val file = byName.getValue(name)
            val page = adoptOne(file, pagesDir, pages.size + 1)
            if (page == null) { file.delete(); skipped++ } else {
                pages += page.first.copy(sourceIndex = i)
                all.update(page.second)
            }
            onPage(i + 1, ordered.size)
        }
        raw.forEach { (_, f) -> if (f.exists()) f.delete() } // pictures past MAX_PAGES, or not in the order
        if (pages.isEmpty()) throw NoPagesException()
        return WrittenPages(pages, skipped, all.digest().toHex())
    }

    private fun adoptOne(file: File, dir: File, number: Int): Pair<WrittenPage, ByteArray>? {
        if (!file.isFile || file.length() > MAX_PAGE_BYTES) return null
        val size = file.inputStream().use { ImageSize.of(readUpTo(it, HEAD_BYTES)) } ?: return null
        if (size.pixels > MAX_PIXELS) return null
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) { val n = input.read(buf); if (n < 0) break; digest.update(buf, 0, n) }
        }
        val ext = when (size.type) { "jpeg" -> "jpg"; else -> size.type }
        val out = File(dir, "%04d.%s".format(number, ext))
        if (!file.renameTo(out)) throw IOException("Couldn't move page $number")
        return WrittenPage(out, size.width, size.height) to digest.digest()
    }

    /** One picture → "NNNN.ext" with its size and its own SHA-256; null if it isn't a picture Reed can show. */
    private fun copyOne(source: PageSource, dir: File, number: Int): Pair<WrittenPage, ByteArray>? {
        val digest = MessageDigest.getInstance("SHA-256")
        source.open().use { raw ->
            val input = raw.buffered(64 * 1024)
            val head = readUpTo(input, HEAD_BYTES)
            val size = ImageSize.of(head) ?: return null
            if (size.pixels > MAX_PIXELS) return null
            val ext = when (size.type) { "jpeg" -> "jpg"; else -> size.type }
            val out = File(dir, "%04d.%s".format(number, ext))
            var total = head.size.toLong()
            out.outputStream().buffered().use { o ->
                o.write(head)
                digest.update(head)
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > MAX_PAGE_BYTES) { o.close(); out.delete(); return null }
                    o.write(buf, 0, n)
                    digest.update(buf, 0, n)
                }
            }
            return WrittenPage(out, size.width, size.height) to digest.digest()
        }
    }

    private fun readUpTo(input: InputStream, max: Int): ByteArray {
        val buf = ByteArray(max)
        var n = 0
        while (n < max) {
            val r = input.read(buf, n, max - n)
            if (r < 0) break
            n += r
        }
        return buf.copyOf(n)
    }

    private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }

    const val PAGES_FOLDER = "pages"
}

/** A picked comic with no picture Reed can show (Step 48). */
class NoPagesException : IOException("No pictures found")
