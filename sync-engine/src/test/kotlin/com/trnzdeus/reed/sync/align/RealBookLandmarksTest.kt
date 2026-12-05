package com.trnzdeus.reed.sync.align

import com.trnzdeus.reed.sync.landmarks.ClipPlan
import com.trnzdeus.reed.sync.landmarks.LandmarkMatcher
import com.trnzdeus.reed.sync.landmarks.Landmarks
import java.io.File
import kotlin.math.abs
import kotlin.test.Test

/**
 * Step 45 (docs/results-landmarks.md): landmarks on the five books, on the Mac, with the app's own Kotlin rules.
 *
 * 1. `REED_LANDMARK_CLIPS=1 ./gradlew :sync-engine:test --tests '*RealBookLandmarksTest*' --rerun -i` writes each book's
 *    clip plan (`landmark-clips.tsv`: audio chapter, start, end in whole-book ms, why), from today's alignment.
 * 2. `tools/landmarks/recognise.py` hears those clips with the same speech model as the app (sherpa-onnx, Conformer-CTC
 *    small int8) and writes `landmark-words.tsv` (audio chapter, clip start, clip end, word, word start ms).
 * 3. `REED_LANDMARKS=1 …` (same command) prints, for each book, before → after (within 0.5 s, median gap), the known
 *    misses, and the same with the filters off. `REED_LANDMARK_GRID=1` tries the anchor settings on Dawnshard's TUNING
 *    set only. Skipped unless asked: testdata/ is local.
 */
class RealBookLandmarksTest {
    private val testdata = File(System.getProperty("user.dir")).parentFile.resolve("testdata")

    /** Step 46: REED_LM_AGREE=0.8 switches filter 4 on with that share (docs/results-words.md). */
    private val lm = Landmarks.Settings().let { d ->
        d.copy(minWordAgreement = System.getenv("REED_LM_AGREE")?.toDouble() ?: d.minWordAgreement,
            // W9b: REED_LM_SHIFT=off switches filter 5 off, a number sets its bar (docs/results-w9b.md)
            minShiftLead = System.getenv("REED_LM_SHIFT")?.let { if (it == "off") null else it.toDouble() } ?: d.minShiftLead,
            maxShiftStandOut = System.getenv("REED_LM_STANDOUT")?.let { if (it == "off") null else it.toDouble() } ?: d.maxShiftStandOut)
    }

    /**
     * W9b: filter 5's bar tried on Dawnshard's TUNING set only (`REED_LANDMARK_SHIFT_GRID=1`): the score with landmarks,
     * and how many clips shifted ±20 s are still used, for each bar.
     */
    @Test
    fun tuneShiftOnDawnshardsTuningSet() {
        if (System.getenv("REED_LANDMARK_SHIFT_GRID") !in setOf("1", "2")) return
        val clips = heard("dawnshard-aligner") ?: return
        val book = load("dawnshard-aligner", "truth.tsv") ?: return
        val before = book.alignFull(learning = true)
        val local = { c: RealChapters.Chapter -> before.getValue(c.index).map { it.startMs - c.startMs } }
        // REED_LANDMARK_SHIFT_GRID=2: version 2's stand-out limits instead of version 1's bars
        val v2 = System.getenv("REED_LANDMARK_SHIFT_GRID") == "2"
        val bars: List<Double?> = if (v2) listOf(null, 4.0, 3.5, 3.0, 2.5, 2.0, 1.5, 1.0) else listOf(null, -0.10, -0.075, -0.05, -0.03, -0.02, 0.0)
        for (bar in bars) {
            val s = if (v2) Landmarks.Settings(maxShiftStandOut = bar) else Landmarks.Settings(minShiftLead = bar)
            val a = book.score(aligned = book.starts(book.alignWithLandmarks(clips, landmarkSettings = s, before = before)))
            val used = listOf(20_000L, -20_000L).map { shift ->
                book.chapters.sumOf { c ->
                    val starts = local(c)
                    clips[c.index].orEmpty().count { clip ->
                        val moved = Landmarks.Clip(clip.startMs - c.startMs + shift, clip.endMs - c.startMs + shift,
                            clip.words.map { it.copy(startMs = it.startMs - c.startMs + shift) })
                        val r = Landmarks.find(c.sentences.map { it.text }, starts, Pauses.detect(c.loudness), c.endMs - c.startMs,
                            listOf(moved), fileStart = c.windowMs >= 60_000, settings = s)
                        r.kept.any { abs(it.atMs - starts[it.sentenceIndex]) > 10_000 }
                    }
                }
            }
            println("shift bar %s: tuning %.2f%% (%d ms); shifted clips used +20 s %d, -20 s %d".format(
                bar?.let { "%+.3f".format(it) } ?: "off", a.percent, a.medianGapMs, used[0], used[1]))
        }
    }

