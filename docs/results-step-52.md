# Step 52: PaddleOCR built into Reed (27 Nov 2026, heavy window; NOT merged, waiting for Terry's yes)

Branch `step-52-ocr`. Plan: docs/plan-step-52-ocr.md. No visible change except one credit line in Settings (a CHOICE
commit). Database version 31 (additive).

## Terry's three questions and the answers built (each a CHOICE, easy to change)
1. **Books already in the Library: read in the background, or only when opened?** Built: in the background, last, in
   Automatic mode only, like older engines' chapters (`SyncPlan.PICTURES_IN_BACKGROUND = true`). Change: set it to false
   (one line); then only the chapter you play or open, the next one, and chapters you ask for get their pictures read.
2. **A "Read words in pictures" switch now, or with 52b's mockup?** Built: no switch now (no visible change); the
   developer switch `ReedApplication.PICTURES_ON` turns the whole stage off in one line. A user switch comes with 52b's
   mockup.
3. **Is +12.7 MB to the APK fine?** Built: yes, the models ship in the APK, downloaded by Gradle with checksums (never at
   run time). Measured size: see below.

## What differs from the plan (and why)
- The picture pass runs AFTER a chapter's word pass, as its own quiet queue stage, for every chapter (the plan had it
  before the word pass, and "just before the background sync" for later chapters). Reason: in this first build it never
  changes the sync map, so it doesn't need to come first, and a separate stage is the easiest to switch off and can't
  slow any sync.
- Moving the sentence starts next to a read picture line (plan §3) is NOT built yet: read lines get their own times
  (`picture_line_timings`), and the sync map is never written. Precision first; the start moves come with the next round.
- A third new table, `picture_chapters` (which chapters are done, plus the developer numbers), instead of a column on
  `synced_chapters`: purely additive, and a re-sync doesn't lose it.

## Results (27 Nov 2026; emulator numbers indicative, not a timing session)

