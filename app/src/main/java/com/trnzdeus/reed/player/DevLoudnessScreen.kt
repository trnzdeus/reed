package com.trnzdeus.reed.player

import kotlinx.coroutines.launch
import com.trnzdeus.reed.ui.theme.PlexMono
import androidx.activity.compose.LocalActivity
import android.icu.text.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.text.style.TextOverflow
import com.trnzdeus.reed.audio.sync.SyncStatus
import com.trnzdeus.reed.sync.align.PauseRhythmAligner
import java.util.Date
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.testTag
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.trnzdeus.reed.R
import com.trnzdeus.reed.audio.AudioOutput
import com.trnzdeus.reed.audio.BookChapters
import com.trnzdeus.reed.audio.PlaybackSmoothness
import com.trnzdeus.reed.audio.sync.ChapterSyncState
import com.trnzdeus.reed.audio.sync.PositionPredictor
import com.trnzdeus.reed.book.Highlight
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.withFrameNanos
import com.trnzdeus.reed.audio.PlayerState
import com.trnzdeus.reed.audio.formatTime
import com.trnzdeus.reed.sync.align.FRAME_MS
import com.trnzdeus.reed.sync.align.PauseMap

/**
 * TEMPORARY developer screen (debug builds only; long-press the chapter line on the Player): measures the loudness of the
 * chapter playing, shows its sync, and lists its sentences with their times. Tap a sentence to hear the audio from there.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DevLoudnessScreen(
    player: PlayerState,
    onBack: () -> Unit,
    onPlayFrom: (positionMs: Long) -> Unit,
    viewModel: DevLoudnessViewModel = viewModel(factory = DevLoudnessViewModel.Factory),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val sync by viewModel.sync.collectAsStateWithLifecycle()
    val syncState by viewModel.syncState.collectAsStateWithLifecycle()
    val queueState by viewModel.queueState.collectAsStateWithLifecycle()
    val output by viewModel.audioOutput.collectAsStateWithLifecycle()
    val index = player.currentChapterIndex
    val chapter = index?.let(player.chapters::getOrNull)
    val name = chapter?.let { BookChapters.name(it, index, rememberChapterNumbering()) } ?: "No chapter"
    // This chapter's sync status, and its saved sentence times (reloaded whenever a sync of it finishes)
    // "Sync again" reports through the syncer, everything else through the queue
    fun ChapterSyncState?.mine() = this?.takeIf { it.bookId == player.bookId && it.audioChapter == index }?.status
    val status = syncState.mine()?.takeIf { it is SyncStatus.Syncing } ?: queueState.mine() ?: syncState.mine()
    LaunchedEffect(player.bookId, index, status is SyncStatus.Synced) {
        if (player.bookId != null && index != null && chapter != null) viewModel.loadSync(player.bookId, index, chapter)
    }
    // Leaving the screen stops the measuring (not when the phone is only rotated)
    val activity = LocalActivity.current
    DisposableEffect(Unit) { onDispose { if (activity?.isChangingConfigurations != true) viewModel.cancel() } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Sync (developer)") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back") } },
            )
        },
    ) { padding ->
        // The sentence playing now (it follows the audio)
        val playing = sync?.sentences?.indexOfLast { it.startMs != null && it.startMs <= player.positionMs }?.takeIf { it >= 0 }
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item { Text("$name · ${chapter?.let { formatTime(it.endMs - it.startMs) } ?: ""}", style = MaterialTheme.typography.titleMedium) }

            // ---- Live (Step 30: the lag check) ----
            item { LiveReadout(player, sync?.sentences.orEmpty(), output) }

            // ---- Earphone profiles (Step 36): pretend Bluetooth earphones whose sound reaches the ears late ----
            item {
                val buds by com.trnzdeus.reed.audio.DevSettings.simBuds.collectAsState()
                val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as com.trnzdeus.reed.ReedApplication
                val scope = androidx.compose.runtime.rememberCoroutineScope()
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Pretend earphones", style = MaterialTheme.typography.titleSmall)
                    Text("Connect one as if it were Bluetooth earphones. Their sound \"arrives\" late (A +200 ms, B +120 ms): " +
                        "the highlight runs early until Aa → Timing is set to that much \"Later\".",
                        style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        com.trnzdeus.reed.audio.DevSettings.SimBuds.entries.forEach { b ->
                            androidx.compose.material3.FilterChip(
                                selected = buds == b,
                                onClick = { com.trnzdeus.reed.audio.DevSettings.connect(if (buds == b) null else b) },
                                label = { Text(b.label) },
                                modifier = Modifier.testTag("dev-sim-buds-${b.name}"),
                            )
                        }
                        androidx.compose.material3.FilterChip(
                            selected = buds == null,
                            onClick = { com.trnzdeus.reed.audio.DevSettings.connect(null) },
                            label = { Text("None") },
                            modifier = Modifier.testTag("dev-sim-buds-none"),
                        )
                    }
                    androidx.compose.material3.TextButton(
                        onClick = { scope.launch { app.settingsRepository.markAskedForBluetooth(false) } },
                        modifier = Modifier.testTag("dev-ask-nearby-again"),
                    ) { Text("Ask about Nearby devices again") }
                }
            }

            // ---- Sync ----
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Sentence sync", style = MaterialTheme.typography.titleSmall)
                    val saved = sync?.chapter
                    val lines = buildList {
                        add("Status" to when (status) {
                            is SyncStatus.Syncing -> "syncing… ${(status.progress * 100).toInt()}%"
                            SyncStatus.Synced -> "synced"
                            is SyncStatus.Unsure -> "synced, but unsure: ${status.reason}"
                            SyncStatus.NoText -> "no text (audio only)"
                            is SyncStatus.Failed -> "failed: ${status.reason}"
                            null -> if (saved != null) "synced" else "not synced"
                        })
                        if (saved != null) {
                            add("Engine version" to "${saved.engineVersion} (current ${PauseRhythmAligner.ENGINE_VERSION})")
                            add("Synced at" to DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM).format(Date(saved.syncedAt)))
                            add("Sentences" to "%,d".format(saved.sentenceCount))
                            add("Loudness + aligning" to "%.1f s + %.2f s".format(saved.loudnessMs / 1000.0, saved.alignMs / 1000.0))
                        }
                        sync?.range?.let { add("Text" to it.toString()) }
                    }
                    lines.forEach { (label, value) -> InfoRow(label, value) }
                    OutlinedButton(
                        enabled = chapter?.epubChapter != null && status !is SyncStatus.Syncing,
                        onClick = { viewModel.syncAgain(player.bookId!!, index!!) },
                    ) { Text("Sync again") }
                    // "Narrator is here" (Step 38): put every correction of this book back the way it was
                    val bookId = player.bookId
                    if (bookId != null && chapter != null && index != null) {
                        val count by remember(bookId) { viewModel.corrections(bookId) }.collectAsState(0)
                        OutlinedButton(
                            enabled = count > 0,
                            onClick = { viewModel.clearCorrections(bookId, index, chapter) },
                            modifier = Modifier.testTag("dev-clear-corrections"),
                        ) { Text("Clear my corrections for this book ($count)") }
                    }
                }
            }

            // ---- Landmarks (Step 45): what the speech model heard, used and rejected ----
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Landmarks", style = MaterialTheme.typography.titleSmall)
                    val saved = sync?.chapter
                    InfoRow("Version", "${saved?.landmarkVersion ?: "none yet"} (current ${com.trnzdeus.reed.sync.landmarks.Landmarks.VERSION})")
                    val all = sync?.landmarks.orEmpty()
                    InfoRow("Heard", "${all.count { it.kept }} used, ${all.count { !it.kept && it.sentence != null }} rejected, " +
                        "${all.count { it.sentence == null }} clips gave none")
                    for (l in all.sortedBy { it.atMs ?: it.clipStartMs }) {
                        val time = (l.atMs ?: l.clipStartMs) / 1000.0
                        val what = l.sentence?.let { "$it${if (l.inside) " (inside)" else ""}" } ?: "clip"
                        Text(
                            "%s %8.1f s  %-12s score %d%s".format(if (l.kept) "✓" else "✗", time, what, l.score, l.reason?.let { "  · $it" } ?: ""),
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                            color = if (l.kept) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // ---- Word timings (Step 46): what the word pass timed, which pieces failed, sentence starts vs first words ----
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Word timings", style = MaterialTheme.typography.titleSmall)
                    val s = sync
                    InfoRow("Version", "${s?.chapter?.wordVersion ?: "not complete"} (current ${com.trnzdeus.reed.sync.words.WordAligner.VERSION})")
                    val timed = s?.wordTimings?.size ?: 0
                    val total = s?.totalWords ?: 0
                    InfoRow("Words timed", "$timed of $total" + if (total > 0) " (%.1f%%)".format(100.0 * timed / total) else "")
                    val pieces = s?.wordPieces.orEmpty()
                    val failed = pieces.filter { it.failed != null }
                    InfoRow("Pieces", "${pieces.size - failed.size} done, ${failed.size} failed")
                    for (p in failed.take(10)) {
                        Text("✗ %8.1f s  %s".format(p.startMs / 1000.0, p.failed), style = MaterialTheme.typography.bodySmall,
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    val gaps = s?.firstWordGaps.orEmpty()
                    InfoRow("First word > 0.3 s from its sentence start", "${gaps.size} of ${s?.sentencesWithFirstWord ?: 0} sentences")
                    for ((id, d) in gaps.take(8)) {
                        Text("  %-12s %+7.2f s".format(id.toString(), d / 1000.0), style = MaterialTheme.typography.bodySmall,
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                    }
                }
            }

            // ---- Sentence starts from the first words (Step 47) ----
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Starts from words", style = MaterialTheme.typography.titleSmall)
                    val s = sync
                    InfoRow("Version", "${s?.chapter?.startVersion ?: "not yet"} (current ${com.trnzdeus.reed.sync.words.StartRule.VERSION})")
                    val moved = s?.movedStarts.orEmpty()
                    InfoRow("Moved to their first word", "${moved.size} of ${s?.startRows?.size ?: 0} (${moved.count { kotlin.math.abs(it.second) > 300 }} by > 0.3 s)")
                    for ((id, d) in moved.take(8)) {
                        Text("  %-12s %+7.2f s".format(id.toString(), d / 1000.0), style = MaterialTheme.typography.bodySmall,
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                    }
                    Text("Why the others weren't moved: logcat, tag ChapterSyncer (\"Starts for audio chapter …\").",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            // ---- Loudness ----
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Loudness", style = MaterialTheme.typography.titleSmall)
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
                    LoudnessDetails(state)
                }
            }

            // ---- Sentences ----
            val sentences = sync?.sentences.orEmpty()
            if (sentences.isNotEmpty()) {
                item { Text("Sentences (tap one to play from its time)", style = MaterialTheme.typography.titleSmall) }
                itemsIndexed(sentences, key = { _, s -> "${s.id.chapter}:${s.id.sentence}" }) { i, sentence ->
                    val isPlaying = i == playing
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .background(if (isPlaying) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else Color.Transparent)
                            .clickable(enabled = sentence.startMs != null) { onPlayFrom(sentence.startMs!!) }
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            sentence.startMs?.let(::formatPrecise) ?: "–",
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = PlexMono,
                            color = if (isPlaying) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(sentence.text, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

/**
 * Live, every frame: the audio position (predicted, as the highlight does), the sentence the highlight shows and its
 * start, the gap between them, the delay Android reports for the output, the output itself, and audio underruns.
 */