    /** folder, the truth files to score (first = the one the keep rule uses) */
    private val books = listOf(
        "dawnshard-aligner" to listOf("truth-heldout.tsv", "truth.tsv"),
        "jekyll-aligner" to listOf("truth.tsv"),
        "cotw-aligner" to listOf("truth.tsv"),
        "carol-aligner" to listOf("truth.tsv"),
        "pp-aligner-41h" to listOf("truth.tsv"),
    )

    private fun load(folder: String, truth: String): RealChapters? {
        val dir = testdata.resolve(folder)
        if (!dir.resolve(truth).exists()) return null
        val cmu = CmuDict.pronunciations ?: return null
        return RealChapters.load(dir, truth, length = SpokenLength(cmu), clauses = true)
    }

    @Test
    fun writeClipPlans() {
        if (System.getenv("REED_LANDMARK_CLIPS") != "1") return
        for ((folder, truths) in books) {
            val book = load(folder, truths.first()) ?: continue
            val before = book.alignFull(learning = true)
            val out = StringBuilder("audio_chapter\tstart_ms\tend_ms\twhy\n")
            var n = 0
            for (c in book.chapters) {
                val starts = before.getValue(c.index).map { it.startMs - c.startMs }
                for (p in ClipPlan.plan(c.endMs - c.startMs, starts, c.sentences.map { it.units ?: 0.0 })) {
                    out.append("${c.index}\t${c.startMs + p.startMs}\t${c.startMs + p.endMs}\t${p.why}\n"); n++
                }
            }
            testdata.resolve(folder).resolve("landmark-clips.tsv").writeText(out.toString())
            println("$folder: $n clips")
        }
    }

    private fun heard(folder: String): Map<Int, List<Landmarks.Clip>>? {
        // Step 46: REED_LANDMARK_WORDS=landmark-words-ort.tsv reads the words heard by the Kotlin speech path instead
        val f = testdata.resolve(folder).resolve(System.getenv("REED_LANDMARK_WORDS") ?: "landmark-words.tsv")
        if (!f.exists()) return null
        val rows = f.readLines().drop(1).map { it.split("\t") }
        return rows.groupBy { it[0].toInt() }.mapValues { (_, r) ->
            r.groupBy { it[1].toLong() to it[2].toLong() }.map { (span, words) ->
                Landmarks.Clip(span.first, span.second, words.filter { it.size > 4 && it[3].isNotEmpty() }
                    .flatMap { w -> com.trnzdeus.reed.sync.landmarks.SpokenWords.heard(w[3]).map { LandmarkMatcher.Heard(it, w[4].toLong()) } })
            }.sortedBy { it.startMs }
        }
    }

    @Test
    fun beforeAndAfter() {
        if (System.getenv("REED_LANDMARKS") != "1") return
        val summary = StringBuilder("\n== Step 45 landmarks: before → after (within 0.5 s, median gap)\n")
        for ((folder, truths) in books) {
            val clips = heard(folder) ?: run { summary.append("$folder: no landmark-words.tsv\n"); null } ?: continue
            for (truth in truths) {
                val book = load(folder, truth) ?: continue
                val before = book.alignFull(learning = true)
                val found = HashMap<Int, Landmarks.Result>()
                val after = book.alignWithLandmarks(clips, landmarkSettings = lm, found = found, before = before)
                val unfiltered = book.alignWithLandmarks(clips, filters = false, before = before)
                val b = book.score(aligned = book.starts(before))
                val a = book.score(aligned = book.starts(after))
                val u = book.score(aligned = book.starts(unfiltered))
                val kept = found.values.sumOf { it.kept.size }
                val rejected = found.values.flatMap { it.rejected }
                val refused = found.values.flatMap { it.refused }
                summary.append("%s/%s: %.2f%% (%d ms) → %.2f%% (%d ms); filters off %.2f%%; landmarks kept %d, rejected %d %s, clips refused %d %s\n".format(
                    folder, truth, b.percent, b.medianGapMs, a.percent, a.medianGapMs, u.percent, kept, rejected.size,
                    rejected.groupingBy { it.reason }.eachCount(), refused.size, refused.groupingBy { it.reason }.eachCount()))
                summary.append("   per chapter before:${b.perChapter}\n   per chapter after: ${a.perChapter}\n")
                misses(folder, book, before, after, summary)
            }
        }
        println(summary)
        testdata.resolve("landmarks-summary.txt").writeText(summary.toString())
    }

