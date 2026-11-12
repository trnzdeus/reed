package com.trnzdeus.reed.book

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trnzdeus.reed.R
import com.trnzdeus.reed.ui.CreamButton
import com.trnzdeus.reed.ui.PanelTextButton
import com.trnzdeus.reed.ui.theme.Cream
import com.trnzdeus.reed.ui.theme.Literata
import com.trnzdeus.reed.ui.theme.Manrope
import com.trnzdeus.reed.ui.theme.PanelLine
import com.trnzdeus.reed.ui.theme.PanelMuted
import com.trnzdeus.reed.ui.theme.PanelTrack

/**
 * The Note panel's content (design v4.3): the highlighted text as an italic quote (at most 3 lines), a text box
 * "Add a note…" (it takes the keyboard straight away; the panel rises above it), "Remove highlight" and a cream "Save".
 * Saving an empty note keeps just the highlight. [key] = which highlight, so its own note is shown when it changes.
 */
@Composable
fun NotePanelContent(key: Long, quote: String, note: String?, onSave: (String) -> Unit, onRemove: () -> Unit, active: Boolean = true) {
    var text by rememberSaveable(key) { mutableStateOf(note.orEmpty()) }
    val focus = remember { FocusRequester() }
    // The keyboard only comes up when the panel opens (it's kept built, hidden, the rest of the time)
    LaunchedEffect(key, active) { if (active) runCatching { focus.requestFocus() } }
    Column {
        Text(
            "“$quote”",
            color = PanelMuted,
            fontFamily = Literata,
            fontStyle = FontStyle.Italic,
            fontSize = 15.sp,
            lineHeight = 21.sp,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(bottom = 14.dp).testTag(NOTE_QUOTE_TAG),
        )
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 96.dp)
                .background(PanelTrack, RoundedCornerShape(16.dp))
                .border(1.dp, PanelLine, RoundedCornerShape(16.dp))
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            if (text.isEmpty()) Text(stringResource(R.string.note_placeholder), color = PanelMuted, fontFamily = Manrope, fontSize = 15.sp)
            BasicTextField(
                value = text,
                onValueChange = { text = it },
                textStyle = TextStyle(color = Cream, fontFamily = Manrope, fontSize = 15.sp, lineHeight = 21.sp),
                cursorBrush = SolidColor(Cream),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                enabled = active,
                modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag(NOTE_FIELD_TAG),
            )
        }
        Spacer(Modifier.padding(top = 14.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            PanelTextButton(stringResource(R.string.note_remove_highlight), onRemove)
            CreamButton(stringResource(R.string.note_save), { onSave(text) })
        }
    }
}

const val NOTE_FIELD_TAG = "note-field"
const val NOTE_QUOTE_TAG = "note-quote"
