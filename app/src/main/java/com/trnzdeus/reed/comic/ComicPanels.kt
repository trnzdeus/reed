package com.trnzdeus.reed.comic

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.trnzdeus.reed.R
import com.trnzdeus.reed.book.AaPanelContent
import com.trnzdeus.reed.book.PanelRow
import com.trnzdeus.reed.data.ComicFit
import com.trnzdeus.reed.data.ReaderSettings
import com.trnzdeus.reed.data.ReadingTheme
import com.trnzdeus.reed.ui.DarkSegmented
import com.trnzdeus.reed.ui.theme.Cream
import com.trnzdeus.reed.ui.theme.Manrope
import com.trnzdeus.reed.ui.theme.PanelKey
import com.trnzdeus.reed.ui.theme.PanelMuted
import com.trnzdeus.reed.ui.theme.ReedText

/** Test tags (Step 48b). */
const val COMIC_THUMB_TAG = "comic-thumb"
const val COMIC_BOOKMARK_ROW_TAG = "comic-bookmark-row"

/** The page's paper under a picture not decoded yet (the prototype's). */
internal val PagePaper = Color(0xFFFBF6EC)

/** The Pages panel's tabs. */
enum class PagesTab { PAGES, BOOKMARKS }

/** The Aa panel for a comic, "Page view" (Step 48b): Fit, Reading (direction), then the shared Theme swatches. */
@Composable
fun PageViewContent(
    fit: ComicFit,
    rtl: Boolean,
    onFit: (ComicFit) -> Unit,
    onDirection: (Boolean) -> Unit,
    settings: ReaderSettings,
    theme: ReadingTheme,
    onTheme: (ReadingTheme) -> Unit,
) {
    Column {
        PanelRow(stringResource(R.string.comic_fit)) {
            DarkSegmented(
                options = ComicFit.entries,
                selected = fit,
                label = {
                    stringResource(
                        when (it) {
                            ComicFit.SCREEN -> R.string.comic_fit_screen
                            ComicFit.WIDTH -> R.string.comic_fit_width
                            ComicFit.HEIGHT -> R.string.comic_fit_height
                        },
                    )
                },
                onSelect = onFit,
                modifier = Modifier.weight(1f),
                textSize = 13.sp,
            )
        }
        PanelRow(stringResource(R.string.comic_reading)) {
            DarkSegmented(
                options = listOf(false, true),
                selected = rtl,
                label = { stringResource(if (it) R.string.comic_rtl_short else R.string.comic_ltr_short) },
                onSelect = onDirection,
                modifier = Modifier.weight(1f),
                textSize = 13.sp,
            )
        }
        AaPanelContent(
            settings = settings, theme = theme, onTextSize = {}, onTheme = onTheme, onHighlight = {},
            narrator = false, textSize = false,
        )
    }
}

/**
 * The Pages panel (Step 48b, the grid button): tabs Pages · Bookmarks. Pages: a 4-column grid of thumbnails (2:3, 4 dp
 * corners), mono page numbers, the current page outlined in cream and scrolled into view, a cream ribbon on bookmarked
 * pages; right to left, the grid runs from the right. Bookmarks: a small thumbnail, "Page 7", the page's name in mono, ×.
 */
@Composable
fun PagesPanelContent(
    tab: PagesTab,
    onTab: (PagesTab) -> Unit,
    count: Int,
    current: Int,
    bookmarks: List<Int>,
    labels: List<String?>,
    rtl: Boolean,
    thumbnails: Thumbnails,
    onOpen: (Int) -> Unit,
    onRemoveBookmark: (Int) -> Unit,
) {
    Column {
        DarkSegmented(
            options = PagesTab.entries,
            selected = tab,
            label = { stringResource(if (it == PagesTab.PAGES) R.string.comic_tab_pages else R.string.comic_tab_bookmarks) },
            onSelect = onTab,
            modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp),
            textSize = 13.5.sp,
        )
        val marked = bookmarks.toSet()
        when (tab) {
            PagesTab.PAGES -> {
                val grid = rememberLazyGridState()
                LaunchedEffect(Unit) { grid.scrollToItem((current - 4).coerceAtLeast(0)) }
                CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(4),
                        state = grid,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.heightIn(max = 420.dp).padding(horizontal = 2.dp),
                    ) {
                        itemsIndexed(List(count) { it }, key = { _, i -> i }) { _, i ->
                            Thumb(i, i == current, i in marked, thumbnails, onOpen)
                        }
                    }
                }
            }
            PagesTab.BOOKMARKS ->
                if (bookmarks.isEmpty()) {
                    Text(
                        stringResource(R.string.comic_bookmarks_empty), color = PanelMuted, fontFamily = Manrope, fontSize = 14.sp, lineHeight = 20.sp,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 28.dp, horizontal = 8.dp),
                    )
                } else LazyColumn(Modifier.heightIn(max = 400.dp)) {
                    items(bookmarks, key = { it }) { i ->
                        BookmarkRow(i, labels.getOrNull(i), thumbnails, onOpen = { onOpen(i) }, onRemove = { onRemoveBookmark(i) })
                    }
                }
        }
    }
}

