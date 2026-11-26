package com.trnzdeus.reed.ocrbench

import android.app.Activity
import android.graphics.BitmapFactory
import android.os.Bundle
import android.os.Debug
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.concurrent.thread

/**
 * Runs this flavor's engine on every picture in files/pictures/ (pushed with adb), 3 rounds, and writes
 * files/results-<engine>.json: the model load time, each picture's time (decode excluded) and lines, and the process's
 * peak memory (PSS, sampled every 50 ms). Logcat tag OCRBENCH; "done" when finished.
 *   am start -n com.trnzdeus.reed.ocrbench.<flavor>/com.trnzdeus.reed.ocrbench.BenchActivity
 */
class BenchActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val dir = getExternalFilesDir(null)!!
        // the app makes its own folders (one made by adb belongs to the shell and the app can't read it); with no
        // pictures yet it only prepares them: push the pictures with adb, then start it again
        val picDir = File(dir, "pictures").apply { mkdirs() }
        if (picDir.listFiles().isNullOrEmpty()) {
            Log.i(TAG, "prepared: push the pictures into ${picDir.path}")
            finish()
            return
        }
        thread(name = "bench") {
            var peak = 0L
            var sampling = true
            val sampler = thread(name = "pss") {
                while (sampling) { peak = maxOf(peak, Debug.getPss()); Thread.sleep(50) }
            }
            val engine = makeEngine(this)
            val before = Debug.getPss()
            val t0 = System.nanoTime()
            engine.load()
            val loadMs = (System.nanoTime() - t0) / 1e6
            Log.i(TAG, "${engine.name}: loaded in ${"%.0f".format(loadMs)} ms")
            val pics = picDir.listFiles()!!.filter { it.isFile }.sortedBy { it.name }
            val out = JSONArray()
            for (round in 1..3) {
                for (p in pics) {
                    val bmp = BitmapFactory.decodeFile(p.path)
                    val s = System.nanoTime()
                    val lines = engine.read(bmp)
                    val ms = (System.nanoTime() - s) / 1e6
                    bmp.recycle()
                    Log.i(TAG, "${engine.name} round $round ${p.name}: ${"%.0f".format(ms)} ms, ${lines.size} lines")
                    out.put(JSONObject().put("file", p.name).put("round", round).put("ms", ms).put("lines", JSONArray().apply {
                        for (l in lines) put(JSONObject().put("text", l.text).put("conf", l.conf.toDouble()).put("box", box(l.box))
                            .put("words", JSONArray().apply { for (w in l.words) put(JSONObject().put("text", w.text).put("box", box(w.box))) }))
                    }))
                }
            }
            sampling = false
            sampler.join()
            File(dir, "results-${engine.name}.json").writeText(JSONObject().put("engine", engine.name).put("load_ms", loadMs)
                .put("pss_before_load_kb", before).put("peak_pss_kb", peak).put("pictures", out).toString(1))
            Log.i(TAG, "done: ${engine.name} peak PSS ${peak / 1024} MB")
            runOnUiThread { finish() }
        }
    }

    private fun box(b: Box) = JSONArray().put(b.x0.toDouble()).put(b.y0.toDouble()).put(b.x1.toDouble()).put(b.y1.toDouble())

    companion object { const val TAG = "OCRBENCH" }
}
