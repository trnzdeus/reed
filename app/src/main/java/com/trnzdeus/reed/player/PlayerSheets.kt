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
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.clickable
import com.trnzdeus.reed.BuildConfig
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
    onMinutes: (Long) -> Unit,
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
