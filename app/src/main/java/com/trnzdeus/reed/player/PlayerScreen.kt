package com.trnzdeus.reed.player

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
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
import com.trnzdeus.reed.audio.BookChapters
import com.trnzdeus.reed.audio.PlayerState
import com.trnzdeus.reed.audio.ReedAudioPlayer
import com.trnzdeus.reed.audio.SleepTimer
import com.trnzdeus.reed.audio.Speed
import com.trnzdeus.reed.audio.formatTime
import com.trnzdeus.reed.audio.sync.SyncStatus
import com.trnzdeus.reed.data.Book
import com.trnzdeus.reed.library.BookCover

/** Connects the Player screen to the app's audio player. */
@Composable
fun PlayerRoute(
    player: ReedAudioPlayer,
    onClose: () -> Unit,
    onRead: () -> Unit,
    onListenView: () -> Unit,
    onDevLoudness: (() -> Unit)? = null,
) {
    val state by player.state.collectAsStateWithLifecycle()
    PlayerScreen(
        state = state,
        onClose = onClose,
        onRead = onRead,
        onListenView = onListenView,
        onDevLoudness = onDevLoudness,
        onPlayPause = player::playPause,
        onSkip = player::skipBy,
        onSeek = player::seekToBookPosition,
        onSpeed = player::setSpeed,
        onSleepFor = player::setSleepTimerMs,
        onSleepEndOfTrack = player::setSleepAtEndOfTrack,
        onSleepEndOfChapter = player::setSleepAtEndOfChapter,
        onSleepCancel = player::cancelSleepTimer,
    )
}

/** The full player: cover, title, a draggable position bar with times, and the big controls. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun PlayerScreen(
    state: PlayerState,
    onClose: () -> Unit,
    /** Open the Reader at the chapter playing. */
    onRead: () -> Unit,
    /** Open the Listen view (the text, following the narrator). */
    onListenView: () -> Unit = {},
    onPlayPause: () -> Unit,
    /** Test builds: long-press the chapter line for the (temporary) loudness developer screen. */
    onDevLoudness: (() -> Unit)? = null,
    onSkip: (deltaMs: Long) -> Unit,
    onSeek: (positionMs: Long) -> Unit,
    onSpeed: (Float) -> Unit,
    onSleepFor: (durationMs: Long) -> Unit,
    onSleepEndOfTrack: () -> Unit,
    onSleepEndOfChapter: () -> Unit,
    onSleepCancel: () -> Unit,
) {
    var sheet by remember { mutableStateOf<String?>(null) } // "speed", "sleep", "chapters" or null
    val hasChapters = state.chapters.isNotEmpty()
    when (sheet) {
        "speed" -> SpeedSheet(state.speed, onPick = onSpeed, onDismiss = { sheet = null })
        "sleep" -> SleepSheet(state.sleep, canEndOfChapter = state.currentChapterIndex != null, onMinutes = onSleepFor,
            onEndOfChapter = onSleepEndOfChapter, onEndOfTrack = onSleepEndOfTrack, onTurnOff = onSleepCancel, onDismiss = { sheet = null })
        "chapters" -> ChapterSheet(state.chapters, state.currentChapterIndex, onPick = onSeek, onDismiss = { sheet = null })
    }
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
                actions = {
                    // The Listen view: the text, following the narrator
                    if (state.isLoaded) {
                        IconButton(onClick = onListenView) {
                            Icon(painterResource(R.drawable.ic_lyrics), contentDescription = stringResource(R.string.player_listen_view))
                        }
                    }
                    // Read along: the Reader, at the sentence (or chapter) playing
                    if (state.isLoaded) {
                        IconButton(onClick = onRead) {
                            Icon(painterResource(R.drawable.ic_menu_book), contentDescription = stringResource(R.string.player_read))
                        }
                    }
                    // The chapter list, once the chapters are known
                    if (hasChapters) {
                        IconButton(onClick = { sheet = "chapters" }) {
                            Icon(painterResource(R.drawable.ic_toc), contentDescription = stringResource(R.string.chapters))
                        }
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
            // At other speeds: how long the book takes in real time
            val total = state.durationMs
            val realTotal = state.realDurationMs
            if (total != null && realTotal != null && state.speed != 1f) {
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.player_total_at_speed, formatTime(total), formatTime(realTotal), Speed.label(state.speed)),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // The chapter playing now and the time left in it (at this speed); tap for the chapter list
            val current = state.currentChapterIndex
            if (current != null) {
                val name = BookChapters.name(state.chapters[current], current, rememberChapterNumbering())
                val left = BookChapters.timeLeftMs(state.chapters, state.positionMs, state.speed) ?: 0L
                Spacer(Modifier.height(14.dp))
                Text(
                    stringResource(R.string.chapter_left, name, formatTime(left)),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .combinedClickable(onClick = { sheet = "chapters" }, onLongClick = onDevLoudness)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
            // Sentence sync of this chapter: "Syncing chapter… 45%" → "Synced" (nothing for credits and such)
            SyncLine(state.sync)
            Spacer(Modifier.height(if (current != null) 10.dp else 24.dp))
            PositionBar(state, onSeek)
            Spacer(Modifier.height(20.dp))
            Controls(state, onPlayPause, onSkip)
            Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val speedDescription = stringResource(R.string.player_speed_current, Speed.label(state.speed))
                AssistChip(
                    onClick = { sheet = "speed" },
                    label = { Text(Speed.label(state.speed)) },
                    modifier = Modifier.semantics { contentDescription = speedDescription },
                )
                val remaining = state.sleepRemainingMs
                val sleepText = when {
                    state.sleep is SleepTimer.EndOfTrack -> stringResource(R.string.sleep_end_of_track)
                    state.sleep is SleepTimer.AtPosition && remaining == null -> stringResource(R.string.sleep_end_of_chapter)
                    state.sleep != null && remaining != null -> formatTime(remaining)
                    else -> stringResource(R.string.sleep_off)
                }
                AssistChip(
                    onClick = { sheet = "sleep" },
                    label = { Text(sleepText) },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_bedtime), contentDescription = null, modifier = Modifier.size(18.dp)) },
                    colors = if (state.sleep != null) {
                        AssistChipDefaults.assistChipColors(
                            labelColor = MaterialTheme.colorScheme.primary,
                            leadingIconContentColor = MaterialTheme.colorScheme.primary,
                        )
                    } else AssistChipDefaults.assistChipColors(),
                )
            }
            Spacer(Modifier.height(32.dp))
        }
    }
}

@Composable
internal fun SyncLine(sync: SyncStatus?) {
    val text = when (sync) {
        is SyncStatus.Syncing -> stringResource(R.string.sync_syncing, (sync.progress * 100).toInt())
        SyncStatus.Synced -> stringResource(R.string.sync_synced)
        is SyncStatus.Failed -> stringResource(R.string.sync_failed)
        SyncStatus.NoText, null -> return
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (sync is SyncStatus.Syncing) {
            // A still dot, not a spinner: a constant animation would slow the syncing down (drawing shares the processor)
            Box(Modifier.size(6.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
        }
        Text(text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
        // Time left at this speed (real time), e.g. "−3:20:40"
        val left = duration?.let { Speed.realTimeMs(it - shown, state.speed) }
        val leftSpoken = left?.let { stringResource(R.string.player_time_left_spoken, formatTime(it)) } ?: ""
        Text(
            left?.let { stringResource(R.string.player_time_left, formatTime(it)) } ?: stringResource(R.string.player_unknown_time),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.semantics { contentDescription = leftSpoken },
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
