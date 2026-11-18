package com.trnzdeus.reed.data.importing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TitleMatchTest {

    @Test
    fun titlesSharingAMeaningfulWordAreTheSameBook() {
        assertFalse(TitleMatch.clearlyDifferent("Jekyll Ebook-only Test", "The Strange Case of Dr. Jekyll and Mr. Hyde"))
        assertFalse(TitleMatch.clearlyDifferent("The Call of the Wild", "Call of the Wild (Unabridged)"))
        assertFalse(TitleMatch.clearlyDifferent("Dawnshard", "DAWNSHARD: Stormlight Archive 3.5"))
    }

    @Test
    fun caseAccentsAndPunctuationAreIgnored() {
        assertFalse(TitleMatch.clearlyDifferent("Les Misérables", "les miserables"))
        assertFalse(TitleMatch.clearlyDifferent("Marley’s Ghost!", "marley's ghost"))
    }

    @Test
    fun titlesWithNoWordInCommonAreClearlyDifferent() {
        assertTrue(TitleMatch.clearlyDifferent("Jekyll Ebook-only Test", "Unrelated Mismatch Copy"))
        assertTrue(TitleMatch.clearlyDifferent("The Call of the Wild", "A Christmas Carol"))
    }

    @Test
    fun onlyTheArticlesOrUnabridgedInCommonIsStillDifferent() {
        assertTrue(TitleMatch.clearlyDifferent("The Hobbit (Unabridged)", "The Road, unabridged"))
        assertEquals(setOf("hobbit"), TitleMatch.words("The Hobbit (Unabridged)"))
    }

    @Test
    fun singleLettersDontCountButNumbersDo() {
        assertTrue(TitleMatch.clearlyDifferent("A B C", "X Y Z").not()) // no meaningful word on either side: can't tell
        assertFalse(TitleMatch.clearlyDifferent("1984", "Nineteen Eighty-Four 1984"))
    }

    @Test
    fun anEmptyOrWordlessTitleIsNeverAMismatch() {
        assertFalse(TitleMatch.clearlyDifferent("", "Moby Dick"))
        assertFalse(TitleMatch.clearlyDifferent("The", "Moby Dick"))
    }
}
