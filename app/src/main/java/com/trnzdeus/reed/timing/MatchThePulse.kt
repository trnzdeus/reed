package com.trnzdeus.reed.timing

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.trnzdeus.reed.R
import com.trnzdeus.reed.audio.ClickTrack
import com.trnzdeus.reed.audio.Timing
import com.trnzdeus.reed.book.TimingSlider
import com.trnzdeus.reed.ui.CreamButton
import com.trnzdeus.reed.ui.PanelTextButton
import com.trnzdeus.reed.ui.theme.Cream
import com.trnzdeus.reed.ui.theme.Literata
import com.trnzdeus.reed.ui.theme.PanelKey
import com.trnzdeus.reed.ui.theme.ReedText

/**
 * "Match the pulse" (Step 37, design v4.6): the output's name, one plain sentence, a cream dot that pulses every 0.8 s
 * while a soft click plays through the output, the Timing slider (starting at [startMs]), Cancel and Save.
 *
 * The dot is timed from [clock]: where the player is in the click track now (ms; null until it plays), the same
 * clock the highlight uses for a book, shifted by the slider exactly the way Timing shifts the highlight (minus the
 * developer's pretend extra delay, [extraDelayMs]). Only the dot redraws each frame; nothing is rebuilt. The frame loop
 * runs only while the clicks play ([running]).
 */
@Composable
fun MatchThePulseContent(
    name: String,
    startMs: Int,
    extraDelayMs: Int,
    clock: (frameNanos: Long) -> Long?,
    running: Boolean,
    reduceMotion: Boolean,
    onSave: (Int) -> Unit,
    onCancel: () -> Unit,
) {
    var ms by remember(startMs) { mutableIntStateOf(startMs) }
    val correction by rememberUpdatedState((ms - extraDelayMs).toFloat())
    val latestClock by rememberUpdatedState(clock)
    val brightness = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(reduceMotion, running) {
        brightness.floatValue = 0f
        if (!running) return@LaunchedEffect
        var lastPhase = -1L
        var beats = 0
        while (true) {
            withFrameNanos { now ->
                val at = latestClock(now)
                if (at == null) {
                    brightness.floatValue = 0f
                    lastPhase = -1L
                } else {
                    val phase = ClickTrack.phase(at, correction)
                    brightness.floatValue = ClickTrack.pulse(phase, reduceMotion)
                    // Every 4th beat, log where the dot peaked against the click it goes with (tag Timing)
                    if (lastPhase > phase && ++beats % 4 == 0) {
                        val shown = at - phase // where in the click track the dot peaked
                        val click = Math.floorDiv(shown + ClickTrack.PERIOD_MS / 2, ClickTrack.PERIOD_MS) * ClickTrack.PERIOD_MS
                        val gap = shown - click // < 0: the dot comes before the click is heard
                        Log.i("Timing", "Pulse: the dot peaks ${kotlin.math.abs(gap)} ms ${if (gap < 0) "before" else if (gap > 0) "after" else "on"} " +
                            "the click (Timing ${Timing.label(ms)}, pretend delay $extraDelayMs ms)")
                    }
                    lastPhase = phase
                }
            }
        }
    }
    Column(Modifier.testTag(PULSE_PANEL_TAG)) {
        Text(name.uppercase(), color = PanelKey, style = ReedText.mono.copy(fontSize = 10.5.sp, letterSpacing = 0.14.em, fontWeight = FontWeight.Normal),
            modifier = Modifier.padding(bottom = 8.dp).testTag(PULSE_OUTPUT_TAG))
        Text(stringResource(R.string.pulse_instruction), color = Cream, fontFamily = Literata, fontSize = 16.sp, lineHeight = 23.sp)
        // The dot: brightest (and a little bigger) exactly when the click should be heard
        Box(Modifier.fillMaxWidth().height(132.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .size(56.dp)
                    .graphicsLayer {
                        val b = brightness.floatValue
                        alpha = 0.12f + 0.88f * b
                        val s = if (reduceMotion) 1f else 0.86f + 0.14f * b
                        scaleX = s
                        scaleY = s
                    }
                    .background(Cream, CircleShape)
                    .testTag(PULSE_DOT_TAG)
                    .clearAndSetSemantics { }, // decoration: TalkBack reads the sentence above instead
            )
        }
        val description = when {
            ms > 0 -> stringResource(R.string.timing_described_later, ms)
            ms < 0 -> stringResource(R.string.timing_described_earlier, -ms)
            else -> stringResource(R.string.timing_described_zero)
        }
        TimingSlider(ms.toFloat(), description, onChange = { ms = it }, onDone = { ms = it }, modifier = Modifier.fillMaxWidth())
        Text(Timing.label(ms), color = Cream, style = ReedText.mono.copy(fontSize = 12.sp, letterSpacing = 0.1.em, fontWeight = FontWeight.Normal),
            modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 2.dp, bottom = 18.dp).testTag(PULSE_VALUE_TAG))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            PanelTextButton(stringResource(R.string.pulse_cancel), onCancel)
            CreamButton(stringResource(R.string.pulse_save), { onSave(ms) })
        }
    }
}

const val PULSE_PANEL_TAG = "pulse-panel"
const val PULSE_DOT_TAG = "pulse-dot"
const val PULSE_VALUE_TAG = "pulse-value"
const val PULSE_OUTPUT_TAG = "pulse-output"