    /** The known misses (docs/results-landmarks.md), before → after. */
    private fun misses(folder: String, book: RealChapters, before: Map<Int, List<AlignedSentence<String>>>, after: Map<Int, List<AlignedSentence<String>>>, out: StringBuilder) {
        fun firstErrors(ch: Int, aligned: Map<Int, List<AlignedSentence<String>>>, n: Int = 3): String {
            val truth = book.truthOf(ch)
            val c = book.chapters.first { it.index == ch }
            return c.sentences.zip(aligned.getValue(ch)).filter { it.first.id in truth }.take(n)
                .joinToString(" ") { (s, a) -> "%+.1f".format((a.startMs - truth.getValue(s.id)) / 1000.0) } + " s"
        }
        fun chapterScore(ch: Int, aligned: Map<Int, List<AlignedSentence<String>>>): String {
            val truth = book.truthOf(ch)
            val c = book.chapters.first { it.index == ch }
            val errs = c.sentences.zip(aligned.getValue(ch)).mapNotNull { (s, a) -> truth[s.id]?.let { a.startMs - it } }
            val worst = errs.maxByOrNull { abs(it) } ?: 0
            return "%d/%d, worst %+.1f s".format(errs.count { abs(it) <= 500 }, errs.size, worst / 1000.0)
        }
        val chapters = when (folder) {
            "carol-aligner" -> listOf(0 to "Stave One")
            "pp-aligner-41h" -> listOf(45 to "Ch 46", 35 to "Ch 36", 18 to "Ch 19", 33 to "Ch 34", 48 to "Ch 49", 54 to "Ch 55")
            else -> emptyList()
        }
        for ((ch, name) in chapters) {
            out.append("   known miss %s (audio %d): %s, first measured %s  →  %s, first measured %s\n".format(
                name, ch, chapterScore(ch, before), firstErrors(ch, before), chapterScore(ch, after), firstErrors(ch, after)))
        }
    }

