package com.trnzdeus.reed.archive

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Step 49: the archive rules on a fake archive (no libarchive): names, links, encryption, limits, the bomb check. */
class ArchiveWalkTest {
    @get:Rule val tmp = TemporaryFolder()

    private class FakeEntry(val name: String, val data: ByteArray, val kind: ArchiveEntry.Kind = ArchiveEntry.Kind.FILE, val encrypted: Boolean = false, val size: Long = data.size.toLong())

    /** Hands out [entries] in order; each read gives at most [chunk] bytes. */
    private class FakeCursor(private val entries: List<FakeEntry>, private val chunk: Int = 1000) : ArchiveCursor {
        private var i = -1
        private var pos = 0
        var closed = false
        override fun next(): ArchiveEntry? {
            i++
            pos = 0
            val e = entries.getOrNull(i) ?: return null
            return ArchiveEntry(i, e.name, e.size, e.kind, e.encrypted)
        }

        override fun read(buf: ByteArray): Int {
            val d = entries[i].data
            if (pos >= d.size) return -1
            val n = minOf(chunk, buf.size, d.size - pos)
            System.arraycopy(d, pos, buf, 0, n)
            pos += n
            return n
        }

        override fun close() { closed = true }
    }

    private val pics = setOf("jpg", "png")

    @Test
    fun listsPicturesAndComicInfoAndLeavesOutTheRest() {
        val info = "<ComicInfo/>".toByteArray()
        val listing = ArchiveWalk.list(
            FakeCursor(listOf(
                FakeEntry("Comic", ByteArray(0), ArchiveEntry.Kind.FOLDER),
                FakeEntry("Comic/p1.jpg", ByteArray(10)),
                FakeEntry("Comic/notes.txt", ByteArray(5)),
                FakeEntry("Comic/ComicInfo.XML", info),
                FakeEntry("Comic/p2.PNG", ByteArray(20)),
                FakeEntry("Comic/link.jpg", ByteArray(0), ArchiveEntry.Kind.OTHER),
            )),
            pics,
        )
        assertEquals(listOf("Comic/p1.jpg", "Comic/p2.PNG"), listing.pictures.map { it.name })
        assertEquals(listOf(1, 4), listing.pictures.map { it.index })
        assertArrayEquals(info, listing.comicInfo)
        assertEquals(10L + 5 + info.size + 20, listing.unpackedBytes)
    }

    @Test
    fun namesThatTryToEscapeAreLeftOut() {
        for (bad in listOf("../x.jpg", "a/../../x.jpg", "/etc/x.jpg", "\\x.jpg", "C:x.jpg", "C:\\x.jpg", "a\u0000.jpg", "")) {
            assertFalse(bad, ArchiveWalk.isSafeName(bad))
        }
        for (good in listOf("x.jpg", "a/b/x.jpg", "a..b.jpg", "..x.jpg", "a\\b.jpg")) assertTrue(good, ArchiveWalk.isSafeName(good))
        val listing = ArchiveWalk.list(
            FakeCursor(listOf(FakeEntry("../escape.jpg", ByteArray(3)), FakeEntry("/abs.jpg", ByteArray(3)), FakeEntry("ok.jpg", ByteArray(3)))),
            pics,
        )
        assertEquals(listOf("ok.jpg"), listing.pictures.map { it.name })
    }

    @Test
    fun anEncryptedEntryMeansProtected() {
        expect(ArchiveProblem.PROTECTED) {
            ArchiveWalk.list(FakeCursor(listOf(FakeEntry("p1.jpg", ByteArray(3)), FakeEntry("p2.jpg", ByteArray(3), encrypted = true))), pics)
        }
    }

    @Test
    fun tooManyPicturesIsTooBig() {
        val many = (1..11).map { FakeEntry("p$it.jpg", ByteArray(1)) }
        expect(ArchiveProblem.TOO_BIG) { ArchiveWalk.list(FakeCursor(many), pics, ArchiveWalk.Limits(maxPictures = 10)) }
    }

    @Test
    fun extractWritesOnlyTheWantedEntriesByNumber() {
        val out = tmp.newFolder("raw")
        val a = ByteArray(2500) { 1 }
        val b = ByteArray(10) { 2 }
        val result = ArchiveWalk.extract(
            FakeCursor(listOf(FakeEntry("x/p1.jpg", a), FakeEntry("notes.txt", ByteArray(4)), FakeEntry("../p2.jpg", b))),
            setOf(0, 2), out, archiveBytes = 3000,
        )
        assertEquals(listOf(0, 2), result.written)
        assertEquals(setOf("00000.part", "00002.part"), out.list()!!.toSet()) // never the names inside the archive
        assertArrayEquals(a, out.resolve("00000.part").readBytes())
        assertArrayEquals(b, out.resolve("00002.part").readBytes())
        assertFalse(tmp.root.resolve("p2.jpg").exists())
    }

