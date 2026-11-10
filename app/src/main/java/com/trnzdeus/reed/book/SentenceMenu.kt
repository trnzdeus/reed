package com.trnzdeus.reed.book

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.trnzdeus.reed.ui.theme.Cream
import com.trnzdeus.reed.ui.theme.DarkSurface
import com.trnzdeus.reed.ui.theme.Manrope

/** One thing to do with a long-pressed sentence ("Play from here"; Milestone 7 adds "Narrator is here"). */
data class SentenceAction(val label: String, val onClick: () -> Unit)

/** A long-pressed sentence: where it is (row, sentence in the row) and where the finger was in the window (px). */
data class SentencePress(val row: Int, val sentence: Int, val at: Offset)

/**
 * The small dark menu shown on a long-pressed sentence: one row per [actions] (each at least 48 dp tall), just above the
 * finger (below it when there's no room above), kept on screen. Back or a tap outside closes it.
 */
@Composable
fun SentenceMenu(at: Offset, actions: List<SentenceAction>, onDismiss: () -> Unit) {
    val gapPx = with(LocalDensity.current) { 12.dp.roundToPx() }
    Popup(
        popupPositionProvider = AboveFinger(at, gapPx),
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        Column(
            Modifier
                .testTag(SENTENCE_MENU_TAG)
                .widthIn(min = 160.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(DarkSurface)
                .padding(vertical = 4.dp),
        ) {
            actions.forEach { action ->
                Text(
                    action.label,
                    color = Cream,
                    fontFamily = Manrope,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                    modifier = Modifier
                        .widthIn(min = 160.dp)
                        .heightIn(min = 48.dp)
                        .clickable(role = Role.Button) {
                            onDismiss()
                            action.onClick()
                        }
                        .wrapContentHeight(Alignment.CenterVertically) // the line of text centred in the 48 dp row
                        .padding(horizontal = 18.dp),
                )
            }
        }
    }
}

const val SENTENCE_MENU_TAG = "sentence-menu"

/** Places the menu centred over the finger, [gapPx] above it; below it if there's no room above; never off screen. */
private class AboveFinger(private val at: Offset, private val gapPx: Int) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val x = (at.x - popupContentSize.width / 2f).toInt().coerceIn(0, maxOf(0, windowSize.width - popupContentSize.width))
        val above = at.y.toInt() - gapPx - popupContentSize.height
        val y = if (above >= 0) above else (at.y.toInt() + gapPx * 3).coerceAtMost(maxOf(0, windowSize.height - popupContentSize.height))
        return IntOffset(x, y)
    }
}
