package com.trnzdeus.reed.audio.analysis

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.trnzdeus.reed.sync.align.Pauses
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

/** The real Android decoder on a made-up WAV file whose loud and quiet parts are at known times. */
@RunWith(AndroidJUnit4::class)
class LoudnessMeterTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val file = File(context.cacheDir, "loudness-test.wav")

    @After
    fun cleanUp() {
        file.delete()
    }

    /** Stereo 16-bit 44.1 kHz WAV: (loud?, seconds) parts one after another. */
    private fun writeWav(vararg parts: Pair<Boolean, Double>): Long {
        val rate = 44_100
        val frames = parts.sumOf { (it.second * rate).toInt() }
        val data = ByteBuffer.allocate(frames * 4).order(ByteOrder.LITTLE_ENDIAN)
        var n = 0
        for ((loud, seconds) in parts) {
            repeat((seconds * rate).toInt()) {
                val v = if (loud) (12_000 * sin(2 * PI * 300 * n / rate)).toInt().toShort() else 0
                data.putShort(v).putShort(v)
                n++
            }
        }
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + data.capacity()); put("WAVE".toByteArray())
            put("fmt ".toByteArray()); putInt(16); putShort(1); putShort(2); putInt(rate); putInt(rate * 4); putShort(4); putShort(16)
            put("data".toByteArray()); putInt(data.capacity())
        }
        file.outputStream().use { it.write(header.array()); it.write(data.array()) }
        return frames * 1000L / rate
    }

    @Test
    fun pausesComeOutAtTheirTrueTimes() = runBlocking {
        // tone 2 s, quiet 0.5 s, tone 3 s, quiet 1 s, tone 1.5 s
        val length = writeWav(true to 2.0, false to 0.5, true to 3.0, false to 1.0, true to 1.5)
        val result = LoudnessMeter().measure(listOf(file), listOf(length), 0, length)
        assertEquals(800, result.frames.size)
        val pauses = Pauses.detect(result.frames).pauses
        assertEquals(2, pauses.size)
        // exact to the 10 ms frame (allow one frame for where a tone's last wave ends)
        assertTrue("first pause ${pauses[0]}", kotlin.math.abs(pauses[0].start - 200) <= 1 && kotlin.math.abs(pauses[0].end - 250) <= 1)
        assertTrue("second pause ${pauses[1]}", kotlin.math.abs(pauses[1].start - 550) <= 1 && kotlin.math.abs(pauses[1].end - 650) <= 1)
    }

    @Test
    fun aSectionInTheMiddleLinesUpWithTheWholeFile() = runBlocking {
        val length = writeWav(true to 2.0, false to 0.5, true to 3.0, false to 1.0, true to 1.5)
        val whole = LoudnessMeter().measure(listOf(file), listOf(length), 0, length).frames
        // 2.2 s … 6.0 s on its own: frame 0 of the section = frame 220 of the whole file
        val part = LoudnessMeter().measure(listOf(file), listOf(length), 2_200, 6_000).frames
        assertEquals(380, part.size)
        part.indices.forEach { assertEquals("frame $it", whole[220 + it], part[it], 0.5f) }
    }

    @Test
    fun partsDecodedAtOnceJoinWithoutSeams() = runBlocking {
        // 3½ minutes → decoded as 3 parts at once (joins at about 70.7 s and 141.4 s, in the middle of tone). Tone with a
        // 0.4 s pause about every 10 s: every pause must come out where it is, and a bad join would show up as an extra pause.
        val parts = mutableListOf<Pair<Boolean, Double>>()
        var t = 0.0
        val expectedStarts = mutableListOf<Int>()
        while (t < 210.0) {
            val pauseAt = t + 9.6
            parts += true to (pauseAt - t)
            parts += false to 0.4
            expectedStarts += (pauseAt * 100).toInt()
            t = pauseAt + 0.4
        }
        parts += true to 2.0
        val length = writeWav(*parts.toTypedArray())
        val frames = LoudnessMeter().measure(listOf(file), listOf(length), 0, length).frames
        val pauses = Pauses.detect(frames).pauses
        assertEquals("pause starts", expectedStarts.size, pauses.size)
        pauses.zip(expectedStarts).forEach { (pause, start) ->
            assertTrue("$pause should start at $start", kotlin.math.abs(pause.start - start) <= 1 && kotlin.math.abs(pause.frames - 40) <= 2)
        }
    }

    @Test
    fun itCanBeCancelled() = runBlocking {
        val length = writeWav(true to 60.0)
        val job = Job()
        try {
            kotlinx.coroutines.withContext(job) {
                LoudnessMeter().measure(listOf(file), listOf(length), 0, length) { progress -> if (progress > 0.1f) job.cancel() }
            }
            fail("should have stopped")
        } catch (_: CancellationException) {
            // stopped, and the decoder was released (no crash, no leak warnings)
        }
    }
}
