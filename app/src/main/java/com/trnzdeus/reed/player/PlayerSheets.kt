package com.trnzdeus.reed.player

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import com.trnzdeus.reed.BuildConfig
import com.trnzdeus.reed.audio.BookChapters
import com.trnzdeus.reed.audio.formatTime
import com.trnzdeus.reed.data.BookChapter
import com.trnzdeus.reed.R
import com.trnzdeus.reed.audio.SleepMath
import com.trnzdeus.reed.audio.SleepTimer
import com.trnzdeus.reed.audio.Speed

/** A list of the speeds; the current one is ticked. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpeedSheet(current: Float, onPick: (Float) -> Unit, onDismiss: () -> Unit) {
    val selected = Speed.nearestStep(current)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 8.dp)) {
            SheetTitle(stringResource(R.string.player_speed))
            Speed.STEPS.forEach { speed ->
                Choice(Speed.label(speed), selected = speed == selected) { onPick(speed); onDismiss() }
            }
        }
    }
}

/** The sleep timer options, plus "Turn off timer" while one runs. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SleepSheet(
    current: SleepTimer?,
    /** Offer "End of chapter" (only when the chapters are known). */
    canEndOfChapter: Boolean,
    onMinutes: (Long) -> Unit,
    onEndOfChapter: () -> Unit,
    onEndOfTrack: () -> Unit,
    onTurnOff: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 8.dp)) {
            SheetTitle(stringResource(R.string.sleep_timer))
            Text(
                stringResource(R.string.sleep_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 24.dp).padding(bottom = 8.dp),
            )
            // Only in test builds: a quick timer to check the fade without waiting 15 minutes
            if (BuildConfig.DEBUG) Choice(stringResource(R.string.sleep_test_minute), selected = false) { onMinutes(60_000L); onDismiss() }
            SleepMath.MINUTE_OPTIONS.forEach { minutes ->
                Choice(stringResource(R.string.sleep_minutes, minutes), selected = false) { onMinutes(minutes * 60_000L); onDismiss() }
            }
            if (canEndOfChapter) {
                Choice(stringResource(R.string.sleep_end_of_chapter), selected = current is SleepTimer.AtPosition) { onEndOfChapter(); onDismiss() }
            }
            Choice(stringResource(R.string.sleep_end_of_track), selected = current is SleepTimer.EndOfTrack) { onEndOfTrack(); onDismiss() }
            if (current != null) {
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                Choice(stringResource(R.string.sleep_turn_off), selected = false, showRadio = false) { onTurnOff(); onDismiss() }
            }
        }
    }
}

@Composable
private fun SheetTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
    )
}

@Composable
private fun Choice(text: String, selected: Boolean, showRadio: Boolean = true, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(text) },
        leadingContent = if (showRadio) ({ RadioButton(selected = selected, onClick = null) }) else null,
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.clickable(onClick = onClick),
    )
}

/** The audio's chapters: tap one to jump there. The one playing now is marked; credits and such say "Audio only". */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChapterSheet(chapters: List<BookChapter>, current: Int?, onPick: (startMs: Long) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        SheetTitle(stringResource(R.string.chapters))
        // Opens scrolled to the chapter playing now
        val listState = rememberLazyListState(initialFirstVisibleItemIndex = ((current ?: 0) - 2).coerceAtLeast(0))
        val playingNow = stringResource(R.string.chapter_playing_now)
        val numbered = rememberChapterNumbering()
        LazyColumn(state = listState, modifier = Modifier.navigationBarsPadding(), contentPadding = PaddingValues(bottom = 8.dp)) {
            itemsIndexed(chapters) { index, chapter ->
                val isCurrent = index == current
                val name = BookChapters.name(chapter, index, numbered)
                ListItem(
                    headlineContent = {
                        Text(
                            name,
                            fontWeight = if (isCurrent) FontWeight.SemiBold else null,
                            color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        )
                    },
                    supportingContent = {
                        val times = stringResource(R.string.chapter_starts, formatTime(chapter.startMs), formatTime(chapter.endMs - chapter.startMs))
                        Text(if (chapter.isAudioOnly) times + " · " + stringResource(R.string.chapter_audio_only) else times)
                    },
                    colors = ListItemDefaults.colors(
                        containerColor = if (isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = 0.08f) else MaterialTheme.colorScheme.surfaceContainerHigh,
                    ),
                    modifier = Modifier
                        .clickable { onPick(chapter.startMs); onDismiss() }
                        .then(if (isCurrent) Modifier.semantics { stateDescription = playingNow } else Modifier),
                )
            }
        }
    }
}

/** Turns "7" into "Chapter 7" (in the phone's language, from strings.xml). */
@Composable
fun rememberChapterNumbering(): (String) -> String {
    val resources = LocalContext.current.resources
    return remember(resources) { { number -> resources.getString(R.string.chapter_numbered, number) } }
}
