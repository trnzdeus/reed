package com.trnzdeus.reed.library

import com.trnzdeus.reed.ui.cover.shelfSlot
import com.trnzdeus.reed.ui.cover.coverSlot
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.trnzdeus.reed.R
import com.trnzdeus.reed.ui.BookTitles
import com.trnzdeus.reed.ui.theme.Manrope
import com.trnzdeus.reed.ui.theme.ReedText

private val TrackShape = RoundedCornerShape(2.dp)

/** One book on the shelf: cover, title (2 lines), a thin progress line and "42%" / "New" / "Finished". */
@Composable
fun ShelfTile(
    book: LibraryBook,
    onOpen: (book: LibraryBook, slot: String) -> Unit,
    modifier: Modifier = Modifier,
    /** A long-press: the book's menu, at this point in the window (the tile's centre). */
    onLongPress: (book: LibraryBook, at: Offset) -> Unit = { _, _ -> },
) {
    val placed = remember { object { var centre = Offset.Zero } } // read on long-press only, so not state
    val optionsLabel = stringResource(R.string.library_book_options)
    val colors = MaterialTheme.colorScheme
    val label = when (book.status) {
        BookStatus.NEW -> stringResource(R.string.book_progress_new)
        BookStatus.FINISHED -> stringResource(R.string.book_progress_finished)
        BookStatus.READING -> book.percent
    }
    val author = book.book.author.ifBlank { stringResource(R.string.book_unknown_author) }
    // Step 48: a comic usually has no author: "Reed Test Comic, comic, 16%" instead of "by Unknown author"; Step 48b: a
    // ComicInfo writer is said too ("…, comic by R. Tester, 16%")
    val description = when {
        book.book.kind != com.trnzdeus.reed.data.BookKind.COMIC -> stringResource(R.string.book_card_description, book.book.title, author, label)
        book.book.author.isBlank() -> stringResource(R.string.comic_card_description, book.book.title, label)
        else -> stringResource(R.string.comic_card_description_writer, book.book.title, book.book.author, label)
    }
    Column(
        modifier
            .onGloballyPositioned { placed.centre = it.boundsInWindow().center }
            .combinedClickable(
                onLongClickLabel = optionsLabel,
                onLongClick = { onLongPress(book, placed.centre) },
                onClick = { onOpen(book, shelfSlot(book.id)) },
            )
            .semantics(mergeDescendants = true) { contentDescription = description },
    ) {
        // The kind badge sits in the cover's own layer, so it hides with the cover while the cover is flying (Step 42)
        Box(Modifier.fillMaxWidth().coverSlot(shelfSlot(book.id))) {
            BookCover(book.book, Modifier.fillMaxWidth())
            KindBadge(book.book.kind, Modifier.align(Alignment.TopEnd))
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = remember(book.book.title) { BookTitles.split(book.book.title).title },
            color = colors.onBackground,
            fontFamily = Manrope,
            fontWeight = FontWeight.SemiBold,
            fontSize = 12.5.sp,
            lineHeight = (12.5 * 1.25).sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val fill = colors.primary
            val progress = if (book.status == BookStatus.FINISHED) 1f else book.progress
            Box(
                Modifier
                    .weight(1f)
                    .height(2.dp)
                    .clip(TrackShape)
                    .background(colors.onBackground.copy(alpha = 0.14f))
                    .drawBehind { drawRect(fill, size = Size(size.width * progress, size.height)) },
            )
            Text(label, color = colors.onSurfaceVariant, style = ReedText.mono.copy(fontSize = 10.5.sp, letterSpacing = 0.02.em))
        }
    }
}
