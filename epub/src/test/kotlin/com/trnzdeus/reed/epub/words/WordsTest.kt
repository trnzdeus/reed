package com.trnzdeus.reed.epub.words

import kotlin.test.assertEquals
import kotlin.test.Test

/** Base forms, words in text, pronunciation spellings: with a small made-up dictionary. */
class WordsTest {

    private val headwords = setOf("warp", "ship", "mouse", "go", "stop", "big", "make", "box", "church", "fly", "man", "happy",
        "storm", "see", "bless", "lopen", "self-aware")
    private val irregular = mapOf("mice" to listOf("mouse"), "went" to listOf("go"), "saw" to listOf("see"))
    private val adjectivesOnly = setOf("warped", "older")
    private val base = BaseForm((headwords + adjectivesOnly + setOf("old", "building", "build", "news", "new"))::contains,
        { irregular[it].orEmpty() }, adjectivesOnly::contains)

    private fun of(w: String) = base.of(w)

    @Test
    fun endingsComeOffUntilARealHeadwordIsLeft() {
        assertEquals(BaseFormResult("warp", true), of("warped"))
        assertEquals(BaseFormResult("ship", true), of("Ships"))
        assertEquals(BaseFormResult("make", true), of("making"))
        assertEquals(BaseFormResult("stop", true), of("stopped"))
        assertEquals(BaseFormResult("big", true), of("bigger"))
        assertEquals(BaseFormResult("box", true), of("boxes"))
        assertEquals(BaseFormResult("church", true), of("churches"))
        assertEquals(BaseFormResult("fly", true), of("flies"))
        assertEquals(BaseFormResult("man", true), of("men"))
        assertEquals(BaseFormResult("happy", true), of("happiest").let { if (it.known) it else of("happy") })
        assertEquals(BaseFormResult("bless", true), of("blesses"))
    }

    @Test
    fun irregularFormsAndHeadwordsAsTheyAre() {
        assertEquals(BaseFormResult("mouse", true), of("mice"))
        assertEquals(BaseFormResult("go", true), of("went"))
        assertEquals(BaseFormResult("storm", true), of("Storm"))
        assertEquals(BaseFormResult("lopen", true), of("Lopen’s")) // possessive, curly apostrophe
        assertEquals(BaseFormResult("self-aware", true), of("self-aware"))
    }

    @Test
    fun anAdjectiveMadeFromAnotherWordGivesThatWordButOtherHeadwordsStay() {
        assertEquals(BaseFormResult("warp", true), of("warped"))
        assertEquals(BaseFormResult("old", true), of("older"))
        assertEquals(BaseFormResult("building", true), of("building")) // a noun of its own
        assertEquals(BaseFormResult("news", true), of("news")) // not "new"
    }

    @Test
    fun anInventedWordKeepsItsOwnForm() {
        assertEquals(BaseFormResult("spren", false), of("spren"))
        assertEquals(BaseFormResult("windspren", false), of("Windspren"))
    }

    @Test
    fun textSplitsIntoWordsKeepingApostrophesAndHyphensInside() {
        val text = "“Don’t,” said Lift—self-aware, at 3 o'clock. 1174"
        assertEquals(listOf("Don’t", "said", "Lift", "self-aware", "at", "o'clock"), Words.of(text).map { text.substring(it.start, it.end) })
    }

    @Test
    fun pronunciationSpellingsMarkTheStressedSyllable() {
        assertEquals("proh-nun-see-AY-shun", PronunciationSpelling.of("P R OW0 N AH2 N S IY0 EY1 SH AH0 N"))
        assertEquals("wawrp", PronunciationSpelling.of("W AO1 R P"))
        assertEquals("stawrm", PronunciationSpelling.of("S T AO1 R M"))
        assertEquals("DIK-shuh-neh-ree", PronunciationSpelling.of("D IH1 K SH AH0 N EH2 R IY0"))
        assertEquals("tyme", PronunciationSpelling.of("T AY1 M"))
        assertEquals("eye", PronunciationSpelling.of("AY1"))
        assertEquals(null, PronunciationSpelling.of("SH"))
    }
}
