package com.trnzdeus.reed.reader

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trnzdeus.reed.R
import com.trnzdeus.reed.data.ReaderSettings
import com.trnzdeus.reed.data.ReadingTheme
import com.trnzdeus.reed.ui.theme.readingColorScheme

/** The small "Aa" panel: text size and reading theme. Changes apply straight away, behind the panel. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReadingSettingsSheet(
    settings: ReaderSettings,
    theme: ReadingTheme,
    onTextSizeStep: (step: Int) -> Unit,
    onTheme: (ReadingTheme) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 32.dp)) {
            Text(
                text = stringResource(R.string.reader_settings),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(20.dp))

            // Text size: A−  18  A+
            Text(stringResource(R.string.reader_text_size), style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            val sizes = ReaderSettings.TEXT_SIZES
            Row(verticalAlignment = Alignment.CenterVertically) {
                val smaller = stringResource(R.string.reader_text_smaller)
                val bigger = stringResource(R.string.reader_text_bigger)
                OutlinedButton(
                    onClick = { onTextSizeStep(-1) },
                    enabled = settings.textSizeSp > sizes.first(),
                    modifier = Modifier.semantics { contentDescription = smaller },
                ) { Text("A−", fontSize = 14.sp, fontFamily = FontFamily.Serif) }
                Text(
                    text = settings.textSizeSp.toString(),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.width(64.dp).padding(horizontal = 8.dp),
                    textAlign = TextAlign.Center,
                )
                OutlinedButton(
                    onClick = { onTextSizeStep(+1) },
                    enabled = settings.textSizeSp < sizes.last(),
                    modifier = Modifier.semantics { contentDescription = bigger },
                ) { Text("A+", fontSize = 20.sp, fontFamily = FontFamily.Serif) }
            }
            Spacer(Modifier.height(24.dp))

            // Theme: three swatches, each drawn in its own colours
            Text(stringResource(R.string.reader_theme), style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ReadingTheme.entries.forEach { option ->
                    ThemeSwatch(option, selected = option == theme, onClick = { onTheme(option) })
                }
            }
        }
    }
}

@Composable
private fun ThemeSwatch(option: ReadingTheme, selected: Boolean, onClick: () -> Unit) {
    val colors = readingColorScheme(option)
    val name = stringResource(
        when (option) {
            ReadingTheme.PAPER -> R.string.reader_theme_paper
            ReadingTheme.SEPIA -> R.string.reader_theme_sepia
            ReadingTheme.NIGHT -> R.string.reader_theme_night
        },
    )
    val shape = RoundedCornerShape(12.dp)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(width = 76.dp, height = 56.dp)
                .clip(shape)
                .background(colors.background)
                .border(
                    if (selected) BorderStroke(3.dp, MaterialTheme.colorScheme.primary)
                    else BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    shape,
                )
                .clickable(onClick = onClick)
                .semantics {
                    role = Role.RadioButton
                    this.selected = selected
                    contentDescription = name
                },
        ) {
            Text("Aa", color = colors.onBackground, fontFamily = FontFamily.Serif, fontSize = 20.sp)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = name,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
