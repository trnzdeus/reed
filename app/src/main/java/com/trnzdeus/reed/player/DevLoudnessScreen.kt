package com.trnzdeus.reed.player

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.trnzdeus.reed.R
import com.trnzdeus.reed.audio.BookChapters
import com.trnzdeus.reed.audio.PlayerState
import com.trnzdeus.reed.audio.formatTime
import com.trnzdeus.reed.sync.align.FRAME_MS
import com.trnzdeus.reed.sync.align.PauseMap

/**
 * TEMPORARY developer screen (debug builds only; long-press the chapter line on the Player): measures the loudness of the
 * chapter playing and shows how it went, so we can check the decoding before the sentence sync uses it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DevLoudnessScreen(player: PlayerState, onBack: () -> Unit, viewModel: DevLoudnessViewModel = viewModel(factory = DevLoudnessViewModel.Factory)) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val index = player.currentChapterIndex
    val chapter = index?.let(player.chapters::getOrNull)
    val name = chapter?.let { BookChapters.name(it, index, rememberChapterNumbering()) } ?: "No chapter"
    // Leaving the screen stops the measuring (not when the phone is only rotated)
    val activity = LocalActivity.current
    DisposableEffect(Unit) { onDispose { if (activity?.isChangingConfigurations != true) viewModel.cancel() } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Loudness (developer)") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back") } },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("$name · ${chapter?.let { formatTime(it.endMs - it.startMs) } ?: ""}", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(
                    enabled = chapter != null && player.bookId != null && !state.running,
                    onClick = { viewModel.measure(player.bookId!!, chapter!!.startMs, chapter.endMs) },
                ) { Text("Measure") }
                OutlinedButton(enabled = state.running, onClick = viewModel::cancel) { Text("Cancel") }
            }
            if (state.running) {
                LinearProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth())
                Text("${(state.progress * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
            }
            state.message?.let { Text(it, color = MaterialTheme.colorScheme.error) }

            val result = state.result
            val pauses = state.pauses
            if (result != null && pauses != null) {
                val speed = result.audioMs.toDouble() / result.decodeMs.coerceAtLeast(1)
                val lines = listOf(
                    "Time taken" to "%.1f s (%.0f× real time)".format(result.decodeMs / 1000.0, speed),
                    "Audio measured" to formatTime(result.audioMs),
                    "Frames (10 ms)" to "%,d".format(result.frames.size),
                    "Pauses found" to "%,d".format(pauses.pauses.size),
                    "Quiet below" to "%.1f dB".format(state.thresholdDb ?: 0f),
                    "Java heap: peak (+ for measuring)" to "%.1f MB (+%.1f)".format(
                        result.peakJavaHeapBytes / 1_048_576.0, (result.peakJavaHeapBytes - result.startJavaHeapBytes) / 1_048_576.0,
                    ),
                    "Native heap: peak (+ for measuring)" to "%.1f MB (+%.1f)".format(
                        result.peakNativeHeapBytes / 1_048_576.0, (result.peakNativeHeapBytes - result.startNativeHeapBytes) / 1_048_576.0,
                    ),
                    "Loudness data kept" to "%.2f MB".format(result.frames.size * 4 / 1_048_576.0),
                )
                lines.forEach { (label, value) ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(label, style = MaterialTheme.typography.bodyMedium)
                        Text(value, style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace)
                    }
                }

                Text("Whole chapter (pauses shaded)", style = MaterialTheme.typography.labelLarge)
                LoudnessGraph(result.frames, pauses, state.thresholdDb, fromFrame = 0, toFrame = result.frames.size, overview = true)

                var windowStart by remember(result) { mutableFloatStateOf(0f) }
                val windowFrames = 3_000 // 30 s
                val maxStart = (result.frames.size - windowFrames).coerceAtLeast(0)
                val from = (windowStart * maxStart).toInt()
                val to = minOf(result.frames.size, from + windowFrames)
                Text(
                    "Close-up: ${formatTime(result.startMs + from * FRAME_MS)} – ${formatTime(result.startMs + to * FRAME_MS)} (book time)",
                    style = MaterialTheme.typography.labelLarge,
                )
                LoudnessGraph(result.frames, pauses, state.thresholdDb, fromFrame = from, toFrame = to, overview = false)
                Slider(value = windowStart, onValueChange = { windowStart = it })
                // The pauses in the close-up, with their book times (to check against playback)
                val shown = pauses.pauses.filter { it.end > from && it.start < to }.take(8)
                Text(
                    shown.joinToString("\n") { p ->
                        "pause ${formatPrecise(result.startMs + p.start * FRAME_MS)} → ${formatPrecise(result.startMs + p.end * FRAME_MS)} (${p.frames * FRAME_MS} ms)"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** "12:34.56" (to the hundredth of a second). */
