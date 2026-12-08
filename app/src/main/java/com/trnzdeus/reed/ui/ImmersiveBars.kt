package com.trnzdeus.reed.ui

import android.app.Activity
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.max
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.delay

/**
 * Hides and shows the phone's own bars (status bar: time, battery; navigation bar). A fake one stands in for tests.
 */
interface SystemBars {
    fun show()
    fun hide()
}

/**
 * When the phone's bars may show while reading (F2, Terry 8 Dec 2026): opening a book or comic hides them; only a change
 * of Reed's own controls from hidden to shown ("a tap that shows the top bar") brings them back, for [PEEK_MS] at most;
 * Reed's controls hiding hides them at once. Anything else (the auto-hide timer restarting, a panel opening) leaves them
 * hidden. Pure, so the rule is tested on the computer.
 */
class BarsPeek(controlsShown: Boolean) {
    private var before = controlsShown

    /** Reed's controls are now [shown]: true = the phone's bars should come up (for [PEEK_MS]). */
    fun onControls(shown: Boolean): Boolean {
        val peek = shown && !before
        before = shown
        return peek
    }

    companion object {
        /** The phone's bars hide by themselves this long after they came up, even when Reed's top bar stays (a CHOICE). */
        const val PEEK_MS = 4_000L
    }
}

/**
 * While this is on screen the phone's bars are hidden ("immersive"), except for a short peek when [controlsShown] turns
 * true (see [BarsPeek]). A swipe from the screen's edge still shows them for a moment (Android's own "transient bars").
 * Leaving the screen shows them again; coming back to Reed (from another app, or after rotating) hides them again.
 * The page never moves when they come and go: screens using this lay out with the bars' size IGNORING visibility.
 */
@Composable
fun ImmersiveBars(controlsShown: Boolean, bars: SystemBars? = rememberWindowBars()) {
    if (bars == null) return
    var peeking by remember { mutableStateOf(false) }
    val rule = remember { BarsPeek(controlsShown) }
    val peekNow by rememberUpdatedState(peeking)
    LaunchedEffect(controlsShown) {
        if (rule.onControls(controlsShown)) {
            peeking = true
            bars.show()
            delay(BarsPeek.PEEK_MS)
            peeking = false
            bars.hide()
        } else if (!controlsShown) {
            peeking = false
            bars.hide()
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { if (!peekNow) bars.hide() }
    DisposableEffect(bars) {
        if (!peekNow) bars.hide()
        onDispose { bars.show() }
    }
}

/** The status bar's height whether or not it shows, so the page keeps its place when it comes and goes. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun steadyStatusTop(): Dp = max(
    WindowInsets.statusBarsIgnoringVisibility.asPaddingValues().calculateTopPadding(),
    WindowInsets.statusBars.asPaddingValues().calculateTopPadding(),
)

/** The navigation bar's height at the bottom whether or not it shows. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun steadyNavBottom(): Dp = max(
    WindowInsets.navigationBarsIgnoringVisibility.asPaddingValues().calculateBottomPadding(),
    WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
)

/** The navigation bar's insets whether or not it shows (for "the keyboard minus the navigation bar"). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun navBarsSteady(): WindowInsets = WindowInsets.navigationBarsIgnoringVisibility

/** The safe area (bars, camera cut-out) whether or not the bars show. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun steadySafeArea(): WindowInsets =
    WindowInsets.systemBarsIgnoringVisibility.union(WindowInsets.displayCutout).union(WindowInsets.safeDrawing)

/** The real bars of this screen's window, or null where there's no window (Android Studio's previews). */
@Composable
fun rememberWindowBars(): SystemBars? {
    val view = LocalView.current
    if (view.isInEditMode) return null
    return remember(view) {
        val window = (view.context as? Activity)?.window ?: return@remember null
        val controller = WindowCompat.getInsetsController(window, view)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        object : SystemBars {
            override fun show() = controller.show(WindowInsetsCompat.Type.systemBars())
            override fun hide() = controller.hide(WindowInsetsCompat.Type.systemBars())
        }
    }
}
