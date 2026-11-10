package com.trnzdeus.reed.library

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trnzdeus.reed.R
import com.trnzdeus.reed.book.Panel
import com.trnzdeus.reed.ui.theme.Cream
import com.trnzdeus.reed.ui.theme.DarkSurface
import com.trnzdeus.reed.ui.theme.Manrope

/** The tag of the "?" button that opens the import help (for tests). */
const val IMPORT_HELP_TAG = "import-help"

/**
 * Step 2 of import, in the dark slide-up panel: "Book chosen: … Now choose the audiobook", with Cancel, Choose audio and
 * a small "?" that opens "Which files work". The help opens by itself the first time ([ImportUiState.ChooseAudio.helpFirst]);
 * "Got it" (or Back) goes back to choosing the audio. Back or a tap outside otherwise cancels the import.
 */
@Composable
fun BoxScope.ChooseAudioPanel(
    state: ImportUiState.ChooseAudio?,
    onChooseAudio: () -> Unit,
    onCancel: () -> Unit,
    onHelpSeen: () -> Unit,
) {
    // Keeps the last text while the panel slides away
    var last by remember { mutableStateOf<ImportUiState.ChooseAudio?>(null) }
    if (state != null) last = state
    var askedForHelp by remember { mutableStateOf(false) }
    LaunchedEffect(state == null) { if (state == null) askedForHelp = false }
    val shown = last ?: return
    val help = shown.helpFirst || askedForHelp
    val closeHelp = {
        askedForHelp = false
        if (shown.helpFirst) onHelpSeen()
    }
    BackHandler(enabled = state != null) { if (help) closeHelp() else onCancel() }

    Panel(
        visible = state != null,
        title = stringResource(if (help) R.string.import_help_title else R.string.import_choose_audio_title),
        onDismiss = { if (help) closeHelp() else onCancel() },
    ) {
        if (help) ImportHelp(onDone = closeHelp) else ChooseAudioContent(shown, onAskHelp = { askedForHelp = true }, onChooseAudio, onCancel)
    }
}

@Composable
private fun ChooseAudioContent(state: ImportUiState.ChooseAudio, onAskHelp: () -> Unit, onChooseAudio: () -> Unit, onCancel: () -> Unit) {
    val body = if (state.author.isNotBlank()) stringResource(R.string.import_choose_audio_body, state.title, state.author)
        else stringResource(R.string.import_choose_audio_body_no_author, state.title)
    Text(body, color = PanelSecondary, fontFamily = Manrope, fontSize = 15.sp, lineHeight = 22.sp)
    Spacer(Modifier.height(22.dp))
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        HelpButton(onAskHelp)
        Spacer(Modifier.weight(1f))
        TextButton48(stringResource(R.string.import_cancel), onCancel)
        Spacer(Modifier.width(12.dp))
        CreamPill(stringResource(R.string.import_choose_audio_button), onChooseAudio)
    }
}

/** "Which files work": five short rules, then "Got it". */
@Composable
private fun ImportHelp(onDone: () -> Unit) {
    val points = listOf(
        R.string.import_help_same_book, R.string.import_help_unabridged, R.string.import_help_drm_free,
        R.string.import_help_parts, R.string.import_help_omnibus,
    )
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        points.forEach { point ->
            Row {
                Box(Modifier.padding(top = 9.dp, end = 12.dp).size(5.dp).background(Cream, CircleShape))
                Text(stringResource(point), color = PanelSecondary, fontFamily = Manrope, fontSize = 15.sp, lineHeight = 22.sp)
            }
        }
    }
    Spacer(Modifier.height(22.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        CreamPill(stringResource(R.string.import_help_done), onDone)
    }
}

/** A small "?" in a thin cream ring; the touch target is 48 dp. */
@Composable
private fun HelpButton(onClick: () -> Unit) {
    val label = stringResource(R.string.import_help_open)
    Box(
        Modifier
            .size(48.dp)
            .testTag(IMPORT_HELP_TAG)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(28.dp).border(1.5.dp, PanelSecondary, CircleShape), contentAlignment = Alignment.Center) {
            Text("?", color = Cream, fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        }
    }
}

@Composable
private fun TextButton48(label: String, onClick: () -> Unit) {
    Box(
        Modifier.heightIn(min = 48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = Cream, fontFamily = Manrope, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
    }
}

@Composable
private fun CreamPill(label: String, onClick: () -> Unit) {
    Box(
        Modifier.heightIn(min = 48.dp).clip(CircleShape).background(Cream).clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 22.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = DarkSurface, fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 15.sp)
    }
}
