package com.trnzdeus.reed.data.comics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Step 49: telling CBR, CB7 and CBT apart by their bytes, and split or locked RARs by their first header. */
class ArchiveFormatTest {

    /** The tiny test archives (also used on the emulator); see their README. */
    private fun fixture(name: String): ByteArray = File("src/androidTest/assets/archives/$name").readBytes().copyOf(1024)

    @Test
    fun theBytesWinOverTheName() {
        assertEquals(ComicFormat.CBZ, ComicFormat.of("tiny-really-zip.cbr", fixture("tiny-really-zip.cbr")))
        assertEquals(ComicFormat.CBR, ComicFormat.of("tiny-really-rar.cbz", fixture("tiny-really-rar.cbz")))
        assertEquals(ComicFormat.CB7, ComicFormat.of("x.cbt", fixture("tiny-solid.cb7")))
        assertEquals(ComicFormat.CBT, ComicFormat.of("x.cbr", fixture("tiny.cbt")))
        assertEquals(ComicFormat.CBR, ComicFormat.of("x", fixture("rar4-rar.rar")))
        // unknown bytes: the name decides who tries (libarchive then says it isn't an archive: ArchiveImportTest)
        assertEquals(ComicFormat.CBR, ComicFormat.of("x.cbr", "not an archive".toByteArray()))
        assertEquals(ComicFormat.UNKNOWN, ComicFormat.of("x.txt", "not an archive".toByteArray()))
        assertTrue(ComicFormat.ARCHIVES.all { it.supported })
        assertTrue(ComicFormat.PDF.supported) // Step 50
    }

    @Test
    fun rarFourAndFiveAreToldApart() {
        assertEquals(RarHead.Kind.RAR4, RarHead.kind(fixture("rar4-rar.rar")))
        assertEquals(RarHead.Kind.RAR5, RarHead.kind(fixture("tiny-rar5.cbr")))
        assertEquals(RarHead.Kind.NOT_RAR, RarHead.kind(fixture("tiny-solid.cb7")))
    }

    @Test
    fun splitComicsAreFoundByNameAndByHeader() {
        for (name in listOf("x.part1.rar", "x.part02.cbr", "x.r00", "x.R01", "x.7z.001", "x.cbr.002", "x.cbz.001")) assertTrue(name, ComicFormat.isSplitName(name))
        for (name in listOf("x.cbr", "Part 1.cbr", "x.rar", "party.cbr", "x.001.jpg")) assertFalse(name, ComicFormat.isSplitName(name))
        assertTrue(RarHead.isVolume(fixture("rar4-rar_multivolume_single_file.part1.rar")))
        assertTrue(RarHead.isVolume(fixture("tiny-split.part1.rar")))
        assertTrue(RarHead.isVolume(fixture("tiny-split.part2.rar")))
        assertFalse(RarHead.isVolume(fixture("rar4-rar.rar")))
        assertFalse(RarHead.isVolume(fixture("tiny-rar5.cbr")))
        assertFalse(RarHead.isVolume(fixture("tiny-rar5-solid.cbr")))
    }

    @Test
    fun aLockedFileListIsFoundByHeader() {
        assertTrue(RarHead.isLocked(fixture("rar4-rar_encryption_header.rar")))
        assertTrue(RarHead.isLocked(fixture("tiny-rar5-locked-headers.cbr")))
        // locked contents but an open file list: libarchive tells (the entries are marked encrypted)
        assertFalse(RarHead.isLocked(fixture("rar4-rar_encryption_data.rar")))
        assertFalse(RarHead.isLocked(fixture("tiny-rar5-locked.cbr")))
        assertFalse(RarHead.isLocked(fixture("tiny-rar5.cbr")))
        assertFalse(RarHead.isLocked(ByteArray(3)))
    }
}
