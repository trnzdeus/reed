package com.trnzdeus.reed.epub

import kotlin.test.Test
import kotlin.test.assertEquals

/** All example text is made up. */
class SentenceSplitterTest {

    private fun sentences(text: String): List<String> =
        SentenceSplitter.split(text).map { text.substring(it.start, it.end) }

    @Test
    fun `plain sentences`() {
        assertEquals(
            listOf("The kettle sang.", "Nobody came.", "Was it late?", "It was!"),
            sentences("The kettle sang. Nobody came. Was it late? It was!"),
        )
    }

    @Test
    fun `a dialogue tag stays with its quote`() {
        assertEquals(listOf("“Stop!” she said."), sentences("“Stop!” she said."))
        assertEquals(listOf("“Is it far?” asked the boy."), sentences("“Is it far?” asked the boy."))
        assertEquals(listOf("He shouted \"Wait!\" and ran."), sentences("He shouted \"Wait!\" and ran."))
    }

    @Test
    fun `a quote followed by a new sentence splits`() {
        assertEquals(listOf("“Run.”", "He ran."), sentences("“Run.” He ran."))
        assertEquals(
            listOf("“Hello,” she said.", "“How are you?”"),
            sentences("“Hello,” she said. “How are you?”"),
        )
        assertEquals(listOf("‘No.’", "Mara turned away."), sentences("‘No.’ Mara turned away."))
    }

    @Test
    fun `abbreviations and initials do not end sentences`() {
        assertEquals(listOf("Mr. Pell met Dr. Ivo on St. Agnes Road."), sentences("Mr. Pell met Dr. Ivo on St. Agnes Road."))
        assertEquals(listOf("Mrs. Hale and Ms. Ruiz agreed."), sentences("Mrs. Hale and Ms. Ruiz agreed."))
        assertEquals(listOf("J. R. Fenwick wrote it.", "Then he slept."), sentences("J. R. Fenwick wrote it. Then he slept."))
        assertEquals(listOf("Bring tools, e.g. a hammer."), sentences("Bring tools, e.g. a hammer."))
        assertEquals(listOf("See No. 5 on the list."), sentences("See No. 5 on the list."))
    }

    @Test
    fun `No as an answer still ends a sentence`() {
        assertEquals(listOf("“No.”", "She left."), sentences("“No.” She left."))
        assertEquals(listOf("The answer was no.", "She left."), sentences("The answer was no. She left."))
    }

    @Test
    fun `I at the end of a sentence still splits`() {
        assertEquals(listOf("So did I.", "We laughed."), sentences("So did I. We laughed."))
    }

    @Test
    fun `numbers and web addresses do not split`() {
        assertEquals(listOf("It cost 3.5 marks at www.example.com today."), sentences("It cost 3.5 marks at www.example.com today."))
    }

    @Test
    fun `ellipses split only before a new sentence`() {
        assertEquals(listOf("Wait... no, not yet."), sentences("Wait... no, not yet."))
        assertEquals(listOf("Wait...", "Then it came."), sentences("Wait... Then it came."))
        assertEquals(listOf("And then…", "Silence."), sentences("And then… Silence."))
    }

    @Test
    fun `mixed end marks`() {
        assertEquals(listOf("You did what?!", "Unbelievable."), sentences("You did what?! Unbelievable."))
    }

    @Test
    fun `brackets and sentences starting with a number`() {
        assertEquals(listOf("(It rained.)", "We stayed in."), sentences("(It rained.) We stayed in."))
        assertEquals(listOf("They left at dawn.", "12 riders followed."), sentences("They left at dawn. 12 riders followed."))
    }

    @Test
    fun `an interrupted line followed by a new quote splits`() {
        assertEquals(listOf("“I was going to—”", "“Stop!”"), sentences("“I was going to—” “Stop!”"))
    }

    @Test
    fun `short paragraphs`() {
        assertEquals(listOf("Chapter One"), sentences("Chapter One"))
        assertEquals(listOf("Yes."), sentences("Yes."))
        assertEquals(emptyList(), sentences("   "))
    }

    @Test
    fun `joining the sentences gives back the paragraph`() {
        val paragraph = "“Hello,” she said. Mr. Pell nodded… Then he spoke. “Run!” They ran. It was 3.5 miles?! Yes."
        assertEquals(paragraph, sentences(paragraph).joinToString(" "))
    }
}