    /**
     * How right the landmarks themselves are (`REED_LANDMARK_DIAG=<folder>`, scored with that folder's first truth file):
     * each kept / rejected landmark against the measured start of its sentence, and each chapter before → after.
     */
    @Test
    fun diagnose() {
        val folder = System.getenv("REED_LANDMARK_DIAG") ?: return
        val truthFile = System.getenv("REED_LANDMARK_TRUTH") ?: books.first { it.first == folder }.second.first()
        val clips = heard(folder) ?: return
        val book = load(folder, truthFile) ?: return
        val before = book.alignFull(learning = true)
        val found = HashMap<Int, Landmarks.Result>()
        val env = { k: String -> System.getenv(k) }
        val ls = Landmarks.Settings().let { d -> d.copy(slackMs = env("REED_LM_SLACK")?.toLong() ?: d.slackMs,
            costPerSecond = env("REED_LM_COST")?.toDouble() ?: d.costPerSecond, preferenceCostPerSecond = env("REED_LM_PREF")?.toDouble() ?: d.preferenceCostPerSecond) }
        val after = book.alignWithLandmarks(clips, landmarkSettings = ls, found = found, before = before)
        val errs = mutableListOf<Long>()
        for (c in book.chapters.sortedBy { it.index }) {
            val truth = book.truthOf(c.index)
            val r = found[c.index] ?: continue
            fun line(l: Landmarks.Landmark): String {
                val id = c.sentences[l.sentenceIndex].id
                val t = truth[id]?.let { c.startMs + l.atMs - it }
                return "s%d %s at %.1fs heard %+d err %s %s".format(l.sentenceIndex, id, (c.startMs + l.atMs) / 1000.0, l.atMs - l.heardMs, t?.toString() ?: "-", l.reason ?: "")
            }
            r.kept.forEach { l -> c.sentences[l.sentenceIndex].id.let { id -> truth[id]?.let { errs += c.startMs + l.atMs - it } } }
            val b = c.sentences.zip(before.getValue(c.index)).count { (s, a) -> truth[s.id]?.let { abs(a.startMs - it) <= 500 } == true }
            val a = c.sentences.zip(after.getValue(c.index)).count { (s, a) -> truth[s.id]?.let { abs(a.startMs - it) <= 500 } == true }
            println("ch ${c.index}: $b → $a of ${truth.size}; kept ${r.kept.size}, rejected ${r.rejected.size}, refused ${r.refused.size}")
            if (a < b || System.getenv("REED_LANDMARK_ALL") == "1") {
                r.kept.forEach { println("   kept " + line(it)) }
                r.rejected.forEach { println("   rejected " + line(it)) }
                // the sentences that got worse
                c.sentences.zip(before.getValue(c.index).zip(after.getValue(c.index))).withIndex().forEach { (k, x) ->
                    val (s, ba) = x
                    val t = truth[s.id] ?: return@forEach
                    val eb = ba.first.startMs - t; val ea = ba.second.startMs - t
                    if (abs(eb) <= 500 && abs(ea) > 500) println("   worse s$k ${s.id}: %+d → %+d ms".format(eb, ea))
                }
            }
        }
        val sorted = errs.map { abs(it) }.sorted()
        println("landmarks with a measured sentence: ${errs.size}; |error| median ${sorted.getOrNull(sorted.size / 2)} ms; within 0.1 s ${sorted.count { it <= 100 }}, 0.5 s ${sorted.count { it <= 500 }}, over 1 s ${sorted.count { it > 1000 }}")
    }

    /** One chapter re-aligned several ways (`REED_LANDMARK_PROBE=<folder>:<audio chapter>`), to see what upsets it. */
    @Test
    fun probe() {
        val (folder, chText) = System.getenv("REED_LANDMARK_PROBE")?.split(":") ?: return
        val ch = chText.toInt()
        val clips = heard(folder) ?: return
        val book = load(folder, books.first { it.first == folder }.second.last()) ?: return
        val before = book.alignFull(learning = true)
        val found = HashMap<Int, Landmarks.Result>()
        book.alignWithLandmarks(clips, found = found, before = before)
        val c = book.chapters.first { it.index == ch }
        val r = found.getValue(ch)
        val truth = book.truthOf(ch)
        fun score(label: String, aligned: List<AlignedSentence<String>>) {
            val ok = c.sentences.zip(aligned).count { (s, a) -> truth[s.id]?.let { abs(c.startMs + a.startMs - it) <= 500 } == true }
            println("  $label: $ok of ${truth.size}")
        }
        val prior = NarratorLearning.typical(emptyList())
        score("plain, no landmarks", PauseRhythmAligner.align(c.loudness, c.sentences, c.windowMs))
        score("plain, anchors", PauseRhythmAligner.align(c.loudness, c.sentences, c.windowMs, anchors = r.anchors))
        score("plain, preferences", PauseRhythmAligner.align(c.loudness, c.sentences, c.windowMs, preferences = r.preferences))
        score("plain, both", PauseRhythmAligner.align(c.loudness, c.sentences, c.windowMs, anchors = r.anchors, preferences = r.preferences))
        score("learning, no landmarks", PauseRhythmAligner.alignLearning(c.loudness, c.sentences, c.windowMs, prior = prior).aligned)
        score("learning, anchors", PauseRhythmAligner.alignLearning(c.loudness, c.sentences, c.windowMs, anchors = r.anchors, prior = prior).aligned)
        score("learning, both", PauseRhythmAligner.alignLearning(c.loudness, c.sentences, c.windowMs, anchors = r.anchors, preferences = r.preferences, prior = prior).aligned)
        for (n in listOf(1, 3, 6, 12)) score("plain, first $n anchors", PauseRhythmAligner.align(c.loudness, c.sentences, c.windowMs, anchors = r.anchors.take(n)))
        // which single anchor (on top of the first 6) makes it fall back
        for (i in 6 until minOf(r.anchors.size, 14)) {
            val l = PauseRhythmAligner.alignLearning(c.loudness, c.sentences, c.windowMs, anchors = r.anchors.take(6) + r.anchors[i], prior = prior)
            println("  first 6 + anchor $i (${r.anchors[i].sentenceIndex}@${r.anchors[i].atMs}): fell back ${l.fellBack}; before it starts at ${before.getValue(ch)[r.anchors[i].sentenceIndex].startMs - c.startMs}")
        }
        println("  anchors: " + r.anchors.joinToString { "${it.sentenceIndex}@${it.atMs}" })
    }


