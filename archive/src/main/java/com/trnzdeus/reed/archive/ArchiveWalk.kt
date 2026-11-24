package com.trnzdeus.reed.archive

import java.io.Closeable
import java.io.File
import java.io.IOException

/** One entry of an archive, in the archive's own order ([index] counts every entry, folders too). */
data class ArchiveEntry(val index: Int, val name: String, val size: Long, val kind: Kind, val encrypted: Boolean) {
    enum class Kind { FILE, FOLDER, OTHER }
}

/** An archive read front to back (libarchive in the helper process, or a fake in tests). */
interface ArchiveCursor : Closeable {
    /** The next entry, or null at the end. Throws [ArchiveException]. */
    fun next(): ArchiveEntry?

    /** Bytes of the current entry into [buf]: how many, or -1 at its end. Throws [ArchiveException]. */
    fun read(buf: ByteArray): Int
}

/** Why an archive can't be added (Step 49); each has its own message in the Library. */
enum class ArchiveProblem { PROTECTED, SPLIT, DAMAGED, TOO_BIG, NO_SPACE, NOT_AN_ARCHIVE }

class ArchiveException(val problem: ArchiveProblem, message: String) : IOException(message)

/** A picture (or the ComicInfo.xml) found by the headers pass. */
data class ListedEntry(val index: Int, val name: String, val size: Long)

/**
 * What the headers pass found: the pictures (by their extension; the main process orders them and checks each one's
 * header later), the ComicInfo.xml's bytes if there is one, and the unpacked size the headers give.
 */
class ArchiveListing(val pictures: List<ListedEntry>, val comicInfo: ByteArray?, val unpackedBytes: Long)

/** What the extraction wrote: entry index → its raw file ([ArchiveWalk.rawName]); [skipped] = too big, left out. */
class ExtractResult(val written: List<Int>, val skipped: List<Int>)

/**
 * The rules for reading a comic archive (Step 49, docs/decisions.md). Plain Kotlin, tested on the Mac with a fake
 * [ArchiveCursor]; in the app it runs inside the ":archive" helper process on libarchive.
 *
 * Safety:
 * - Reed never uses an entry's name as a path: pages are written as "00012.part" by entry number, so "../x" or "/etc/x"
 *   can't write anywhere else. Such names are also left out ([isSafeName]), and so are links and devices (tar).
 * - Any encrypted entry → [ArchiveProblem.PROTECTED].
 * - Limits: [Limits.maxPictures] pictures, [Limits.maxEntryBytes] per picture (bigger ones are left out, like a CBZ's),
 *   at most [Limits.maxTotalBytes] in all, and never more than [Limits.bombRatio] × the archive's size +
 *   [Limits.bombSlackBytes] (a "zip bomb" unpacks far beyond its packed size) → [ArchiveProblem.TOO_BIG].
 * - Free space is checked every [Limits.spaceCheckBytes] → [ArchiveProblem.NO_SPACE].
 */
object ArchiveWalk {

    data class Limits(
        val maxEntries: Int = 20_000,
        val maxPictures: Int = 2_000,
        val maxEntryBytes: Long = 150L * 1024 * 1024,
        val maxTotalBytes: Long = 4L * 1024 * 1024 * 1024,
        val bombRatio: Long = 20,
        val bombSlackBytes: Long = 64L * 1024 * 1024,
        val comicInfoMaxBytes: Int = 1_000_000,
        val spaceCheckBytes: Long = 50L * 1024 * 1024,
        val spareBytes: Long = 64L * 1024 * 1024,
    )

    const val COMIC_INFO = "ComicInfo.xml"

    /** The raw file an entry is unpacked to, inside the folder the main process gave. */
    fun rawName(index: Int): String = "%05d.part".format(index)

    /**
     * Whether an entry's [name] is one Reed will look at: not empty, no "..", not absolute ("/x", "\x", "C:x"), no NUL.
     * (Reed never writes to the name anyway; this keeps odd entries out of the page list too.)
     */
    fun isSafeName(name: String): Boolean {
        if (name.isEmpty() || name.length > 1024 || name.contains('\u0000')) return false
        val n = name.replace('\\', '/')
        if (n.startsWith("/") || (n.length >= 2 && n[1] == ':' && n[0].isLetter())) return false
        return n.split('/').none { it == ".." }
    }

