package com.trnzdeus.reed.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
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
import com.trnzdeus.reed.ui.theme.PanelLine

/**
 * One button of the long-press menu. [visible] = false keeps a slot that isn't ready yet (Define, Highlight, Note:
 * Steps 33–34; "Narrator is here": Milestone 7) in the code without showing it.
 */
data class SelectionMenuItem(
    val label: String,
    @DrawableRes val icon: Int?,
    val visible: Boolean = true,
    /** false: the item closes the menu itself, later (Define: removing the menu's window is slow, so not in the same frame). */
    val closes: Boolean = true,
    val onClick: () -> Unit,
)

/**
 * The one long-press menu (design "Bookmarks, notes, highlights and dictionary"): dark, 18 dp corners, a soft shadow.
 * Top row: icon over label; second row: icon beside label. It sits above [anchor] (the selection, in window px), or below
 * it when there's no room between it and [topLimitPx] (under the top bar), and always on screen.
 * It doesn't take the focus, so the page underneath still gets taps (they close it) and the handles still drag.
 */
@Composable
fun SelectionMenu(
    anchor: Rect,
    topLimitPx: Float,
    belowGapPx: Float,
    top: List<SelectionMenuItem>,
    second: List<SelectionMenuItem>,
    onDone: () -> Unit,
    parked: Boolean = false,
) {
    val shownTop = top.filter { it.visible }
    val shownSecond = second.filter { it.visible }
    if (shownTop.isEmpty() && shownSecond.isEmpty()) return
    Popup(
        // Parked: moved off the screen (cheap) until it's closed (removing its window takes a frame of its own)
        popupPositionProvider = if (parked) OffScreen else AroundSelection(anchor, topLimitPx, belowGapPx, with(LocalDensity.current) { SHADOW_ROOM.toPx() }),
        properties = PopupProperties(focusable = false, clippingEnabled = false),
    ) {
        Column(
            Modifier
                .testTag(SELECTION_MENU_TAG)
                .padding(SHADOW_ROOM) // room for the shadow
                .shadow(12.dp, RoundedCornerShape(18.dp))
                .clip(RoundedCornerShape(18.dp))
                .background(DarkSurface)
                .width(IntrinsicSize.Max) // as wide as its widest row, not the screen
                .widthIn(min = 200.dp)
                .padding(vertical = 6.dp, horizontal = 6.dp),
        ) {
            if (shownTop.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    shownTop.forEach { item ->
                        Column(
                            Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(role = Role.Button) { if (item.closes) onDone(); item.onClick() }
                                .widthIn(min = 64.dp)
                                .heightIn(min = 56.dp)
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            item.icon?.let { Icon(painterResource(it), contentDescription = null, tint = Cream, modifier = Modifier.size(22.dp)) }
                            Spacer(Modifier.height(4.dp))
                            Text(item.label, color = Cream, fontFamily = Manrope, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                        }
                    }
                }
            }
            if (shownTop.isNotEmpty() && shownSecond.isNotEmpty()) {
                Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp).height(1.dp).background(PanelLine))
            }
            shownSecond.forEach { item ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(role = Role.Button) { if (item.closes) onDone(); item.onClick() }
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    item.icon?.let {
                        Icon(painterResource(it), contentDescription = null, tint = Cream, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(10.dp))
                    }
                    Text(item.label, color = Cream, fontFamily = Manrope, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                }
            }
        }
    }
}

const val SELECTION_MENU_TAG = "selection-menu"

private val SHADOW_ROOM = 10.dp

/** Far off the screen: where a parked menu waits to be closed. */
private object OffScreen : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize) =
        IntOffset(-100_000, -100_000)
}

/** Above the selection, or below it (past the handles, [belowGapPx]) when the top bar is in the way; kept on screen. */
private class AroundSelection(
    private val anchor: Rect,
    private val topLimitPx: Float,
    private val belowGapPx: Float,
    private val shadowPx: Float,
) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
        val x = (anchor.center.x - popupContentSize.width / 2f).toInt().coerceIn(0, maxOf(0, windowSize.width - popupContentSize.width))
        val above = anchor.top - popupContentSize.height
        // (the popup has a clear edge of [SHADOW_ROOM] around the menu for its shadow: that may overlap the top bar)
        val y = if (above + shadowPx >= topLimitPx) above else anchor.bottom + belowGapPx - shadowPx
        return IntOffset(x, y.toInt().coerceIn(0, maxOf(0, windowSize.height - popupContentSize.height)))
    }
}