### Computer tests (Mac)
- All pass: app 264, data 68, epub 64, sync-engine 169 (7 skipped: need files not on this Mac), archive 15.
- New: `OcrEngineTest` (TEST 51 through the Kotlin engine with onnxruntime's desktop build: **97.20**, Experiment 3
  97.3 emulator / 97.4 Mac; only p11's curved "River Tane" reads differently), `ReadingOrderTest` (6), `OcrScaleTest` (2),
  `PictureRuleUnitTest` (12), `PictureLineRuleTest` (3 fixture sets), SyncPlan picture picks (4).
- The rule in Kotlin is identical to Experiment 3's Python on the same model scores: TEST 51 clean + messy 236 lines,
  the four real books 150 lines, the exam book 70 lines: 0 mismatches, 0 word frames different
  (fixtures: `tools/experiment-3/dump_fixtures_52.py`, 813 MB in testdata/ocr-51/fixtures-52/, git-ignored).

### Five-book floors (RealBookAlignmentTest; the aligner is unchanged by Step 52)
| Book | Within 0.5 s | Floor |
|---|---|---|
| Dawnshard (tuning) | 95.2% | 93.2% |
| Dawnshard (held-out) | 95.6% | 93.6% |
| Jekyll | 94.5% | 92.5% |
| The Call of the Wild | 93.1% | 91.1% |
| A Christmas Carol | 96.3% | 94.3% |
| Pride and Prejudice | 93.0% | 91.0% |
No book worse (all exactly as before).

### Migration (emulator, `MigrationTest`, 40 tests pass)
- 30 → 31: every row of all 20 existing tables identical value for value (the test file: books 5, sync_map 2,
  sync_clauses 2, word_timings 1, word_pieces 1, auto_landmarks 1, landmarks 2, bookmarks 3, highlights 2, comic_pages 2,
  comic_bookmarks 1, …); the three new tables empty; every book `pictures_read_version` 0; foreign keys cascade.
- Reed's own database on the emulator: opened by the new build, now version 31, every book still there.

### Dawnshard (emulator)
- Its sync data dumped before installing the new build and after its picture pass had run on all 24 chapters
  (`tools/dump-book-tables.sh`, read-only copy): **byte-for-byte identical** (SHA-256 cf66355b…, 64,408 lines: 5,706
  sync-map rows, clauses, word timings and pieces, landmarks, narrator habits, chapters).
- OCR found marks in 9 chapter icons ("3", "4", "P"): all too short, so 0 tried, 0 placed.
- Opens at the same place (chapter 4, sentence 10:311) and played a few seconds; Reed 187–192 MB PSS while playing.

### TEST 51 in Reed (emulator)
- One MP3, no markers (`Reed Test Pictures TEST 51`): 16 lines placed, **16 really read, 0 unread placed**; word starts
  median 51 ms from the truth (88 of 91 within 100 ms). Only 16 of the 54 read lines, because the single-file chapter
  finder put Chapters 3–13 14–40 s off: it shares the audio out by the TEXT's words, and in TEST 51 most spoken words are
  in pictures. Not a Step 52 bug, but a finding: the chapter finder (and the multi-file matcher, below) should count the
  picture lines worth trying. Left for a later step (it changes chapter finding: floors).
- One MP3 per chapter (`Reed Test Pictures files TEST 51`): Chapters 1–3 (text and audio paired right): **24 of 24 read
  lines placed, 0 unread** (the letter 8/8, the three notes 9/9, the clipping 7 of its 32 OCR lines: exactly the 7 the
  narrator reads); word starts median 99 ms. From Chapter Four, Reed's multi-file matcher paired the text with the next
  file (same cause: those chapters are mostly picture words), so nothing could be placed there; precision held (0 unread).
- Per picture (OCR, emulator): 137–1,083 ms; the slowest is the clipping (32 lines; Experiment 3's bench 631 ms), just
  over the 1 s bar; all others ≤ 650 ms. Model loads per chapter: OCR ~85 ms + the speech model ~400 ms. Phone round: log them.
- Memory: Reed's peak PSS during prepare (sync, landmarks, words, pictures) 369 MB (bar 400); while playing 187–192 MB
  (bar 250). After the 15 s-parts fix (below), picture passes alone peak 362 MB.

### The exam book in Reed (emulator, `Just so stories TEST 52`, LibriVox files + the illustrated EPUB)
- Reed's multi-file matcher paired only 2 of the 12 audio files with text, both with title-page sections: this edition's
  table of contents points at its plates and title pages ("Just So Stories", "Jvst So Stories"), not the stories. A
  chapter-matching finding, not Step 52's; the stories themselves weren't synced, so their pictures weren't tried there.
- What ran: 88 pictures (86 in the section with the page scans), 139 lines found, 79 tried, **0 placed, so 0 unread
  placed** (judged against Whisper's transcripts like real_decide.py). The Mac cross-check covers the stories: the Kotlin
  rule gives Python's answer on all 70 exam lines (0 placed).
- Memory problem found and fixed here: the first run reached **851 MB** PSS, because a picture's whole audio window (up
  to 90 s) went through the speech model in one go. Windows are now scored 15 s at a time with 2 s of context (as the
  word pass does): 362 MB peak, placements unchanged on both books.

## Not built tonight, on purpose: moving the sentence starts next to a read picture line (plan §3)
Measured on `Reed Test Pictures files TEST 51`: the sentence right after a read picture starts far too early today
("She folded the letter…" 20.0 s early; the notes 5.3 / 7.6 / 5.8 s; "The rest of the article…" 15.7 s), so the fix is
worth doing. It wasn't done tonight because two existing parts would fight it: Step 47's start correction recomputes
starts from the aligner's start (`aligned_ms`) and would move them back, and the word pass has already timed those
sentences' words in the wrong place (its pieces come from the aligner's starts), so the sweep would look wrong until that
stretch is redone. Doing it right: the picture pass moves the start (keeping `aligned_ms`), marks the sentence fixed for
`correctStarts`, and has the word pass redo the pieces that cover the window; then the five-book floors and TEST 51's
starts are measured. Estimate: 2–3 hours of heavy time.

## Also found
- Chapter finding doesn't know about picture words (single file: TEST 51 chapters 14–40 s off; multi-file: the matcher
  pairs text with the wrong file when a chapter is mostly picture words) and this Gutenberg edition's contents point at
  plates. A later step (it changes chapter finding, so the floors judge it).

## GitHub's emulator job on this branch
- Run 45930923136 (27 Nov, ~21 min): app 78 passed, 10 skipped (the on-request runs, incl. the new PicturePassRun),
  data 145 passed (incl. the two new 30 → 31 migration tests), 0 failed. Main at the same time: 221 passed, 9 skipped.
- Found and fixed on the way (also merged into main): since its first green run the job had been passing with NO tests
  run: the cached emulator disk kept the APKs signed by another machine's debug key, so every install was refused and
  Gradle still said "BUILD SUCCESSFUL". `tools/ci-emulator-tests.sh` now uninstalls every Reed package on GitHub's
  throwaway emulator first and fails when an install fails or the app/data modules have no results.
