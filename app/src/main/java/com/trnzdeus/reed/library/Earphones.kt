package com.trnzdeus.reed.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.trnzdeus.reed.R
import com.trnzdeus.reed.audio.Profiles
import com.trnzdeus.reed.audio.Timing
import com.trnzdeus.reed.data.OutputProfile
import com.trnzdeus.reed.ui.theme.Cream
import com.trnzdeus.reed.ui.theme.Manrope
import com.trnzdeus.reed.ui.theme.PanelKey
import com.trnzdeus.reed.ui.theme.PanelMuted
import com.trnzdeus.reed.ui.theme.ReedText
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * One row of Settings → Earphones: an earphone profile and its Timing value. [removable]: not the speaker or wired.
 * [bluetooth]: a Bluetooth profile (it gets "Check timing…"); [connected]: the output in use now (Step 37).
 */
data class EarphoneRow(
    val key: String,
    val name: String,
    val offsetMs: Int,
    val lastUsedAt: Long,
    val removable: Boolean,
    val bluetooth: Boolean = false,
    val connected: Boolean = false,
)

/**
 * The rows of Settings → Earphones (design v4.5): the phone speaker and wired earphones always (0 until set), then every
 * other saved profile, most recently used first.
 */
fun earphoneRows(profiles: List<OutputProfile>, currentKey: String? = null): List<EarphoneRow> {
    val byKey = profiles.associateBy { it.key }
    fun fixed(key: String, name: String) = byKey[key].let { EarphoneRow(key, it?.name ?: name, it?.offsetMs ?: 0, it?.lastUsedAt ?: 0, false) }
    val others = profiles.filter { it.key !in Profiles.FIXED }
        .sortedWith(compareByDescending<OutputProfile> { it.lastUsedAt }.thenBy { it.name.orEmpty().lowercase() })
        .map {
            EarphoneRow(it.key, it.name ?: it.key, it.offsetMs, it.lastUsedAt, true,
                bluetooth = it.key == Profiles.BLUETOOTH || it.key.startsWith("bt:"))
        }
    return (listOf(fixed(Profiles.SPEAKER, "Phone speaker"), fixed(Profiles.WIRED, "Wired")) + others)
        .map { it.copy(connected = it.key == currentKey) }
}

/** "12 NOV" (the day a profile was last used, in mono capitals); null if never used. */
fun lastUsedDay(at: Long, locale: Locale = Locale.getDefault(), zone: ZoneId = ZoneId.systemDefault()): String? =
    if (at <= 0) null
    else DateTimeFormatter.ofPattern("d MMM", locale).format(Instant.ofEpochMilli(at).atZone(zone)).replace(".", "").uppercase(locale)

/** Settings → "Earphones": one row per profile (name, mono value, mono "LAST USED 12 NOV", × to remove). */
@Composable
fun EarphonesSection(rows: List<EarphoneRow>, onRemove: (key: String) -> Unit, onCheckTiming: () -> Unit = {}) {
    Column(Modifier.testTag(EARPHONES_TAG)) {
        rows.forEach { row -> EarphoneRowView(row, onRemove, onCheckTiming) }
        Text(stringResource(R.string.earphones_caption), color = PanelMuted, fontFamily = Manrope, fontSize = 12.5.sp,
            modifier = Modifier.padding(top = 4.dp))
    }
}

@Composable
private fun EarphoneRowView(row: EarphoneRow, onRemove: (String) -> Unit, onCheckTiming: () -> Unit) {
    val mono = ReedText.mono.copy(fontSize = 10.5.sp, letterSpacing = 0.12.em, fontWeight = FontWeight.Normal)
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag(EARPHONE_ROW_TAG), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            Text(row.name, color = Cream, fontFamily = Manrope, fontWeight = FontWeight.SemiBold, fontSize = 14.5.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            lastUsedDay(row.lastUsedAt)?.let {
                Text(stringResource(R.string.earphones_last_used, it).uppercase(), color = PanelKey, style = mono, modifier = Modifier.padding(top = 2.dp))
            }
            // "Match the pulse" (Step 37): the clicks play through the output connected now, so only its row can check
            if (row.bluetooth) {
                val notConnected = stringResource(R.string.pulse_not_connected)
                val label = stringResource(R.string.pulse_check_timing)
                Box(
                    Modifier
                        .heightIn(min = 48.dp)
                        .clip(CircleShape)
                        .clickable(enabled = row.connected, role = Role.Button, onClick = onCheckTiming)
                        .semantics { if (!row.connected) contentDescription = "$label, $notConnected" }
                        .padding(end = 12.dp)
                        .testTag(EARPHONE_CHECK_TAG),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text(label, color = if (row.connected) Cream else PanelKey, fontFamily = Manrope, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                }
            }
        }
        Text(Timing.label(row.offsetMs), color = Cream, style = mono, modifier = Modifier.padding(horizontal = 8.dp))
        val removeLabel = stringResource(R.string.earphones_remove, row.name)
        if (row.removable) {
            Box(
                Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button) { onRemove(row.key) }
                    .semantics { contentDescription = removeLabel }
                    .testTag(EARPHONE_REMOVE_TAG),
                contentAlignment = Alignment.Center,
            ) { Text("×", color = PanelMuted, fontFamily = Manrope, fontSize = 20.sp) }
        } else {
            Box(Modifier.width(48.dp)) // keeps the values in one column
        }
    }
}

const val EARPHONES_TAG = "earphones"
const val EARPHONE_ROW_TAG = "earphone-row"
const val EARPHONE_REMOVE_TAG = "earphone-remove"
const val EARPHONE_CHECK_TAG = "earphone-check"
