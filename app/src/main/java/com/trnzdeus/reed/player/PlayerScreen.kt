package com.trnzdeus.reed.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.trnzdeus.reed.R
import com.trnzdeus.reed.audio.PlayerState
import com.trnzdeus.reed.audio.ReedAudioPlayer
import com.trnzdeus.reed.audio.formatTime
import com.trnzdeus.reed.data.Book
import com.trnzdeus.reed.library.BookCover

/** Connects the Player screen to the app's audio player. */
@Composable
fun PlayerRoute(player: ReedAudioPlayer, onClose: () -> Unit) {
    val state by player.state.collectAsStateWithLifecycle()
    PlayerScreen(
        state = state,
        onClose = onClose,
        onPlayPause = player::playPause,
        onSkip = player::skipBy,
        onSeek = player::seekToBookPosition,
    )
}

/** The full player: cover, title, a draggable position bar with times, and the big controls. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(
    state: PlayerState,
    onClose: () -> Unit,
    onPlayPause: () -> Unit,
    onSkip: (deltaMs: Long) -> Unit,
    onSeek: (positionMs: Long) -> Unit,
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(R.string.player_now_playing),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(painterResource(R.drawable.ic_expand_more), contentDescription = stringResource(R.string.player_close))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(8.dp))
            // The cover (real, or generated), the same component the Library uses
            BookCover(
                book = Book(state.bookId.orEmpty(), state.title, state.author, progress = 0f, coverImagePath = state.coverImagePath),
                modifier = Modifier.widthIn(max = 260.dp).fillMaxWidth(0.68f),
            )
            Spacer(Modifier.height(28.dp))
            Text(
                text = state.title,
                style = MaterialTheme.typography.titleLarge,
                fontFamily = FontFamily.Serif,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (state.author.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(state.author, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(24.dp))
            PositionBar(state, onSeek)
            Spacer(Modifier.height(20.dp))
            Controls(state, onPlayPause, onSkip)
            Spacer(Modifier.height(32.dp))
        }
    }
}

/** The draggable bar. While dragging, the time follows your finger; the jump happens when you let go. */
@Composable
private fun PositionBar(state: PlayerState, onSeek: (Long) -> Unit) {
    val duration = state.durationMs
    var dragging by remember { mutableStateOf<Float?>(null) }
    val shown = dragging?.toLong() ?: state.positionMs
    val label = stringResource(R.string.player_position)
    val spoken = stringResource(R.string.player_time_of, formatTime(shown), duration?.let(::formatTime) ?: "")
    Slider(
        value = (dragging ?: state.positionMs.toFloat()).coerceIn(0f, (duration ?: 1L).toFloat()),
        onValueChange = { dragging = it },
        onValueChangeFinished = {
            dragging?.let { onSeek(it.toLong()) }
            dragging = null
        },
        valueRange = 0f..(duration ?: 1L).toFloat().coerceAtLeast(1f),
        enabled = duration != null,
        colors = SliderDefaults.colors(
            thumbColor = MaterialTheme.colorScheme.primary,
            activeTrackColor = MaterialTheme.colorScheme.primary,
            inactiveTrackColor = MaterialTheme.colorScheme.outline,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .semantics {
                contentDescription = label
                stateDescription = spoken
            },
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(formatTime(shown), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            duration?.let(::formatTime) ?: stringResource(R.string.player_unknown_time),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Controls(state: PlayerState, onPlayPause: () -> Unit, onSkip: (Long) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(28.dp)) {
        SkipButton(R.drawable.ic_replay, "15", stringResource(R.string.player_back_15)) { onSkip(-15_000) }
        PlayPauseButton(state, size = 76.dp, onClick = onPlayPause)
        SkipButton(R.drawable.ic_forward, "30", stringResource(R.string.player_forward_30)) { onSkip(30_000) }
    }
}

/** A round arrow with the number of seconds inside it. */
@Composable
private fun SkipButton(icon: Int, seconds: String, description: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(64.dp).semantics { contentDescription = description }) {
        Box(contentAlignment = Alignment.Center) {
            Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(44.dp),
                tint = MaterialTheme.colorScheme.onBackground)
            Text(seconds, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(top = 5.dp))
        }
    }
}

/** The big round play/pause button in the accent colour; a spinner while the audio is getting ready. */
@Composable
fun PlayPauseButton(state: PlayerState, size: Dp, onClick: () -> Unit) {
    val description = stringResource(if (state.isPlaying) R.string.player_pause else R.string.player_play)
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        modifier = Modifier.size(size).semantics { contentDescription = description },
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (state.isBuffering && !state.isPlaying) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.onPrimary, strokeWidth = 3.dp, modifier = Modifier.size(size * 0.42f))
            } else {
                Icon(
                    painterResource(if (state.isPlaying) R.drawable.ic_pause else R.drawable.ic_play),
                    contentDescription = null,
                    modifier = Modifier.size(size * 0.5f),
                )
            }
        }
    }
}
