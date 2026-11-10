package com.trnzdeus.reed.book

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * When the Book screen's top bar (back, chapter, Aa, chapters) shows (docs/design.md v4.1):
 * - a tap anywhere on the page toggles it;
 * - scrolling up a little ([revealPx]) shows it, scrolling down (reading on) hides it;
 * - it hides by itself only while following the narrator, [AUTO_HIDE_MS] after it was shown (see [rememberTopBarState]).
 */
@Stable
class TopBarState(private val revealPx: Float) {
    var shown by mutableStateOf(true)
        private set

    /** Counts every time the bar is shown, so the auto-hide timer starts again. */
    var shownCount by mutableIntStateOf(0)
        private set

    fun show() {
        shown = true
        shownCount++
    }

    fun hide() {
        shown = false
    }

    fun toggle() = if (shown) hide() else show()

    /** How far the page has been pulled down (scrolled up) in one go, px. */
    private var pulled = 0f

    /** Watches the reader's own scrolling (not the narrator's automatic scrolling, which doesn't pass through here). */
    val scrollWatcher = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            when {
                available.y < -2f -> { // the finger moves up = reading on, down the page
                    pulled = 0f
                    if (shown) hide()
                }
                available.y > 0f -> { // the finger moves down = back up the page
                    pulled += available.y
                    if (pulled >= revealPx) {
                        pulled = 0f
                        if (!shown) show()
                    }
                }
            }
            return Offset.Zero
        }
    }

    companion object {
        const val AUTO_HIDE_MS = 4_000L
        val REVEAL = 24.dp
    }
}

/** The top bar's state; while [autoHide] (following the narrator, no panel open) it hides 4 s after being shown. */
@Composable
fun rememberTopBarState(autoHide: Boolean): TopBarState {
    val revealPx = with(LocalDensity.current) { TopBarState.REVEAL.toPx() }
    val state = remember { TopBarState(revealPx) }
    LaunchedEffect(state.shownCount, state.shown, autoHide) {
        if (autoHide && state.shown) {
            delay(TopBarState.AUTO_HIDE_MS)
            state.hide()
        }
    }
    return state
}
