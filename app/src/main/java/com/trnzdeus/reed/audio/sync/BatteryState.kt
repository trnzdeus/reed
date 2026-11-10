package com.trnzdeus.reed.audio.sync

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager

/** The battery as Android last reported it: level 0–100 (null = unknown) and whether it's charging. */
object BatteryState {
    fun read(context: Context): Pair<Int?, Boolean> {
        // A "sticky" broadcast: asking with no receiver just returns the latest battery report, nothing is registered
        val status = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null to false
        val level = status.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = status.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val percent = if (level >= 0 && scale > 0) level * 100 / scale else null
        val plugged = status.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        return percent to plugged
    }
}
