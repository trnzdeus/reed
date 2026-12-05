package com.trnzdeus.reed.audio

import com.trnzdeus.reed.epub.EpubFile
import com.trnzdeus.reed.sync.chapters.AudioChapter
import com.trnzdeus.reed.sync.chapters.FileSource
import com.trnzdeus.reed.sync.chapters.Mp3Index
import com.trnzdeus.reed.sync.chapters.SingleFileChapters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Ignore
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/**
 * The chapter finders on real books (Steps 39, 39b, 39c), run on the Mac with material in testdata/ (git-ignored, never
 * committed; see docs/test-material.md). Every test skips itself when its files aren't there (CI).
 *
 * Two books, so the engine isn't tuned on one:
 * - **Dawnshard** (the owner's copy): the M4B's 26 markers are the answer key; a VBR and a CBR MP3 made from it.
 * - **Jekyll & Hyde** (Project Gutenberg #43 + LibriVox, read by Kristin Hughes, public domain): ten MP3s, one per
 *   chapter; joined into one CBR MP3 the joins are the answer key.
 */
class RealBookChaptersTest {
    private val dir = File(System.getProperty("user.dir")).parentFile.resolve("testdata")

    /**
     * One book for the one-file finder. [truth]: boundary → its true start (ms); [inside]: the boundaries the answer
     * key can't place exactly, each with the stretch where a start is still right (no book text is heard in it).
     */
    private class Book(
        val label: String,
        val epub: File,
        val frames: File,
        val mp3: File?,
        val truth: () -> Map<Int, Long>,
        val openFirst: Int,
        val acceptable: (Int, Long, Long, FloatArray) -> Boolean,
        val minMedianMs: Long,
    )

    /** Each book's quiet threshold, worked out once (it reads the whole book's loudness). */
    private val thresholds = HashMap<Int, Float>()

    // The text-less stretches, read once (the export checks hundreds of times per break)
    private val cotwOk by lazy { cotwTextless() }
    private val carolOk by lazy { carolTextless() }
    private val ppOk by lazy { ppTextless() }

    // ---- Dawnshard ----
    private val dawnshardEpub = dir.resolve("dawnshard-mp3-test.epub")
    private val dawnshardKey = dir.resolve("dawnshard-m4b-chapters.json")

