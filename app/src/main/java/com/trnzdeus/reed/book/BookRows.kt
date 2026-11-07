package com.trnzdeus.reed.book

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.trnzdeus.reed.R
import com.trnzdeus.reed.data.Book
import com.trnzdeus.reed.epub.Block
import com.trnzdeus.reed.epub.Chapter
import com.trnzdeus.reed.epub.Sentence
import com.trnzdeus.reed.epub.StyleSpan
import com.trnzdeus.reed.library.BookCover
import com.trnzdeus.reed.reader.isIcon
import com.trnzdeus.reed.ui.BookTitles
import com.trnzdeus.reed.ui.theme.FrauncesDisplay
import com.trnzdeus.reed.ui.theme.FrauncesTitle
import com.trnzdeus.reed.ui.theme.Manrope
import com.trnzdeus.reed.ui.theme.ReedText
import com.trnzdeus.reed.epub.TextStyle as BookTextStyle

/** One row of the Book screen's list. */
sealed interface BookRow {
    val key: String
    /** The EPUB chapter (spine index) it belongs to; −1 for the cover. */
    val chapter: Int

    /** The book's cover page, always first: a new book opens here. */
    data object Cover : BookRow {
        override val key get() = "cover"
        override val chapter get() = -1
    }

    /** A chapter name from the table of contents, used only when the chapter has no heading of its own. */
    data class ChapterTitle(override val chapter: Int, val title: String) : BookRow {
        override val key get() = "t$chapter"
    }

    /** @param headingIcon a picture right next to a heading at the start of a chapter (a chapter icon) */
    data class TextBlock(
        override val chapter: Int,
        val index: Int,
        val block: Block,
        val firstInChapter: Boolean,
        val headingIcon: Boolean = false,
    ) : BookRow {
        override val key get() = "b$chapter-$index"
    }
}

/** The cover, then every chapter's headings, paragraphs, scene breaks and pictures, in reading order. */
fun bookRows(chapters: List<Chapter>): List<BookRow> = buildList {
    add(BookRow.Cover)
    for (chapter in chapters) {
        if (chapter.blocks.isEmpty()) continue // title pictures etc.: nothing to show until images arrive
        val hasOwnHeading = chapter.blocks.take(3).any { it is Block.Heading }
        val title = chapter.title
        if (!hasOwnHeading && title != null) add(BookRow.ChapterTitle(chapter.index, title))
        chapter.blocks.forEachIndexed { i, block ->
            val nextToHeading = block is Block.Image && i < 4 &&
                (chapter.blocks.getOrNull(i - 1) is Block.Heading || chapter.blocks.getOrNull(i + 1) is Block.Heading)
            add(BookRow.TextBlock(chapter.index, i, block, firstInChapter = i == 0 && (hasOwnHeading || title == null), headingIcon = nextToHeading))
        }
    }
}

/**
 * Space above each row. Kept in ONE place because the position maths needs to know it exactly
 * (to tell how far into a paragraph's text the top of the screen is).
 */
fun BookRow.topSpace(): Dp {
    val space = when (this) {
        BookRow.Cover -> 0
        is BookRow.ChapterTitle -> 48
        is BookRow.TextBlock -> {
            val chapterStart = firstInChapter
            when (block) {
                is Block.Heading -> if (chapterStart) 48 else 24
                is Block.Paragraph -> if (chapterStart) 40 else 0
                Block.SceneBreak -> 0
                is Block.Image -> if (chapterStart) 48 else if (headingIcon || block.isIcon) 12 else 8
            }
        }
    }
    return space.dp
}

/** Book text: Literata, 1.55 × the size between lines. */
fun paragraphStyle(textSizeSp: Int) = ReedText.reading(textSizeSp)

/** Headings grow and shrink with the chosen text size (designed at the default 18 sp). */
@Composable
fun headingStyle(level: Int, textSizeSp: Int): TextStyle {
    val base = if (level <= 2) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge
    val scale = textSizeSp / 18f
    return base.copy(fontFamily = FrauncesDisplay, fontSize = base.fontSize * scale, lineHeight = base.lineHeight * scale)
}

/**
 * Where a paragraph's text ended up on screen: its layout and where each of its sentences starts. Used to work out and
 * restore the reading position, and to follow the narrator. [styleKey] tells layouts from before a text-size change apart.
 */
class DisplayedText(val layout: TextLayoutResult, val sentenceStarts: IntArray, val styleKey: Any)

/** How a row is drawn while listening: all of it already spoken, sentence k of it being spoken (k ≥ 0), or not reached. */
const val NOT_YET = -1
const val ALL_SPOKEN = Int.MAX_VALUE

