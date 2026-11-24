package com.trnzdeus.reed.library

import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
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
import com.trnzdeus.reed.ui.UndoToast
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trnzdeus.reed.R
import com.trnzdeus.reed.book.Panel
import com.trnzdeus.reed.ui.theme.Cream
import com.trnzdeus.reed.ui.theme.DarkSurface
import com.trnzdeus.reed.ui.theme.Manrope

// The panel's secondary text (the prototype's .prow .k)
internal val PanelSecondary = Color(0xFFB8A68E)

/**
 * "Remove <title>?": what goes (Reed's copies, their size, the reading place and sync data) and what doesn't (the
 * originals in Downloads). The dark slide-up panel of the Book screen; Back or a tap outside cancels.
 */
@Composable
fun BoxScope.RemovePanel(ask: RemoveAsk?, onRemove: () -> Unit, onCancel: () -> Unit) {
    // Keeps the last question while the panel slides away
    var last by remember { mutableStateOf<RemoveAsk?>(null) }
    if (ask != null) last = ask
    val shown = last ?: return
    val context = LocalContext.current
    BackHandler(enabled = ask != null, onBack = onCancel) // Back = Cancel
    Panel(ask != null, stringResource(R.string.remove_title, shown.title), onDismiss = onCancel) {
        Text(
            text = shown.bytes?.let {
                stringResource(if (shown.comic) R.string.remove_body_comic else R.string.remove_body, Formatter.formatShortFileSize(context, it).replace(' ', '\u00A0'))
            } ?: stringResource(if (shown.comic) R.string.remove_body_comic_sizing else R.string.remove_body_sizing),
            color = PanelSecondary,
            fontFamily = Manrope,
            fontSize = 15.sp,
            lineHeight = 22.sp,
        )
        Spacer(Modifier.height(22.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)) {
            Box(
                Modifier
                    .heightIn(min = 48.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onCancel)
                    .padding(horizontal = 20.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(stringResource(R.string.remove_cancel), color = Cream, fontFamily = Manrope, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            }
            Box(
                Modifier
                    .heightIn(min = 48.dp)
                    .clip(CircleShape)
                    .background(Cream)
                    .clickable(role = Role.Button, onClick = onRemove)
                    .padding(horizontal = 24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(stringResource(R.string.remove_confirm), color = DarkSurface, fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            }
        }
    }
}

/** "Removed <title> · Undo", just above the player pill, while the removal waits (5 s). */
@Composable
fun BoxScope.UndoRemoveBar(pending: BookRemoval.Pending?, onUndo: () -> Unit) {
    val nav = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    UndoToast(
        text = pending?.let { stringResource(R.string.removed_title, it.title) },
        undoLabel = stringResource(R.string.removed_undo),
        onUndo = onUndo,
        modifier = Modifier
            .align(Alignment.BottomCenter)
            .padding(start = 16.dp, end = 16.dp, bottom = nav + 104.dp),
        shape = RoundedCornerShape(16.dp),
        contentModifier = Modifier.fillMaxWidth(),
    )
}
