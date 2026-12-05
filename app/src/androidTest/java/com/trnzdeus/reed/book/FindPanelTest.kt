package com.trnzdeus.reed.book

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.trnzdeus.reed.data.ReadingTheme
import com.trnzdeus.reed.epub.Block
import com.trnzdeus.reed.epub.Chapter
import com.trnzdeus.reed.epub.Sentence
import com.trnzdeus.reed.epub.SentenceId
import com.trnzdeus.reed.ui.theme.DarkSurface
import com.trnzdeus.reed.ui.theme.ReedTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * W9a: the Find panel with its folded-once index (BookFind.Index): typing finds the sentences, typing again finds the new
 * word, closing the panel and opening it again still finds. Made-up text.
 */
@RunWith(AndroidJUnit4::class)
class FindPanelTest {

    @get:Rule val compose = createComposeRule()

    private fun paragraph(chapter: Int, text: String): Block.Paragraph {
        val parts = text.split(". ").map { it.trimEnd('.') + "." }
        var at = 0
        val sentences = parts.mapIndexed { i, p -> Sentence(SentenceId(chapter, i), at, at + p.length).also { at += p.length + 1 } }
        return Block.Paragraph(parts.joinToString(" "), sentences, emptyList())
    }

    private val chapters = listOf(
        Chapter(1, "One", listOf(paragraph(1, "The café was closed. A storm came in from the sea. The CAFE opened again."))),
        Chapter(2, "Two", listOf(paragraph(2, "Nobody spoke. The storm passed by morning."))),
    )

    private val open = mutableStateOf(true)
    private val picked = mutableListOf<SentenceId>()

    private fun show() {
        compose.setContent {
            ReedTheme(ReadingTheme.NIGHT) {
                Column(Modifier.background(DarkSurface)) {
                    FindPanelContent(open.value, chapters, chapterNumber = { it.chapter }, onPick = { picked += it })
                }
            }
        }
        compose.waitForIdle()
    }

    private fun type(text: String) {
        compose.onNodeWithTag(FIND_FIELD_TAG).performTextClearance()
        compose.onNodeWithTag(FIND_FIELD_TAG).performTextInput(text)
        compose.mainClock.advanceTimeBy(400) // past the 250 ms pause after typing
        compose.waitForIdle()
    }

    @Test
    fun typingFindsTheSentencesAndANewWordFindsItsOwn() {
        show()
        type("cafe")
        compose.waitUntil(3_000) { compose.onAllNodesWithTag(FIND_RESULT_TAG).fetchSemanticsNodes().size == 2 }
        type("storm")
        compose.waitUntil(3_000) {
            compose.onAllNodesWithTag(FIND_RESULT_TAG).fetchSemanticsNodes().size == 2 &&
                compose.onAllNodesWithTag(FIND_RESULT_TAG).fetchSemanticsNodes().any { n -> n.config.toString().contains("morning") }
        }
        type("qqzz")
        compose.waitUntil(3_000) { compose.onAllNodesWithTag(FIND_RESULT_TAG).fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithText("NOTHING FOUND", substring = true, ignoreCase = true).assertExists()
    }

    @Test
    fun closingAndOpeningAgainStillFindsAndTappingOpensThePlace() {
        show()
        type("storm")
        compose.waitUntil(3_000) { compose.onAllNodesWithTag(FIND_RESULT_TAG).fetchSemanticsNodes().size == 2 }
        open.value = false // the index is dropped
        compose.waitForIdle()
        open.value = true
        compose.waitForIdle()
        type("nobody")
        compose.waitUntil(3_000) { compose.onAllNodesWithTag(FIND_RESULT_TAG).fetchSemanticsNodes().size == 1 }
        compose.onAllNodesWithTag(FIND_RESULT_TAG).assertCountEquals(1)
        compose.onNodeWithTag(FIND_RESULT_TAG).performClick()
        assertEquals(listOf(SentenceId(2, 0)), picked)
    }
}
