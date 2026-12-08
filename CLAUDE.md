# Reed – read and listen to the same book, in sync

## What this app is
An Android app where the user imports an EPUB and its matching audiobook (MP3 / M4A / M4B).
They can read, listen, or both at once. While listening, the current sentence is highlighted
and the text scrolls along, like song lyrics on Spotify. Switching between reading and listening
always continues from the same spot.

## Who you're working with
The owner (Terry) is a complete beginner at app development and is using this project to learn.
- Explain every change in plain, simple language: what you did, why, and what to test.
- Work in small steps. After each step, build the app and fix errors before moving on.
- Before big or hard-to-undo changes, explain the plan and wait for a yes.
- Define technical words the first time you use them.

## Decided tech choices
- Android only. Language: Kotlin. UI: Jetpack Compose (Material 3). minSdk 26.
- Audio playback: AndroidX Media3 (ExoPlayer + MediaSessionService) for background play,
  lock-screen / notification controls, and speed control.
- Database: Room (library, reading positions, sync maps, settings).
- Background work: WorkManager (syncing chapters while not on screen / while charging).
- EPUB: parse it ourselves (unzip → container.xml → OPF spine → XHTML) using jsoup.
  Render text natively in Compose (not a WebView) so we control sentence highlighting.
  Show images inline with their alt text / captions.
- Everything runs on the phone. No cloud, no server, no companion computer.
- Only DRM-free files (e.g. no Audible .aax or Kindle files).

## Project structure & workflow (decided 2 Nov 2026)
- Git from the first commit; private GitHub repo from day one. Commit after every working step
  with a plain-English message. Test books/audio live in /testdata and are git-ignored (copyrighted).
- Gradle modules:
  - :sync-engine – pure Kotlin, NO Android imports (pause detection, alignment, timing maths), so it
    can be reused later (e.g. Kotlin Multiplatform) and tested fast on the computer.
  - :epub – EPUB parsing and sentence splitting.
  - :data – Room database, repositories.
  - :app – Compose screens, Media3 player, Android glue.
- Automated tests: unit tests for :sync-engine and :epub from the start; Experiment 1 becomes a
  regression test (accuracy must not get worse).
- GitHub Actions CI (set up 24 Nov 2026, `.github/workflows/ci.yml`; since 27 Nov a second check on pushes to main and on
  demand only: see "Night shift"): it builds the debug app and
  runs the tests that need no phone (:sync-engine, :epub, and the unit tests of :data, :speech, :archive, :app; ~637 pass, ~42 that
  need testdata/ skip themselves; 6 Dec 2026). The emulator tests stay on the Mac (tools/device-test.sh); the Mac speed benchmark
  never runs there (REED_BENCH only, needs testdata). Gradle, the speech model and the pinned NDK (28.2, checked before it's cached; Step 50) are cached: a typical run ~4 min (first
  run on a new branch or after a model change ~6–8 min). A test-count table is on each run's page and in its log.
- After every step that's merged into main: push main and the step branch to GitHub, then check that CI passes and
  report it (Terry, 24 Nov 2026).
- docs/decisions.md: one short entry per big decision (date, decision, why).

## Core concept: the sync map
- Text is split into sentences, each with a stable ID (EPUB file index + sentence index). It never changes (Step 41e kept
  it: a chapter is a range of these IDs on top, so no saved place ever needs migrating when chapters are re-found).
- The sync map stores, for each sentence, its start time in AUDIO time (position in the file),
  never in real-world time.
- One shared bookmark per book: a sentence ID. It converts to an audio position and back.

## Playback speed
- Users can play at 0.5x–3.0x (pitch preserved, via Media3 setPlaybackSpeed). Speed is remembered per book.
- Because the sync map uses audio time and the player reports audio time, speed changes
  never affect sync. Highlighting just follows the player position.
- At high speeds, keep highlighting smooth: no heavy animation per sentence; scroll with easing.
- "Time left" numbers must be divided by the current speed.

## Sync engine design (on-device, no AI required for the main pass)
One shared engine. Only the first step (finding where chapters are) differs by format.

### Step 1 – Chapter finder (format-specific adapters)
- M4B / M4A with chapter markers: read the embedded chapter list → exact chapter start times.
- Multiple audio files (one per chapter): file order = chapter order.
- Single file with no markers (common for MP3; DONE in Step 39, made fast in Step 39b with a silence map from the frame index, see docs/results-single-mp3.md): estimate each chapter's start from its share
  of the book's words, then decode a few minutes around the guess and pick the long pause
  (optionally confirm the spoken "Chapter X" later with landmarks).
  Step 41i (docs/results-front-matter.md): before that, the pattern of chapter lengths is matched to the silence map's
  long pauses (`ChapterPattern`, chapter-level DP, the narrator's pace measured from the audio, the reading may start or end
  anywhere in the first / last 10 min). Front and back matter (preface, dedication, notes, appendix… by name, or before the
  first / after the last chapter) may be read or skipped and the audio decides (Pride and Prejudice's narrator skips its
  4,893-word preface: 12 → 60 of 60 breaks). Its breaks on clear pauses are the search's first guesses (σ 5 s). No silence
  map (M4A/M4B without markers): unchanged. Found starts keep the 0.75 s lead-in (on LibriVox it alone is
  the 0.74 s median error).
  W7 / Step 52d (5 Dec 2026, docs/results-step-52d.md): after each break is found, the speech model hears ±45 s round it
  and moves it to 0.75 s before the heard chapter title (`TitleBreak` v1; earlier always, later only past book text, never
  past a spoken LibriVox notice; switch `ReedApplication.TITLE_BREAKS_ON`). Five books: 0 right breaks moved; TEST 51 as one
  MP3: 11 of 12 breaks within 2 s (were 13–54 s off).
- Finder version 8 (Step 52d): stories nested under a title page are sections (`BookSections.nestedRuns`: ≥ 3 entries at
  their own headings, parent ≤ 300 words; page-number entries never). Just So Stories 12 of 12 paired (was 1); every other
  test book's sections identical, and books whose sections didn't change keep their saved chapters (nothing re-synced).
