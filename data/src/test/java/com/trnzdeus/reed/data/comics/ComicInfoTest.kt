package com.trnzdeus.reed.data.comics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Step 48b: what Reed takes from a ComicInfo.xml, and that an odd or broken one never stops an import. */
class ComicInfoTest {

    private fun parse(xml: String) = ComicInfo.parse(xml.toByteArray())

    @Test
    fun aFullComicInfoGivesTitleWriterDirectionCoverAndPageNames() {
        val info = parse(
            """<?xml version="1.0" encoding="utf-8"?>
            <ComicInfo xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance">
              <Title>The Paper Lantern</Title>
              <Series>Reed Test Manga</Series>
              <Number>3</Number>
              <Writer>R. Tester</Writer>
              <Manga>YesAndRightToLeft</Manga>
              <Pages>
                <Page Image="0" ImageWidth="1200" />
                <Page Image="2" Type="FrontCover" />
                <Page Image="4" Bookmark="Chapter 2" />
                <Page Image="10" Bookmark="  The   duel " />
              </Pages>
            </ComicInfo>""",
        )!!
        assertEquals("Reed Test Manga #3: The Paper Lantern", info.displayTitle)
        assertEquals("R. Tester", info.writer)
        assertTrue(info.rightToLeft)
        assertEquals(2, info.frontCover)
        assertEquals(mapOf(4 to "Chapter 2", 10 to "The duel"), info.bookmarks)
    }

    @Test
    fun theTitleIsBuiltFromWhateverIsThere() {
        assertEquals("Harbour #12", parse("<ComicInfo><Series>Harbour</Series><Number>12</Number></ComicInfo>")!!.displayTitle)
        assertEquals("Harbour #3.5", parse("<ComicInfo><Series>Harbour</Series><Number>3.5</Number></ComicInfo>")!!.displayTitle)
        assertEquals("Harbour #1", parse("<ComicInfo><Series>Harbour</Series><Number>#1</Number></ComicInfo>")!!.displayTitle)
        assertEquals("Harbour: Lights", parse("<ComicInfo><Series>Harbour</Series><Title>Lights</Title></ComicInfo>")!!.displayTitle)
        assertEquals("Harbour", parse("<ComicInfo><Series>Harbour</Series></ComicInfo>")!!.displayTitle)
        assertEquals("Lights", parse("<ComicInfo><Title>Lights</Title></ComicInfo>")!!.displayTitle)
        // nothing to name it by: the file name is used
        assertNull(parse("<ComicInfo><Writer>Someone</Writer></ComicInfo>")!!.displayTitle)
        assertNull(parse("<ComicInfo><Title>   </Title></ComicInfo>")!!.displayTitle)
    }

    @Test
    fun missingOrOddFieldsAreJustLeftOut() {
        val info = parse(
            """<ComicInfo><Manga>Yes</Manga><Pages>
                 <Page Image="-1" Type="FrontCover"/><Page Image="abc" Bookmark="x"/><Page Image="999999" Bookmark="far"/>
                 <Page Image="1" Type="Story FrontCover"/><Page Bookmark="no image"/>
               </Pages></ComicInfo>""",
        )!!
        assertFalse(info.rightToLeft) // "Yes" = manga read left to right
        assertEquals(1, info.frontCover) // the first sensible FrontCover
        assertTrue(info.bookmarks.isEmpty())
        assertNull(info.writer)
        val empty = parse("<ComicInfo/>")!!
        assertNull(empty.frontCover)
        assertFalse(empty.rightToLeft)
    }

    @Test
    fun brokenOrForeignFilesGiveNothingAndNeverThrow() {
        assertNull(parse("<ComicInfo><Title>The Paper Lan"))
        assertNull(parse("not xml at all"))
        assertNull(parse(""))
        assertNull(parse("<rss><Title>A feed</Title></rss>"))
        assertNull(ComicInfo.parse(ByteArray(ComicInfo.MAX_BYTES + 1) { 'a'.code.toByte() }))
        assertNull(ComicInfo.parse(byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0x00, 0x3C, 0x00)))
    }

    @Test
    fun aFileThatTriesToReadOtherFilesIsRefused() {
        val secret = kotlin.io.path.createTempFile("secret", ".txt").toFile().apply { writeText("TOP SECRET") }
        try {
            val info = parse(
                """<?xml version="1.0"?>
                <!DOCTYPE ComicInfo [<!ENTITY xxe SYSTEM "file://${secret.path}">]>
                <ComicInfo><Title>&xxe;</Title></ComicInfo>""",
            )
            // refused outright (no DTDs), and certainly never the secret
            assertTrue(info == null || info.title?.contains("SECRET") != true)
            assertNull(info)
            // the "billion laughs" (entities that multiply): refused too
            val laughs = """<?xml version="1.0"?><!DOCTYPE l [<!ENTITY a "aaaaaaaaaa"><!ENTITY b "&a;&a;&a;&a;&a;&a;&a;&a;&a;&a;">
                <!ENTITY c "&b;&b;&b;&b;&b;&b;&b;&b;&b;&b;">]><ComicInfo><Title>&c;</Title></ComicInfo>"""
            assertNull(parse(laughs))
        } finally {
            secret.delete()
        }
    }
}
