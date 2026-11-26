# Plan: Step 52 – build PaddleOCR into Reed (written 27 Nov 2026, waiting for Terry's yes)

This is a plan only. No Reed code has been changed for it. Step 52 adds **no visible change**: Reed reads the words in a
book's pictures in the background and, where the narrator reads them, gives those words times in the sync map. Showing the
picture while it's being read (the "picture moment") is **Step 52b**, mockup first.

Read with: docs/experiment-3-ocr.md (the measurements), the sealed exam below (docs/experiment-3-ocr.md "Step 52 exam"),
CLAUDE.md "Images with spoken text".

## 1. What gets built
| Piece | Module | Where it comes from |
|---|---|---|
| PaddleOCR PP-OCRv5 mobile detector + English recogniser (ONNX), run on Reed's own onnxruntime 1.28.0 | `:speech` (next to the speech model; same onnxruntime, same 16 KB-aligned library) | `tools/experiment-3/ocrbench` paddle flavour (DB post-process, edge-pixel hull, rotating calipers, unclip, affine crop, CTC greedy decode), already measured on the emulator at 97.3 |
| Reading order (XY-cut) | `:sync-engine` (pure Kotlin, tested on the Mac) | `ocrbench/Engine.kt` `ReadingOrder`, a port of `engines.py` |
| The read / not-read rule ("path and ears", v3.1, or the stricter version if the exam changed it) | `:sync-engine` (pure Kotlin) | `tools/experiment-3/decide.py` + `optalign.py`, ported line for line; Reed's `CtcAligner` gains optional segments |
| Picture lines in the database, the background job, the order | `:data`, `:app` | new (sections 3–5) |