- Finder version 9 (RW4, 8 Dec 2026, docs/results-rw4.md): a title drawn as a picture inside a heading counts there by its
  alt text (`Block.Image.heading`; names still from the contents label); one-word audio-only names ("Music") only as a
  whole name; listening rule v2 (every book's openings heard once more). Rhythm of War's interludes are sections: 135 of
  136 paired right (was 123); every other book's sections identical and kept.
All adapters output the same thing: a list of (chapter, audio start, audio end).
- A "chapter" of text is a table-of-contents SECTION (Step 41e, docs/results-toc-sections.md): the sentences from one
  contents link (its #anchor) to the next. It can be part of an EPUB file (A Christmas Carol: staves 1–4 in one file), a
  whole file, or several. Fallbacks: chapter-like headings inside a file, then whole files. Nested entries that don't look
  like chapters (subtitles, picture captions) stay inside their chapter. Sync, the Chapters panel, the top bar, all
  three adapters, "No audio for this part" and following all work by sentence, never by file.
- "Sync unsure" (Step 41e): a chapter whose words per minute of audio is outside 75–320 (no narrator reads like that: the
  wrong text was matched) gets no sentence highlight; the page follows at chapter level and the pill says
  "SYNC UNSURE" (docs/design.md). Since R2 (5 Dec 2026) short audio is judged too (200+ words in under 2 min = too fast),
  and an aligner guess (no placement fitted, sentences spread evenly) is unsure (kept in memory only, until a restart).
- Chapter-opening listening check (R3, 5 Dec 2026, after Razorblade Tears: its M4B's "Chapter N" markers were track
  numbers and every track was paired one chapter late; docs/diagnosis-razorblade.md): once per book, in the background,
  the speech model hears each audio chapter's opening and compares it with every section's title + first words
  (`OpeningCheck` v1: clear = score ≥ 0.40 and ≥ 0.20 above the runner-up; no text (credits) = below 0.25 or most like a
  copyright / "Also by" page; numbers chosen on the five tuning books only). The matcher takes the verdicts as costs, so
  books with markers or one file per chapter are re-paired (a changed chapter is synced again); a chapter whose opening
  sounds like other text is doubted (SYNC UNSURE). Markers named only by their own track number are not chapter numbers.
  Verdicts in books/<id>/opening-check.tsv (numbers only, no database change). Razorblade: 47 of 47 tracks right.
- Sync safety rules (R2, docs/decisions.md): the flowing sweep runs ONLY on a confident sync made for the chapter's
  current audio stretch and text (`ChapterText.mayHighlight`); preparing, re-paired, unsure or a guess = chapter-level
  follow, no sweep. Every jump (Chapters panel, bookmarks, highlights, word-card mentions) moves the audio with the page
  (`ReedAudioPlayer.jumpWithPage`): a seek when the book is loaded, else its saved listening place.

### Step 2 – Per-chapter processing, lazily
- Process the chapter the user opens first (target: a few seconds), then the next chapters
  in the background. Whole-book processing can happen while charging.
- Stream the audio: seek to the chapter, decode in small chunks (MediaExtractor + MediaCodec),
  compute loudness per 10 ms frame, discard the audio. Never hold a whole book in memory
  (a 64-hour book would need ~15 GB).

### Step 3 – Pause-rhythm alignment (proven in Experiment 1)
- Detect pauses from the loudness frames (engine v10, Step 41f, docs/results-pause-rule.md): quiet = below 25% of the way
  from the quietest tenth to speech; a pause = a quiet run at least as long as the chapter's own split between short
  gaps inside speech and real pauses (Otsu's method on the runs' lengths, kept within 50–120 ms; Step 41c). The noise
  floor is measured and logged but NOT used for quiet: Step 41c's "within 6 dB of the noise floor" rule chopped real
  pauses on A Christmas Carol (96.3% without it, 48.0% with it) and never helped any book; the "level inside real
  pauses" alternative hurt every book. Never a fixed loudness or length.
- Estimate each sentence's length from syllable count (+ small extra for commas/dashes).
- Dynamic-programming match of pauses ↔ sentence boundaries. Must include:
  - "merge" transition for sentences spoken with no pause between them,
  - stronger pauses expected at paragraph ends,
  - skip ability: audio with no text (narrator intro/credits, music) and text with no audio
    (contents, copyright, footnotes, "Also by"),
  - beam pruning so cost grows linearly with length. RW5 (8 Dec 2026, docs/results-rw5.md): a search that finds no
    placement is run again with a wider beam (25 → 50 → 100; without anchors only), so long chapters no longer "guess"
    (Rhythm of War 12 → 4 guesses, the rest wrongly paired by an old export); a chapter that fits with 25 is unchanged.
- Experiment 1 result (synthetic narrator, 46 min): ~3 s to align; 84–95% of sentences
  within 1 s, 96–100% within 3 s.
- Real narrator (Dawnshard, engine v4, 6 Nov 2026, measured with tools/earcheck): 95% of
  sentences start within 0.5 s of the narrator (median gap ~10 ms), confirmed on a held-out set
  of 480 sentences the tuning never saw. Key lesson: a too-short pause (40–60 ms word gap) must
  count heavily against a sentence end; a too-long pause hardly at all. A "speech tag" rule was
  tested and removed (no effect).
- Second narrator (Jekyll & Hyde, LibriVox): she pauses at semicolons and colons almost like at full stops (Step 40b,
  docs/diagnosis-second-book.md). Engine v7 (Step 40c, docs/results-semicolons.md) places each clause after "; " or
  ": " as an alignment piece of its own (no new setting): 79.1% → 91.5% within 0.5 s on the re-measured key; Dawnshard
  unchanged (94.2% held-out). Sentence IDs never change: clause starts are extra time points (table `sync_clauses`)
  that anchor the sweep and the Narrator chip inside long sentences, kept through corrections and Undo. Any aligner
  change must raise Jekyll without lowering Dawnshard's held-out set by more than 1 point (RealBookAlignmentTest).
  Narrator learning (Step 41, engine v8) then took Jekyll to 93.4%.
- Titles at a file's start (Step 40c): where an intro is allowed (60 s window), a title that opens the chapter doesn't
  decide where the text starts (narrators often read it inside the announcement); the text is placed first and the
  title just before it.
- Engine versions (now 10): older engines' chapters are redone in the background last (Automatic mode only), as re-syncs that
  keep the old timings until the new ones are saved (Step 40); the chapter you play or open is redone at once.
- A chapter that starts its own audio file (one file per chapter) may begin with an intro (LibriVox reads a ~25 s
  notice in every file): its first sentence may start up to 60 s in, like the book's first chapter. Chapters inside one
  file keep the 3 s window (60 s put Dawnshard's first sentences 4–13 s late).

### Step 4 – Landmarks (later phase, optional safety net)
- Small offline speech recognizer listens to ~15 s clips every few minutes; match the words to
  the book text to get exact "you are here" points.
- MUST filter landmarks before use (order check + speaking-speed plausibility check).
  Unfiltered landmarks matched repeated phrases elsewhere and made results worse.
- Experiment 2 (Step 44, 18 Nov 2026, docs/experiment-2-speech.md): engine = sherpa-onnx with NVIDIA's
  Conformer-CTC small (int8, 46 MB; CC-BY-4.0, credit it in the app). One model does BOTH jobs:
  landmarks 95% correct on 40 clips from all five books, 0 wrong; forced-alignment word starts median
  37 ms, 96.6% within 150 ms, 99.7% of words timed (CTC fits any known text, incl. made-up names).
  Emulator: 112x real time (landmarks), 91x (30 s alignment); load 0.5 s; +73 MB; 16 KB pages OK.
  Peak memory of the bench app 362 MB (landmarks) / 462 MB (30 s alignment) vs a 300 MB bar: align
  15 s at a time, load the model only while needed, measure Reed's own process; judge on the phones.
  CTC puts starts ~68 ms early after a pause (consistent): snap to the voice onset. Vosk close second
  but skips unknown words (names); Moonshine has no word clock; whisper.cpp leaves 28% of words untimed.
  The 40 clips never produced a wrong match, so the filters must be tested on purpose in Step 45.
- DONE in Step 45 (20 Nov 2026, docs/results-landmarks.md): after a chapter's normal sync, 15 s pieces (first 30 s,
  every 3 min, the least-sure places) are heard, matched, filtered (matcher bars; order, the user wins; speaking speed;
  a clip's starts must sit after real pauses) and used as gentle anchors. Mean of the five books 94.50% → 94.92%, none
  worse by more than 0.5 points (Carol's Stave One and P&P's notice chapters fixed). Own table `auto_landmarks` (DB v26),
  landmark version 1 per chapter (no engine bump). Memory: playing 166 MB, landmark peaks 319 MB PSS for ≤ 12 s (Terry's
  bars 250 / 400 MB); the model is loaded only for the listening. Decode loops stop after 10 s without output
  (`StallWatch`). Open: 3–17% of clips shifted ±20 s still get through. W9b (5 Dec 2026, docs/results-w9b.md) tried
  "filter 5" (the clip's words slid ±30 s against the pause map): it catches most shifted clips but drops right ones on
  A Christmas Carol (−0.48 points), so it's off; next idea: compare the decoded clip's own loudness with the chapter's.
- Step 46 (20 Nov 2026, chosen by Terry): the model now runs with onnxruntime-android 1.28.0 instead of sherpa-onnx
  (whose Android library gives no per-frame scores, needed for word timings). Features (`Fbank`, sherpa's exact settings)
  and the readings (`CtcGreedy`, `CtcAligner`) are Kotlin in :sync-engine; the Mac tests run the same path with
  onnxruntime's desktop build (identical to the emulator's output). Landmark numbers unchanged. The model stays compressed
  in the APK. How to switch back: docs/decisions.md.

### Step 5 – Precision ("feels perfect" sync)
Target: sentence starts within ~50 ms, word timings within ~50–100 ms. Humans can't perceive
finer than that, and spoken word boundaries are naturally fuzzy by ~20–50 ms.
1. Boundary snapping: TRIED 7 Nov 2026 and LEFT OUT. With engine v4 the aligner's starts already
   sit on the voice onset (median gap 11 ms, half within 10 ms); snapping moved the typical start
   by 1 ms and changed nothing measurable (94% → 95%, within noise). The remaining misses are a
   wrong pause chosen (≥0.5 s off), which snapping can't fix by design. Don't re-add it; the fix
   for wrong-pause misses is landmarks (Step 4) and "Narrator is here" (item 8). The ear check
   now measures at 1 ms resolution; keep that.
2. Just-in-time word alignment (Milestone 8): while playing, forced-align the next ~30 s of
   audio against the known upcoming sentences with a small on-device speech model → word timings.
   Model chosen in Experiment 2: the same Conformer-CTC model as landmarks (see Step 4).
   DONE in Step 46 (21 Nov 2026, docs/results-words.md): a background word pass after each chapter's landmarks (15 s
   pieces, the model loaded per batch only) and catch-up bursts ahead of the playhead; DB v27 (`word_timings`,
   `word_pieces`). Sweep word-start error, every book better: median ~230–370 ms → 30–50 ms, within 100 ms ~15–23% →
   89–93%; sentence starts unchanged.
   Step 47 (24 Nov 2026, docs/results-starts.md): after a chapter's word pass, sentence starts move to their first word's
   voice onset when the words agree (`StartRule` v1: first 3 words in order, between the neighbours' words, ≤ 5 s;
   corrections and kept landmarks never move; chosen on Dawnshard's tuning set). Old start kept in `sync_map.aligned_ms`;
   word rules v2; DB v28. Within 0.5 s, every book +2.0–4.4 points (mean 94.9 → 98.3%); within 50 ms 69 → 91%; median
   gap 5–10 ms. The highlight never goes back a sentence when corrected starts arrive (`SentenceHold`).
3. Phoneme-based duration estimates: DONE in Step 40 (engine v6). Word length = the sum of its CMUdict sounds
   (`SpokenLength`; unknown words sounded out from letters), for the aligner's sentence lengths AND the sweep / Narrator
   chip. Tuned on Dawnshard's tuning set only; judged on its held-out set (95.0% → 94.2%, noise) and Jekyll (64% → 73%);
   the sweep follows the voice better on both. See docs/results-phonemes.md. Engine version 6, not 5 (an uncommitted
   engine-5 experiment left old chapters marked 5).
4. Narrator learning: DONE in Step 41 (engine v8, docs/results-narrator-learning.md). After a chapter is aligned, its
   narrator's habits (pauses after sentences, paragraphs, clauses and commas; pace) are measured from confident
   sentences only, blended half-and-half with the book's other chapters (w = 0.5, chosen on Dawnshard's tuning set) and
   used for a third alignment pass. Learned per chapter (Dawnshard alternates two narrators; learning tells them apart),
   saved in `narrator_habits` (DB v21); "Narrator is here" re-aligns with the same expectations. Jekyll 91.5% → 93.4%,
   Dawnshard held-out 95.4% → 95.6%. Since Step 41c it learns from real pauses only (never the short dips); since
  Step 41f it also learns A Christmas Carol's narrator (sentence ~560 ms, comma ~225 ms, pace ~17.6).

### Playback-side accuracy (these matter as much as the alignment maths)
5. Audio output latency (Milestone 7): Bluetooth headphones add ~150–300 ms. Compensate using
   the device's reported output latency, plus a user "sync offset" slider (ms) in settings.
   Earphone profiles (Milestone 7):
   - Detect the connected audio output (Bluetooth device name via BLUETOOTH_CONNECT /
     "Nearby devices" permission on Android 12+; wired; phone speaker).
   - Save the sync offset per output device and auto-apply it when that device reconnects.
     Wired and speaker profiles default to ~0 ms.
   - Do NOT rely on a brand/model latency list: latency varies by phone, codec (SBC/AAC/aptX/LDAC),
     modes (gaming/ANC) and firmware. Start from Android's reported latency, then measure + remember.
   - Optional quick check for a device: "Match the pulse" (Step 37; replaces the tap-along calibration): a dot pulses
     with a soft click played through the output, timed from the player's own position of the click track (the
     highlight's clock) and shifted by Timing exactly like the highlight; drag until they happen together, Save.
   - Show a small note when it switches: "Using sync profile: <device name>".
6. Seeking in VBR MP3s (Milestone 6): seeking can land seconds off. Analysis and playback must
   share the same time base; enable Media3 index seeking (FLAG_ENABLE_INDEX_SEEKING) for MP3.
   M4B/M4A have exact sample tables and are not affected.
7. Smooth highlight timing (Milestone 6): read player position every frame (~60 fps) and
   interpolate/predict between position updates, accounting for playback speed.
8. User correction (Milestone 7, DONE in Step 38): long-press a sentence → "Narrator is here". Saved as a
   permanent landmark for that book (table `landmarks`, source "user"; Milestone 8's automatic landmarks use the same
   table with source "auto") and used as an anchor to re-align the nearby stretch only; Undo is exact; re-syncing a
   chapter keeps the corrections.

### Images with spoken text (later phase)
- Every picture gets on-device OCR; EPUB alt text and figcaptions are extra candidates (a narrator may read a caption),
  never a reason to skip a picture. When the narrator reads an image's text, show that image in listen view.
- Experiment 3 (26 Nov 2026, docs/experiment-3-ocr.md; build waiting for Terry's yes): engine = PaddleOCR PP-OCRv5 mobile
  (det + English rec, ONNX, Apache 2.0, 12.7 MB) on Reed's onnxruntime, its pool off (235 MB peak); our own reading order
  (XY-cut). Read / not read is decided per LINE ("path and ears": the OCR lines are optional in the CTC path, and a used
  line must match what the model hears on those frames, similarity ≥ 0.75, ≥ 3 letters): TEST 51 100% right, 0 unread
  lines placed, word starts median 32 ms. Not ML Kit (less accurate; its SDK uploads usage logs to Google).
- Step 52's sealed exam (27 Nov 2026, the rule frozen at v3.1): Just So Stories (Gutenberg #32488 illustrated + Reynard T.
  Fox's LibriVox; testdata/just-so-stories/, the sixth book): 70 OCR lines in narrated stretches, 0 placed, 0 unread placed
  (precision passed, no rule change). Recall untested there (none of its picture words is read at the picture). Plan for
  building it into Reed: docs/plan-step-52-ocr.md (waiting for Terry's yes).
- Step 52 DONE (27 Nov 2026, merged after Terry's yes) (DB v31;
  docs/results-step-52.md): OCR in sync-engine `ocr` (pure Kotlin) + `:speech` `OnnxOcr` (models from pinned Hugging Face
  commits, SHA-256 checked by Gradle); the rule in sync-engine `pictures` (`PictureLineRule` v1 = decide.py v3.1, identical
  on 456 lines); `PicturePass` = a quiet queue stage after each chapter's word pass (OCR model per batch, then the speech
  model; tables `picture_lines`, `picture_line_timings`, `picture_chapters`). Switches: `ReedApplication.PICTURES_ON`,
  `SyncPlan.PICTURES_IN_BACKGROUND`.
- Step 52c DONE (W6, 5 Dec 2026, DB v32, docs/results-step-52c.md): the first sentence after a picture with a read line
  starts at its first word from the picture pass's own path (`PictureStartRule` v1: ears ≥ 0.75 on its first 3 words,
  after the line's words, later than before, before the next start, > 300 ms, never a corrected sentence). Saved in
  the sync map (`aligned_ms` keeps the aligner's start) + `picture_starts`; the word pieces around it are redone; Step 47
  treats it as fixed; a re-synced chapter forgets its moves. TEST 51: 5 of 5 within 0.5 s (were 5–20 s early). Switch:
  `PicturePass.MOVE_STARTS`.
- Step 52b DONE (W8, 6 Dec 2026, no DB change, docs/results-w8.md; a CHOICE, Terry hasn't confirmed the look): the picture
  moment ("Hear the picture", design.md "Pictures read aloud"): while a picture's words are read in a confidently synced
  chapter, the picture is centred, a band + sweep run over its read lines (wash = the picture's own paper colour), small
  words get a gentle zoom inside the frame (≤ 2.2×); tap = whole picture / full screen (`PictureFullScreen`, PageZoom),
  long-press = View full screen · Play from here. Every look value in `PictureMomentStyle`; off with `PICTURES_ON`.
  W8b (6 Dec 2026, docs/results-w8b.md, screen only): while a picture's words are read, a sentence whose start lies among
  them (an unread caption the aligner laid there) isn't tinted; the tint stays on the sentence before the picture.

## Sync problem reports (W10 DONE, 6 Dec 2026, DB v33, docs/results-w10.md; the look a CHOICE until Terry tries it)
- Aa "Sync looks wrong?" / Chapters long-press "Report a sync problem" → what's wrong → "Try a fix" (`SyncFixer`:
  re-listen the opening, re-pair, re-sync, then offer tap-to-lock = "Narrator is here").
- A report turns on detailed logging for that book (numbers only, never book text; 14 days, 20 MB cap; Library long-press
  switch). Settings → Sync reports (rows, Export to Downloads); `tools/fetch-reports.sh` pulls the exports from the one
  real phone, read-only (refused in night and day runs).

## Brand & app icon
- Logo (final, chosen 1 Nov 2026): a row of books seen from their page edges (fore-edge: two
  thin cover strips + cream page block with fine page lines) that gradually turns into rounded
  sound-wave bars. Everything shares ONE centre line. The row runs off both edges of the icon
  ("extended", at ~85% size, not zoomed). Source files live in /design/logo.
- Palette "Oxblood & Cream":
  - background oxblood #5A1E24
  - cream (wave bars, main accent) #E9D8B4
  - paper (page edges) #F6ECD8, page lines #DCCAA8
  - cover accents: tan #C08A5B, red #9C3D3F
- Launcher icon = Android adaptive icon (Milestone 1):
  - background layer: solid #5A1E24
  - foreground layer: reed-icon-foreground-432.png (full 108dp canvas; artwork runs edge to edge,
    the book→wave transition sits in the centre safe zone)
  - monochrome layer (themed icons, Android 13+): reed-icon-monochrome.svg / -432.png (white shapes)
  - The foreground has hundreds of fine page lines: use the PNG for the launcher icon rather than
    converting the SVG to a vector drawable (too many paths).
- App theme: warm and bookish. Dark theme = oxblood/near-black backgrounds with cream text and
  cream highlights; light theme = cream/paper backgrounds with oxblood accents. Use the accent
  sparingly (current-sentence highlight, play button, progress) so reading stays comfortable.

## Design
All UI work follows docs/design.md (v5.0) and the interactive prototype it references. Fonts are
bundled: Fraunces (display), Literata (reading), Manrope (UI), IBM Plex Mono (labels), Doto
(dot-matrix numerals). Library and Book share one theme (Paper / Sepia / Night).

## Screens (simplified 6 Nov 2026: as few screens and buttons as possible)
Flow: Splash → Library → tap a book → Book screen. That's it.
1. Splash – Android SplashScreen API with the Reed logo on oxblood; brief, no extra delay.
2. Library – per docs/design.md: glyph + mono date, two-tone title, filter chips, a swipeable
   "Continue" deck of stacked cards, a "Shelf" grid, dark "+ Import" pill. Import flow as before.
   Long-press a book → menu → "Remove" (confirm panel, then 5 s Undo; files deleted only after it).
   Import step 2 has a small "?" → "Which files work" help (shown by itself on the first import).
   The Reed glyph circle opens Settings ("Preparing books": Automatic / I'll pick, "Only while charging", "Pause below 20%").
3. Book screen – ONE screen for reading AND listening. Opens at the cover for a new book,
   otherwise at the last position (shared sentence bookmark).
   - Minimal top bar (back, Aa, chapters). A tap anywhere on the page toggles it, scrolling up shows it; it hides by
     itself (after 4 s) only while following the narrator. Back always returns to the Library.
   - Long-press a word → it's selected (handles to extend) with one dark menu: Define (one word) · Highlight · Note ·
     Bookmark / Unmark, ▶ Play from here ("Narrator is here" in Milestone 7; design.md v4.3.2).
   - Define → the word card (Step 34): base form, pronunciation, senses, "In this book" mentions, Narrator chip. The
     dictionary is built on the Mac (tools/build-dictionary.py: Open English WordNet + CMUdict) and ships in the app;
     every book gets a word index on import. Nothing is downloaded.
   - Highlights (Step 33, "Marker" wash) and notes: Highlight / Note in the menu; tap a highlight → its menu (Note or Edit
     note · Remove · Play from here); the Note panel rises above the keyboard. Saved as sentence + offset (never pixels).
   - Bookmarks: a ribbon in the right margin; added from the menu, the player sheet's ribbon chip, or the notification /
     lock screen's Bookmark button; a toast with Undo.
   - Chapter numbers (Step 48, `ChapterNumbers`, one rule for every screen): only real chapters are numbered, by the number
     in their name, else their place among the real chapters; the title page, contents, copyright, credits, a prologue,
     "Also by"… show their name (Jekyll's "Story of the Door" is CH 01). Labels only: sentence IDs and sections unchanged.
   - Chapters panel: tabs Chapters · Bookmarks · Highlights; a dot = not ready yet, a thin line = being prepared; the book's mode, "Prepare…" (choose chapters),
     long-press a ready chapter → "Re-sync this chapter" (design.md "Preparing books").
   - Mini player bar at the bottom. Tap or swipe up → a bottom sheet covering ~25% of the
     screen with play/pause, ±15/30 s, scrubber, speed, sleep timer, current chapter.
     The book text stays visible above it at all times. Swipe down to shrink it again.
   - When audio plays, the same page follows the narrator (flowing highlight, gentle
     auto-scroll); scrolling by hand pauses following and shows "Back to narrator".
   - No separate Reader / Listen view / Player screens.
4. The developer screen stays hidden (long-press) and is not part of normal use.

## Listening highlight style ("eye flow", decided 6 Nov 2026)
- Instead of highlighting a whole sentence at once, a soft, continuous "ink" sweep moves
  through the words letter by letter, the way eyes travel along a line: words already spoken
  in full ink colour, upcoming words slightly lighter, a gentle soft edge at the sweep front.
  No jumping boxes, no bold flashes, no bouncing. Low contrast, premium, calm.
- The current sentence may carry a very faint background tint so the eye finds its place.
- Timing source is separate from the look:
  - Now: estimated word/character timing inside each sentence, spread between the sentence's
    start and the next sentence's start by each word's phoneme length (Step 40; syllables before),
    with a fixed extra weight at commas and dashes.
  - Since Step 46: true word timings from forced alignment replace the estimate wherever a word has a time (the sweep
    crosses a word from its start to its end and waits at its end through a pause); stretches without them keep the
    estimate. A sentence keeps the timing it started with, so new word times never make the sweep jump.
- Optional tiny lead (~100–150 ms) so the sweep sits just ahead of the voice, as eyes do.
- Works smoothly at 0.5x–3x (frame-based timing, no per-word animations being created).
- Settings: highlight style "Flow" (default) / "Sentence" / "Off"; respect the system
  "Remove animations" setting.

## Build order (milestones)
1. Project skeleton, app runs on emulator; Library screen with fake data.
2. Import EPUB + audio, store in Room, show in Library.
3. EPUB parsing + Reader screen.
4. Audio player with Media3: background play, notification, speed control.
5. Chapter finder (M4B markers, multi-file, single-file estimate) → chapter-level sync.
6. Pause-rhythm sentence sync for the current chapter + listen view highlighting,
   with MP3 index seeking and frame-smooth highlighting (boundary snapping tried, not needed).
   DONE 7 Nov 2026 apart from the real-phone test.
7. Background syncing of remaining chapters (DONE in Step 30: WorkManager queue, the chapter playing and the next one
   first; see docs/decisions.md); shared bookmark between reading/listening;
   Bluetooth latency compensation (Media3 already allows for Android's reported latency: never add it again) + sync
   offset slider (DONE in Step 35: "Timing" in Aa) + per-earphone profiles (DONE in Step 36: one value per output, each
   Bluetooth device by address; "Nearby devices" asked only when Android hides it; debug "Sim Buds") with an optional
   quick check ("Match the pulse", Step 37, instead of tap-along); "Narrator is here" correction (DONE in Step 38).
8. Polish (incl. a Baseline Profile, made once the screens are final: ahead-of-time compiled code for opening a book,
   the panels and the word card; Step 34c measured opening a panel at ~110–340 ms on the emulator; DONE in W9d as package
   rules (app, data, the :archive helper's start path), and the release is shrunk by R8 since then: on-phone tests run
   against the R8 build with `-Preed.testBuildType=benchmark`, R8SmokeTest strict with `-Preed.r8Strict=true`, release.sh
   keeps the gzipped mapping file; docs/results-w9d.md); then word-level
   highlighting (just-in-time alignment), phoneme estimates (DONE, Step 40), narrator learning, landmarks, OCR, image
   moments.
   Big screens and foldables are part of the polish, mockup first:
   - layouts for the Fold8's inside screen (the cover screen stays the phone layout);
   - folding or unfolding while reading or listening keeps the place, playback, open panel and selection;
   - half-folded "tabletop" posture: the text above the fold, the player below;
   - every screen works at any size and orientation and in split screen (Android 17 ignores orientation and
     resizability limits on screens 600 dp and wider, with no opt-out);
   - tested on Android Studio's foldable emulator with a profile matching the Fold8.
9. Phone round (last): install on both the Redmi and the Fold8 without wiping their data (`adb -s <serial> install -r`,
   never uninstall; check firstInstallTime is unchanged), then work through docs/phone-checklist.md item by item.

Design build (after Milestone 6, before 7): 23a save docs/design.md + fonts ✅ → 23 new Library ✅ →
24 one Book screen with the player pill and panels ✅ → 25 the open transition (into the pill) ✅ → 26 eye-flow
highlight ✅ (design build done, 9 Nov 2026).

## Testing on devices (decided 10 Nov 2026)
- Test on the emulator only, always through tools/device-test.sh. Never ask Terry to plug the phone in.
- The Redmi connected early (Terry's own choice, 27 Nov 2026: he wants Reed on his phone now; the full phone round still
  comes at the end):
  - Reed on it is the RELEASE build (tools/release.sh, the first one v0.52.0, a private GitHub pre-release), installed
    over USB or from the copy in the phone's Download folder (Files → Downloads → Reed-X.Y.Z.apk; tapping it reinstalls
    or updates Reed and keeps the library, as long as it is signed with the same key). Never a debug build on it (another
    key), never uninstall, never clear data. MIUI refuses USB installs unless "Install via USB" is on and its pop-up is
    tapped in time.
  - The release key: ~/.reed-keys/reed-release.jks, its password only in the macOS Keychain ("reed-release-keystore");
    never in the repo, never on GitHub, never made again (a lost key = an uninstall = the phone's library wiped). Terry
    keeps his own backup of both. Releases only on this Mac in a session Terry is at, never in GitHub Actions. Versions:
    docs/decisions.md (0.52.0 = code 5200; the code only goes up; 0.52.2 = 5202 on the Redmi since 7 Dec; ready since
    T2, 8 Dec: 0.52.4 = 5204, notes in docs/releases/; 0.52.3 was made ready but never released).
  - Safety: every adb tool targets the emulator only (tools/emulator-serial.sh: an "emulator-" serial that reports
    qemu = 1; device-test.sh refuses anything else). Night and day runs never install on, uninstall from, clear data on,
    push files to or test on a physical device: adb only as `adb -e` / `adb -s emulator-…`, and the rest refused
    (tools/unattended-deny.txt, passed as --disallowedTools). Only a session Terry is at may use the phone, by its exact
    serial (c427823c).
  - MIUI: Settings → Apps → Manage apps → Reed: Battery saver "No restrictions" and Autostart on keep background sync
    alive; the rest of MIUI's behaviour is checked in the phone round.
- Anything only a real phone can show goes into docs/phone-checklist.md, with exactly what to check. Every step adds its
  own items there. Milestone 9 (Phone round) works through the list.
- Speed rule: the phone is about 4× slower than the emulator. Anything that must keep up with playback (syncing a
  chapter, highlighting, following) has to run at least 4× faster than needed on the emulator, and log its timings so
  the phone round can compare. For syncing chapters ahead that means ≥ 12× real time on the emulator (the phone must
  finish a chapter before it's reached even at 3×). Measured Step 30: ~80× (40× at background priority); decoding is
  ~90% of the time. Time a chapter without saving: the debug-only TimeSyncReceiver (see its file).
  Background bonuses on an already-usable chapter (landmarks, the word pass) only need ≥ 4× real time on the emulator
  (Terry, 20 Nov 2026); the 12× rule stays for anything playback waits for (syncing). A word catch-up burst: playback never
  waits on it (the sweep falls back to the estimate), so 12× is its target (keeps up at 3×) and 4× its minimum (keeps up
  at 1×) (Terry, 21 Nov 2026).
- Emulator memory (Step 41h): the Pixel_8 AVD needs 4 GB (it raises anything less to 4096 MB by itself). The Mac (16 GB)
  was swapping, which made speeds swing 1.4–54× and decoders fail. Run `./gradlew --stop` after each step's builds.
- Older Android (W9c, 5 Dec 2026, docs/results-w9c.md): a second AVD, Reed_API26 (Android 8.0, minSdk), for checks on the
  oldest Android Reed supports: `export REED_AVD=Reed_API26 && tools/emulator.sh light`. It starts empty every time
  (`-wipe-data`; a throwaway test phone, nothing of Terry's on it); the Pixel_8 AVD is never wiped.
- Starting the emulator (Terry, 26 Nov 2026): `tools/emulator.sh light` for normal steps (no window, no audio, quick boot
  from the saved snapshot in ~5 s; macOS counts ~5.8 GB against it instead of ~7.2 GB with a window: ~1.3 GB saved;
  screenshots with `tools/emulator.sh shot F.png`); `tools/emulator.sh timing` (a cold boot with its window, as before)
  only for timing sessions, so their numbers stay comparable; `tools/emulator.sh stop`. Same AVD, same Reed data.
- One heavy job at a time on the Mac (decided 20 Nov 2026, Step 45 froze the emulator while the Mac swapped 12 GB): run
  `tools/mac-check.sh emulator|mac` before every long test (tools/device-test.sh runs `emulator --wait` itself). Normal
  steps (Terry, 26 Nov 2026: he needs his browser open during them): pressure "warning", a browser or old swap are
  fine; it refuses only at "critical" pressure, heavy swapping right now (> 64 MB in a 10 s sample), Whisper running or a
  second emulator, and with `--wait` tries again every minute for up to 20 minutes before giving up. Speed numbers from
  a run under "warning" are marked "under memory pressure, indicative only" (device-test.sh says so at the end). A test
  that fails on timing gets ONE rerun before it counts as a failure (device-test.sh reruns the failed tests by itself).
  `strict` (browser closed, swap < 512 MB, no swapping, pressure normal, charger, caffeinate, fresh restart, cold boot +
  15 min, the watchdog) is ONLY for timing sessions. Never the ear check (Whisper) and the emulator at the same time;
  `./gradlew --stop` before every emulator run (tools/device-test.sh does it, and stops the Kotlin daemon);
  Gradle's and Kotlin's daemons are capped in gradle.properties (quiet mode, below; heavy: tools/gradle-heavy.sh). The Mac must stay awake
  for long runs (`caffeinate`): a sleeping Mac froze the emulator twice.
- Night shift (27 Nov 2026): all Reed building and testing happens in NIGHT RUNS on this Mac (`tools/night.sh N`); by
  day no Reed work runs on the Mac by default (only the optional, light day session when Terry starts it: `tools/day.sh`).
  See "Night shift" below.
- Quiet mode, the DEFAULT whenever Terry hasn't said otherwise (Terry, 27 Nov 2026: he works on the Mac while Claude works):
  - no emulator and no Python AI models (Whisper, Kokoro, OCR) on the Mac; only the fast computer tests
    (`:sync-engine`, `:epub`, the unit tests);
  - Gradle capped in gradle.properties: 2 workers, 1.5 GB heap, Kotlin daemon 1 GB, both quit after 60 idle seconds;
  - measured 27 Nov: `:sync-engine` + `:epub` tests from scratch peak 2.4 GB of Java memory; a full from-scratch
    `assembleDebug` 3.3 GB (target ~3 GB);
  - `tools/free-memory.sh` stops everything Reed-related at once (emulator, Gradle, Kotlin, adb, Reed's Python) and prints
    how much memory came back. Run it at the end of any session that used more.
  - Heavy work (the local emulator, Whisper, Kokoro, OCR runs, timing sessions) only in night runs (`tools/night.sh N`)
    or when Terry says so; Gradle then runs through `tools/gradle-heavy.sh` (3 GB + 1.5 GB, 4 workers).
  - Since the night shift (27 Nov) there is normally no Reed work by day at all; quiet mode is for the rare daytime
    session Terry starts himself.
- Emulator tests on GitHub (27 Nov 2026, `.github/workflows/emulator.yml`): every on-phone test (`connectedDebugAndroidTest`,
  all modules) on an x86_64 emulator with KVM on ubuntu-latest, since 27 Nov only on "[emulator]" commits and by hand
  ("Night shift")
  (`gh workflow run emulator.yml`). The app is built with `-Preed.allAbis=true` (adds x86_64; the
  APK Reed ships stays arm64 only). The emulator's snapshot is cached. Results: test reports, logcat and a screenshot as
  the run's artifacts (`gh run download <id>`). Tests that need Dawnshard or other local files skip themselves; nothing
  copyrighted is ever uploaded (public-domain books may be downloaded there from their public sources with checksums).
  Pixel 8 screen, API 36 google_apis x86_64, 3 GB; failed tests get ONE rerun (`tools/ci-emulator-tests.sh`, as
  device-test.sh; since W10b, 5 Dec, the rerun keeps the first run's options and an all-skipped rerun counts as failed:
  `tools/rerun-check.py`). Its first green run (27 Nov, run 45884974432): 221 passed, 9 skipped (need Dawnshard/local files), 0
  failed; ~28 min (build 5, snapshot 2.5 the first time, tests 18.5). Minutes: ~28 merges a month × ~27 min ≈ 750–800,
  plus ordinary CI ~90 runs × 5 min ≈ 450: ~1,250 of GitHub Free's 2,000 private-repo minutes a month (the plan itself
  wasn't readable without a wider `gh` login). If minutes run short: run it by hand only, or nightly.
  It is a fresh emulator on GitHub's machine, so it never touches Terry's emulator data. The Mac's emulator stays for what
  needs Dawnshard, timing sessions and screenshots of real books (heavy mode only).
- Claude Code cloud sessions: not used (27 Nov 2026: the team's GitHub connection for Claude is off). The cloud setup
  (tools/cloud-setup.sh, the test pack) was removed; see docs/decisions.md.
- Work in progress (Terry, 21 Nov 2026): during a step, each verified piece of work is saved as a WIP commit on a branch
  (`step-NN-…`), never on main, so a bad edit can always be undone; the branch is merged into main when the step passes.
- Working rhythm (from Step 47):
  - Every step: Mac work, the five-book Mac tests and the Mac speed benchmark (`REED_BENCH=1 ./gradlew :sync-engine:test
    --tests '*SpeedBenchmarkTest*'`: CPU time per minute of audio for the sync engine, landmarks and the word pass; fails
    when one is > 25% slower than `sync-engine/src/test/resources/speed-baseline.tsv`). Then only a SHORT emulator check
    that the feature works and Dawnshard's data is unchanged: no emulator timing runs.
  - End of each stage (a group of steps, e.g. the speech-model steps 44–47): ONE emulator timing session (chapter sync,
    landmarks, the background word pass on and off screen, bursts, model load, memory), after a fresh Mac restart,
    `tools/mac-check.sh strict` (up < 60 min, swap < 512 MB, no swapping, pressure normal, charger, caffeinate) and
    `tools/emulator.sh timing`.
    Its results are indicative (the emulator swings): compare them with the Mac benchmark, and put what needs the phones
    on docs/phone-checklist.md.
    Timing procedure (from the comics timing session, 25 Nov 2026, where the Mac began to swap 45 min in): `strict` also
    refuses while a web browser is open (quit it for the whole session) and shows the top 5 memory users; start
    `tools/mac-check.sh --watch <log>` in the background for the whole session and check `tools/mac-check.sh --status
    <log>` before and after each measurement: a measurement taken after a failed check is invalid and the session stops
    there. After a cold emulator boot, wait 15 minutes before timing anything (`tools/mac-check.sh --settled`): in the
    first minutes the emulator is 2–5× slower.
- Two test phones (decided 13 Nov 2026), both tested in the phone round (Milestone 9):
  - Xiaomi Redmi Note 9 Pro Max (Android 12, MIUI): stays the speed baseline for the 4× rule.
  - Samsung Galaxy Z Fold8 (Android 17 / One UI 9; 5.5" cover screen, 10:16; 7.6" inside screen that opens wide, 4:3):
    for big-screen layouts, folding and unfolding, and Samsung's own behaviour.
  - Each phone keeps its own library (no syncing between them).
  - Any native library added later (e.g. the Milestone 8 speech models) must work on phones that use 16 KB memory pages.

## After-exam fixes (Step 41h, docs/results-after-exam-fixes.md)
- A chapter that fails to prepare is retried after 30 s, 2 min and 10 min, then shows "COULDN'T PREPARE" + Retry in the
  Chapters panel (design.md v4.9).
- Chapter names come from the chapter's own heading (captions left out; "Stave One: Marley’s Ghost"); the matcher still
  gets the contents label. Finder version 6.
- Decorated first letters drawn as pictures go back into the text ("WHEN they were gone"; the picture is left out). Sentence
  breaks are found as before, so IDs never change; saved offsets in those sentences move along once (word index v3).

## More kinds of books (owner's request, decided 16 Nov 2026)
Mockup first for each new screen; look confirmed in the prototype before building.
- Audio-only books: import an audiobook alone. Title, author and cover from the audio's own tags;
  chapters from markers, file names, or (single file without markers) the whole book. The Book
  screen becomes a listening view (cover, player, chapters); place and bookmarks are audio times.
- EPUB-only books: import an EPUB alone and read it with no player pill; all reading features work
  (bookmarks, highlights, notes, dictionary). Place = sentence ID.
- Pair later: adding the missing half to an existing book joins them into ONE book and syncs them,
  carrying over the place, bookmarks and notes (audio times become sentences through the sync map).
- Comics: CBZ, folders/sets of images (JPG, PNG, WebP), CBR (RAR, including RAR5 if a suitable
  library allows; check every archive library's licence first), CB7, CBT, and PDF comics (Android's
  own PDF renderer). A page reader: swipe pages, pinch zoom, fit width/height, right-to-left
  (manga) option, page thumbnails, page bookmarks, progress; cover = first page; ComicInfo.xml
  metadata when present; pages decoded at screen size to save memory; two-page spreads on wide
  screens come with the Fold8 layouts. Everything offline.
- Order: audio-only, EPUB-only and pair-later right after Step 41g (before the speech-model steps);
  comics as their own stage after the speech-model steps and BEFORE the Fold8 layouts and polish,
  so those cover comics too.
- Look confirmed 17 Nov in prototype v10 (docs/design.md "More kinds of books"): the kind is never a
  setting, it follows from which files a book has. Every cover shows a small icon badge (open book =
  Ebook, headphones = Audiobook, both = Ebook + audiobook; no words). The Shelf row has a kind FILTER
  (All · book · headphones · both), not separate sections (a book's kind changes when paired; most
  books are both). New "Add a book" import panel: choose an ebook, an audiobook, or both.
- Build split: 42 import panel + kinds in the database + badges + filter + ebook-only reading;
  42b audiobook-only (tags, chapters, listening view, audio-time bookmarks); 43 pair later.
- Step 42 DONE 17 Nov (commits 1d0cd7a, a26b159, DB v23): a kind is a set of parts (text, audio), so a
  fourth kind "Comic" can be added later without reworking the badge, filter or import panel.
  Also built (owner's choice, no mockup yet): Find in this book, a magnifier in the top bar that
  searches the whole text (mockup round before polish).
- Step 42b DONE 17 Nov (commit ab930ab, DB v24): audiobook-only books and the listening view.
- Step 43 decisions (17 Nov): when halves join, the ebook's title, author and cover win (cleaner than
  audio tags); the book keeps its Library place and progress; the join is all-or-nothing (one database
  transaction); audio-time bookmarks become sentence bookmarks once their chapter is synced and are
  never deleted before that; the confirm panel notes a clear title mismatch but never blocks.
- Comics look confirmed 24 Nov (prototype v13; docs/design.md "Comics"): a fourth kind, always on its own,
  page-with-panels badge, page reader (swipe/tap edges, double-tap + pinch zoom, Fit Screen/Width/Height,
  right-to-left, Pages + Bookmarks panel, page bookmarks, place = page number). Build split: 48 import +
  Library + core reader for CBZ and image sets; 48b zoom, fit, right-to-left, Pages panel, page bookmarks,
  ComicInfo.xml; 49 CBR/CB7/CBT (licence check first); 50 PDF comics.
- Step 48 DONE 24 Nov (DB v29: books.page_count / comic_page / comic_fit / comic_direction / comic_sha256 + table
  comic_pages): CBZ (Android's own zip) and sets of pictures or a folder, pages copied into books/<id>/pages/ in natural
  order with the junk skipped, sizes read from the headers; the page reader decodes at screen size and keeps only the page
  and its two neighbours (Reed ~150 MB while flipping). Test comic: `python3 tools/make-test-comic.py`.
- Step 48b DONE 24 Nov (DB v30: comic_bookmarks, comic_pages.label, books.comic_cover_page): zoom (double-tap, pinch,
  sharp pieces from BitmapRegionDecoder, ~30–55 ms on the emulator; Reed 196 MB at 4× on the 4000 × 6000 page), Fit
  Screen / Width / Height, right to left, the Pages panel and page bookmarks, ComicInfo.xml (title, writer, manga
  direction, FrontCover, Bookmark names; a broken one falls back to file names). Test manga: the same script.
- Step 49 DONE 24 Nov (no DB change): CBR (RAR4 + RAR5), CB7, CBT with libarchive 3.8.11 + liblzma + bzip2 (BSD / 0BSD,
  built with the NDK r28 in `:archive`, +0.29 MB, 16 KB-aligned, checked by `tools/check-16kb.py` on CI), run ONLY in the
  ":archive" helper process (`ArchiveService`; Reed's Application skips its start-up there): Cancel, 10 s without a
  message or 10 min kill it, and its death means "looks damaged". Pages unpacked in one pass by entry number, then moved
  into natural order. Test files: `tools/make-test-archives.py`; real RAR4: Atomic War #3 (docs/test-material.md).
- Step 50 DONE 25 Nov (no DB change, the last comics step): PDF comics with Android's own PdfRenderer. The helper process
  draws every page once at import (thumbnails = the pages' files, the cover; any failure = "looks damaged"); the PDF is
  kept as books/<id>/comic.pdf and the reader draws pages live on one thread per PDF (`PdfPages`), zoomed parts at
  exactly their size on screen. Page sizes in `PdfUnits` (biggest page 16,384 units). A CBZ over 2,000 pages is "too
  big". Test files: `tools/make-test-pdfs.py` (TEST 50); real PDF: Hand of Fate #10.
- Fix step after the comics timing session DONE 26 Nov (no DB change): entry names tidied before every check in every
  format (`EntryName`: "./", ".", "\", "//"); no usable pages always says "No pages found"; opening decodes the visible
  page alone first; Pages-grid thumbnails kept per comic (`ComicThumbs`, `books/<id>/thumbs/`, 160 px, made at import;
  older comics in the background on first open); the timing watchdog (`mac-check.sh --watch/--status/--settled`). The
  helper's slow start was the Mac plus Android not having checked Reed's code yet (0.32 s fresh, 0.06 s compiled).
  Then (26 Nov, after the timing session): turning onto a prepared page starts its neighbours at once; thumbnails are made
  in the background after the comic is added (2 at a time; the grid makes missing visible ones).

## Test material
- Dawnshard EPUB (owner's own copy) + its audiobook (one single file, no chapter splits). Two narrators: Kate Reading and
  Michael Kramer (most chapters Kate Reading).
- Note: Dawnshard's images contain no text (chapter icons, one illustration), so they don't affect sync.
- Second regression book (Step 39c): The Strange Case of Dr Jekyll and Mr Hyde, public domain: Project Gutenberg #43
  EPUB + LibriVox solo reading by Kristin Hughes (10 MP3s, one per chapter, 22,050 Hz mono, 2 h 50 min); also joined
  into one CBR MP3 without markers. A different narrator, studio, format and writing style from Dawnshard. Where each
  file came from and how the copies are made: docs/test-material.md. Results: docs/results-second-book.md.
- Jekyll's answer key (Step 40c) covers 1,074 of 1,123 sentences, measured with the ear check's method from Whisper DTW
  transcripts of the whole files (tools/earcheck/transcript_truth.py: Whisper − 110 ms, snapped to the voice onset, no
  calibration). Re-measure every sentence, never only the misses.
- Dawnshard has a tuning set (`truth.tsv` + `words.tsv`, the evenly spread ear check, 558 sentences) and a held-out
  set (`truth-heldout.tsv` + `words-heldout.tsv`, 544 sentences from fresh samples), both re-measured in Step 41 with the
  fixed ear check (dialogue now counts). Tune ONLY on the tuning
  set; judge on the held-out set and Jekyll (never tuned on). `words*.tsv`: word starts heard by Whisper, for how well the
  sweep follows the voice (PhonemeStudy). The Mac tests read CMUdict from tools/dictionary-src/
  (`tools/build-dictionary.py --fetch-only`).
- Third book (Step 41b, no longer sealed): The Call of the Wild (Gutenberg #215 + Tom Crawford's solo LibriVox reading,
  a low male-range voice, an UN-muted home recording with room noise). The final exam of engine v8 failed (68.6%, bar
  90%: a 50 ms dip inside noisy speech counted as a pause; docs/results-final-exam.md, docs/diagnosis-third-book.md).
  Engine v9 (Step 41c, pauses relative to the noise floor and the recording's own shortest pause): 91.9%; engine v10
  (Step 41f, the noise-floor margin dropped): 93.1%. Now a regression check (floor 91.1%), not an exam.
- Fourth book (Step 41d, no longer sealed): A Christmas Carol (Gutenberg #46 + Jeff Robinson's solo LibriVox reading,
  room noise, ~131 Hz voice), in testdata/christmas-carol/. The second final exam FAILED (0.0%,
  docs/results-final-exam-2.md, docs/diagnosis-fourth-book.md):
  - its EPUB puts four staves in one XHTML file, and Reed syncs whole EPUB files (the Chapters panel uses the TOC), so
    every stave's audio got four staves of text;
  - given the right text, v9 still scores only 48.0%, because Step 41c's "within 6 dB of the noise floor" rule chops
    this narrator's pauses (without it: 96.3%).
  Its chapter checks waited in RealBookChaptersTest as @Ignore'd targets until Step 41e fixed cause 1.
- Fifth book (Step 41e, no longer sealed): Pride and Prejudice (Gutenberg #1342: 61 chapters in 7 files, contents links
  with anchors; Karen Savage's solo LibriVox reading, 61 files, room noise, ~211 Hz voice), in testdata/pride-and-prejudice/
  (docs/test-material.md). The third final exam (Step 41g, engine v10 untouched) PASSED: 92.98% of sentence starts
  (just under GOOD), all 61 chapters found; a regression check now (floor 91.0%). Not met: chapters 36 and 47 failed to
  prepare on the first run (decoder error while the Mac was out of memory; synced after an app restart), and one joined
  file fails chapter finding (the unread 4,893-word preface counts as narrated; @Ignore'd targets). App findings to fix
  after the exam: a failed chapter isn't retried until restart and the reader is told only when playing it; chapter
  names carry picture captions; decorated first letters are pictures ("HEN they were gone"). docs/results-final-exam-3.md.
- Stopping rule for exams (Step 41g): below 85%, write a diagnosis (causes + proposed general fixes), record it and stop
  there; move on to Steps 42–43 and re-test at the end.
- A Christmas Carol after Steps 41e (sync by contents sections) and 41f (fix (a) dropped): 96.3% of sentence starts,
  chapter checks pass; a regression check now (floor 94.3%). Its aligner export is testdata/carol-aligner (the 41d one:
  carol-aligner-41d). Stave One's first sentences start 4–5 s early: the preface read before it can't be told from the
  title by pauses alone (a job for landmarks).
- Every change to the aligner or the chapter finders is judged on the books on the Mac (Dawnshard, Jekyll, The Call of the
  Wild, A Christmas Carol, Pride and Prejudice) (skipped on CI, testdata/ is
  git-ignored): RealBookAlignmentTest (sentence starts vs measured truth; floors = today minus 2 points),
  RealBookChaptersTest (chapter breaks), Mp3IndexTest (silence maps). Test copies get titles that start with the real
  title and end in "TEST … <step>", and are removed after testing.
- Local pairing books (Terry's own copies, local only, same rules as Dawnshard; skipped on CI): Razorblade Tears (47 of 47,
  OpeningListenStudy) and, since RW1 (8 Dec 2026), Rhythm of War (one M4B, 136 tracks, two narrators): its answer key
  local/rhythm-of-war/answer-key.tsv, 135 of 136 paired right since RW4 (was 123); the known misses (closing credits,
  three wrongly unsure: 26, 82, 85, pages read from pictures) are listed in OpeningListenStudy and docs/diagnosis-rhythm-of-war.md; every other chapter
  must stay as in the key. Mac timing of a full sync: docs/results-rw1.md (~56 s per audio hour, 65× real time).

## Night shift (Terry, 27 Nov 2026)
Only this Mac and GitHub (Claude cloud sessions can't be used). Terry's day belongs to his job: by default NO Reed work
runs on the Mac by day, and Reed uses none of his daytime Claude usage.
- **Night runs:** `tools/night.sh N` (hours) works through docs/todo.md ("work top to bottom"):
  - it runs on the charger or on battery (Terry, 8 Dec 2026: on battery it starts only with ≥ 50% charge, else it logs
    it and opens a short issue), detaches (keeps going if the Terminal window is
    closed), keeps the Mac awake (caffeinate) and stops hard at START + N;
  - one fresh headless Claude Code run per item (`claude -p` with docs/prompts/night.md), in a loop until START + N − 30
    min, nothing runnable, or Claude's usage limit (detected; the loop stops and the report says so);
  - then the wind-down run: the report docs/reports/<date>.md, the GitHub issue "Reed night report <date>" (label
    night-report), quiet limits back, `tools/free-memory.sh` (nothing Reed-related left), the memory numbers in the issue,
    main checked out and fast-forwarded. If Claude can't write the report, night.sh writes a short one itself.
  - Log: ~/Library/Logs/reed-night-<date>.log. Test it any time: `tools/night.sh --dry-run` (10 min, no list items, a
    TEST issue closed again).
  - A night run does the Mac emulator (tools/device-test.sh), the Dawnshard checks, local builds (tools/gradle-heavy.sh)
    and the five-book floors (`REED_REQUIRE_FLOORS=1`: missing floor data fails, never skips; Dawnshard included).
  - On a day off Terry may run `tools/night.sh N` by day; the same rules apply.
  - Started by hand (Terry, 27 Nov 2026: no automatic start for the first week, then revisit), 5 hours a night
    (`tools/night.sh 5`) for the first week, then decided from the usage numbers in the reports.
- **Weekend mode** (Terry, 5 Dec 2026; docs/plan-weekend.md): `tools/night.sh --until "Mon 06:30"` (a stop time on the
  Mac's clock; items stop then, the wind-down is done and proven by 07:00). `tools/night.sh status | stop | pause |
  resume`. night.sh gives Claude one item at a time (ITEM=…, the first [night] item not DONE/BLOCKED); each item has a cap
  ("Cap Nh", 2–6 h): at its cap or after two failed runs it's parked on its branch and marked BLOCKED. Claude's usage
  limit: night.sh reads the reset time, waits awake and continues the same item; a weekly limit winds down. Battery below 25%: the step gets 10 more minutes, then the wind-down (no restart by itself). A heartbeat every 5
  minutes; an hourly launchd check (tools/heartbeat-check.sh, its copy outside Documents) opens "Weekend run stopped
  unexpectedly" if it's older than 90 minutes. The issue "Reed weekend run <date>" shows Needs Terry, Choices I made and
  the queue, gets a comment per run, and takes Terry's comments (trnzdeus only): stop, pause, resume, status, "Add to the
  END of the queue …" (before the final re-test), anything else = a problem that becomes the next item. The end: "Reed
  weekend report <date>" with the ps check. `tools/release.sh --to-phone` pauses a running run at a safe point (≤ 20
  min), builds and installs, then resumes it (never two Gradle builds at once). Tests: `tools/test-night.sh` (a fake
  Claude, fake power, its own state folder).
- **Optional day session** (27 Nov 2026; OFF unless Terry starts it): `tools/day.sh H` (hours, default 3; `tools/day.sh
  stop` ends it) runs Claude Code headless once per item with docs/prompts/day.md and the same permission lists, plus
  refusals for the emulator, adb, device-test.sh, gradle-heavy.sh and the Python AI venvs. GitHub-first quiet mode: it
  writes a [night] item's code (one that needs neither Dawnshard nor the emulator) on its branch, pushes with "[ci]" (CI
  then runs on that branch) and fixes until green; no local Gradle except one quick compile of one module when
  `tools/mac-check.sh --room` says yes (pressure normal and >= 4 GB available). It checks memory every minute ("warning"
  pauses the running Claude until normal, "critical" stops the session), stops at the usage limit, at H hours or on
  `stop`, and always ends cleanly (unfinished work committed and pushed on its branch, main fast-forwarded,
  tools/free-memory.sh). It marks the item "BUILT by day on <branch>, needs the night: <checks>" and writes
  docs/reports/<date>-day.md; it never merges. The next night verifies and merges BUILT-by-day work FIRST, and its
  report says what the day sessions did. Log: ~/Library/Logs/reed-day-<date>.log. Tests: `tools/day.sh --dry-run`,
  `tools/day.sh --test-pause`. A night run stops a running day session before it starts.
- **Unattended permissions:** `claude -p --permission-mode dontAsk --permission-prompts none` with the allow/deny lists in
  `.claude/settings.json` (allowed: git, gh, ./gradlew, tools/*, adb, the emulator, the project's Python venvs, read-only
  shell commands, edits inside the repo; denied: sudo, force-pushes, deleting outside the repo or in testdata/, anything
  on Dawnshard's files, adb uninstall / pm clear, the rest of ~/Library). Anything not allowed is refused and reported,
  never waited on. Never a mode that skips all permission checks. (Claude Code's own sandbox isn't used: the run needs the
  emulator, adb, Gradle's caches and the network.)
- **Reports and Terry's answers go through GitHub:** each night opens the issue "Reed night report <date>" (Terry gets a
  phone notification). Format, plain language: a 3-line summary (done / waiting / does Terry need to do anything), then
  1. Done (items, hashes) 2. Needs your input (recommendation first, as checkboxes "- [ ] A (recommended): …", what it
  blocks, and whether it may go ahead as an easy-to-undo CHOICE if unanswered or must wait) 3. Problems found and how they
  were solved 4. Process corrections 5. Health (tests against minimums, the five floors and how many books ran, flaky
  tests, GitHub minutes, any usage-limit stop, disk, memory at wind-down) 6. Next. Terry answers by ticking boxes or
  commenting; the next night reads the answers, records them in docs/todo.md and closes the issue.
- **Morning watchdog** (.github/workflows/morning-watchdog.yml, 08:00 IST): no night report on main since 20:00 the
  evening before → a comment on the ONE reused issue "No night run" (label night-watchdog; created the first time,
  reopened if closed; the likely causes and what to check at its top). tools/night.sh closes it after any real run that
  finishes (W5, 5 Dec 2026; `tools/watchdog-issue.sh`, tests `tools/test/test-watchdog-issue.sh`, the workflow's own test
  `gh workflow run morning-watchdog.yml -f test=true`). The weekend heartbeat check stays separate.
- **GitHub Actions** (minutes stay low): CI = the computer tests on a clean machine as a second check, on pushes to main
  (not docs-only), on demand, and on branch pushes whose newest commit says "[ci]" (day sessions); other branch pushes
  start nothing. The emulator job only on demand or "[emulator]" commits
  (an older Android, Android 17, foldable). `tools/minutes.sh` = minutes used and left this month (an estimate; Terry, 27 Nov: the gh login isn't widened for
  exact numbers; GitHub Free stays, decided again around 11 Dec).
- **Checks that can't lie:** tools/test-minimums.txt + `tools/check-test-minimums.py` (fewer tests than the minimum =
  failure; raise the numbers when adding tests); the copyright guard `tools/guard-files.sh` (pre-commit hook via
  `tools/install-hooks.sh`, and CI): nothing under testdata/, no .epub/.m4b/.m4a/.mp3/.aax/.cbz/.cbr/.cb7/.cbt/.pdf outside
  */src/test/resources/ and */src/androidTest/assets/, nothing over 20 MB.
- **Backups:** device-test.sh keeps the newest three + the newest of each older database version, and one pinned backup
  per database version that is never rotated (`~/.reed-backups-pinned/v<N>`).
- **Flaky tests:** docs/flaky-tests.md (device-test.sh writes it); three reruns of one test in a week → a list item.
- **docs/inbox/:** Claude in the Reed chat writes files there through the Mac link (mockups, design sections, answers);
  each night run applies them (answers into docs/todo.md, design text into docs/design.md) and moves them to
  docs/inbox/done/.
- **The list's rules, database versions** (one database-changing item at a time) and Terry's open questions: docs/todo.md.
  Merged branches are deleted on GitHub; every run ends with main checked out and fast-forwarded.
- **Models:** downloaded by Gradle from their official sources; if that fails, from release models-v1 on the private
  repo (same SHA-256s; needs a token; `REED_FORCE_MIRROR=1` tests it).

## Test-data rules (from Step 49; Terry, 25 Nov 2026)
- Test copies carry "TEST <step>" in the file name AND in the title inside (ComicInfo / PDF title), so a test copy's
  title can never equal a book that must be kept ("Reed Test Comic", Bride's Diary). Remove test copies only after
  checking their exact name on the Remove panel.
- Never touch Dawnshard's files; never edit Reed's database by hand without asking Terry first; Dawnshard playback
  checks last a few seconds only (so its place hardly moves).
- Never commit testdata/; tiny made-up test files may go in test resources (with a README saying where they came from).
- Never run Mac tests while an emulator test is running.
- A test that needs audio playing uses a public-domain TEST book (e.g. a Jekyll or Christmas Carol TEST copy), never
  Dawnshard (Terry, 25 Nov 2026).

## Out of scope for now
Play Store release, iPhone, cloud features, DRM-protected files, accounts.
