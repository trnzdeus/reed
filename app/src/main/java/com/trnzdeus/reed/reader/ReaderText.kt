package com.trnzdeus.reed.reader

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trnzdeus.reed.R
import com.trnzdeus.reed.epub.Block
import com.trnzdeus.reed.epub.Sentence
import com.trnzdeus.reed.epub.StyleSpan
import com.trnzdeus.reed.epub.TextStyle as BookTextStyle

/** Reed's reading style: a serif font, comfortably large, with generous line spacing. */
private val ParagraphStyle = TextStyle(fontFamily = FontFamily.Serif, fontSize = 18.sp, lineHeight = 28.sp)

@Composable
fun BlockText(block: Block, showSentences: Boolean, chapterStart: Boolean) {
    // A chapter that starts with plain text (no heading) still gets some room above it
    val top = if (chapterStart) 40.dp else 0.dp
    when (block) {
        is Block.Heading -> HeadingText(block, showSentences, Modifier.padding(top = if (chapterStart) 48.dp else 24.dp))
        is Block.Paragraph -> {
            val colors = sentenceColors()
            val text = remember(block, showSentences, colors) { styled(block.text, block.styles, block.sentences, showSentences, colors) }
            Text(
                text = text,
                style = ParagraphStyle,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.fillMaxWidth().padding(top = top, bottom = 14.dp),
            )
        }
        Block.SceneBreak -> Text(
            text = stringResource(R.string.reader_scene_break),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(vertical = 18.dp),
        )
    }
}

@Composable
private fun HeadingText(block: Block.Heading, showSentences: Boolean, modifier: Modifier) {
    val colors = sentenceColors()
    val text = remember(block, showSentences, colors) { styled(block.text, block.styles, block.sentences, showSentences, colors) }
    Text(
        text = text,
        style = headingStyle(block.level),
        color = MaterialTheme.colorScheme.onBackground,
        textAlign = TextAlign.Center,
        modifier = modifier.fillMaxWidth().padding(bottom = 18.dp),
    )
}

/** A chapter name from the table of contents (for chapters that have no heading of their own). */
@Composable
fun ChapterTitleText(title: String, topSpace: Boolean) {
    Text(
        text = title,
        style = headingStyle(1),
        color = MaterialTheme.colorScheme.onBackground,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(top = if (topSpace) 48.dp else 24.dp, bottom = 18.dp),
    )
}

@Composable
private fun headingStyle(level: Int): TextStyle {
    val base = if (level <= 2) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge
    return base.copy(fontFamily = FontFamily.Serif)
}

/** Two alternating background tints (plus the label colour) for the test-only "show sentences" view. */
private data class SentenceColors(val first: Color, val second: Color, val label: Color)

@Composable
private fun sentenceColors() = SentenceColors(
    first = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
    second = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.18f),
    label = MaterialTheme.colorScheme.primary,
)

/**
 * Builds the paragraph's text with its italics/bold. With [showSentences], each sentence also gets an alternating
 * background and its ID in front, like "[3:17]".
 */
private fun styled(
    text: String,
    styles: List<StyleSpan>,
    sentences: List<Sentence>,
    showSentences: Boolean,
    colors: SentenceColors,
): AnnotatedString = buildAnnotatedString {
    if (!showSentences) {
        append(text)
        styles.forEach { addStyle(it.toSpanStyle(), it.start, it.end) }
        return@buildAnnotatedString
    }
    // A label like "[3:17] " goes in front of each sentence, so every original position moves right by the
    // total length of the labels in front of it. shift[i] = how far original position i moves.
    val shift = IntArray(text.length + 1)
    var added = 0
    var position = 0 // next original position whose shift isn't known yet
    var previousEnd = 0
    sentences.forEachIndexed { n, sentence ->
        while (position < sentence.start) shift[position++] = added // the gap before this sentence: old shift
        append(text.substring(previousEnd, sentence.start))
        val label = "[${sentence.id}] "
        addStyle(SpanStyle(color = colors.label, fontSize = 11.sp, fontWeight = FontWeight.Bold), length, length + label.length)
        append(label)
        added += label.length
        val sentenceStart = length
        append(text.substring(sentence.start, sentence.end))
        addStyle(SpanStyle(background = if (n % 2 == 0) colors.first else colors.second), sentenceStart, length)
        previousEnd = sentence.end
    }
    while (position <= text.length) shift[position++] = added
    append(text.substring(previousEnd))
    styles.forEach { s ->
        // A span's end belongs with the character just before it
        addStyle(s.toSpanStyle(), s.start + shift[s.start], s.end + shift[maxOf(s.end - 1, 0)])
    }
}

private fun StyleSpan.toSpanStyle() = when (style) {
    BookTextStyle.ITALIC -> SpanStyle(fontStyle = FontStyle.Italic)
    BookTextStyle.BOLD -> SpanStyle(fontWeight = FontWeight.Bold)
}
