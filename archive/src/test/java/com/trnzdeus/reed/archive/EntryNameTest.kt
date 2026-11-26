package com.trnzdeus.reed.archive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fix step after the comics timing session: entry names tidied before any check, the same for every archiver. */
class EntryNameTest {

    @Test
    fun oddWaysOfWritingTheSameNameAreTheSame() {
        for (odd in listOf("./Part 1/page1.png", ".\\Part 1\\page1.png", "Part 1//page1.png", "././Part 1/./page1.png", "Part 1\\page1.png", "/./Part 1/page1.png"))
            assertEquals(odd, "Part 1/page1.png", EntryName.clean(odd))
        assertEquals("ComicInfo.xml", EntryName.fileName("./ComicInfo.xml"))
        assertEquals("ComicInfo.xml", EntryName.fileName("x\\ComicInfo.xml"))
    }

    @Test
    fun hiddenMeansANameStartingWithADotButNotTheDotItself() {
        listOf("./page1.png", "./a/p1.png", ".\\a\\p1.png", "a..b.png", "a/./b.png").forEach { assertFalse(it, EntryName.isHidden(it)) }
        listOf(".hidden.png", "./.hidden.png", "a/.git/p1.png", ".\\._p1.png", "./__MACOSX/._p1.png").forEach { assertTrue(it, EntryName.isHidden(it)) }
    }

    @Test
    fun aComicInfoWithADotSlashNameIsFound() {
        val pics = setOf("png")
        val listing = ArchiveWalk.list(
            object : ArchiveCursor {
                val entries = listOf("./", "./ComicInfo.xml", "./a/p1.png")
                var i = -1
                var done = false
                override fun next(): ArchiveEntry? {
                    i++; done = false
                    val n = entries.getOrNull(i) ?: return null
                    return ArchiveEntry(i, n, 3, if (n.endsWith("/")) ArchiveEntry.Kind.FOLDER else ArchiveEntry.Kind.FILE, false)
                }
                override fun read(buf: ByteArray): Int { if (done) return -1; done = true; "<x>".toByteArray().copyInto(buf); return 3 }
                override fun close() {}
            },
            pics,
        )
        assertEquals("<x>", listing.comicInfo?.toString(Charsets.UTF_8))
        assertEquals(listOf("./a/p1.png"), listing.pictures.map { it.name })
    }
}
