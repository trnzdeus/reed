package com.trnzdeus.reed.book

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trnzdeus.reed.R
import com.trnzdeus.reed.audio.sync.SyncFixer
import com.trnzdeus.reed.data.SyncReportChoice
import com.trnzdeus.reed.ui.CreamButton
import com.trnzdeus.reed.ui.MonoLabel
import com.trnzdeus.reed.ui.PanelTextButton
import com.trnzdeus.reed.ui.theme.Cream
import com.trnzdeus.reed.ui.theme.Manrope
import com.trnzdeus.reed.ui.theme.PanelKey
import com.trnzdeus.reed.ui.theme.PanelLine
import com.trnzdeus.reed.ui.theme.PanelMuted
import com.trnzdeus.reed.ui.theme.PanelTrack

/**
 * W10: what the Book screen needs for sync problem reports (design.md "Sync problem reports"). Null on a book that isn't
 * an ebook + audiobook (nothing is synced there).
 */
class SyncReportHooks(
    /** The fix running now (the panel's mono progress line). */
    val progress: kotlinx.coroutines.flow.StateFlow<SyncFixer.Progress?>,
    /** A finished fix (the toast); [consumeDone] once shown. */
    val done: kotlinx.coroutines.flow.StateFlow<SyncFixer.Done?>,
    val consumeDone: () -> Unit,
    /** Saves the report and starts "Try a fix". */
    val submit: (audioChapter: Int, choice: SyncReportChoice, note: String, audioMs: Long?, at: com.trnzdeus.reed.epub.SentenceId?) -> Unit,
    /** "Still wrong" (tapped = "Tap" for ahead / behind) on the toast. */
    val stillWrong: (reportId: Long, tapped: Boolean) -> Unit,
    /** A "Narrator is here" made from the tap-to-lock pill (counted in the report). */
    val tapped: (reportId: Long) -> Unit,
)

/** The report panel: "CH 07 · 1:24:05", four options, a note, Cancel and "Try a fix" (or the fix's progress). */
@Composable
fun SyncReportPanelContent(
    /** The report's key (a new panel opening starts empty). */
    key: Long,
    /** "CH 07 · 1:24:05". */
    where: String,
    progress: SyncFixer.Progress?,
    onCancel: () -> Unit,
    onTryFix: (SyncReportChoice, String) -> Unit,
) {
    var choice by rememberSaveable(key) { mutableStateOf<SyncReportChoice?>(null) }
    var note by rememberSaveable(key) { mutableStateOf("") }
    Column {
        MonoLabel(where.uppercase(), Modifier.padding(bottom = 14.dp).testTag(REPORT_WHERE_TAG))
        if (progress != null) {
            // The fix is working: one mono line over the Chapters panel's thin preparing line; the panel may be closed
            val line = when (progress.step) {
                SyncFixer.Step.LISTENING -> stringResource(R.string.report_listening)
                SyncFixer.Step.REPAIRING -> stringResource(R.string.report_repairing)
                SyncFixer.Step.RESYNCING -> stringResource(R.string.report_resyncing, progress.audioChapter + 1)
            }
            MonoLabel(line, Modifier.testTag(REPORT_PROGRESS_TAG))
            val p = when (progress.step) { SyncFixer.Step.LISTENING -> 0.25f; SyncFixer.Step.REPAIRING -> 0.5f; SyncFixer.Step.RESYNCING -> 0.75f }
            Box(
                Modifier.padding(top = 10.dp).fillMaxWidth().height(1.5.dp).clip(RoundedCornerShape(1.dp)).background(PanelTrack)
                    .drawBehind { drawRect(PanelKey, size = Size(size.width * p, size.height)) },
            )
            Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.End) {
                PanelTextButton(stringResource(R.string.report_close), onCancel)
            }
            return@Column
        }
        Text(stringResource(R.string.report_whats_wrong), color = PanelMuted, fontFamily = Manrope, fontSize = 13.sp, modifier = Modifier.padding(bottom = 8.dp))
        val options = listOf(
            SyncReportChoice.AHEAD to R.string.report_ahead,
            SyncReportChoice.BEHIND to R.string.report_behind,
            SyncReportChoice.WRONG_TEXT to R.string.report_wrong_text,
            SyncReportChoice.OTHER to R.string.report_other,
        )
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((c, label) in options) OptionRow(stringResource(label), chosen = choice == c, tag = "$REPORT_OPTION_TAG-${c.code}") { choice = c }
        }
        Box(
            Modifier
                .padding(top = 12.dp)
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .background(PanelTrack, RoundedCornerShape(16.dp))
                .border(1.dp, PanelLine, RoundedCornerShape(16.dp))
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            if (note.isEmpty()) Text(stringResource(R.string.report_note_placeholder), color = PanelMuted, fontFamily = Manrope, fontSize = 15.sp)
            BasicTextField(
                value = note,
                onValueChange = { note = it.take(1000) },
                textStyle = TextStyle(color = Cream, fontFamily = Manrope, fontSize = 15.sp),
                cursorBrush = SolidColor(Cream),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth().testTag(REPORT_NOTE_TAG),
            )
        }
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            PanelTextButton(stringResource(R.string.report_cancel), onCancel)
            Spacer(Modifier.weight(1f))
            CreamButton(stringResource(R.string.report_try_fix), onClick = { choice?.let { onTryFix(it, note.trim()) } },
                enabled = choice != null, modifier = Modifier.testTag(REPORT_TRY_TAG))
        }
    }
}

/** One choice: the night background, 18 dp corners, a cream outline on the chosen one (as the Add a book rows). */
@Composable
private fun OptionRow(label: String, chosen: Boolean, tag: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(PanelTrack)
            .then(if (chosen) Modifier.border(1.5.dp, Cream, shape) else Modifier)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { selected = chosen }
            .testTag(tag)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(label, color = Cream, fontFamily = Manrope, fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Medium, fontSize = 14.5.sp)
    }
}

/** "Tap the sentence the narrator is reading" with Cancel, above the player (like "Back to narrator"). */
@Composable
fun TapToLockPill(onCancel: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .padding(horizontal = 16.dp)
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(50))
            .background(com.trnzdeus.reed.ui.theme.DarkSurface)
            .padding(start = 18.dp, end = 4.dp)
            .testTag(TAP_TO_LOCK_TAG),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.report_tap_sentence), color = Cream, fontFamily = Manrope, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
            modifier = Modifier.weight(1f, fill = false))
        Spacer(Modifier.width(4.dp))
        PanelTextButton(stringResource(R.string.report_cancel), onCancel)
    }
}

const val REPORT_WHERE_TAG = "ReportWhere"
const val REPORT_PROGRESS_TAG = "ReportProgress"
const val REPORT_OPTION_TAG = "ReportOption"
const val REPORT_NOTE_TAG = "ReportNote"
const val REPORT_TRY_TAG = "ReportTryFix"
const val TAP_TO_LOCK_TAG = "TapToLock"
const val SYNC_LOOKS_WRONG_TAG = "SyncLooksWrong"