    /**
     * The filters tested on purpose on the real books (`REED_LANDMARK_WRONG=1`): wrong matches fed in, each counted as
     * refused by the matcher, rejected by a filter, or (wrongly) used, with the filters on and off.
     * 1. a clip from another chapter (the next one) matched in this chapter;
     * 2. a real clip with every word's time moved by +20 s and by −20 s;
     * 3. a phrase that repeats: the words of a passage that appears word for word elsewhere in the same chapter, heard
     *    where its first place is.
     */
    @Test
    fun wrongMatchesOnPurpose() {
        if (System.getenv("REED_LANDMARK_WRONG") != "1") return
        val out = StringBuilder("\n== Step 45 filters on purpose (refused by the matcher / rejected by a filter / used)\n")
        for ((folder, truths) in books) {
            val clips = heard(folder) ?: continue
            val book = load(folder, truths.first()) ?: continue
            val before = book.alignFull(learning = true)
            val chapters = book.chapters.sortedBy { it.index }
            fun tally(label: String, cases: List<Triple<RealChapters.Chapter, List<Long>, Landmarks.Clip>>, wrong: (Landmarks.Landmark, RealChapters.Chapter) -> Boolean) {
                for (filters in listOf(true, false)) {
                    var refused = 0; var rejected = 0; var used = 0
                    for ((c, starts, clip) in cases) {
                        val r = Landmarks.find(c.sentences.map { it.text }, starts, Pauses.detect(c.loudness), c.endMs - c.startMs, listOf(clip),
                            fileStart = c.windowMs >= 60_000, settings = lm, filters = filters)
                        val bad = r.kept.filter { wrong(it, c) }
                        if (filters && bad.isNotEmpty() && label.startsWith("clip from")) bad.forEach { l ->
                            println("   used from another chapter: $folder ch ${c.index} s${l.sentenceIndex} '${c.sentences[l.sentenceIndex].text.take(60)}' heard " +
                                clip.words.take(12).joinToString(" ") { it.word })
                        }
                        when {
                            r.kept.isEmpty() && r.rejected.isEmpty() -> refused++
                            bad.isNotEmpty() -> used++
                            else -> rejected++
                        }
                    }
                    out.append("%s %-28s filters %-3s: %d / %d / %d of %d\n".format(folder, label, if (filters) "on" else "off", refused, rejected, used, cases.size))
                }
            }
            val local = { c: RealChapters.Chapter -> before.getValue(c.index).map { it.startMs - c.startMs } }
            fun localClip(c: RealChapters.Chapter, clip: Landmarks.Clip, shift: Long = 0, into: RealChapters.Chapter = c) = Landmarks.Clip(
                clip.startMs - c.startMs + shift, clip.endMs - c.startMs + shift, clip.words.map { it.copy(startMs = it.startMs - c.startMs + shift) })
            // 1. another chapter's clip: its words heard at the same place in this chapter's audio
            val other = chapters.zipWithNext().flatMap { (a, b) ->
                clips[a.index].orEmpty().map { clip -> Triple(b, local(b), localClip(a, clip)) }
            }
            tally("clip from another chapter", other) { _, _ -> true } // any landmark here is wrong
            // 2. shifted ±20 s: a landmark is wrong if it's 10 s or more from where today's timing has its sentence
            for (shift in listOf(20_000L, -20_000L)) {
                val shifted = chapters.flatMap { c -> clips[c.index].orEmpty().map { Triple(c, local(c), localClip(c, it, shift)) } }
                tally("clip shifted %+d s".format(shift / 1000), shifted) { l, c -> abs(l.atMs - local(c)[l.sentenceIndex]) > 10_000 }
            }
            // 3. a repeated phrase: 8 words that also appear elsewhere in the chapter, heard at the first place's time
            val repeats = chapters.flatMap { c ->
                val words = LandmarkMatcher.chapterWords(c.sentences.map { it.text })
                val seen = HashMap<List<String>, Int>()
                val pairs = ArrayList<Pair<Int, Int>>()
                for (i in 0..words.size - 8) {
                    val key = words.subList(i, i + 8).map { it.word }
                    val first = seen[key]
                    if (first != null && i - first > 50) pairs += first to i else if (first == null) seen[key] = i
                }
                pairs.distinctBy { it.second / 50 }.take(5).map { (first, second) ->
                    val starts = local(c)
                    val at = starts[words[first].sentenceIndex]
                    // the phrase as heard: the 8 repeated words at roughly 3 words a second from the first place
                    val heard = (0 until 8).map { LandmarkMatcher.Heard(words[first + it].word, at + it * 330L) }
                    Triple(c, starts, Landmarks.Clip(at, at + 15_000, heard))
                }
            }
            if (repeats.isNotEmpty()) tally("a phrase that repeats", repeats) { _, _ -> true }
            else out.append("$folder: no 8-word phrase repeats inside a chapter\n")
        }
        println(out)
        testdata.resolve("landmarks-wrong.txt").writeText(out.toString())
    }