    /** The headers pass: lists the pictures (by [extensions], lower case) and reads ComicInfo.xml. */
    fun list(cursor: ArchiveCursor, extensions: Set<String>, limits: Limits = Limits(), onEntry: (Int) -> Unit = {}): ArchiveListing {
        val pictures = mutableListOf<ListedEntry>()
        var comicInfo: ByteArray? = null
        var unpacked = 0L
        var count = 0
        while (true) {
            val e = cursor.next() ?: break
            if (++count > limits.maxEntries) throw ArchiveException(ArchiveProblem.TOO_BIG, "More than ${limits.maxEntries} entries")
            onEntry(count)
            if (e.encrypted) throw ArchiveException(ArchiveProblem.PROTECTED, "\"${e.name}\" is encrypted")
            if (e.kind != ArchiveEntry.Kind.FILE || !isSafeName(e.name)) continue
            if (e.size > 0) unpacked += e.size
            val file = e.name.replace('\\', '/').substringAfterLast('/')
            if (file.equals(COMIC_INFO, ignoreCase = true) && comicInfo == null && e.size <= limits.comicInfoMaxBytes) {
                comicInfo = readUpTo(cursor, limits.comicInfoMaxBytes)
            } else if (file.substringAfterLast('.', "").lowercase() in extensions) {
                pictures += ListedEntry(e.index, e.name, e.size)
                if (pictures.size > limits.maxPictures) throw ArchiveException(ArchiveProblem.TOO_BIG, "More than ${limits.maxPictures} pictures")
            }
        }
        return ArchiveListing(pictures, comicInfo, unpacked)
    }

    /**
     * Unpacks the entries numbered [wanted] into [outDir] (as [rawName]), front to back in one pass (a solid archive
     * can't jump to one entry). [archiveBytes] = the archive's size, for the bomb check; [freeBytes] tells the space
     * left; [onProgress] gets (pictures done, bytes written) after each picture and every MB.
     */
    fun extract(
        cursor: ArchiveCursor,
        wanted: Set<Int>,
        outDir: File,
        archiveBytes: Long,
        limits: Limits = Limits(),
        freeBytes: (File) -> Long = { it.usableSpace },
        onProgress: (Int, Long) -> Unit = { _, _ -> },
    ): ExtractResult {
        outDir.mkdirs()
        val cap = minOf(limits.maxTotalBytes, archiveBytes * limits.bombRatio + limits.bombSlackBytes)
        val written = mutableListOf<Int>()
        val skipped = mutableListOf<Int>()
        val buf = ByteArray(64 * 1024)
        var total = 0L
        var nextSpaceCheck = 0L
        var nextReport = 1L shl 20
        while (written.size + skipped.size < wanted.size) {
            val e = cursor.next() ?: break
            if (e.index !in wanted) continue
            if (e.encrypted) throw ArchiveException(ArchiveProblem.PROTECTED, "\"${e.name}\" is encrypted")
            val out = File(outDir, rawName(e.index))
            var size = 0L
            var tooBig = false
            out.outputStream().use { o ->
                while (true) {
                    val n = cursor.read(buf)
                    if (n < 0) break
                    if (n == 0) continue
                    size += n
                    total += n
                    if (total > cap) throw ArchiveException(ArchiveProblem.TOO_BIG, "Unpacks beyond $cap bytes")
                    if (size > limits.maxEntryBytes) { tooBig = true; break }
                    o.write(buf, 0, n)
                    if (total >= nextSpaceCheck) {
                        if (freeBytes(outDir) < limits.spareBytes) throw ArchiveException(ArchiveProblem.NO_SPACE, "Storage full")
                        nextSpaceCheck = total + limits.spaceCheckBytes
                    }
                    if (total >= nextReport) { onProgress(written.size, total); nextReport = total + (1L shl 20) }
                }
            }
            if (tooBig) { out.delete(); skipped += e.index } else written += e.index
            onProgress(written.size, total)
        }
        return ExtractResult(written, skipped)
    }

    private fun readUpTo(cursor: ArchiveCursor, max: Int): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (true) {
            val n = cursor.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > max) return null
        }
        return out.toByteArray()
    }
}