The models:
- **Downloaded by Gradle with a checksum, never at run time**, exactly like the speech model (`speech/build.gradle.kts`: the official release URL, a fixed SHA-256 per file, `.part` then rename, a "verified" marker, git-ignored assets).
  - Sources: Hugging Face `PaddlePaddle/PP-OCRv5_mobile_det_onnx` and `PaddlePaddle/en_PP-OCRv5_mobile_rec_onnx` (+ the recogniser's `dict.txt`), pinned to one commit (a `resolve/<commit>/` URL), not `main`.
  - CI: a cache keyed by `hashFiles('speech/build.gradle.kts')`, as now.
- **Credits:** PaddleOCR (Apache 2.0) gets a line under the speech-model credit in Settings, and `app/src/main/assets/licenses/PaddleOCR-Apache-2.0.txt` (Apache 2.0 asks for the licence text and the NOTICE, if any).
- **Size:** +12.7 MB (measured). The models stay compressed in the APK, like the speech model.

## 2. Bars (all must pass before merging)
| Bar | Value | How it's measured |
|---|---|---|
| Per picture | ≤ 1 s on the emulator (indicative); slowest picture logged for the phone round (Redmi ~2.5 s expected) | `OcrTimings` log lines + the developer screen |
| Model load | ≤ 1 s | same |
| Memory while playing | ≤ 250 MB PSS (Reed's own process) | `dumpsys meminfo` sampled during playback with the job running |
| Memory peaks | ≤ 400 MB PSS, for at most a few seconds | same, while a batch runs |
| Precision | 0 unread lines placed on TEST 51 (clean + messy), the five Mac books, Just So Stories | the Mac tests (section 7) |
| Recall | TEST 51 ≥ 90% of lines decided right (Experiment 3: 103/103) | `OcrDecisionTest` |
| Sentence starts | no book's RealBookAlignmentTest gets worse; sentences next to read pictures no worse than without picture lines | the five-book Mac tests |
| Dawnshard | its sync map, clauses, word timings and landmarks **byte-for-byte unchanged** (its pictures hold no text) | a dump of those tables before and after, compared on the emulator (`tools/device-test.sh`) |
| No internet | Reed's merged manifest has no `INTERNET` permission | a unit test reading the merged manifest (`:app:processDebugMainManifest` output); also on CI |
| 16 KB pages | unchanged (no new native library) | `tools/check-16kb.py` on CI |
| Speed of syncing | unchanged: OCR is background work **behind** syncing and never delays it | the Mac speed benchmark + one emulator timing session at the end of the OCR stage |

## 3. Database (one additive migration, v30 → v31)
Two new tables. No existing table or row changes, and **sentence IDs are never touched**.

`picture_lines`, one row per OCR line:
- `book_id` (foreign key → books, cascade on delete);
- `file_index`, `picture_index`, `line_index`: the line's own stable ID. `file_index` is the EPUB file (as in sentence IDs); `picture_index` is the picture's place among that file's pictures; `line_index` is its place in our reading order;
- `picture_path`, `text`, `box` (x0, y0, x1, y1 in the picture's pixels), `conf`;
- `after_sentence` (the sentence ID the picture follows, or null at a file's start);
- `ocr_version` (engine + reading-order version, so a better model later can redo old books);
- primary key (`book_id`, `file_index`, `picture_index`, `line_index`).

`picture_line_timings`, only for lines the rule decided are read:
- the line's key, plus `start_ms` (audio time, like `sync_map`), `end_ms`, `rule_version`;
- `words`: per word, its start in ms, in the same format as `word_timings`.

`books.pictures_read_version` (default 0): which OCR version has read this book's pictures, so the background job knows what's left.

**Sync maps are only touched where a picture line is placed.** Placing a read line can move the starts of the sentences right next to it (that is the gain Experiment 3 measured: up to 23 s → ≤ 76 ms). Those starts are rewritten through the normal re-sync path of that chapter stretch, which already keeps corrections and landmarks. Nothing else in the chapter moves, and a chapter whose pictures hold no read line is left exactly as it is.

**Migration test:** `MigrationTest` gains 30 → 31.
- Every existing table's rows are identical before and after.
- The new tables are empty.
- `pictures_read_version` = 0.
- The exported schema JSON is committed, as for every version.

## 4. Order of work (OCR always comes after syncing, never before it)
1. **The chapter you open or play:** it syncs first, exactly as now; you never wait for OCR. Then its pictures are read: one batch, the model loaded for that batch only and closed after. The rule runs on the chapter's pictures with text, and the chapter is refined. Any read lines get times, and the neighbouring sentence starts are re-placed. This is one more stage after the landmarks and before the word pass, so the word pass already sees the picture words.
2. **Later chapters:** each chapter's pictures are read just before its own background sync. So its first sync already includes the picture lines, and no second pass is needed. Same queue (`SyncQueue`), same priority rules (low priority, "Only while charging", "Pause below 20%").
3. **Books already in the Library:** read in the background, last, like older engines' chapters today (Automatic mode only). For a chapter already synced:
   - picture lines whose text is found are saved;
   - only chapters with lines worth trying (≥ 3 letters, confidence ≥ the rule's bar) get a refine;
   - all other chapters are untouched.
   - Dawnshard (no text in its pictures) therefore never changes; that is checked byte-for-byte.
4. **Cheap check first:** the detector alone runs on every picture (a few ms; Experiment 3's "cheap text-detection check"). The recogniser runs only on pictures with text boxes. Every picture is checked; alt text and captions are extra candidates, never a reason to skip.

The model is loaded only per batch: load, read every picture in the batch, close. This is the Step 45/46 pattern (`ChapterSyncer.wordPass`), which keeps memory peaks short. A batch is one chapter's pictures, at most 20 at a time. A decode stall of more than 10 s stops the batch (`StallWatch`).

## 5. App wiring (no visible change)
- `ChapterSyncer` gets an `ocrPass(bookId, audioChapter)` next to `landmarkPass` and `wordPass`, run by `SyncQueue` / `PrepareSyncWorker` in the order of section 4.
- `SyncTimeline` gets the read picture lines as extra timed items. For now only the following, the sweep and "time left" use them, so that the sentence around a picture stays correct. Nothing is drawn yet.
- The developer screen (hidden) shows, per chapter: pictures checked, lines found, lines placed, OCR time.
- A setting is not needed in 52; if Terry wants one ("Read words in pictures"), it comes with 52b's mockup.

## 6. Build order inside Step 52 (WIP commits on `step-52-ocr`)
1. **Models and credits:** the Gradle download with SHA-256 checksums, the licence file, the Settings line, and the CI cache. The size before and after goes in the report.
2. **The engine in `:speech`:** the `OcrEngine` port from the bench. A Mac test checks it with onnxruntime's desktop build: TEST 51 must give the Experiment 3 score (97.3 ± 0.2).
3. **The rule in `:sync-engine`:**
   - the `ReadingOrder` port;
   - optional segments in `CtcAligner`;
   - the `PictureLineRule` port (decide.py v3.1, or stricter if the exam changed it).
   - Tested on TEST 51 (clean and messy) and the real chapters, with the same numbers as Python, ± 1 line.
4. **The database:** v31, the migration test, and the stores.
5. **Queue wiring and the background pass:** the Dawnshard byte-for-byte check and the no-internet test.
6. **Mac tests on all books:** a short emulator check (TEST 51 imported as a TEST copy, its pictures read, places logged, Dawnshard unchanged), then docs, merge, push and CI.
7. **End of the OCR stage:** one emulator timing session (per picture, load, playing and peak memory) under `strict`, plus phone-checklist items.

## 7. Tests
- **Mac (`:sync-engine`, `:speech` unit tests):**
  - `OcrEngineTest`: the TEST 51 score;
  - `ReadingOrderTest`: the clipping and the notes cases;
  - `PictureLineRuleTest`: TEST 51 clean and messy, 0 unread placed, ≥ 90% right;
  - `RealBookPicturesTest`, needing testdata: P&P, Carol, Just So Stories, with 0 unread placed;
  - RealBookAlignmentTest unchanged or better.
- **Emulator (`tools/device-test.sh`; the GitHub emulator job runs the same tests):**
  - the migration test;
  - `OcrPassTest` on TEST 51: picture lines saved, read lines timed, the chapter's other starts unchanged;
  - Dawnshard's tables dumped before and after (Mac only);
  - a memory sample while playing + OCR.
- **CI:** the no-INTERNET manifest test and 16 KB, as today.

## 8. Risks and how they're handled
- **A read line placed wrongly moves good sentence starts.** The rule's precision bar is 0 on every book, and the move happens only around placed lines; Undo isn't needed, because corrections always win.
- **Memory on the Redmi:** per-batch loading, and the arena off (235 MB peak in Experiment 3). If the phone round shows more, batches go down to 5 pictures.
- **Big scanned books** (e.g. Just So Stories' 191 page scans): pictures are checked by size first; a picture bigger than 4,000 px on its long side is scaled to 1,280 px for the detector, as measured.
- **Scanned pages that repeat the book's own text** (Just So Stories #32488 carries 190): a picture line whose words
  also appear in the text sentences within ±3 sentences of the picture's place is kept as found but never tried, so the
  same spoken words can never be given to both the text and the picture. Pictures in spine files with no sentences (page
  wrappers) are checked but only placed when their own file has narrated sentences around it.
- **A future better OCR model:** `ocr_version` lets the background job redo old books, the way engine versions work today.

## 9. Questions for Terry (answer before or during Step 52)
1. Are books already in the Library read automatically in the background (as planned), or only when opened?
2. Should Step 52 also add a "Read words in pictures" switch, or only in 52b with the mockup?
3. Is the +12.7 MB to the APK fine?
