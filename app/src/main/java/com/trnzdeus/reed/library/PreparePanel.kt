package com.trnzdeus.reed.library

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trnzdeus.reed.R
import com.trnzdeus.reed.book.Panel
import com.trnzdeus.reed.data.PrepareMode
import com.trnzdeus.reed.data.PrepareSettings
import com.trnzdeus.reed.ui.CreamButton
import com.trnzdeus.reed.ui.DarkSegmented
import com.trnzdeus.reed.ui.DarkSwitchRow
import com.trnzdeus.reed.ui.MonoLabel
import com.trnzdeus.reed.ui.theme.Cream
import com.trnzdeus.reed.ui.theme.Manrope
import com.trnzdeus.reed.ui.theme.PanelKey
import com.trnzdeus.reed.ui.theme.PanelMuted

/**
 * Asked once (design.md "Preparing books"), after the first import since Step 31: "How should Reed prepare your books?"
 * Two large option rows, the two battery switches, a mono note and Done. Back or a tap outside count as Done.
 * [bookId] the book just imported (null = not asking).
 */
@Composable
fun BoxScope.AskPreparePanel(bookId: String?, current: PrepareSettings, onDone: (PrepareSettings) -> Unit) {
    var choice by remember(bookId) { mutableStateOf(current) }
    val done = { onDone(choice) }
    BackHandler(enabled = bookId != null, onBack = done)
    Panel(bookId != null, stringResource(R.string.prepare_ask_title), onDismiss = done) {
        Column(Modifier.selectableGroup()) {
            OptionRow(
                stringResource(R.string.prepare_auto), stringResource(R.string.prepare_auto_caption),
                selected = choice.defaultMode == PrepareMode.AUTOMATIC,
            ) { choice = choice.copy(defaultMode = PrepareMode.AUTOMATIC) }
            OptionRow(
                stringResource(R.string.prepare_pick), stringResource(R.string.prepare_pick_caption),
                selected = choice.defaultMode == PrepareMode.PICK,
            ) { choice = choice.copy(defaultMode = PrepareMode.PICK) }
        }
        BatterySwitches(choice, onChange = { choice = it }, Modifier.padding(top = 8.dp))
        MonoLabel(stringResource(R.string.prepare_change_later), Modifier.padding(top = 14.dp, bottom = 14.dp))
        CreamButton(stringResource(R.string.prepare_done), onClick = done, modifier = Modifier.fillMaxWidth())
    }
}

/**
 * Settings (tap the Reed glyph circle in the Library): the same dark slide-up panel as Aa. Sections "Preparing books",
 * "Earphones" (Step 36: the Timing value of each audio output) and the dictionary's credit. It scrolls when it's long.
 */
