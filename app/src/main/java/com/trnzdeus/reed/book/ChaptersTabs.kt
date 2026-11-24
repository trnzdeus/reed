package com.trnzdeus.reed.book

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.em
import com.trnzdeus.reed.ui.theme.PanelKey
import com.trnzdeus.reed.ui.theme.ReedText
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trnzdeus.reed.R
import com.trnzdeus.reed.epub.SentenceId
import com.trnzdeus.reed.ui.DarkSegmented
import com.trnzdeus.reed.ui.MonoLabel
import com.trnzdeus.reed.ui.theme.Cream
import com.trnzdeus.reed.ui.theme.Literata
import com.trnzdeus.reed.ui.theme.Manrope
import com.trnzdeus.reed.ui.theme.PanelMuted

/** The Chapters panel's three tabs (design v4.3). Highlights arrive in Step 33. */
enum class ChaptersTab { CHAPTERS, BOOKMARKS, HIGHLIGHTS }

/** One row of the Highlights tab: the passage, its note, its label, where it starts (page and audio). */
data class HighlightLine(val id: Long, val text: String, val note: String?, val label: String, val start: SentenceId, val startMs: Long?)

/**
 * One row of the Bookmarks tab: the sentence, its mono label ("CH 07 · 1:24:05") and where its audio starts. [id] null =
 * a bookmark at an audio time (Step 42b, an audiobook alone): [text] is then its chapter's name and [startMs] its time.
 */
data class BookmarkLine(val id: SentenceId?, val text: String, val label: String, val startMs: Long?) {
    val key: String get() = id?.let { "${it.chapter}:${it.sentence}" } ?: "ms:$startMs"
}

/**
 * The Chapters panel with its tabs at the top: Chapters · Bookmarks · Highlights. [chapters] is the chapter list as
 * before. A bookmark row: tap = jump there (page and audio), × = remove.
 */
@Composable
fun ChaptersTabsContent(
    tab: ChaptersTab,
    onTab: (ChaptersTab) -> Unit,
    bookmarks: List<BookmarkLine>,
    onOpenBookmark: (BookmarkLine) -> Unit,
    onRemoveBookmark: (BookmarkLine) -> Unit,
    highlights: List<HighlightLine> = emptyList(),
    onOpenHighlight: (HighlightLine) -> Unit = {},
    onRemoveHighlight: (HighlightLine) -> Unit = {},
    /** The Highlights tab's empty sentence, if not the usual one (Step 42b: "Highlights need the text."). */
    highlightsEmpty: String? = null,
    chapters: @Composable () -> Unit,
) {
    Column {
        DarkSegmented(
            options = ChaptersTab.entries,
            selected = tab,
            label = {
                stringResource(
                    when (it) {
                        ChaptersTab.CHAPTERS -> R.string.tab_chapters
                        ChaptersTab.BOOKMARKS -> R.string.tab_bookmarks
                        ChaptersTab.HIGHLIGHTS -> R.string.tab_highlights
                    },
                )
            },
            onSelect = onTab,
            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
            textSize = 13.5.sp,
        )
        when (tab) {
            ChaptersTab.CHAPTERS -> chapters()
            ChaptersTab.BOOKMARKS ->
                if (bookmarks.isEmpty()) EmptyTab(stringResource(R.string.bookmarks_empty))
                else LazyColumn(Modifier.heightIn(max = 380.dp)) {
                    items(bookmarks, key = { it.key }) { line ->
                        BookmarkRow(line, onOpen = { onOpenBookmark(line) }, onRemove = { onRemoveBookmark(line) })
                    }
                }
            ChaptersTab.HIGHLIGHTS ->
                if (highlights.isEmpty()) EmptyTab(highlightsEmpty ?: stringResource(R.string.highlights_empty))
                else LazyColumn(Modifier.heightIn(max = 380.dp)) {
                    items(highlights, key = { it.id }) { line ->
                        HighlightRow(line, onOpen = { onOpenHighlight(line) }, onRemove = { onRemoveHighlight(line) })
                    }
                }
        }
    }
}

@Composable
private fun EmptyTab(text: String) {
    Text(text, color = PanelMuted, fontFamily = Manrope, fontSize = 14.sp, lineHeight = 20.sp,
        modifier = Modifier.fillMaxWidth().padding(vertical = 28.dp).testTag(EMPTY_TAB_TAG))
}