@Composable
private fun LiveReadout(player: PlayerState, sentences: List<DevSentence>, output: AudioOutput?) {
    val predictor = remember { PositionPredictor() }
    predictor.report(player.positionMs, player.positionAtNanos, player.speed, player.isPlaying && !player.isBuffering)
    var now by remember { mutableLongStateOf(System.nanoTime()) }
    LaunchedEffect(player.isPlaying) {
        while (player.isPlaying) withFrameNanos { now = System.nanoTime() }
    }
    val line = liveLine(predictor.predict(now), Highlight.LEAD_MS, sentences)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Live", style = MaterialTheme.typography.titleSmall)
        InfoRow("Player position", formatPrecise(line.positionMs))
        InfoRow("Highlighted sentence", line.sentence?.let { "${it.id.chapter}:${it.id.sentence}" } ?: "–")
        line.sentence?.let { Text(it.text, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        InfoRow("Its start", line.sentence?.startMs?.let(::formatPrecise) ?: "–")
        InfoRow("Gap (position − start)", line.gapMs?.let { "%+,d ms".format(it) } ?: "–")
        InfoRow("Highlight lead", "${Highlight.LEAD_MS} ms")
        InfoRow("Output", output?.label ?: "–")
        InfoRow("Reported output latency", output?.reportedLatencyMs?.let { "$it ms" } ?: "unknown")
        InfoRow("Audio underruns", "${PlaybackSmoothness.underruns}")
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Text(value, style = MaterialTheme.typography.bodyMedium, fontFamily = PlexMono)
    }
}

/** The loudness results (after Measure): numbers and the two graphs. */
@Composable
private fun LoudnessDetails(state: DevLoudnessState) {
    val result = state.result ?: return
    val pauses = state.pauses ?: return
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val speed = result.audioMs.toDouble() / result.decodeMs.coerceAtLeast(1)
        InfoRow("Time taken", "%.1f s (%.0f× real time)".format(result.decodeMs / 1000.0, speed))
        InfoRow("Audio measured", formatTime(result.audioMs))
        InfoRow("Frames (10 ms)", "%,d".format(result.frames.size))
        InfoRow("Pauses found", "%,d".format(pauses.pauses.size))
        InfoRow("Quiet below", "%.1f dB".format(state.thresholdDb ?: 0f))
        InfoRow(
            "Java heap: peak (+ for measuring)",
            "%.1f MB (+%.1f)".format(result.peakJavaHeapBytes / 1_048_576.0, (result.peakJavaHeapBytes - result.startJavaHeapBytes) / 1_048_576.0),
        )
        InfoRow(
            "Native heap: peak (+ for measuring)",
            "%.1f MB (+%.1f)".format(result.peakNativeHeapBytes / 1_048_576.0, (result.peakNativeHeapBytes - result.startNativeHeapBytes) / 1_048_576.0),
        )
        InfoRow("Loudness data kept", "%.2f MB".format(result.frames.size * 4 / 1_048_576.0))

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
        val shown = pauses.pauses.filter { it.end > from && it.start < to }.take(8)
        Text(
            shown.joinToString("\n") { p ->
                "pause ${formatPrecise(result.startMs + p.start * FRAME_MS)} → ${formatPrecise(result.startMs + p.end * FRAME_MS)} (${p.frames * FRAME_MS} ms)"
            },
            style = MaterialTheme.typography.bodySmall,
            fontFamily = PlexMono,
        )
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
