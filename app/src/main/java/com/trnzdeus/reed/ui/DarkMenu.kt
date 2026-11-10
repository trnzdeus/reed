package com.trnzdeus.reed.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.Color
import com.trnzdeus.reed.ui.theme.PanelKey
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

/**
 * One item of a long-press menu: a sentence's ("Play from here"; Milestone 7 adds "Narrator is here") or a book's in the
 * Library ("Remove"), the Chapters panel ("Re-sync this chapter").
 */
data class MenuAction(val label: String, val onClick: () -> Unit)

/**
 * The small dark menu shown on a long-press (a sentence, a book): one row per [actions] (each at least 48 dp tall), just above the
 * finger (below it when there's no room above), kept on screen. Back or a tap outside closes it.
 */
@Composable
fun DarkMenu(at: Offset, actions: List<MenuAction>, onDismiss: () -> Unit, overDarkPanel: Boolean = false) {
    val gapPx = with(LocalDensity.current) { 12.dp.roundToPx() }
    Popup(
        popupPositionProvider = AboveFinger(at, gapPx),
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        Column(
            Modifier
                .testTag(DARK_MENU_TAG)
                .widthIn(min = 160.dp)
                .clip(RoundedCornerShape(14.dp))
                // Over a dark panel (the Chapters panel) the menu needs to stand out: a little lighter, with a thin edge
                .background(if (overDarkPanel) MenuOverPanel else DarkSurface)
                .then(if (overDarkPanel) Modifier.border(1.dp, PanelKey.copy(alpha = 0.45f), RoundedCornerShape(14.dp)) else Modifier)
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

const val DARK_MENU_TAG = "dark-menu"

/** The menu's surface when it opens over a dark panel. */
private val MenuOverPanel = Color(0xFF3D2A2E)

/**
 * Places the menu centred over the finger, [gapPx] above it (below it if there's no room above), and at least
 * [gapPx] from the screen's edges.
 */
private class AboveFinger(private val at: Offset, private val gapPx: Int) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val maxX = maxOf(gapPx, windowSize.width - popupContentSize.width - gapPx)
        val x = (at.x - popupContentSize.width / 2f).toInt().coerceIn(gapPx, maxX)
        val above = at.y.toInt() - gapPx - popupContentSize.height
        val y = if (above >= gapPx) above else (at.y.toInt() + gapPx * 3).coerceAtMost(maxOf(0, windowSize.height - popupContentSize.height - gapPx))
        return IntOffset(x, y)
    }
}