    /**
     * W9b (filter 5): for each clip, how well it fits the sound where it was heard minus how well it fits at its best
     * other place within ±30 s ("lead"), for the real clips and the same clips shifted ±20 s
     * (`REED_LANDMARK_SHIFT=<folder>[,<folder>…]`). Only clips the matcher accepts count (the others never become
     * landmarks). Prints the leads' spread and, for each bar, how many real clips it would drop and shifted clips it
     * would catch.
     */
    @Test
    fun shiftStudy() {
        val folders = System.getenv("REED_LANDMARK_SHIFT")?.split(",") ?: return
        for (folder in folders) {
            val clips = heard(folder) ?: continue
            val book = load(folder, books.first { it.first == folder }.second.last()) ?: continue
            val before = book.alignFull(learning = true)
            val real = ArrayList<Double>()
            val shifted = ArrayList<Double>()
            val realOut = ArrayList<Double>()
            val shiftedOut = ArrayList<Double>()
            val t0 = System.nanoTime()
            var n = 0
            for (c in book.chapters) {
                val chapterMs = c.endMs - c.startMs
                val pauses = Pauses.detect(c.loudness)
                val frames = Landmarks.PauseFrames(pauses)
                val starts = before.getValue(c.index).map { it.startMs - c.startMs }
                val texts = c.sentences.map { it.text }
                for (clip in clips[c.index].orEmpty()) {
                    for (shift in listOf(0L, 20_000L, -20_000L)) {
                        val local = Landmarks.Clip(clip.startMs - c.startMs + shift, clip.endMs - c.startMs + shift,
                            clip.words.map { it.copy(startMs = it.startMs - c.startMs + shift) })
                        // only clips that would give landmarks (filters 1–4 aside)
                        val r = Landmarks.find(texts, starts, pauses, chapterMs, listOf(local), filters = false)
                        if (r.kept.isEmpty()) continue
                        val fit = Landmarks.shiftFit(local, frames, chapterMs); n++
                        if (fit.checks < Landmarks.MIN_WORD_CHECKS) continue
                        (if (shift == 0L) real else shifted) += fit.atZero - fit.bestElsewhere
                        (if (shift == 0L) realOut else shiftedOut) += fit.standOut
                    }
                }
            }
            val ms = (System.nanoTime() - t0) / 1_000_000
            fun q(l: List<Double>, p: Double) = l.sorted().let { s -> if (s.isEmpty()) Double.NaN else s[((s.size - 1) * p).toInt()] }
            println("== $folder: real clips ${real.size}, shifted ${shifted.size} ($n fits, $ms ms)")
            println("   real lead    min %.3f  5%% %.3f  25%% %.3f  median %.3f".format(q(real, 0.0), q(real, 0.05), q(real, 0.25), q(real, 0.5)))
            println("   shifted lead median %.3f  75%% %.3f  95%% %.3f  max %.3f".format(q(shifted, 0.5), q(shifted, 0.75), q(shifted, 0.95), q(shifted, 1.0)))
            for (bar in listOf(-0.10, -0.05, -0.02, 0.0, 0.02, 0.05)) {
                println("   bar lead >= %+.2f: real dropped %d of %d, shifted caught %d of %d".format(bar,
                    real.count { it < bar }, real.size, shifted.count { it < bar }, shifted.size))
            }
            // version 2: stand-out (spreads by which the best other place beats this one)
            println("   v2 real stand-out    median %.2f  75%% %.2f  95%% %.2f  max %.2f".format(q(realOut, 0.5), q(realOut, 0.75), q(realOut, 0.95), q(realOut, 1.0)))
            println("   v2 shifted stand-out min %.2f  5%% %.2f  25%% %.2f  median %.2f".format(q(shiftedOut, 0.0), q(shiftedOut, 0.05), q(shiftedOut, 0.25), q(shiftedOut, 0.5)))
            for (k in listOf(0.5, 1.0, 1.5, 2.0, 2.5, 3.0)) {
                println("   v2 stand-out <= %.1f: real dropped %d of %d, shifted caught %d of %d".format(k,
                    realOut.count { it > k }, realOut.size, shiftedOut.count { it > k }, shiftedOut.size))
            }
        }
    }

