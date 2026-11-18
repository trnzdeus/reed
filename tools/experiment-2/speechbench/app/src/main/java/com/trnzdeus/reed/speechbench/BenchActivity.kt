package com.trnzdeus.reed.speechbench

import android.app.Activity
import android.os.Bundle
import android.os.Debug
import android.system.Os
import android.system.OsConstants
import android.util.Log
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineMoonshineModelConfig
import com.k2fsa.sherpa.onnx.OfflineNemoEncDecCtcModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import org.json.JSONArray
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread

/**
 * Experiment 2 (Step 44) bench: times one speech engine on the clips pushed to this app's own external files folder.
 *
 *   adb shell am start -n com.trnzdeus.reed.speechbench/.BenchActivity -e engine vosk|ctc|moonshine
 *
 * Writes results-<engine>.json next to the clips and logs "SPEECHBENCH DONE". Each engine runs in a fresh process
 * (the script force-stops the bench in between), so the peak memory (VmHWM) is that engine's alone.
 * Nothing here touches Reed: a different package with its own data.
 */
class BenchActivity : Activity() {
    private var threads = 4
    private var pass30 = true  // false: landmarks only (no 30 s alignment pass), to see what sets the peak memory

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val engine = intent.getStringExtra("engine") ?: "vosk"
        threads = intent.getIntExtra("threads", 4)
        pass30 = intent.getBooleanExtra("pass30", true)
        val tag = intent.getStringExtra("tag") ?: engine
        val dir = getExternalFilesDir(null)!!
        thread(name = "bench") {
            val out = JSONObject().put("engine", engine).put("threads", threads)
            try {
                out.put("page_size", Os.sysconf(OsConstants._SC_PAGESIZE))
                out.put("before_load", memory())
                when (engine) {
                    "vosk" -> vosk(dir, out)
                    "ctc" -> sherpa(dir, out, ctc = true)
                    "moonshine" -> sherpa(dir, out, ctc = false)
                }
                out.put("after", memory())
                out.put("native_libs", nativeLibs())
            } catch (t: Throwable) {
                out.put("error", Log.getStackTraceString(t))
            }
            File(dir, "results-$tag.json").writeText(out.toString(1))
            Log.i(TAG, "SPEECHBENCH DONE $tag")
        }
    }

    private fun clips(dir: File): List<String> = File(dir, "clips.txt").readLines().filter { it.isNotBlank() }

    private fun samples(dir: File, id: String): FloatArray {
        val bytes = File(dir, "clips/$id.wav").readBytes()
        val bb = ByteBuffer.wrap(bytes, 44, bytes.size - 44).order(ByteOrder.LITTLE_ENDIAN)
        return FloatArray((bytes.size - 44) / 2) { bb.short / 32768f }
    }

    private fun pcm(dir: File, id: String): ByteArray = File(dir, "clips/$id.wav").readBytes().let { it.copyOfRange(44, it.size) }

    // ---- Vosk -----------------------------------------------------------------------------------------------------
    private fun vosk(dir: File, out: JSONObject) {
        val t0 = System.nanoTime()
        val model = Model(File(dir, "models/vosk-model-small-en-us-0.15").path)
        out.put("load_ms", ms(t0))
        out.put("after_load", memory())
        val runs = JSONArray()
        for (id in clips(dir)) {
            val audio = pcm(dir, id)
            val recog = median3 {
                Recognizer(model, 16000f).use { r ->
                    r.setWords(true)
                    var i = 0
                    while (i < audio.size) { r.acceptWaveForm(audio.copyOfRange(i, minOf(audio.size, i + 8000)), minOf(8000, audio.size - i)); i += 8000 }
                    r.finalResult
                }
            }
            val words = File(dir, "clips/$id.words.txt").readText().trim()
            val grammar = JSONArray().put(words).put("[unk]").toString()
            val gram = median3 {
                Recognizer(model, 16000f, grammar).use { r ->
                    r.setWords(true)
                    var i = 0
                    while (i < audio.size) { r.acceptWaveForm(audio.copyOfRange(i, minOf(audio.size, i + 8000)), minOf(8000, audio.size - i)); i += 8000 }
                    r.finalResult
                }
            }
            runs.put(JSONObject().put("id", id).put("recognise_ms", recog.first).put("align_ms", gram.first)
                .put("text", JSONObject(recog.second).optString("text")))
            Log.i(TAG, "vosk $id ${recog.first} ms / align ${gram.first} ms")
        }
        out.put("clips", runs)
        model.close()
    }

    // ---- sherpa-onnx ----------------------------------------------------------------------------------------------
    private fun sherpa(dir: File, out: JSONObject, ctc: Boolean) {
        val m = File(dir, "models")
        val model = if (ctc) {
            val d = File(m, "sherpa-onnx-nemo-ctc-en-conformer-small")
            OfflineModelConfig(nemo = OfflineNemoEncDecCtcModelConfig(model = File(d, "model.int8.onnx").path),
                tokens = File(d, "tokens.txt").path, numThreads = threads)
        } else {
            val d = File(m, "sherpa-onnx-moonshine-tiny-en-quantized-2026-02-27")
            OfflineModelConfig(moonshine = OfflineMoonshineModelConfig(encoder = File(d, "encoder_model.ort").path,
                mergedDecoder = File(d, "decoder_model_merged.ort").path),
                tokens = File(d, "tokens.txt").path, numThreads = threads)
        }
        val t0 = System.nanoTime()
        val rec = OfflineRecognizer(null, OfflineRecognizerConfig(featConfig = FeatureConfig(16000, 80), modelConfig = model))
        out.put("load_ms", ms(t0))
        out.put("after_load", memory())
        val ids = clips(dir)
        val runs = JSONArray()
        for ((n, id) in ids.withIndex()) {
            val x = samples(dir, id)
            val r = median3 {
                val s = rec.createStream()
                s.acceptWaveform(x, 16000)
                rec.decode(s)
                val res = rec.getResult(s)
                s.release()
                res.text
            }
            val o = JSONObject().put("id", id).put("recognise_ms", r.first).put("text", r.second)
            if (ctc && pass30) {
                // forced alignment of ~30 s = the model's pass over 30 s (this clip + the next) + the Viterbi path
                val y = samples(dir, ids[(n + 1) % ids.size])
                val both = x + y
                val pass = median3 {
                    val s = rec.createStream()
                    s.acceptWaveform(both, 16000)
                    rec.decode(s)
                    s.release()
                    0
                }
                val vit = viterbiCheck(dir, id)
                o.put("pass30_ms", pass.first).put("viterbi_ms", vit.first).put("viterbi_same_as_mac", vit.second)
            }
            runs.put(o)
            Log.i(TAG, "sherpa $id ${r.first} ms ${o.optLong("pass30_ms")}")
        }
        out.put("clips", runs)
        rec.release()
    }

    /** The Kotlin Viterbi on the Mac's scores for this clip: its time, and whether it picks the same frames. */
    private fun viterbiCheck(dir: File, id: String): Pair<Long, Boolean> {
        val f = File(dir, "ctc/$id.lp")
        if (!f.exists()) return Pair(-1L, false)
        val bb = ByteBuffer.wrap(f.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        val t = bb.int
        val v = bb.int
        val lp = FloatArray(t * v) { bb.float }
        val lines = File(dir, "ctc/$id.tok").readLines().filter { it.isNotBlank() }
        val blank = lines[0].toInt()
        val tokens = IntArray(lines.size - 1)
        val wordOf = IntArray(lines.size - 1)
        val first = BooleanArray(lines.size - 1)
        for (i in 1 until lines.size) {
            val p = lines[i].split(" ")
            tokens[i - 1] = p[0].toInt(); wordOf[i - 1] = p[1].toInt(); first[i - 1] = p[2] == "1"
        }
        val expected = File(dir, "ctc/$id.mac").readLines().filter { it.isNotBlank() }
            .associate { val p = it.split(" "); p[0].toInt() to p[1].toInt() }
        var got: Map<Int, Int> = emptyMap()
        val r = median3 { got = Viterbi.firstFrames(lp, t, v, tokens, wordOf, first, blank); 0 }
        return Pair(r.first, got == expected)
    }

    // ---- helpers --------------------------------------------------------------------------------------------------
    /** Runs f three times: the median time (ms) and the last value. */
    private fun <T> median3(f: () -> T): Pair<Long, T> {
        val times = ArrayList<Long>()
        var value: T? = null
        repeat(3) {
            val t0 = System.nanoTime()
            value = f()
            times.add(ms(t0))
        }
        return Pair(times.sorted()[1], value!!)
    }

    private fun ms(t0: Long) = (System.nanoTime() - t0) / 1_000_000

    private fun memory(): JSONObject {
        val o = JSONObject()
        File("/proc/self/status").readLines().forEach { line ->
            if (line.startsWith("VmHWM") || line.startsWith("VmRSS")) o.put(line.substringBefore(":"), line.substringAfter(":").trim())
        }
        o.put("native_heap_kb", Debug.getNativeHeapAllocatedSize() / 1024)
        return o
    }

    private fun nativeLibs(): JSONArray {
        val a = JSONArray()
        File(applicationInfo.sourceDir).let { a.put(JSONObject().put("apk", it.name).put("bytes", it.length())) }
        return a
    }

    companion object { const val TAG = "SpeechBench" }
}
