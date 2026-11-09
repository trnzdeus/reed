package com.trnzdeus.reed.ui

import android.content.Context
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

/** The phone's "Remove animations" setting is on (Settings › Accessibility): animation durations are scaled to 0. */
fun reduceMotion(context: Context): Boolean =
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f

/** [reduceMotion], read once for this screen. */
@Composable
fun rememberReduceMotion(): Boolean {
    val context = LocalContext.current
    return remember { reduceMotion(context) }
}
