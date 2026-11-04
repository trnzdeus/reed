package com.trnzdeus.reed.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.trnzdeus.reed.R
import com.trnzdeus.reed.audio.PlayerState
import com.trnzdeus.reed.audio.SleepTimer
import com.trnzdeus.reed.audio.Speed
import com.trnzdeus.reed.audio.formatTime
import com.trnzdeus.reed.data.Book
import com.trnzdeus.reed.library.BookCover

/**
 * The small bar at the bottom of the Library and Reader while a book's audio is loaded.
 * Tap it to open the Player; the button plays or pauses without leaving the screen.
 */
@Composable
fun MiniPlayer(state: PlayerState, onPlayPause: () -> Unit, onOpen: () -> Unit) {
    val openLabel = stringResource(R.string.mini_player_open)
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shadowElevation = 6.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = openLabel, onClick = onOpen)
            .semantics { onClick(label = openLabel) { onOpen(); true } },
    ) {
        Column(Modifier.windowInsetsPadding(WindowInsets.navigationBars)) {
            val duration = state.durationMs
            LinearProgressIndicator(
                progress = { if (duration != null && duration > 0) (state.positionMs.toFloat() / duration).coerceIn(0f, 1f) else 0f },
                modifier = Modifier.fillMaxWidth().height(2.dp),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.outline,
                gapSize = 0.dp,
                drawStopIndicator = {},
            )
            Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                BookCover(
                    book = Book(state.bookId.orEmpty(), state.title, state.author, progress = 0f, coverImagePath = state.coverImagePath),
                    modifier = Modifier.width(32.dp),
                    showText = false,
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(state.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // "3:20:40 left · 1.5×": time left at this speed
                        val left = state.timeLeftMs
                        Text(
                            text = (left?.let { stringResource(R.string.mini_player_left, formatTime(it)) } ?: formatTime(state.positionMs)) +
                                " · " + Speed.label(state.speed),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        // A small moon and the countdown while the sleep timer runs
                        val sleep = state.sleep
                        if (sleep != null) {
                            val sleepText = if (sleep is SleepTimer.EndOfTrack) stringResource(R.string.sleep_end_of_track)
                                else state.sleepRemainingMs?.let(::formatTime).orEmpty()
                            val sleepSpoken = stringResource(R.string.sleep_running, sleepText)
                            Spacer(Modifier.width(10.dp))
                            Icon(painterResource(R.drawable.ic_bedtime), contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(12.dp))
                            Spacer(Modifier.width(3.dp))
                            Text(sleepText, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.semantics { contentDescription = sleepSpoken })
                        }
                    }
                }
                IconButton(onClick = onPlayPause) {
                    Icon(
                        painterResource(if (state.isPlaying) R.drawable.ic_pause else R.drawable.ic_play),
                        contentDescription = stringResource(if (state.isPlaying) R.string.player_pause else R.string.player_play),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}
