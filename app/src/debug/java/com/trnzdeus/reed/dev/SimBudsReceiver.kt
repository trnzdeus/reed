package com.trnzdeus.reed.dev

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.trnzdeus.reed.audio.DevSettings

/**
 * Debug builds only (Step 36): connects or disconnects the pretend earphones without leaving the screen you're on, the
 * way real earphones connect while a book stays open (the developer screen's chips do the same).
 *
 *   adb shell am broadcast -n com.trnzdeus.reed/.dev.SimBudsReceiver --es buds A     (or B, or none)
 */
class SimBudsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val wanted = intent.getStringExtra("buds")?.uppercase()
        DevSettings.connect(DevSettings.SimBuds.entries.firstOrNull { it.name == wanted })
    }
}