@Composable
private fun BookmarkRow(line: BookmarkLine, onOpen: () -> Unit, onRemove: () -> Unit) {
    val remove = stringResource(R.string.bookmark_remove)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClick = onOpen)
            .padding(vertical = 10.dp)
            .testTag(BOOKMARK_ROW_TAG),
        verticalAlignment = Alignment.Top,
    ) {
        // A small cream ribbon
        Box(
            Modifier
                .padding(top = 3.dp, end = 14.dp)
                .size(width = 10.dp, height = 17.dp)
                .drawBehind {
                    val w = size.width
                    val h = size.height
                    drawPath(
                        Path().apply { moveTo(0f, 0f); lineTo(w, 0f); lineTo(w, h); lineTo(w / 2f, h - 4.dp.toPx()); lineTo(0f, h); close() },
                        Cream,
                    )
                },
        )
        Column(Modifier.weight(1f)) {
            Text(line.text, color = Cream, fontFamily = Literata, fontSize = 15.sp, lineHeight = 21.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
            MonoLabel(line.label, Modifier.padding(top = 6.dp))
        }
        Box(
            Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(24.dp))
                .clickable(role = Role.Button, onClick = onRemove)
                .semantics { contentDescription = remove },
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(R.drawable.ic_close), contentDescription = null, tint = PanelMuted, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun HighlightRow(line: HighlightLine, onOpen: () -> Unit, onRemove: () -> Unit) {
    val remove = stringResource(R.string.highlight_remove)
    val prefix = stringResource(R.string.highlight_note_prefix).uppercase() + " " // (a resource loses its last space)
    Row(
        Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .clip(RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClick = onOpen)
            .padding(vertical = 10.dp)
            .testTag(HIGHLIGHT_ROW_TAG),
        verticalAlignment = Alignment.Top,
    ) {
        // A thin cream bar, the row's height
        Box(Modifier.padding(top = 2.dp, bottom = 2.dp, start = 3.dp, end = 15.dp).width(3.dp).fillMaxHeight().background(Cream, RoundedCornerShape(2.dp)))
        Column(Modifier.weight(1f)) {
            Text(line.text, color = Cream, fontFamily = Literata, fontSize = 15.sp, lineHeight = 21.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
            line.note?.let { note ->
                Text(
                    buildAnnotatedString {
                        withStyle(SpanStyle(fontFamily = ReedText.mono.fontFamily, fontSize = 10.5.sp, letterSpacing = 0.14.em, color = PanelKey)) { append(prefix) }
                        append(note)
                    },
                    color = PanelMuted, fontFamily = Manrope, fontSize = 13.5.sp, lineHeight = 19.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            MonoLabel(line.label, Modifier.padding(top = 6.dp))
        }
        Box(
            Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(24.dp))
                .clickable(role = Role.Button, onClick = onRemove)
                .semantics { contentDescription = remove },
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(R.drawable.ic_close), contentDescription = null, tint = PanelMuted, modifier = Modifier.size(18.dp))
        }
    }
}

const val HIGHLIGHT_ROW_TAG = "highlight-row"
const val BOOKMARK_ROW_TAG = "bookmark-row"
const val EMPTY_TAB_TAG = "empty-tab"

/** The words of bookmark labels and toasts (pure, tested on the Mac). */
object BookmarkText {
    /** Audio time as a clock: "1:24:05", or "4:05" under an hour. */
    fun clock(ms: Long): String {
        val total = (ms.coerceAtLeast(0) / 1000)
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }

    /**
     * Where a bookmark or highlight is (Step 48): its chapter's number ([numbered]: "Ch 07"), else, in a part that isn't a
     * chapter, that part's name ("Prologue", shown "PROLOGUE · 0:12:30"); null if neither is known.
     */
    fun part(number: Int?, name: String?, numbered: (Int) -> String): String? =
        number?.let(numbered) ?: name?.trim()?.takeIf(String::isNotEmpty)

    /** The parts that are known, joined with " · " ("Bookmarked · Ch 7 · 1:24:05"). */
    fun join(vararg parts: String?): String = parts.filterNotNull().joinToString(" · ")
}