private fun formatPrecise(ms: Long): String = formatTime(ms) + ".%02d".format((ms % 1000) / 10)

/** Loudness from −80 dB (bottom) to 0 dB (top); pauses as shaded bands; the quiet threshold as a line. */
@Composable
private fun LoudnessGraph(frames: FloatArray, pauses: PauseMap, thresholdDb: Float?, fromFrame: Int, toFrame: Int, overview: Boolean) {
    val line = MaterialTheme.colorScheme.primary
    val pauseColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.25f)
    val thresholdColor = MaterialTheme.colorScheme.error
    val background = MaterialTheme.colorScheme.surfaceContainerHigh
    Canvas(Modifier.fillMaxWidth().height(if (overview) 120.dp else 160.dp)) {
        drawRect(background)
        val count = (toFrame - fromFrame).coerceAtLeast(1)
        fun x(frame: Int) = (frame - fromFrame).toFloat() / count * size.width
        fun y(db: Float) = (db.coerceIn(-80f, 0f) / -80f) * size.height
        // Pauses
        for (p in pauses.pauses) {
            if (p.end <= fromFrame || p.start >= toFrame) continue
            val left = x(maxOf(p.start, fromFrame))
            val right = maxOf(x(minOf(p.end, toFrame)), left + 1f)
            drawRect(pauseColor, topLeft = Offset(left, 0f), size = Size(right - left, size.height))
        }
        if (overview) drawColumns(frames, fromFrame, toFrame, line, ::y) else drawLine(frames, fromFrame, toFrame, line, ::x, ::y)
        thresholdDb?.let { t -> drawLine(thresholdColor, Offset(0f, y(t)), Offset(size.width, y(t)), strokeWidth = 1.dp.toPx()) }
    }
}

/** Many frames per pixel: one vertical line per pixel column, from the quietest to the loudest frame in it. */
private fun DrawScope.drawColumns(frames: FloatArray, from: Int, to: Int, color: Color, y: (Float) -> Float) {
    val columns = size.width.toInt().coerceAtLeast(1)
    val perColumn = (to - from).toFloat() / columns
    for (c in 0 until columns) {
        val a = from + (c * perColumn).toInt()
        val b = minOf(to, from + ((c + 1) * perColumn).toInt().coerceAtLeast(a + 1))
        var lo = 0f
        var hi = -200f
        for (f in a until b) { lo = minOf(lo, frames[f]); hi = maxOf(hi, frames[f]) }
        drawLine(color, Offset(c.toFloat(), y(hi)), Offset(c.toFloat(), y(lo)), strokeWidth = 1f)
    }
}

/** Few frames per pixel: a line through every frame. */
private fun DrawScope.drawLine(frames: FloatArray, from: Int, to: Int, color: Color, x: (Int) -> Float, y: (Float) -> Float) {
    val path = Path()
    for (f in from until to) {
        if (f == from) path.moveTo(x(f), y(frames[f])) else path.lineTo(x(f), y(frames[f]))
    }
    drawPath(path, color, style = Stroke(width = 1.5f))
}