    @Test
    fun aPictureOverTheLimitIsLeftOut() {
        val out = tmp.newFolder("raw")
        val result = ArchiveWalk.extract(
            FakeCursor(listOf(FakeEntry("big.jpg", ByteArray(5000)), FakeEntry("small.jpg", ByteArray(100)))),
            setOf(0, 1), out, archiveBytes = 1_000_000, ArchiveWalk.Limits(maxEntryBytes = 4000),
        )
        assertEquals(listOf(1), result.written)
        assertEquals(listOf(0), result.skipped)
        assertFalse(out.resolve("00000.part").exists())
    }

    @Test
    fun unpackingFarBeyondThePackedSizeStops() {
        // 20 × 1,000 bytes + 10,000 slack = 30,000: a 50,000-byte entry from a 1,000-byte archive is a bomb
        val out = tmp.newFolder("raw")
        expect(ArchiveProblem.TOO_BIG) {
            ArchiveWalk.extract(
                FakeCursor(listOf(FakeEntry("bomb.jpg", ByteArray(50_000)))),
                setOf(0), out, archiveBytes = 1000, ArchiveWalk.Limits(bombSlackBytes = 10_000),
            )
        }
    }

    @Test
    fun theTotalLimitStopsToo() {
        val out = tmp.newFolder("raw")
        expect(ArchiveProblem.TOO_BIG) {
            ArchiveWalk.extract(
                FakeCursor(listOf(FakeEntry("a.jpg", ByteArray(3000)), FakeEntry("b.jpg", ByteArray(3000)))),
                setOf(0, 1), out, archiveBytes = 1_000_000, ArchiveWalk.Limits(maxTotalBytes = 5000),
            )
        }
    }

    @Test
    fun runningOutOfSpaceStops() {
        val out = tmp.newFolder("raw")
        expect(ArchiveProblem.NO_SPACE) {
            ArchiveWalk.extract(FakeCursor(listOf(FakeEntry("a.jpg", ByteArray(3000)))), setOf(0), out, 1_000_000, freeBytes = { 10L })
        }
    }

    @Test
    fun progressIsReportedPerPicture() {
        val out = tmp.newFolder("raw")
        val seen = mutableListOf<Int>()
        ArchiveWalk.extract(
            FakeCursor(listOf(FakeEntry("a.jpg", ByteArray(10)), FakeEntry("b.jpg", ByteArray(10)), FakeEntry("c.jpg", ByteArray(10)))),
            setOf(0, 1, 2), out, 1000, onProgress = { done, _ -> seen += done },
        )
        assertEquals(listOf(1, 2, 3), seen)
    }

    @Test
    fun aComicInfoThatIsTooBigIsIgnored() {
        val listing = ArchiveWalk.list(
            FakeCursor(listOf(FakeEntry("ComicInfo.xml", ByteArray(2000)))), pics, ArchiveWalk.Limits(comicInfoMaxBytes = 1000),
        )
        assertNull(listing.comicInfo)
    }

    private fun expect(problem: ArchiveProblem, block: () -> Unit) {
        try {
            block()
            fail("expected $problem")
        } catch (e: ArchiveException) {
            assertEquals(problem, e.problem)
        }
    }
}

/** libarchive's error texts → what the user is told. */
class NativeErrorTextTest {
    @Test
    fun errorTextsBecomeProblems() {
        assertEquals(ArchiveProblem.PROTECTED, NativeCursor.problemOf("Encrypted file is unsupported", opening = false))
        assertEquals(ArchiveProblem.PROTECTED, NativeCursor.problemOf("Passphrase required for this entry", opening = false))
        assertEquals(ArchiveProblem.PROTECTED, NativeCursor.problemOf("The archive header is encrypted, but currently not supported", opening = false))
        assertEquals(ArchiveProblem.SPLIT, NativeCursor.problemOf("RAR solid archive multivolume not supported", opening = false))
        assertEquals(ArchiveProblem.NOT_AN_ARCHIVE, NativeCursor.problemOf("Unrecognized archive format", opening = true))
        assertEquals(ArchiveProblem.DAMAGED, NativeCursor.problemOf("Truncated RAR file data", opening = false))
    }
}