@Composable
private fun Thumb(i: Int, current: Boolean, bookmarked: Boolean, thumbnails: Thumbnails, onOpen: (Int) -> Unit) {
    val name = stringResource(R.string.comic_page_n, i + 1)
    Column(
        Modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable(role = Role.Button, onClickLabel = name) { onOpen(i) }
            .semantics { contentDescription = name; selected = current }
            .testTag(COMIC_THUMB_TAG),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .padding(3.dp) // room for the outline
                .then(if (current) Modifier.border(2.dp, Cream, RoundedCornerShape(6.dp)).padding(5.dp) else Modifier.padding(5.dp))
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(4.dp))
                .background(PagePaper),
        ) {
            PageThumbnail(i, thumbnails)
            // the ribbon sits on the page's top-right corner, like on the page itself, also when the grid runs right to left
            if (bookmarked) Ribbon(Cream, 8.dp, 13.dp, Modifier.align(Alignment.TopEnd.let { if (LocalLayoutDirection.current == LayoutDirection.Rtl) Alignment.TopStart else it }).padding(end = 6.dp, start = 6.dp))
        }
        Text(
            "%02d".format(i + 1), color = if (current) Cream else PanelKey,
            style = ReedText.mono.copy(fontSize = 10.sp, letterSpacing = 0.1.em),
        )
    }
}

@Composable
private fun PageThumbnail(i: Int, thumbnails: Thumbnails) {
    // scrolled away before its turn: dropped, so the cells on screen come first
    androidx.compose.runtime.DisposableEffect(i) { onDispose { thumbnails.forget(i) } }
    val picture = thumbnails[i]
    if (picture != null) Image(picture, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f))
}

@Composable
private fun BookmarkRow(i: Int, label: String?, thumbnails: Thumbnails, onOpen: () -> Unit, onRemove: () -> Unit) {
    val remove = stringResource(R.string.comic_bookmark_remove)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClick = onOpen)
            .padding(start = 8.dp, top = 8.dp, bottom = 8.dp, end = 4.dp)
            .testTag(COMIC_BOOKMARK_ROW_TAG),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(40.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(3.dp)).background(PagePaper)) { PageThumbnail(i, thumbnails) }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(stringResource(R.string.comic_page_n, i + 1), color = Cream, fontFamily = Manrope, fontSize = 14.5.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
            if (label != null) Text(
                label.uppercase(), color = PanelKey, style = ReedText.mono.copy(fontSize = 10.5.sp, letterSpacing = 0.12.em),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Box(
            Modifier.size(44.dp).clip(RoundedCornerShape(22.dp)).clickable(role = Role.Button, onClick = onRemove).semantics { contentDescription = remove },
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(R.drawable.ic_close), contentDescription = null, tint = PanelKey, modifier = Modifier.size(16.dp))
        }
    }
}

/** A small bookmark ribbon (the prototype's clip-path: a rectangle with a notch at the bottom). */
@Composable
internal fun Ribbon(color: Color, width: Dp, height: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier.size(width, height).drawBehind {
            val w = size.width
            val h = size.height
            drawPath(Path().apply { moveTo(0f, 0f); lineTo(w, 0f); lineTo(w, h); lineTo(w / 2f, h * 0.76f); lineTo(0f, h); close() }, color)
        },
    )
}