    /**
     * The floors with landmarks (Step 45, docs/results-landmarks.md: the results then minus 2 points). Run whenever the
     * books' heard words (`landmark-words.tsv`) are there; skipped otherwise (CI: testdata/ is local).
     */
    @Test
    fun withLandmarksNoBookGetsWorse() {
        val floors = listOf(
            Triple("dawnshard-aligner", "truth-heldout.tsv", 95.6), Triple("dawnshard-aligner", "truth.tsv", 95.9),
            Triple("jekyll-aligner", "truth.tsv", 94.4), Triple("cotw-aligner", "truth.tsv", 92.9),
            Triple("carol-aligner", "truth.tsv", 97.3), Triple("pp-aligner-41h", "truth.tsv", 94.4),
        )
        for ((folder, truth, result) in floors) {
            val clips = heard(folder) ?: run { println("$folder: no landmark-words.tsv, skipped"); null } ?: continue
            val book = load(folder, truth) ?: continue
            val s = book.score(aligned = book.starts(book.alignWithLandmarks(clips)))
            println("%s/%s with landmarks: %.1f%% (floor %.1f%%)".format(folder, truth, s.percent, result - 2))
            kotlin.test.assertTrue(s.percent >= result - 2, "$folder/$truth with landmarks: %.1f%%, below the floor of %.1f%%".format(s.percent, result - 2))
        }
    }

    /** Anchor settings tried on Dawnshard's TUNING set only (docs/results-landmarks.md). */
    @Test
    fun tuneOnDawnshardsTuningSet() {
        if (System.getenv("REED_LANDMARK_GRID") != "1") return
        val clips = heard("dawnshard-aligner") ?: return
        val book = load("dawnshard-aligner", "truth.tsv") ?: return
        val before = book.alignFull(learning = true)
        println("before: %.1f%%".format(book.score(aligned = book.starts(before)).percent))
        for (slack in listOf(500L, 1_000L, 2_000L)) for (cost in listOf(2.0, 4.0, 8.0, 16.0)) for (pref in listOf(0.0, 8.0)) {
            val s = Landmarks.Settings(slackMs = slack, costPerSecond = cost, preferenceCostPerSecond = pref)
            val hows = HashMap<Int, com.trnzdeus.reed.sync.landmarks.LandmarkAlign.How>()
            val a = book.score(aligned = book.starts(book.alignWithLandmarks(clips, landmarkSettings = s, before = before, hows = hows)))
            println("slack %d cost %.0f pref %.0f: %.1f%% (%d ms) %s".format(slack, cost, pref, a.percent, a.medianGapMs, hows.values.groupingBy { it }.eachCount()))
        }
    }
}
