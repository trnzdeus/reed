package com.trnzdeus.reed.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.trnzdeus.reed.R
import com.trnzdeus.reed.data.Book

/** One book in the grid: cover, title, author, and how far through it you are. Tap it to open the book. */
@Composable
fun BookCard(book: Book, onClick: () -> Unit, modifier: Modifier = Modifier, onListen: (() -> Unit)? = null) {
    val percent = (book.progress * 100).toInt() // rounds down, so 99.6% shows 99%, not "100%" before the end
    val isNew = !book.started // never opened: "New". Opened at the very start: "0%"
    val isFinished = book.progress >= 1f

    val progressLabel = when {
        isFinished -> stringResource(R.string.book_progress_finished)
        isNew -> stringResource(R.string.book_progress_new)
        else -> stringResource(R.string.book_progress_percent, percent)
    }
    val spokenProgress = when {
        isFinished || isNew -> progressLabel
        else -> stringResource(R.string.book_progress_percent_read, percent)
    }
    // Books whose EPUB names no author
    val author = book.author.ifBlank { stringResource(R.string.book_unknown_author) }
    val description = stringResource(R.string.book_card_description, book.title, author, spokenProgress)

    val openLabel = stringResource(R.string.book_card_open)
    val listenLabel = stringResource(R.string.listen)
    // clearAndSetSemantics: screen readers read the card as ONE sentence instead of every piece separately,
    // and announce that double-tapping will "Open" it
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
                onClick(label = openLabel) { onClick(); true }
                if (onListen != null) customActions = listOf(CustomAccessibilityAction(listenLabel) { onListen(); true })
            },
    ) {
        Box {
            BookCover(book = book, modifier = Modifier.fillMaxWidth())
            // Small round "Listen" button on the cover's corner
            if (onListen != null) {
                FilledIconButton(
                    onClick = onListen,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp).size(36.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                ) {
                    Icon(painterResource(R.drawable.ic_headphones), contentDescription = listenLabel, modifier = Modifier.size(20.dp))
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = book.title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = author,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        Spacer(modifier = Modifier.height(8.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LinearProgressIndicator(
                progress = { book.progress },
                modifier = Modifier
                    .weight(1f)
                    .height(4.dp),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.outline,
                gapSize = 0.dp,         // one continuous bar (no gap between the filled part and the track)
                drawStopIndicator = {}, // no extra dot at the end of the bar
            )
            Text(
                text = progressLabel,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (isFinished || isNew) FontWeight.SemiBold else FontWeight.Normal,
                color = if (isFinished) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(end = 2.dp),
            )
        }
    }
}
