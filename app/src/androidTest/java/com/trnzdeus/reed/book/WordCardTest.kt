package com.trnzdeus.reed.book

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.trnzdeus.reed.data.ReadingTheme
import com.trnzdeus.reed.epub.SentenceId
import com.trnzdeus.reed.ui.theme.DarkSurface
import com.trnzdeus.reed.ui.theme.ReedTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The word card (Step 34), with made-up words and mentions. */
@RunWith(AndroidJUnit4::class)
class WordCardTest {

    @get:Rule val compose = createComposeRule()

    private var narrated = 0
    private val opened = mutableListOf<SentenceId>()
    private val mentions = listOf(
        MentionLine(SentenceId(9, 2), "Ch 02", 13, 6) { "The ship was warped by the storm." },
        MentionLine(SentenceId(12, 7), "Ch 05", 5, 5) { "Wood warps in the rain." },
    )

    private fun show(card: WordCardView) {
        compose.setContent {
            ReedTheme(ReadingTheme.NIGHT) {
                Column(Modifier.background(DarkSurface)) { WordCardContent(card, onNarrator = { narrated++ }, onMention = { opened += it.sentence }) }
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun aKnownWordShowsItsBaseFormSoundsSensesAndMentions() {
        show(WordCardView("warp", "warped", true, "WAWRP", listOf("noun" to "a twist", "verb" to "bend out of shape"), mentions, NarratorChip.READY))
        compose.onNodeWithText("warp").assertExists()
        compose.onNodeWithText("FROM “WARPED”").assertExists()
        compose.onNodeWithText("WAWRP").assertExists()
        compose.onNodeWithText("NOUN").assertExists()
        compose.onNodeWithText("bend out of shape").assertExists()
        compose.onNodeWithText("IN THIS BOOK · 2").assertExists()
        compose.onAllNodesWithText("FIRST MENTION").assertCountEquals(1) // only the first
        compose.onNodeWithText("DEFINITIONS: OPEN ENGLISH WORDNET (CC BY 4.0) · PRONUNCIATIONS: CMU PRONOUNCING DICTIONARY").assertExists()
        compose.onNodeWithTag(NARRATOR_CHIP_TAG).assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(1, narrated)
        compose.onAllNodesWithTag(MENTION_TAG)[1].assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(listOf(SentenceId(12, 7)), opened)
    }

    @Test
    fun anInventedWordSaysSoWithoutSoundsButKeepsMentionsAndTheNarrator() {
        show(WordCardView("spren", null, false, null, emptyList(), mentions.take(1), NarratorChip.READY))
        compose.onNodeWithText("Not in the dictionary… It may be a name or a word made up for this book.").assertExists()
        compose.onAllNodesWithTag(PRONUNCIATION_TAG).assertCountEquals(0)
        compose.onNodeWithText("IN THIS BOOK · 1").assertExists()
        compose.onNodeWithTag(NARRATOR_CHIP_TAG).assertExists()
    }

    @Test
    fun aChapterNotPreparedYetSaysPreparingAndCantBeTapped() {
        show(WordCardView("ship", null, true, "SHIP", listOf("noun" to "a vessel"), null, NarratorChip.PREPARING))
        compose.onNodeWithText("Preparing…").assertExists()
        compose.onNodeWithTag(NARRATOR_CHIP_TAG).assertIsNotEnabled()
        compose.onNodeWithText("IN THIS BOOK · …").assertExists() // the mentions are still on their way
    }
}
