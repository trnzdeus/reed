package com.trnzdeus.reed.book

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trnzdeus.reed.R
import com.trnzdeus.reed.library.PickedAudio
import com.trnzdeus.reed.library.audioDetail
import com.trnzdeus.reed.ui.CreamButton
import com.trnzdeus.reed.ui.DarkCheckbox
import com.trnzdeus.reed.ui.MonoLabel
import com.trnzdeus.reed.ui.PanelTextButton
import com.trnzdeus.reed.ui.theme.Cream
import com.trnzdeus.reed.ui.theme.Manrope
import com.trnzdeus.reed.ui.theme.PanelMuted

const val JOIN_PANEL_JOIN_TAG = "join-panel-join"

/**
 * Step 43 (design.md "Pair later"): the dark confirm panel after the other half was picked. Title "Add the audiobook" /
 * "Add the ebook"; the picked file(s) as a row with a cream check (tap it to choose again); one plain sentence, which
 * becomes the mismatch note when the titles clearly differ (Join still works: it's never a block); Cancel and a cream
 * Join. While copying, Join shows how far it's got and only Cancel can be tapped (it deletes what was copied).
 */
@Composable
fun BoxScope.JoinPanel(join: JoinUi?, onChooseAgain: (JoinHalf) -> Unit, onCancel: () -> Unit, onJoin: () -> Unit) {
    // Keeps the last panel while it slides away
    var last by remember { mutableStateOf(join) }
    if (join != null) last = join
    val shown = last ?: return
    BackHandler(enabled = join != null, onBack = onCancel)
    val context = LocalContext.current
    val title = stringResource(if (shown.adding == JoinHalf.AUDIOBOOK) R.string.join_title_audiobook else R.string.join_title_ebook)
    Panel(join != null, title, onDismiss = { if (shown.copying == null) onCancel() }) {
        val copying = shown.copying != null
        // The picked file: a row with a cream check; tap it to choose again
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .clip(RoundedCornerShape(18.dp))
                .border(1.5.dp, Cream, RoundedCornerShape(18.dp))
                .clickable(enabled = !copying, role = Role.Button, onClickLabel = stringResource(R.string.join_choose_again)) { onChooseAgain(shown.adding) }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                val name = if (shown.adding == JoinHalf.AUDIOBOOK) audioDetail(context, PickedAudio(shown.fileCount, shown.fileName, shown.totalMs)) else shown.fileName
                Text(name, color = Cream, fontFamily = Manrope, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                MonoLabel(stringResource(R.string.join_choose_again), Modifier.padding(top = 4.dp))
            }
            Spacer(Modifier.width(12.dp))
            DarkCheckbox(checked = true)
        }
        // The plain sentence, or the note that the titles clearly differ
        val sentence = shown.mismatchTitle?.let { stringResource(R.string.join_mismatch, it) }
            ?: stringResource(if (shown.adding == JoinHalf.AUDIOBOOK) R.string.join_body_audiobook else R.string.join_body_ebook)
        Text(sentence, color = PanelMuted, fontFamily = Manrope, fontSize = 15.sp, lineHeight = 22.sp, modifier = Modifier.padding(top = 18.dp, bottom = 22.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            PanelTextButton(stringResource(R.string.join_cancel), onCancel)
            val label = shown.copying?.let { stringResource(R.string.join_copying, (it * 100).toInt()) } ?: stringResource(R.string.join_join)
            CreamButton(label, onClick = onJoin, enabled = !copying, modifier = Modifier.testTag(JOIN_PANEL_JOIN_TAG))
        }
    }
}

