package com.trnzdeus.reed.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trnzdeus.reed.ui.theme.Cream
import com.trnzdeus.reed.ui.theme.DarkSurface
import com.trnzdeus.reed.ui.theme.Manrope
import com.trnzdeus.reed.ui.theme.PanelMuted
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The toast's message right now: one at a time, each for [showMs] (design: ~2.8 s); a new one replaces the old one.
 * Undo runs the message's [Message.onUndo] and hides it.
 */
@Stable
class ToastState(private val scope: CoroutineScope, private val showMs: Long = SHOW_MS) {

    /** What the toast says, and what Undo does (null: no Undo). [id] makes the same text twice a new message. */
    data class Message(val text: String, val onUndo: (() -> Unit)?, val id: Long)

    var current by mutableStateOf<Message?>(null)
        private set
    private var hide: Job? = null
    private var count = 0L

    fun show(text: String, onUndo: (() -> Unit)? = null) {
        hide?.cancel()
        current = Message(text, onUndo, ++count)
        hide = scope.launch {
            delay(showMs)
            current = null
        }
    }

    fun undo() {
        val message = current ?: return
        hide?.cancel()
        current = null
        message.onUndo?.invoke()
    }

    companion object {
        const val SHOW_MS = 2_800L
    }
}

/**
 * A dark toast: "[text] · Undo". It slides and fades in and out; while it leaves it keeps showing its last words.
 * The Book screen's is a pill sized to its words; the Library's (removing a book) spans the width.
 */
@Composable
fun UndoToast(
    text: String?,
    undoLabel: String,
    onUndo: (() -> Unit)?,
    modifier: Modifier = Modifier,
    shape: Shape = CircleShape,
    contentModifier: Modifier = Modifier,
) {
    var last by remember { mutableStateOf<String?>(null) }
    if (text != null) last = text
    AnimatedVisibility(
        visible = text != null,
        enter = fadeIn() + slideInVertically { it / 2 },
        exit = fadeOut() + slideOutVertically { it / 2 },
        modifier = modifier,
    ) {
        val shown = last ?: return@AnimatedVisibility
        Row(
            contentModifier
                .testTag(UNDO_TOAST_TAG)
                .background(DarkSurface, shape)
                .padding(start = 18.dp, end = if (onUndo != null) 6.dp else 18.dp)
                .heightIn(min = 48.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                shown,
                color = Cream,
                fontFamily = Manrope,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false), // the dot and Undo follow the words
            )
            if (onUndo != null) {
                Text(" · ", color = PanelMuted, fontFamily = Manrope, fontSize = 14.sp)
                Box(
                    Modifier
                        .heightIn(min = 48.dp)
                        .clickable(role = Role.Button, onClick = onUndo)
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(undoLabel, color = Cream, fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
            }
        }
    }
}

const val UNDO_TOAST_TAG = "undo-toast"