    private fun dawnshardMarkers(): List<Pair<String, Long>> =
        Regex(""""start_time":\s*"([0-9.]+)".*?"title":\s*"([^"]*)"""", RegexOption.DOT_MATCHES_ALL)
            .findAll(dawnshardKey.readText()).map { it.groupValues[2] to (it.groupValues[1].toDouble() * 1000).toLong() }.toList()

    /** Within 1 s of the marker, or (where the publisher put a marker in the middle of a silence) inside that same silence. */
    private val withinOneSecondOrSameSilence = { _: Int, found: Long, truth: Long, loud: FloatArray ->
        val threshold = thresholds.getOrPut(System.identityHashCode(loud)) { com.trnzdeus.reed.sync.align.Pauses.threshold(loud) }
        abs(found - truth) <= 1_000 || ((minOf(found, truth) / 10).toInt() until (maxOf(found, truth) / 10).toInt()).all { loud[it] < threshold }
    }

    private fun dawnshard(label: String, frames: String, mp3: String?) = Book(
        label, dawnshardEpub, dir.resolve(frames), mp3?.let(dir::resolve),
        truth = { dawnshardMarkers().drop(1).mapIndexed { i, m -> i to m.second }.toMap() }, // marker 0 = the opening credits
        openFirst = 13, acceptable = withinOneSecondOrSameSilence, minMedianMs = 60,
    )

    // ---- Jekyll & Hyde ----
    private val jekyllEpub = dir.resolve("jekyll-one-test.epub")
    private val jekyllKey = dir.resolve("jekyll-joins.json")

    /** The ten files' start times in the joined file (ms). */
    private fun jekyllJoins(): List<Long> = Regex(""""start_s":\s*([0-9.]+)""").findAll(jekyllKey.readText()).map { (it.groupValues[1].toDouble() * 1000).toLong() }.toList()

    private fun jekyllTitles(): List<String> = Regex(""""title":\s*"([^"]*)"""").findAll(jekyllKey.readText()).map { it.groupValues[1] }.toList()

    /**
     * Boundary b (1…9) = where chapter b + 1 starts. The join between file b and file b + 1 lies in a 6–8 s silence
     * (the end of one file, then the next file's lead-in); Reed starts a chapter 0.75 s before the voice comes back
     * (as Dawnshard's publisher markers do), so the true start is the first sound after the join minus 0.75 s.
     * The found start must also be inside the join's own silence (checked by [withinOneSecondOrSameSilence]).
     */
    private fun jekyllTruth(): Map<Int, Long> {
        val loud = loudness(dir.resolve("jekyll-one.f32"))
        val threshold = com.trnzdeus.reed.sync.align.Pauses.threshold(loud)
        return jekyllJoins().withIndex().drop(1).associate { (i, join) ->
            var f = (join / 10).toInt()
            while (f < loud.size && loud[f] < threshold) f++
            println("join $i at ${join / 1000.0} s: the voice comes back ${f * 10 - join} ms after it")
            i to f * 10L - 750
        }
    }

    private val jekyll = Book(
        "Jekyll one CBR file", jekyllEpub, dir.resolve("jekyll-one.f32"), dir.resolve("jekyll-one-test.mp3"),
        truth = ::jekyllTruth,
        openFirst = 5, acceptable = withinOneSecondOrSameSilence, minMedianMs = 60,
    )

    // ---- The Call of the Wild (Step 41b: the final exam, then the third regression book) ----
    private val cotwEpub = dir.resolve("cotw-one-test.epub")
    private val cotwKey = dir.resolve("cotw-joins.json")

    private fun joinsOf(key: File): List<Long> = Regex(""""start_s":\s*([0-9.]+)""").findAll(key.readText()).map { (it.groupValues[1].toDouble() * 1000).toLong() }.toList()

    /** Boundary b = join b (where file b + 1 starts in the joined file): the answer key the step asked for. */
    private fun cotwTruth(): Map<Int, Long> = joinsOf(cotwKey).withIndex().drop(1).associate { (i, join) -> i to join }

    /**
     * Where a break may fall without putting any book text in the wrong chapter: after the last book word heard in file b
     * and before the first book sentence of file b + 1 (from the Whisper answer key, `call-of-the-wild/words-files.tsv`
     * and `truth-files.tsv`). Each LibriVox file ends with a spoken outro ("End of chapter 3 …") and the next starts with a
     * notice, so the text-less stretch around a join is 20–40 s; Reed's break lands in it, often before the outro.
     */
    private fun cotwTextless(): Map<Int, LongRange> {
        val joins = joinsOf(cotwKey)
        fun rows(name: String) = dir.resolve("call-of-the-wild/$name").readLines().drop(1).map { it.split("\t") }
        val lastWord = rows("words-files.tsv").groupBy({ it[0].toInt() }, { it[3].toLong() }).mapValues { it.value.max() }
        val firstSentence = rows("truth-files.tsv").groupBy({ it[0].toInt() }, { it[3].toLong() })
            .mapValues { (_, t) -> t.filter { it > 20_000 }.min() } // after the file's notice and title
        return (1 until joins.size).associateWith { b -> (joins[b - 1] + lastWord.getValue(b))..(joins[b] + firstSentence.getValue(b + 1)) }
    }

    private val cotw = Book(
        "Call of the Wild one CBR file", cotwEpub, dir.resolve("cotw-one.f32"), dir.resolve("cotw-one-test.mp3"),
        truth = ::cotwTruth,
        openFirst = 3,
        acceptable = { b, found, _, _ -> found in cotwOk.getValue(b) },
        // Today (Step 41b): median 1.2 s from the join (the break often lands before the previous file's outro, which is
        // as right for sync); a later change may not make it worse than 2 s
        minMedianMs = 2_000,
    )

    /** Step 41b: the third book, one CBR file, windows only. */
    @Test
    fun cotwWindowsOnly() = findAll(Book(cotw.label + ", windows only", cotw.epub, cotw.frames, null, cotw.truth, cotw.openFirst, cotw.acceptable, cotw.minMedianMs))

    /** Step 41b: the third book with its silence map (the CBR quiet-frame rule chosen on Dawnshard, its third check). */
    @Test
    fun cotwSilenceMap() = findAll(Book(cotw.label + ", silence map", cotw.epub, cotw.frames, cotw.mp3, cotw.truth, cotw.openFirst, cotw.acceptable, cotw.minMedianMs))

    /** Step 41b: seven files, one per chapter: each matched to its chapter, the Gutenberg pages to no audio. */
    @Test
    fun cotwSevenFilesMatchTheSevenChapters() {
        assumeTrue(cotwEpub.exists() && cotwKey.exists())
        val sections = EpubFile.open(cotwEpub).use { BookSections.of(it.chapters().toList(), it.tableOfContents()) }
        val joins = joinsOf(cotwKey)
        val total = Regex(""""total_samples":\s*(\d+)""").find(cotwKey.readText())!!.groupValues[1].toLong() * 1000 / 22050
        val ends = joins.drop(1) + total
        val titles = Regex(""""title":\s*"([^"]*)"""").findAll(cotwKey.readText()).map { it.groupValues[1] }.toList()
        val audio = titles.mapIndexed { i, t -> AudioChapter(t, joins[i], ends[i]) }
        val chapters = BookSections.chapters(audio, sections)
        chapters.forEach { println("${it.audioTitle}  →  ${it.epubTitle}") }
        assertEquals(7, chapters.size)
        val story = sections.filter { it.entry.title.startsWith("Chapter ") }.map { it.entry.title }
        assertEquals(7, story.size)
        chapters.forEachIndexed { i, c -> assertEquals("audio file ${i + 1}", story[i], c.epubTitle) }
    }

    // ---- A Christmas Carol (Step 41d: the second final exam, failed: docs/diagnosis-fourth-book.md; Step 41e: its
    // EPUB puts staves 1–4 in one file, now read as table-of-contents sections) ----
    private val carolEpub = dir.resolve("carol-one-test.epub")
    private val carolKey = dir.resolve("carol-joins.json")

    /** Boundary b = join b (where file b + 1 starts in the joined file). */
    private fun carolTruth(): Map<Int, Long> = joinsOf(carolKey).withIndex().drop(1).associate { (i, join) -> i to join }

    /** As [cotwTextless]: after the last book word of file b, before the first book sentence of file b + 1 (after its notice). */
    private fun carolTextless(): Map<Int, LongRange> {
        val joins = joinsOf(carolKey)
        fun rows(name: String) = dir.resolve("christmas-carol/$name").readLines().drop(1).map { it.split("\t") }
        val lastWord = rows("words-files.tsv").groupBy({ it[0].toInt() }, { it[3].toLong() }).mapValues { it.value.max() }
        val firstSentence = rows("truth-files.tsv").groupBy({ it[0].toInt() }, { it[3].toLong() })
            .mapValues { (_, t) -> t.filter { it > 20_000 }.min() }
        return (1 until joins.size).associateWith { b -> (joins[b - 1] + lastWord.getValue(b))..(joins[b] + firstSentence.getValue(b + 1)) }
    }

    private val carol = Book(
        "Christmas Carol one CBR file", carolEpub, dir.resolve("carol-one.f32"), dir.resolve("carol-one-test.mp3"),
        truth = ::carolTruth,
        openFirst = 2,
        acceptable = { b, found, _, _ -> found in carolOk.getValue(b) },
        minMedianMs = 2_000, // the same rule as the third book's, fixed in Step 41b
    )

    /** Step 41d: the fourth book, one CBR file, windows only. */
    @Test
    fun carolWindowsOnly() = findAll(Book(carol.label + ", windows only", carol.epub, carol.frames, null, carol.truth, carol.openFirst, carol.acceptable, carol.minMedianMs))

    /** Step 41d: the fourth book with its silence map. */
    @Test
    fun carolSilenceMap() = findAll(Book(carol.label + ", silence map", carol.epub, carol.frames, carol.mp3, carol.truth, carol.openFirst, carol.acceptable, carol.minMedianMs))

    /**
     * Step 41d: five files, one per stave, but the EPUB has staves 1–4 in ONE file and the end of stave 4 plus stave 5 in
     * another. Each audio file should be matched to its own stave.
     */
    @Test
    fun carolFiveFilesMatchTheFiveStaves() {
        assumeTrue(carolEpub.exists() && carolKey.exists())
        val sections = EpubFile.open(carolEpub).use { BookSections.of(it.chapters().toList(), it.tableOfContents()) }
        val joins = joinsOf(carolKey)
        val total = Regex(""""total_samples":\s*(\d+)""").find(carolKey.readText())!!.groupValues[1].toLong() * 1000 / 22050
        val ends = joins.drop(1) + total
        val titles = Regex(""""title":\s*"([^"]*)"""").findAll(carolKey.readText()).map { it.groupValues[1] }.toList()
        val audio = titles.mapIndexed { i, t -> AudioChapter(t, joins[i], ends[i]) }
        val chapters = BookSections.chapters(audio, sections)
        chapters.forEach { println("${it.audioTitle}  →  ${it.epubTitle}  (epub chapter ${it.epubChapter}…${it.epubEnd})") }
        assertEquals(5, chapters.size)
        // Step 41h: named by their own headings (stave + title), no longer the contents label "STAVE ONE."
        val staves = listOf("Stave One: Marley’s Ghost", "Stave Two: The First of the Three Spirits", "Stave Three: The Second of the Three Spirits",
            "Stave Four: The Last of the Spirits", "Stave Five: The End of It")
        chapters.forEachIndexed { i, c -> assertEquals("audio file ${i + 1}", staves[i], c.epubTitle) }
    }

    // ---- Pride and Prejudice (Step 41g: the third final exam; 61 chapters in 7 EPUB files, contents links with anchors) ----
    private val ppEpub = dir.resolve("pp-one-test.epub")
    private val ppKey = dir.resolve("pp-joins.json")

    /** Boundary b = join b (where file b + 1 starts in the joined file). */
    private fun ppTruth(): Map<Int, Long> = joinsOf(ppKey).withIndex().drop(1).associate { (i, join) -> i to join }

    /** As [carolTextless]: after the last book word of file b, before the first book sentence of file b + 1 (after its notice). */
    private fun ppTextless(): Map<Int, LongRange> {
        val joins = joinsOf(ppKey)
        fun rows(name: String) = dir.resolve("pride-and-prejudice/$name").readLines().drop(1).map { it.split("\t") }
        val lastWord = rows("words-files.tsv").groupBy({ it[0].toInt() }, { it[3].toLong() }).mapValues { it.value.max() }
        val firstSentence = rows("truth-files.tsv").groupBy({ it[0].toInt() }, { it[3].toLong() })
            .mapValues { (_, t) -> t.filter { it > 20_000 }.min() }
        return (1 until joins.size).associateWith { b -> (joins[b - 1] + lastWord.getValue(b))..(joins[b] + firstSentence.getValue(b + 1)) }
    }

    private val pp = Book(
        "Pride and Prejudice one CBR file", ppEpub, dir.resolve("pp-one.f32"), dir.resolve("pp-one-test.mp3"),
        truth = ::ppTruth,
        openFirst = 30,
        acceptable = { b, found, _, _ -> found in ppOk.getValue(b) },
        minMedianMs = 2_000, // the same rule as the third and fourth books'
    )

    /** Step 41g: the fifth book, one CBR file of 10.8 h, windows only. */
    @Ignore("Step 41i: windows only = no silence map (an M4A/M4B without markers): there's no pattern of pauses to match without decoding the whole file, so the unread preface still shifts every guess; docs/results-front-matter.md")
    @Test
    fun prideAndPrejudiceWindowsOnly() = findAll(Book(pp.label + ", windows only", pp.epub, pp.frames, null, pp.truth, pp.openFirst, pp.acceptable, pp.minMedianMs))

    /** Step 41g: the fifth book with its silence map. */
    @Test
    fun prideAndPrejudiceSilenceMap() = findAll(Book(pp.label + ", silence map", pp.epub, pp.frames, pp.mp3, pp.truth, pp.openFirst, pp.acceptable, pp.minMedianMs))

    /** Step 41g: 61 files, one per chapter, matched to the 61 chapters that share 7 EPUB files. */
    @Test
    fun prideAndPrejudice61FilesMatchThe61Chapters() {
        assumeTrue(ppEpub.exists() && ppKey.exists())
        val sections = EpubFile.open(ppEpub).use { BookSections.of(it.chapters().toList(), it.tableOfContents()) }
        val joins = joinsOf(ppKey)
        val total = Regex(""""total_samples":\s*(\d+)""").find(ppKey.readText())!!.groupValues[1].toLong() * 1000 / 22050
        val ends = joins.drop(1) + total
        val titles = Regex(""""title":\s*"([^"]*)"""").findAll(ppKey.readText()).map { it.groupValues[1] }.toList()
        val audio = titles.mapIndexed { i, t -> AudioChapter(t, joins[i], ends[i]) }
        val chapters = BookSections.chapters(audio, sections)
        println("Sections: " + sections.joinToString { "${it.entry.title} (${it.section.words})" })
        chapters.forEach { println("${it.audioTitle}  →  ${it.epubTitle}  (epub chapter ${it.epubChapter}…${it.epubEnd})") }
        assertEquals(61, chapters.size)
        val story = sections.filter { it.entry.title.contains("CHAPTER", ignoreCase = true) }.map { it.name } // Step 41h: names from headings
        assertEquals(61, story.size)
        chapters.forEachIndexed { i, c -> assertEquals("audio file ${i + 1}", story[i], c.epubTitle) }
    }

    private fun loudness(frames: File): FloatArray {
        val bytes = frames.readBytes()
        val out = FloatArray(bytes.size / 4)
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(out)
        return out
    }

    /** Step 39: listening to windows of decoded audio only (no silence map). */
    @Test
    fun dawnshardWindowsOnly() = findAll(dawnshard("Dawnshard VBR, windows only", "dawnshard-mp3.f32", null))

    /** Step 39b: the VBR file's silence map (frame sizes) first, each candidate confirmed with a few seconds. */
    @Test
    fun dawnshardSilenceMapVbr() = findAll(dawnshard("Dawnshard VBR, silence map", "dawnshard-mp3.f32", "dawnshard-mp3-test.mp3"))

    /** Step 39b: the constant-bitrate copy's silence map (global gain) first. */
    @Test
    fun dawnshardSilenceMapCbr() = findAll(dawnshard("Dawnshard CBR, silence map", "dawnshard-cbr.f32", "dawnshard-cbr-test.mp3"))

    /** Step 39c: the second book, one CBR MPEG-2 file, windows only. */
    @Test
    fun jekyllWindowsOnly() = findAll(Book(jekyll.label + ", windows only", jekyll.epub, jekyll.frames, null, jekyll.truth, jekyll.openFirst, jekyll.acceptable, jekyll.minMedianMs))

    /** Step 39c: the second book with its silence map. */
    @Test
    fun jekyllSilenceMap() = findAll(Book(jekyll.label + ", silence map", jekyll.epub, jekyll.frames, jekyll.mp3, jekyll.truth, jekyll.openFirst, jekyll.acceptable, jekyll.minMedianMs))

    /** Step 39c: ten files, one per chapter: each file matched to its chapter, the Gutenberg pages to no audio. */
    @Test
    fun jekyllTenFilesMatchTheTenChapters() {
        assumeTrue(jekyllEpub.exists() && jekyllKey.exists())
        val sections = EpubFile.open(jekyllEpub).use { BookSections.of(it.chapters().toList(), it.tableOfContents()) }
        val joins = jekyllJoins()
        val total = Regex(""""total_samples":\s*(\d+)""").find(jekyllKey.readText())!!.groupValues[1].toLong() * 1000 / 22050
        val ends = joins.drop(1) + total
        val audio = jekyllTitles().mapIndexed { i, t -> AudioChapter(t, joins[i], ends[i]) }
        val chapters = BookSections.chapters(audio, sections)
        println("Sections: " + sections.joinToString { "${it.entry.title} (${it.section.words})" })
        chapters.forEach { println("${it.audioTitle}  →  ${it.epubTitle}") }
        assertEquals(10, chapters.size)
        val story = sections.filter { it.entry.title.uppercase() == it.entry.title && "GUTENBERG" !in it.entry.title }.map { it.name }
        assertEquals(10, story.size)
        chapters.forEachIndexed { i, c -> assertEquals("audio file ${i + 1}", story[i], c.epubTitle) }
    }

    private fun findAll(book: Book) {
        assumeTrue("needs testdata/", book.epub.exists() && book.frames.exists() && (book.mp3 == null || book.mp3.exists()))
        println("== ${book.label}")
        val (epubChapters, all, title) = EpubFile.open(book.epub).use { e ->
            val ch = e.chapters().toList()
            Triple(ch, BookSections.of(ch, e.tableOfContents()), e.metadata().title)
        }
        val loud = loudness(book.frames)
        val totalMs = loud.size * 10L
        val quiet = book.mp3?.let { f -> FileSource(f).use { Mp3Index.build(it)!! }.quietRunsMs() }.orEmpty()
        if (book.mp3 != null) println("Silence map: ${quiet.size} quiet runs")
        // Step 41i: as the app does it (ChapterLoader): front/back matter optional, the pattern of lengths decides
        val plan = OneFilePlan.of(epubChapters, all, title, quiet, totalMs)
        plan.fit?.let { f -> println("Pattern: ${"%.0f".format(f.msPerWord)} ms per word, ${f.tookMs} ms; optional: " +
            plan.optional.joinToString { it.entry.title.take(30) } + "; skipped: " + plan.skipped.joinToString { it.entry.title.take(30) }) }
        val sections = plan.sections
        val narrated = sections.indices.toList()
        println("Narrated: " + narrated.joinToString { sections[it].entry.title })
        val search = SingleFileChapters.Search(narrated.map { sections[it].section.words }, totalMs, quiet = quiet, priors = plan.priors)

        // As in the app: open one chapter first (its start and end), then the next, then every other in order
        val n = narrated.size
        val order = (listOf(book.openFirst, book.openFirst + 1) + (0..n + 1)).distinct()
        var decodedMs = 0L
        var opened = 0L
        for ((k, chapter) in order.withIndex()) for (b in search.boundariesFor(chapter)) {
            if (b in search.found) continue
            val f = kotlinx.coroutines.runBlocking {
                search.find(b) { w -> loud.copyOfRange((w.first / 10).toInt(), (w.last / 10).toInt().coerceAtMost(loud.size)) }
            }
            decodedMs += f.listenedMs
            if (k == 0) opened += f.listenedMs
            println("boundary $b: guess ${f.plan.guessMs / 1000.0} s ± ${f.plan.sigmaMs / 1000} s, ${f.stage} ${f.plan.window.first / 1000}–${f.plan.window.last / 1000} s → " +
                (f.pause?.let { "${it.startMs / 1000.0} s (pause ${it.pauseMs} ms)" } ?: "NO BREAK, guess kept") + ", listened ${f.listenedMs / 1000} s")
        }
        println("The chapter opened first: ${opened / 1000} s of audio listened to")
        val found = search.all()
        assertEquals(n + 1, found.size)
        val truth = book.truth()
        val errors = truth.map { (b, ms) -> b to found[b] - ms }
        errors.forEach { (b, e) -> println("%-32s true %10.3f s  found %10.3f s  error %+6d ms".format(sections.getOrNull(narrated.getOrNull(b) ?: -1)?.entry?.title ?: "closing credits", truth.getValue(b) / 1000.0, found[b] / 1000.0, e)) }
        val sorted = errors.map { abs(it.second) }.sorted()
        val median = sorted[sorted.size / 2]
        println("${book.label}: median error $median ms, worst ${sorted.last()} ms, ${sorted.count { it <= 1_000 }} of ${sorted.size} within 1 s; audio listened to: ${decodedMs / 60_000} min of ${totalMs / 60_000}")
        exportBreaks(book, found, truth, loud, { b -> sections.getOrNull(narrated.getOrNull(b) ?: -1)?.name }) { b ->
            sections.getOrNull(narrated.getOrNull(b - 1) ?: -1)?.let { s ->
                com.trnzdeus.reed.audio.sync.ChapterText.sentences(epubChapters, s.range).takeLast(40).joinToString(" ") { it.text }
            }.orEmpty()
        }
        for ((b, e) in errors) assertTrue("${book.label} boundary $b: $e ms off", book.acceptable(b, found[b], truth.getValue(b), loud))
        assertTrue("${book.label}: median $median ms", median <= book.minMedianMs)
    }

    /**
     * Step 52d part 2: with REED_52D_EXPORT=1, writes local/52d/<book>.tsv (git-ignored: it holds chapter names) for
     * sync-engine's TitleBreakStudy: each break as found, its truth, and the stretch where a break is still right
     * (sampled every 250 ms within ±90 s of the truth), the name of the chapter it starts and the MP3.
     */
    private fun exportBreaks(book: Book, found: LongArray, truth: Map<Int, Long>, loud: FloatArray, nameOf: (Int) -> String?, endingOf: (Int) -> String) {
        if (System.getenv("REED_52D_EXPORT") != "1" || book.mp3 == null) return
        val out = dir.parentFile.resolve("local/52d").apply { mkdirs() }
        val slug = book.label.substringBefore(",").lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
        out.resolve("$slug.tsv").writeText(buildString {
            append("boundary\tfound_ms\ttruth_ms\tok_from\tok_to\tname\tmp3\tprev_ms\tnext_ms\tprev_ending\n")
            for ((b, t) in truth.toSortedMap()) {
                val ok = (-360..360).map { t + it * 250L }.filter { it >= 0 && book.acceptable(b, it, t, loud) }
                val name = nameOf(b) ?: continue // the closing credits have no title
                append("$b\t${found[b]}\t$t\t${ok.minOrNull() ?: t}\t${ok.maxOrNull() ?: t}\t${name.replace('\t', ' ')}\t${book.mp3.path}\t")
                append("${found.getOrElse(b - 1) { 0L }}\t${found.getOrElse(b + 1) { loud.size * 10L }}\t")
                append(endingOf(b).replace(Regex("\\s+"), " ") + "\n")
            }
        })
        println("Exported ${truth.size} breaks to local/52d/$slug.tsv")
    }

    /** Step 39b: the first guesses moved onto the silence map's best candidates (nothing decoded), as right after import. */
    @Test
    fun theFirstGuessesSnappedToTheSilenceMap() {
        for (book in listOf(dawnshard("Dawnshard VBR", "dawnshard-mp3.f32", "dawnshard-mp3-test.mp3"), dawnshard("Dawnshard CBR", "dawnshard-cbr.f32", "dawnshard-cbr-test.mp3"), jekyll, cotw)) {
            val file = book.mp3!!
            if (!book.epub.exists() || !file.exists()) continue
            val (sections, title) = EpubFile.open(book.epub).use { BookSections.of(it.chapters().toList(), it.tableOfContents()) to it.metadata().title }
            val narrated = SingleFileChapters.narrated(sections.map { it.section }, title)
            val index = FileSource(file).use { Mp3Index.build(it)!! }
            val search = SingleFileChapters.Search(narrated.map { sections[it].section.words }, index.durationMs, quiet = index.quietRunsMs())
            for (b in 0..narrated.size) search.likelyStart(b)
            val all = search.all()
            val errors = book.truth().map { (b, ms) -> abs(all[b] - ms) }
            println("${book.label} first guesses from the silence map (${index.quietBy}): ${errors.count { it <= 1_000 }} of ${errors.size} within 1 s, worst ${errors.max()} ms")
        }
    }
}