@Composable
fun BoxScope.SettingsPanel(
    visible: Boolean,
    settings: PrepareSettings,
    onChange: (PrepareSettings) -> Unit,
    onDismiss: () -> Unit,
    earphones: List<EarphoneRow> = emptyList(),
    onRemoveEarphones: (key: String) -> Unit = {},
    onCheckTiming: () -> Unit = {},
    /** W10: Settings → Sync reports (null hides the section). */
    syncReports: List<SyncReportRow>? = null,
    syncReportsMessage: Pair<String, Boolean>? = null,
    syncReportsActions: SyncReportsActions = SyncReportsActions(),
) {
    BackHandler(enabled = visible, onBack = onDismiss)
    Panel(visible, stringResource(R.string.settings), onDismiss = onDismiss) {
      androidx.compose.foundation.layout.Column(
          Modifier.heightIn(max = 560.dp).verticalScroll(androidx.compose.foundation.rememberScrollState()),
      ) {
        MonoLabel(stringResource(R.string.settings_preparing), Modifier.padding(bottom = 10.dp))
        DarkSegmented(
            options = PrepareMode.entries,
            selected = settings.defaultMode,
            label = { stringResource(if (it == PrepareMode.AUTOMATIC) R.string.settings_mode_auto else R.string.settings_mode_pick) },
            onSelect = { onChange(settings.copy(defaultMode = it)) },
            modifier = Modifier.fillMaxWidth(),
        )
        Text(stringResource(R.string.settings_mode_caption), color = PanelMuted, fontFamily = Manrope, fontSize = 12.5.sp,
            modifier = Modifier.padding(top = 8.dp, bottom = 10.dp))
        BatterySwitches(settings, onChange)
        Text(stringResource(R.string.settings_battery_caption), color = PanelMuted, fontFamily = Manrope, fontSize = 12.5.sp,
            modifier = Modifier.padding(top = 4.dp))
        // Earphone profiles (Step 36)
        MonoLabel(stringResource(R.string.settings_earphones), Modifier.padding(top = 22.dp, bottom = 2.dp))
        EarphonesSection(earphones, onRemoveEarphones, onCheckTiming)
        // W10: sync problem reports (after Earphones)
        if (syncReports != null) {
            MonoLabel(stringResource(R.string.settings_sync_reports), Modifier.padding(top = 22.dp, bottom = 2.dp))
            SyncReportsSection(syncReports, syncReportsMessage, syncReportsActions)
        }
        // The built-in dictionary's sources (Step 34): their licences ask for this credit
        MonoLabel(stringResource(R.string.settings_dictionary), Modifier.padding(top = 22.dp, bottom = 6.dp))
        Text(
            stringResource(R.string.dictionary_credit).uppercase(),
            color = PanelKey,
            style = com.trnzdeus.reed.ui.theme.ReedText.mono.copy(fontSize = 9.5.sp, letterSpacing = 0.1.em, fontWeight = FontWeight.Normal, lineHeight = 14.sp),
            modifier = Modifier.testTag(DICTIONARY_CREDIT_TAG),
        )
        // The speech model (Step 45, landmarks): its licence (CC BY 4.0) asks for this credit, and to say it was changed
        Text(
            stringResource(R.string.speech_model_credit).uppercase(),
            color = PanelKey,
            style = com.trnzdeus.reed.ui.theme.ReedText.mono.copy(fontSize = 9.5.sp, letterSpacing = 0.1.em, fontWeight = FontWeight.Normal, lineHeight = 14.sp),
            modifier = Modifier.padding(top = 6.dp).testTag(SPEECH_CREDIT_TAG),
        )
        // The picture-reading model (Step 52): Apache 2.0 asks for its licence (assets/licenses); credited like the others
        Text(
            stringResource(R.string.ocr_model_credit).uppercase(),
            color = PanelKey,
            style = com.trnzdeus.reed.ui.theme.ReedText.mono.copy(fontSize = 9.5.sp, letterSpacing = 0.1.em, fontWeight = FontWeight.Normal, lineHeight = 14.sp),
            modifier = Modifier.padding(top = 6.dp),
        )
        // The comic-archive reader (Step 49): BSD / 0BSD / bzip2 licences ask for their notices (assets/licenses)
        Text(
            stringResource(R.string.archive_credit).uppercase(),
            color = PanelKey,
            style = com.trnzdeus.reed.ui.theme.ReedText.mono.copy(fontSize = 9.5.sp, letterSpacing = 0.1.em, fontWeight = FontWeight.Normal, lineHeight = 14.sp),
            modifier = Modifier.padding(top = 6.dp).testTag(ARCHIVE_CREDIT_TAG),
        )
      }
    }
}

const val DICTIONARY_CREDIT_TAG = "dictionary-credit"
const val ARCHIVE_CREDIT_TAG = "archive-credit"
const val SPEECH_CREDIT_TAG = "speech-credit"

/** "Only while charging" and "Pause below 20%": the whole app, for preparing in the background only. */
@Composable
fun BatterySwitches(settings: PrepareSettings, onChange: (PrepareSettings) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier) {
        DarkSwitchRow(stringResource(R.string.prepare_only_charging), settings.onlyWhileCharging, { onChange(settings.copy(onlyWhileCharging = it)) })
        DarkSwitchRow(stringResource(R.string.prepare_pause_low), settings.pauseBelow20, { onChange(settings.copy(pauseBelow20 = it)) })
    }
}

/** A large choice: a ring (filled cream when chosen), a title and a muted caption. At least 64 dp tall. */
@Composable
private fun OptionRow(title: String, caption: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .padding(vertical = 4.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) Cream.copy(alpha = 0.08f) else Color.Transparent)
            .border(1.dp, if (selected) Cream.copy(alpha = 0.55f) else PanelKey.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(22.dp).border(1.5.dp, if (selected) Cream else PanelKey, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) Box(Modifier.size(12.dp).background(Cream, CircleShape))
        }
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(title, color = Cream, fontFamily = Manrope, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            Text(caption, color = PanelMuted, fontFamily = Manrope, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 2.dp))
        }
    }
}
