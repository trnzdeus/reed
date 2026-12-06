package com.trnzdeus.reed.book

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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import com.trnzdeus.reed.data.HighlightStyle
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.foundation.gestures.detectTapGestures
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
import com.trnzdeus.reed.epub.SentenceId
import com.trnzdeus.reed.epub.sentencesOrEmpty
import com.trnzdeus.reed.epub.TextStyle as BookTextStyle

/** One row of the Book screen's list. */
sealed interface BookRow {
    val key: String
    /** The EPUB chapter (spine index) it belongs to; −1 for the cover. */
    val chapter: Int

    /**
     * The first sentence at or after this row (Step 41e: a file can hold several chapters, so "which chapter is this?" is
     * asked by sentence, not by file). The cover: before the first file.
     */
    val at: SentenceId

    /** The book's cover page, always first: a new book opens here. */
    data object Cover : BookRow {
        override val key get() = "cover"
        override val chapter get() = -1
        override val at get() = SentenceId(-1, 0)
    }

    /** A chapter name from the table of contents, used only when the chapter has no heading of its own. */
    data class ChapterTitle(override val chapter: Int, val title: String) : BookRow {
        override val key get() = "t$chapter"
        override val at get() = SentenceId(chapter, 0)
    }

    /** @param headingIcon a picture right next to a heading at the start of a chapter (a chapter icon) */
    data class TextBlock(
        override val chapter: Int,
        val index: Int,
        val block: Block,
        val firstInChapter: Boolean,
        val headingIcon: Boolean = false,
        /** The number (in its file) of the first sentence at or after this block. */
        val sentence: Int = 0,
        /** W8: a picture's place among its file's pictures (as Step 52's `picture_index`); −1 for other blocks. */
        val picture: Int = -1,
    ) : BookRow {
        override val key get() = "b$chapter-$index"
        override val at get() = SentenceId(chapter, sentence)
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
        var sentence = 0
        var picture = 0
        chapter.blocks.forEachIndexed { i, block ->
            val nextToHeading = block is Block.Image && i < 4 &&
                (chapter.blocks.getOrNull(i - 1) is Block.Heading || chapter.blocks.getOrNull(i + 1) is Block.Heading)
            add(BookRow.TextBlock(chapter.index, i, block, firstInChapter = i == 0 && (hasOwnHeading || title == null), headingIcon = nextToHeading,
                sentence = sentence, picture = if (block is Block.Image) picture++ else -1))
            sentence += block.sentencesOrEmpty.size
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

/** How a row is drawn while listening: all of it already spoken, sentence k of it being spoken (k ≥ 0), or all of it
 * still to come (see also [NO_MARK]). */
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
 * @param highlight the listening highlight; [row] is this row's index. Read only while PAINTING, so the narrator moving
 *   on repaints the row without rebuilding or re-measuring it
 * @param marks the reader's selection and bookmarks (read only while painting, like [highlight])
 * @param onTap a tap on the text (it toggles the top bar, or closes a selection, as a tap anywhere on the page does)
 * @param onTapText a tap at character offset k: true if it was taken (a highlight's menu), else [onTap] runs
 * @param onLongPress a long-press at character [offset] of the text: it selects the word there
 * @param onPlacedText where the text is on screen (for the selection's handles)
 */
@Composable
fun BookTextRow(
    block: Block,
    textSizeSp: Int,
    styleKey: Any,
    highlight: Highlight,
    row: Int,
    marks: PageMarks,
    onDisplayed: (DisplayedText) -> Unit,
    onTap: () -> Unit,
    onLongPress: (offset: Int) -> Unit,
    onPlacedText: (LayoutCoordinates) -> Unit,
    onTapText: ((offset: Int) -> Boolean)? = null,
) {
    when (block) {
        is Block.Heading -> SpokenText(block.text, block.styles, block.sentences, headingStyle(block.level, textSizeSp),
            TextAlign.Center, bottom = 18.dp, styleKey, highlight, row, marks, onDisplayed, onTap, onLongPress, onPlacedText, onTapText)
        is Block.Paragraph -> SpokenText(block.text, block.styles, block.sentences, paragraphStyle(textSizeSp),
            TextAlign.Start, bottom = (textSizeSp * 0.8f).dp, styleKey, highlight, row, marks, onDisplayed, onTap, onLongPress, onPlacedText,
            onTapText)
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
 * A heading or paragraph. Its text never changes as the narrator moves on: the highlight ("eye flow") is only PAINTED
 * around it, in four layers, outside to inside:
 * 1. behind the text: the current sentence's rounded tint (and the previous one's, fading out), then the reader's
 *    highlights (the marker wash, and a dot after a highlight with a note), the selection, and the bookmark ribbons in
 *    the right margin;
 * 2. the row's own layer: 70% for a row still to come; for the row being spoken, an offscreen layer so step 3 can lower
 *    the opacity of some of its letters;
 * 3. over the text: masks that keep the letters but lower their ink (upcoming sentences 70%, the sweep's 60% ahead);
 * 4. the text itself in its own layer: recorded once and replayed, so a frame of the sweep redraws only a few
 *    rectangles, never the letters' layout.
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
    highlight: Highlight,
    row: Int,
    marks: PageMarks,
    onDisplayed: (DisplayedText) -> Unit,
    onTap: () -> Unit,
    onLongPress: (offset: Int) -> Unit,
    onPlacedText: (LayoutCoordinates) -> Unit,
    onTapText: ((offset: Int) -> Boolean)?,
) {
    val ink = MaterialTheme.colorScheme.onBackground
    val page = MaterialTheme.colorScheme.background
    val night = page.luminance() < 0.5f
    val tint = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = if (night) Highlight.TINT_NIGHT else Highlight.TINT_LIGHT)
    val accent = MaterialTheme.colorScheme.primary
    val selected = accent.copy(alpha = if (night) SELECTION_NIGHT else SELECTION_LIGHT)
    val marked = remember { MarkShapes() }
    val marker = remember { MarkerShapes() }
    val wash = accent.copy(alpha = if (night) MARKER_NIGHT else MARKER_LIGHT)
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
    val shapes = remember { HighlightShapes() }
    val haptics = LocalHapticFeedback.current
    val tapped by rememberUpdatedState(onTap)
    val pressed by rememberUpdatedState(onLongPress)
    val placedText by rememberUpdatedState(onPlacedText)
    val tappedText by rememberUpdatedState(onTapText)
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
                val radius = 6.dp.toPx()
                val pad = 2.dp.toPx()
                val m = highlight.mark(row)
                if (m >= 0 && m < sentences.size && highlight.style != HighlightStyle.OFF) {
                    drawPath(shapes.tint(l, sentences[m], m, radius, pad), tint, alpha = highlight.fade.value)
                }
                val out = highlight.fadingOut(row)
                if (out >= 0 && out < sentences.size && out != m) {
                    drawPath(shapes.tint(l, sentences[out], out, radius, pad), tint, alpha = 1f - highlight.fade.value)
                }
                // The reader's own marks: highlights (the marker wash, above the narrator's tint, under the letters),
                // the selection, and a ribbon beside each bookmarked sentence's first line
                marks.highlights[row]?.let { rowMarks ->
                    drawPath(marker.wash(l, rowMarks), wash)
                    rowMarks.forEach { if (it.dot) drawNoteDot(l, it.end, accent) }
                }
                marks.selection?.rangeIn(row, text.length)?.let { r ->
                    drawPath(marked.selection(l, r.first, r.last + 1, 3.dp.toPx()), selected)
                }
                val bookmarked = marks.bookmarked
                if (bookmarked.isNotEmpty()) sentences.forEach { if (it.id in bookmarked) drawRibbon(l, it.start, accent) }
            }
            .graphicsLayer {
                val m = highlight.mark(row)
                alpha = if (m == NOT_YET) Highlight.UPCOMING_INK else 1f
                compositingStrategy = if (m >= 0 && m < sentences.size) CompositingStrategy.Offscreen else CompositingStrategy.Auto
            }
            .drawWithContent {
                drawContent()
                val l = layout ?: return@drawWithContent
                val m = highlight.mark(row)
                if (m < 0 || m >= sentences.size) return@drawWithContent
                val s = sentences[m]
                shapes.upcoming(l, s.end)?.let { drawPath(it, UPCOMING_MASK, blendMode = BlendMode.DstIn) }
                // Only this row (the one being spoken) reads the sweep, so only it repaints every frame
                if (highlight.style == HighlightStyle.FLOW) drawSweepMask(l, s, highlight.sweep.floatValue)
            }
            .onPlaced { placedText(it) }
            .pointerInput(sentences) {
                // A tap toggles the top bar; a long-press selects the word under the finger. (A drag is the page's: once
                // the finger moves past the touch slop the list takes the touch and both of these are cancelled.)
                detectTapGestures(
                    onTap = { position ->
                        val l = layout
                        val taken = l != null && tappedText?.invoke(l.getOffsetForPosition(position)) == true
                        if (!taken) tapped()
                    },
                    onLongPress = { position ->
                        val l = layout ?: return@detectTapGestures
                        if (sentences.isEmpty()) return@detectTapGestures
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress) // the light tick as the selection appears
                        pressed(l.getOffsetForPosition(position))
                    },
                )
            }
            .graphicsLayer(), // the letters in their own layer: drawn once, replayed while the marks above change
    )
}

/** The selection's tint: the accent at 20% on light pages, 26% in Night (design v4.3). */
private const val SELECTION_LIGHT = 0.20f
private const val SELECTION_NIGHT = 0.26f

/** The marker wash: the accent at 16% on light pages, 22% in Night (design v4.3.1). */
private const val MARKER_LIGHT = 0.16f
private const val MARKER_NIGHT = 0.22f

/** Multiplies the ink of what it covers by 70% (used with DstIn). */
private val UPCOMING_MASK = Color.Black.copy(alpha = Highlight.UPCOMING_INK)
