package com.trnzdeus.reed.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trnzdeus.reed.R
import com.trnzdeus.reed.ui.DarkMenu
import com.trnzdeus.reed.ui.MenuAction
import com.trnzdeus.reed.ui.MonoLabel
import com.trnzdeus.reed.ui.PanelTextButton
import com.trnzdeus.reed.ui.theme.Cream
import com.trnzdeus.reed.ui.theme.Manrope
import com.trnzdeus.reed.ui.theme.PanelMuted

/** W10: one row of Settings → Sync reports. */
data class SyncReportRow(
    val id: Long,
    val bookId: String,
    val title: String,
    /** "CH 07 · 6 DEC · HIGHLIGHT AHEAD". */
    val line: String,
    /** "FIXED ON PHONE" / "STILL WRONG" / "EXPORTED". */
    val status: String,
    val fixed: Boolean,
    /** "LOGGING ON · UNTIL 20 DEC", or null when the book's logging is off. */
    val logging: String?,
)

/** W10: the section's words that the ViewModel puts in its message line (strings.xml). */
data class ReportWords(val deleted: String, val exported: String, val exportFailed: String)

/** "6 DEC" (the rows' mono dates). */
object ReportDates {
    fun day(ms: Long): String =
        java.text.SimpleDateFormat("d MMM", java.util.Locale.UK).format(java.util.Date(ms)).uppercase(java.util.Locale.UK)
}

/** W10: the Library's report actions (from LibraryViewModel). */
class LibrarySyncReportActions(
    /** Moves the book's page and audio to the report's place, then [open]s it. */
    val onOpen: (SyncReportRow, open: (LibraryBook) -> Unit) -> Unit = { _, _ -> },
    val onFixed: (SyncReportRow, fixed: Boolean) -> Unit = { _, _ -> },
    val onLogging: (SyncReportRow, on: Boolean) -> Unit = { _, _ -> },
    val onDelete: (SyncReportRow) -> Unit = {},
    val onUndoDelete: () -> Unit = {},
    val onExport: () -> Unit = {},
    /** A book's detailed logging: true / false, or null when it can't log (not an ebook + audiobook). */
    val logging: (bookId: String) -> Boolean? = { null },
    val setLogging: (bookId: String, on: Boolean) -> Unit = { _, _ -> },
)

/** W10: what the Settings section shows and does. */
class SyncReportsActions(
    val onOpen: (SyncReportRow) -> Unit = {},
    val onFixed: (SyncReportRow, fixed: Boolean) -> Unit = { _, _ -> },
    val onLogging: (SyncReportRow, on: Boolean) -> Unit = { _, _ -> },
    val onDelete: (SyncReportRow) -> Unit = {},
    val onUndoDelete: () -> Unit = {},
    val onExport: () -> Unit = {},
)

/**
 * Settings → "Sync reports" (design.md "Sync problem reports"): one row per report (newest first), tap → the small dark
 * menu; under the list "Export reports" and its mono note. [message]: the last export's / delete's line (with Undo for a
 * delete), shown under the button inside the panel (the panel covers the toast).
 */
@Composable
fun SyncReportsSection(rows: List<SyncReportRow>, message: Pair<String, Boolean>?, actions: SyncReportsActions) {
    var menu by remember { mutableStateOf<Pair<SyncReportRow, Offset>?>(null) }
    Column(Modifier.testTag(SYNC_REPORTS_TAG)) {
        if (rows.isEmpty()) {
            Text(stringResource(R.string.sync_reports_empty), color = PanelMuted, fontFamily = Manrope, fontSize = 12.5.sp,
                modifier = Modifier.padding(top = 6.dp))
        }
        for (row in rows) {
            var centre by remember(row.id) { mutableStateOf(Offset.Zero) }
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .onGloballyPositioned { centre = it.boundsInWindow().center }
                    .clickable { menu = row to centre }
                    .testTag("$SYNC_REPORT_ROW_TAG-${row.id}")
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(row.title, color = Cream, fontFamily = Manrope, fontWeight = FontWeight.SemiBold, fontSize = 14.5.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    MonoLabel(row.line)
                    row.logging?.let { MonoLabel(it) }
                }
                MonoLabel(row.status, Modifier.padding(start = 10.dp), color = PanelMuted)
            }
        }
        // (as "Check timing…": the text button's own padding sits outside the column's edge)
        PanelTextButton(stringResource(R.string.sync_reports_export), actions.onExport,
            Modifier.offset(x = (-14).dp).padding(top = 4.dp).testTag(SYNC_REPORTS_EXPORT_TAG))
        MonoLabel(stringResource(R.string.sync_reports_export_note))
        message?.let { (text, undo) ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.testTag(SYNC_REPORTS_MESSAGE_TAG)) {
                MonoLabel(text.uppercase(), Modifier.weight(1f))
                if (undo) PanelTextButton(stringResource(R.string.toast_undo), actions.onUndoDelete)
            }
        }
    }
    menu?.let { (row, at) ->
        val items = listOf(
            MenuAction(stringResource(R.string.sync_reports_open)) { actions.onOpen(row) },
            if (row.fixed) MenuAction(stringResource(R.string.sync_reports_still_wrong)) { actions.onFixed(row, false) }
            else MenuAction(stringResource(R.string.sync_reports_mark_fixed)) { actions.onFixed(row, true) },
            if (row.logging != null) MenuAction(stringResource(R.string.sync_reports_logging_on)) { actions.onLogging(row, false) }
            else MenuAction(stringResource(R.string.sync_reports_logging_off)) { actions.onLogging(row, true) },
            MenuAction(stringResource(R.string.sync_reports_delete)) { actions.onDelete(row) },
        )
        DarkMenu(at, items, onDismiss = { menu = null }, overDarkPanel = true)
    }
}

const val SYNC_REPORTS_TAG = "SyncReports"
const val SYNC_REPORT_ROW_TAG = "SyncReportRow"
const val SYNC_REPORTS_EXPORT_TAG = "SyncReportsExport"
const val SYNC_REPORTS_MESSAGE_TAG = "SyncReportsMessage"