/** The cover page: the cover, the title (and subtitle after a ":"), the author. */
@Composable
fun CoverPage(book: Book, topPadding: Dp) {
    val split = remember(book.title) { BookTitles.split(book.title) }
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(top = topPadding, bottom = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BookCover(book, Modifier.widthIn(max = 260.dp).fillMaxWidth(0.62f))
        Spacer(Modifier.height(28.dp))
        Text(split.title, color = colors.onBackground, fontFamily = FrauncesDisplay, fontWeight = FontWeight.Medium,
            fontSize = 30.sp, lineHeight = 33.sp, letterSpacing = (-0.02).em, textAlign = TextAlign.Center)
        split.subtitle?.let {
            Text(it, color = colors.onSurfaceVariant, fontFamily = FrauncesTitle, fontSize = 18.sp, lineHeight = 23.sp,
                textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
        }
        if (book.author.isNotBlank()) {
            Text(book.author, color = colors.onSurfaceVariant, fontFamily = Manrope, fontSize = 14.sp, modifier = Modifier.padding(top = 12.dp))
        }
    }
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

/**
 * One heading, paragraph or scene break (pictures are drawn by ImageBlock). Space ABOVE it comes from [topSpace]; the
 * space below is part of it.
 *
 * @param mark how the row is drawn while listening ([NOT_YET], [ALL_SPOKEN] or the sentence being spoken); read only
 *   while PAINTING, so a new sentence repaints the row without rebuilding or re-measuring it
 * @param onTapSentence a tap on sentence k; returns true if it was used (moved the audio), else the tap is left for the
 *   page (it shows the top bar)
 */
@Composable
fun BookTextRow(
    block: Block,
    textSizeSp: Int,
    styleKey: Any,
    mark: () -> Int,
    onDisplayed: (DisplayedText) -> Unit,
    onTapSentence: (Int) -> Boolean,
) {
    when (block) {
        is Block.Heading -> SpokenText(block.text, block.styles, block.sentences, headingStyle(block.level, textSizeSp),
            TextAlign.Center, bottom = 18.dp, styleKey, mark, onDisplayed, onTapSentence)
        is Block.Paragraph -> SpokenText(block.text, block.styles, block.sentences, paragraphStyle(textSizeSp),
            TextAlign.Start, bottom = (textSizeSp * 0.8f).dp, styleKey, mark, onDisplayed, onTapSentence)
        is Block.Image -> Unit
        Block.SceneBreak -> Text(
            text = stringResource(R.string.reader_scene_break),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(vertical = 18.dp),
        )
    }
}

/**
 * A heading or paragraph. Its text never changes as the narrator moves on: the marks are only PAINTED over it
 * (from the Listen view, where this kept 3× smooth):
 * - behind the spoken sentence: a soft tint of the accent colour;
 * - over the sentences already spoken (in this chapter): the page colour at 50%, which dims the letters;
 * - over the spoken sentence: the accent colour, blended "lighten" on light pages or "darken" on Night, so only the
 *   letters change colour.
 */
@Composable
private fun SpokenText(
    text: String,
    styles: List<StyleSpan>,
    sentences: List<Sentence>,
    style: TextStyle,
    align: TextAlign,
    bottom: Dp,
    styleKey: Any,
    mark: () -> Int,
    onDisplayed: (DisplayedText) -> Unit,
    onTapSentence: (Int) -> Boolean,
) {
    val ink = MaterialTheme.colorScheme.onBackground
    val page = MaterialTheme.colorScheme.background
    val accent = MaterialTheme.colorScheme.primary
    val night = page.luminance() < 0.5f
    // On Night the accent is cream like the text, so the tint carries the highlight: a little stronger there
    val tint = accent.copy(alpha = if (night) 0.18f else 0.12f)
    val wash = page.copy(alpha = 0.5f)
    val accentBlend = if (night) BlendMode.Darken else BlendMode.Lighten
    val shown = remember(text, styles) {
        buildAnnotatedString {
            append(text)
            styles.forEach {
                addStyle(
                    when (it.style) {
                        BookTextStyle.ITALIC -> SpanStyle(fontStyle = FontStyle.Italic)
                        BookTextStyle.BOLD -> SpanStyle(fontWeight = FontWeight.Bold)
                    },
                    it.start, it.end,
                )
            }
        }
    }
    val starts = remember(sentences) { IntArray(sentences.size) { sentences[it].start } }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val paths = remember { MarkPaths() }
    Text(
        text = shown,
        style = style,
        color = ink,
        textAlign = align,
        onTextLayout = {
            layout = it
            onDisplayed(DisplayedText(it, starts, styleKey))
        },
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = bottom)
            .drawBehind {
                val l = layout ?: return@drawBehind
                paths.update(l, sentences, mark())
                paths.spoken?.let { drawPath(it, tint) }
            }
            .drawWithContent {
                drawContent()
                val l = layout ?: return@drawWithContent
                paths.update(l, sentences, mark())
                paths.before?.let { drawPath(it, wash) }
                paths.spoken?.let { drawPath(it, accent, blendMode = accentBlend) }
            }
            .pointerInput(sentences) {
                // A tap on a sentence: used only if the screen says so (while listening); otherwise left for the page
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    val up = waitForUpOrCancellation() ?: return@awaitEachGesture
                    val l = layout ?: return@awaitEachGesture
                    val offset = l.getOffsetForPosition(up.position)
                    val k = sentences.indexOfLast { it.start <= offset }
                    if (k >= 0 && onTapSentence(k)) up.consume()
                }
            },
    )
}

/** The shapes of a paragraph's marks, worked out once per layout and mark (not on every repaint). */
private class MarkPaths {
    private var layout: TextLayoutResult? = null
    private var mark = NOT_YET - 1
    var before: Path? = null
        private set
    var spoken: Path? = null
        private set

    fun update(l: TextLayoutResult, sentences: List<Sentence>, m: Int) {
        if (l === layout && m == mark) return
        layout = l
        mark = m
        val length = l.layoutInput.text.length
        before = null
        spoken = null
        when {
            m == ALL_SPOKEN -> before = l.getPathForRange(0, length)
            m >= 0 && m < sentences.size -> {
                val s = sentences[m]
                if (s.start > 0) before = l.getPathForRange(0, s.start.coerceAtMost(length))
                spoken = l.getPathForRange(s.start.coerceAtMost(length), s.end.coerceAtMost(length))
            }
        }
    }
}
