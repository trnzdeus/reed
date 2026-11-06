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
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trnzdeus.reed.R
import com.trnzdeus.reed.epub.Block
import com.trnzdeus.reed.epub.Sentence
import com.trnzdeus.reed.epub.StyleSpan
import com.trnzdeus.reed.epub.TextStyle as BookTextStyle

/** Reed's reading style: a serif font with generous line spacing (1.55 × the text size). */
internal fun paragraphStyle(textSizeSp: Int) =
    TextStyle(fontFamily = FontFamily.Serif, fontSize = textSizeSp.sp, lineHeight = (textSizeSp * 1.55f).sp)

/**
 * Where a paragraph's text ended up on screen: its layout (lines, positions) and where each of its sentences
 * starts in the displayed text. The Reader uses this to work out, and restore, the reading position.
 */
class DisplayedText(val layout: TextLayoutResult, val sentenceStarts: IntArray, val styleKey: Any)

/**
 * One heading, paragraph or scene break. Space ABOVE it is added by the Reader (it needs to know it exactly);
 * space below is part of the block.
 */
@Composable
fun BlockText(
    block: Block,
    showSentences: Boolean,
    textSizeSp: Int,
    styleKey: Any,
    onDisplayed: (DisplayedText) -> Unit,
) {
    when (block) {
        is Block.Heading -> SentenceText(block.text, block.styles, block.sentences, showSentences,
            headingStyle(block.level, textSizeSp), TextAlign.Center, bottom = 18.dp, styleKey, onDisplayed)
        is Block.Paragraph -> SentenceText(block.text, block.styles, block.sentences, showSentences,
            paragraphStyle(textSizeSp), TextAlign.Start, bottom = (textSizeSp * 0.8f).dp, styleKey, onDisplayed)
        is Block.Image -> Unit // drawn by ImageBlock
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
private fun SentenceText(
    text: String,
    styles: List<StyleSpan>,
    sentences: List<Sentence>,
    showSentences: Boolean,
    style: TextStyle,
    align: TextAlign,
    bottom: Dp,
    styleKey: Any,
    onDisplayed: (DisplayedText) -> Unit,
) {
    val colors = sentenceColors()
    val shown = remember(text, styles, sentences, showSentences, colors) { styled(text, styles, sentences, showSentences, colors) }
    Text(
        text = shown.text,
        style = style,
        color = MaterialTheme.colorScheme.onBackground,
        textAlign = align,
        onTextLayout = { onDisplayed(DisplayedText(it, shown.sentenceStarts, styleKey)) },
        modifier = Modifier.fillMaxWidth().padding(bottom = bottom),
    )
}

/** A chapter name from the table of contents (for chapters that have no heading of their own). */
@Composable
fun ChapterTitleText(title: String, textSizeSp: Int) {
    Text(
        text = title,
        style = headingStyle(1, textSizeSp),
        color = MaterialTheme.colorScheme.onBackground,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(bottom = 18.dp),
    )
}

/** Headings grow and shrink with the chosen text size (designed at the default 18 sp). */
@Composable
internal fun headingStyle(level: Int, textSizeSp: Int): TextStyle {
    val base = if (level <= 2) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge
    val scale = textSizeSp / 18f
    return base.copy(fontFamily = FontFamily.Serif, fontSize = base.fontSize * scale, lineHeight = base.lineHeight * scale)
}

/** Two alternating background tints (plus the label colour) for the test-only "show sentences" view. */
private data class SentenceColors(val first: Color, val second: Color, val label: Color)

@Composable
private fun sentenceColors() = SentenceColors(
    first = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
    second = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.18f),
    label = MaterialTheme.colorScheme.primary,
)

private class StyledText(val text: AnnotatedString, val sentenceStarts: IntArray)

/**
 * Builds the paragraph's text with its italics/bold. With [showSentences], each sentence also gets an alternating
 * background and its ID in front, like "[3:17]". Also returns where each sentence starts in the shown text.
 */
private fun styled(
    text: String,
    styles: List<StyleSpan>,
    sentences: List<Sentence>,
    showSentences: Boolean,
    colors: SentenceColors,
): StyledText {
    val starts = IntArray(sentences.size)
    val shown = buildAnnotatedString { appendStyled(text, styles, sentences, showSentences, colors, starts) }
    return StyledText(shown, starts)
}

private fun AnnotatedString.Builder.appendStyled(
    text: String,
    styles: List<StyleSpan>,
    sentences: List<Sentence>,
    showSentences: Boolean,
    colors: SentenceColors,
    starts: IntArray,
) {
    if (!showSentences) {
        append(text)
        styles.forEach { addStyle(it.toSpanStyle(), it.start, it.end) }
        sentences.forEachIndexed { n, sentence -> starts[n] = sentence.start }
        return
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
        starts[n] = sentenceStart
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
