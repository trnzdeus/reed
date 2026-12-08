package com.trnzdeus.reed.book

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trnzdeus.reed.R
import com.trnzdeus.reed.audio.sync.NarratorHere
import com.trnzdeus.reed.epub.SentenceId
import com.trnzdeus.reed.ui.CreamButton
import com.trnzdeus.reed.ui.PanelTextButton
import com.trnzdeus.reed.ui.theme.Manrope
import com.trnzdeus.reed.ui.theme.PanelMuted

const val MOVE_SYNC_PANEL_MOVE_TAG = "move-sync-panel-move"

/** RW2: the question "Move the sync here?" is about this tap: what it would do, the sentence and the voice's audio time. */
data class MoveSyncAsk(val plan: NarratorHere.Plan, val sentence: SentenceId, val atMs: Long)

/**
 * RW2 (design.md "Narrator is here", version 2): the dark confirm panel (the style of the pair-later one) for a "Narrator
 * is here" tap far from where Reed expects the narrator, or in another chapter than the audio's. [thought] and [here] are
 * the chapters as the reader sees them ("chapter 2", or a name). The words live in strings.xml (move_sync_*): a CHOICE
 * Terry hasn't seen yet.
 */
@Composable
fun BoxScope.MoveSyncPanel(ask: MoveSyncAsk?, thought: String, here: String?, onCancel: () -> Unit, onMove: () -> Unit) {
    // Keeps the last question while the panel slides away
    var last by remember { mutableStateOf(ask) }
    if (ask != null) last = ask
    val shown = last ?: return
    BackHandler(enabled = ask != null, onBack = onCancel)
    Panel(ask != null, stringResource(R.string.move_sync_title), onDismiss = onCancel) {
        val sentence = when {
            shown.plan.sentenceChapter == shown.plan.playingChapter -> stringResource(R.string.move_sync_body_same, thought)
            here != null -> stringResource(R.string.move_sync_body, thought, here)
            else -> stringResource(R.string.move_sync_body_unpaired, thought)
        }
        Text(sentence, color = PanelMuted, fontFamily = Manrope, fontSize = 15.sp, lineHeight = 22.sp, modifier = Modifier.padding(top = 4.dp, bottom = 22.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            PanelTextButton(stringResource(R.string.move_sync_cancel), onCancel)
            CreamButton(stringResource(R.string.move_sync_move), onClick = onMove, modifier = Modifier.testTag(MOVE_SYNC_PANEL_MOVE_TAG))
        }
    }
}
