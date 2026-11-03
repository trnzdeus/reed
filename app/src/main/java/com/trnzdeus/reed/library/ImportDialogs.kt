package com.trnzdeus.reed.library

import android.text.format.Formatter
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.trnzdeus.reed.R

/** Step 2 of import: "Book chosen: “Title” by Author. Now choose its audio." */
@Composable
fun ChooseAudioDialog(title: String, author: String, onChooseAudio: () -> Unit, onCancel: () -> Unit) {
    val body = if (author.isNotBlank()) {
        stringResource(R.string.import_choose_audio_body, title, author)
    } else {
        stringResource(R.string.import_choose_audio_body_no_author, title)
    }
    AlertDialog(
        onDismissRequest = onCancel, // tapping outside or Back = Cancel
        title = { Text(stringResource(R.string.import_choose_audio_title)) },
        text = { Text(body) },
        confirmButton = {
            TextButton(onClick = onChooseAudio) { Text(stringResource(R.string.import_choose_audio_button)) }
        },
        dismissButton = {
            TextButton(onClick = onCancel) { Text(stringResource(R.string.import_cancel)) }
        },
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    )
}

/** "Adding book…" with a progress bar. Can't be closed by accident: only the Cancel button stops it. */
@Composable
fun CopyingDialog(state: ImportUiState.Copying, onCancel: () -> Unit) {
    val context = LocalContext.current
    val total = state.totalBytes
    val fraction = if (total != null && total > 0) (state.copiedBytes.toFloat() / total).coerceIn(0f, 1f) else null

    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        title = { Text(stringResource(R.string.import_copying_title)) },
        text = {
            Column {
                Text(
                    text = stringResource(R.string.import_copying_file, state.fileNumber, state.fileCount, state.fileName),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(16.dp))
                if (fraction != null) {
                    LinearProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.outline,
                        gapSize = 0.dp,
                        drawStopIndicator = {},
                    )
                } else {
                    // Size unknown: a bar that just keeps moving
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.outline,
                    )
                }
                Spacer(Modifier.height(8.dp))
                val copied = Formatter.formatShortFileSize(context, state.copiedBytes)
                Text(
                    text = if (total != null) {
                        stringResource(R.string.import_copying_amount, copied, Formatter.formatShortFileSize(context, total))
                    } else {
                        stringResource(R.string.import_copying_amount_unknown, copied)
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = stringResource(R.string.import_copying_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onCancel) { Text(stringResource(R.string.import_cancel)) }
        },
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    )
}
