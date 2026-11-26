# Experiment 3: text in pictures (on-device OCR)

**Question:** which on-device OCR engine (software that reads the words inside a picture) reads ebook pictures best,
and can the words it finds be lined up with the narrator, line by line, without ever placing words the narrator
doesn't read?

Like Experiments 1 and 2, this only measures. Reed's app code and data are not changed. The harness is in
`tools/experiment-3/`; the test book is made by `tools/make-test-ocr-book.py`. Audio, models, real books' pictures and
results with book text stay in git-ignored `tools/experiment-3/work/`, `tools/experiment-3/models/` and
`testdata/ocr-51/`.

## Written BEFORE measuring (26 Nov 2026, plan approved by Terry with his 8 changes)

### Candidates
- **A.** Google ML Kit text recognition v2, Latin model bundled (closed source, free; offline).
- **B.** PaddleOCR PP-OCRv5 mobile (detector + English recogniser) as ONNX on onnxruntime (Apache 2.0; Reed already
  ships onnxruntime 1.28.0, so no new native library).
- **C.** Tesseract 5 (Apache 2.0) via Tesseract4Android (Apache 2.0).
- docTR (Apache 2.0, ONNX) only if both B and C fall short.

B and C are scored for accuracy **on the Mac** (the same ONNX files through Python onnxruntime; the same Tesseract
version through Homebrew). A and the best of B / C go in the bench app (`tools/experiment-3/ocrbench`, its own package
name) for the emulator: speed, memory, size and 16 KB pages; A's accuracy is measured there (it only runs on Android).
The bench app also re-scores the open-source winner on the emulator, to show the Mac and the device agree.

### The test book (TEST 51)
"Reed Test Pictures TEST 51" (EPUB), made by `tools/make-test-ocr-book.py` with OFL fonts only. Its answer key gives,
per picture: every line's exact text, word and line boxes, reading order, and whether the narrator reads that line.
No picture has alt text; a few have a caption (a narrator may read it).

| # | picture | narrator reads |
|---|---|---|
| 1 | typed letter | the body and signature; NOT the address block or the date |
| 2a–2c | handwritten notes, 3 handwriting fonts, wobble and slant | all |
| 3 | newspaper clipping, 3 columns + headline | the headline and the first paragraph only |
| 4 | poster in display type | the big line only |
| 5 | poem set as a picture | all |
| 6 | epigraph picture | all |
| 7 | a sign at an angle in a drawn scene | all |
| 8 | text on a textured, coloured background | all |
| 9 | picture 1 at ~600 px wide | as picture 1 |
| 10 | a dark picture | all |
| 11 | a map with labels | none |
| 12 | no text | – |
| 13 | ledger-style page | the last line only |

### What's measured, per engine (on all 15 pictures)
- **Character error rate (CER)** per picture: edit distance between the engine's text (lines in its reading order,
  joined by spaces) and the key's text ÷ the key's length, after light tidying (lower case, runs of spaces → one,
  curly quotes and dashes → plain). Word accuracy noted too. Picture 12 must give no text (any text = a false find).
- **Boxes:** a key line counts as found when an engine box overlaps it with IoU ≥ 0.5. Share of lines found.
- **Reading order:** the share of neighbouring key-line pairs that come out in the right order (clipping, poem,
  ledger matter most).
- **Speed** (emulator, light mode, indicative; marked "under memory pressure" if so): time per picture after loading,
  and model load. **Bars: ≤ 1 s per picture, ≤ 1 s model load.** OCR is background work, behind syncing.
- **Memory:** the bench's peak PSS ≤ 400 MB.
- **Size added:** release APK with the engine minus without it. ≤ ~20 MB.
- **16 KB pages:** every new `.so` passes `tools/check-16kb.py`.
- **Cheap text check:** the detector alone (or ML Kit's blocks) decides "has text"; its time is reported separately
  (every picture gets OCR, Terry's change 2; the check only saves the full read on empty pictures).

### Decision rule (choosing the engine)
- **Score** = 100 − mean CER (%) over the 14 text pictures, with 2a–2c and 3 counting double.
- Choose the best score within ~20 MB added and 400 MB memory.
- If B is within 2 points of the best, choose B (open source, no new native library).

### The narrator (test files only, never shipped)
- Kokoro-82M (Apache 2.0 weights and voices; misaki G2P Apache 2.0; espeak-ng is allowed as a helper for making test
  files, Terry's change 8). It reads the whole book, including each picture's read lines (and a caption where the
  script says so), never the unread lines or the map.
- **True word times** from the synthesiser (task 0: Kokoro reports each word's start from its own duration plan, 12.5 ms
  steps; the messy copy's changes in pace and pauses are applied with known offsets, so its times are known too). Cross-check: the Step 46 aligner on the plain text must agree (median ≤ 30 ms).
- **Two copies** (Terry's change 4): **clean**, and **messy**: room noise at about −60 dB (like the LibriVox books),
  pace varied per sentence (0.85–1.15×) and pauses varied (×0.6–1.8). The bars below must hold on both.

### Alignment proof (the best engine, then the runner-up)
How Reed would do it later: each picture's OCR lines become candidate text at the picture's place in the chapter
(the caption and alt text are extra candidates, never a reason to skip OCR: change 2). For each LINE (or run of words)
the aligner decides "read" or "not read" by which fits the audio better, using the Step 46 CTC forced aligner
(`CtcAligner`, the Conformer-CTC model) with the OCR's text, mistakes and all (unknown or garbled words are matched
loosely; the line's words can be skipped). Lines the aligner keeps get word times.

| measure | bar |
|---|---|
| Lines decided right (read / not read), all pictures | ≥ 90% |
| Unread lines placed (any word of a not-read line given a time) | **0**, ever |
| Picture word starts (read lines): median error vs the true times | ≤ 100 ms |
| Picture word starts: share within 150 ms | ≥ 80% |
| Sentence starts next to pictures (the sentence before and after each picture), vs the true times | no worse than without picture words; the gain reported |
| All of the above on the messy copy | the same bars |

### Real pictures (Terry's change 3)
OCR (the winner and the runner-up) on every picture in local copies of the five public-domain test books and
Dawnshard (`testdata/`, read only, never committed; Dawnshard's files never changed). Report what each finds. For every
chapter with found text, run the read / not-read decision against its real narration: **anything found that the
narrator doesn't read must not be placed**. Dawnshard's pictures should give no text (CLAUDE.md: chapter icons, one
illustration).

### Where OCR would run in Reed later
- A or C (native, not onnxruntime): in the `:archive` helper process (a crash can't close Reed; memory is freed after).
- B: in the `:speech` path, its models loaded only for a batch, like the word pass.
- When: background, after the first chapter is usable, behind syncing; every picture (alt text / caption as extra
  candidates); results kept per picture (a later step).

## Task 0: facts checked (26 Nov 2026, before measuring)
| | A. ML Kit v2 bundled | B. PP-OCRv5 mobile ONNX | C. Tesseract |
|---|---|---|---|
| Licence | closed, free (ML Kit terms) | Apache 2.0 (each Hugging Face model card: det, en rec, latin rec) | Tesseract Apache 2.0; Tesseract4Android 4.9.0 Apache 2.0; tessdata_fast / _best Apache 2.0 |
| Files | from Google's Maven (bench only) | det 4.83 MB + en rec 7.85 MB = 12.7 MB (latin rec 8.04 MB, spare) | eng fast 4.11 MB / best 15.4 MB (+ native libs) |
| Version on the Mac | – (Android only) | onnxruntime 1.28.0 (pinned = Reed's) | Homebrew Tesseract 5.5.4; Tesseract4Android 4.9.0 has 5.5.1 (same LSTM engine, bug fixes only) |
| 16 KB | to check in the bench | Reed's onnxruntime already passes | the wrapper builds with NDK r27 and the 16 KB flag (its build.gradle); checked in the bench |
| ⚑ | **ML Kit's Android SDKs send device and app information, performance metrics and usage data to Google** (its "Android data disclosure" page, May 2025), bundled model or not. That conflicts with "everything on the phone, no cloud". Measured anyway, flagged for Terry. | | |

- **Narrator:** Kokoro 0.9.4 + misaki 0.9.4 (Apache 2.0) in its own Python 3.12 environment (spaCy doesn't build on 3.13);
  weights hexgrad/Kokoro-82M (Apache 2.0, 312 MB, git-ignored). Kokoro reports every word's start and end from its own
  duration plan (12.5 ms steps), so the true word times come from the synthesiser directly, instead of synthesising word by word.
- **Fonts:** 9 OFL fonts from google/fonts (Courier Prime, Caveat, Indie Flower, Patrick Hand, Dancing Script, Old
  Standard TT ×2, Playfair Display, Bebas Neue), each with its OFL.txt, committed in `tools/experiment-3/fonts/`.

## Task 1–2: the test material (26 Nov 2026)
- `tools/make-test-ocr-book.py` → testdata/ocr-51/: 15 pictures, 101 lines (54 read by the narrator, 47 not), 13
  chapters, 99 spoken pieces; 2 captions (the poster's not read, the map's read). Reed's own parser reads the EPUB:
  13 chapters, 15 pictures, no alt text, the map's caption kept as chapter text (`OcrTestBookTest`, skipped without
  testdata).
- `tools/experiment-3/narrate.py` (Kokoro, voice bm_george): clean 6.5 min, messy 6.7 min, 788 words each, every word
  matched to Kokoro's own timing. Messy: noise −60.1 dBFS RMS in the pauses (speech −25.5 dBFS), pace 0.85–1.15×,
  pauses ×0.6–1.8.
- **True word start = the voice onset.** Kokoro's plan starts a word a median 31 ms before it can be heard (measured at
  the 99 piece starts after pure silence, middle half 23–52 ms), so true start = Kokoro's start + 31 ms (both copies;
  Kokoro's own time is kept in words.tsv). This matches how every earlier answer key was measured (snapped to the voice
  onset).
- **Cross-check** (`crosscheck_times.py`, Experiment 2's CTC aligner on each piece): CTC − true median +27 ms, median
  |gap| 34 ms, 90% within 67–69 ms, both copies. The bar written above (≤ 30 ms) is **missed by 4 ms**; the CTC model
  works in 40 ms frames (±20 ms by itself) and runs a steady +27 ms late, so the synthesiser's clock (12.5 ms steps) stays
  the truth. The alignment proof's scores will include this CTC lag, as Reed's own word pass would.

## Task 3a: B and C on the Mac (26 Nov 2026; `tools/experiment-3/run_mac.py`, engines in `engines.py`)
CER % per picture (lower is better), all 15 pictures; the decision score uses the 14 text pictures.

| picture | B paddle (en rec, det 960 px) | B latin rec | B det 1280 px | C tess fast | C tess best |
|---|---|---|---|---|---|
| p01 typed letter | 0.0 | 0.0 | 0.0 | 0.0 | 0.0 |
| p02a Caveat ×2 | 0.0 | 0.0 | 0.0 | 11.0 | 13.4 |
| p02b Indie Flower ×2 | 0.0 | 0.0 | 0.0 | 8.2 | 3.3 |
| p02c Dancing Script ×2 | 0.0 | 0.0 | 0.0 | **100** (nothing found) | **100** |
| p03 clipping ×2 | 0.0 | 0.1 | 0.0 | 0.9 | 0.9 |
| p04 poster | 0.0 | 0.8 | 2.5 | 0.8 | 0.8 |
| p05 poem | 0.0 | 0.0 | 0.0 | 0.0 | 0.4 |
| p06 – p10 | 0.0 | 0.0 | 0.0 | 0.0–0.3 | 0.0 |
| p11 map (not read) | 45.9 | 45.9 | 45.9 | 78.7 | 78.7 |
| p12 no text: false text | none | none | 1 char | none | none |
| p13 ledger | 1.1 | 1.1 | 1.1 | 5.1 | 3.4 |
| **decision score** | **97.4** | 97.3 | 97.2 | 81.9 | 82.3 |
| load / median per picture (Mac) | 0.08 s / 0.09 s | | | – / 0.18 s | – / 0.24 s |

- **B is the best open-source engine by 15 points**, so A (ML Kit) and B go in the bench app (Terry's change 7);
  docTR isn't needed. B's reading order is `reading_order` (XY-cut written for this experiment: columns only at a clear
  gutter between prose-wide lines, else the widest horizontal gap, turned lines grouped by their centres); with it the
  clipping, letter, notes and sign come out in the key's order. Its first version cut across aligned newspaper columns
  (34.6% on the clipping) and turned notes; fixed before these numbers.
- The map's CER is mostly ORDER (labels scattered over a map have no reading order; B found 5 of 6 labels exactly). It
  counts the same for every engine; it's never read, so it only matters for the read / not-read decision.
- B's ledger rows come out as 3 boxes each (date, item, amount), so its "found" (IoU) is 17% there; the text is right.
- **Caveat:** the drawn pictures are clean; B made no mistakes on 12 of 14. The real books' pictures are the harder test.

## Task 5: the alignment proof (26 Nov 2026; `proof.py`, `decide.py`, `optalign.py`, `real_decide.py`)
Run on the Mac with Experiment 2's Python twin of Step 46's aligner (`tools/experiment-2/ctc.py`, from which
`CtcAligner` was moved: the same model, features and path), plus optional segments (`optalign.py`).

### The rule, and how it got there (honestly)
1. **v1 "path only":** the text required, each picture's OCR lines and caption optional; the best path decides. TEST 51
   clean: 103/103 lines right, 0 unread placed. **Real chapters: 7 unread lines placed** (Pride and Prejudice): the
   path puts optional lines on any speech that has no text (the LibriVox notice at a file's start, "Chap" on
   "Chapter"). A confidence bar can't fix it: correct TEST 51 lines go down to −5.7 (Reed's word-piece spelling,
   e.g. "kin"+"g", isn't the model's own), wrong real ones were −1.9 to −6.2. A "filler" (speech covered at a cost per
   frame) lost 1–16 read lines on TEST 51 at every cost tried (4, 2, 1, 0.5): dropped.
2. **v2 "listen, then match" over the gap:** lost on TEST 51 (85.4%, 7 unread placed: short ledger rows and the
   address found look-alikes among nearby heard words; the filler moved sentence starts by up to 11 s): dropped.
3. **v3 "path AND ears" (kept):** v1's path, then each line the path used must match what the model HEARS (greedy
   decoding) on exactly the frames it was placed on: similarity of the letters ≥ 0.75; lines with < 3 letters never
   count. **3.1:** the ears hear whole words (a word starting inside the line is decoded to its end), after "Chap 34"
   matched the first half of "Chapter" on a real chapter (now 0.73, just under the bar: close).
- The settings (0.75, 3 letters) were set before the messy copy ran; but the real chapters were looked at with v1
  and v3 before 3.1, so **they are no longer an untouched test set**: a fresh illustrated book should confirm the rule
  before Reed relies on it (proposed for the build step).

### TEST 51 results (rule v3.1)
| | B clean | B messy | C (tess best) clean | C messy | bar |
|---|---|---|---|---|---|
| lines decided right (101 lines + 2 captions) | **103/103 = 100%** | **100%** | 98/103 = 95.1% | 95.1% | ≥ 90% |
| unread lines placed | **0** | **0** | 0 | 0 | 0 |
| read lines missed | 0 | 0 | 5 (its OCR missed or garbled them) | 5 | – |
| picture word starts: median error | **32 ms** | **32 ms** | 32 ms | 32 ms | ≤ 100 ms |
| within 150 ms | **99.7%** (304 words) | **99.7%** | 100% (284) | 100% | ≥ 80% |
| sentence starts next to pictures (28): median / mean / worst error | 34 / 35 / 76 ms | 34 / 31 / 67 ms | same | same | no worse than without |
| the same 28, text only (Step 46 as today) | 36 / 111 / 2,146 ms | 34 / 939 / 23,116 ms | | | |

- The picture word starts include CTC's steady +27 ms lag (task 2's cross-check); without it they'd be ~10 ms.
- **The gain for sentence starts:** the median hardly moves (the aligner already finds most starts), but without the
  picture words, the speech of a read picture has nowhere to go, and a few sentence starts are pulled into it: on the
  messy copy one is 23 s off, the mean 0.94 s. With the read lines: none more than 76 ms off.
- Wrong OCR costs missed lines, never misplaced ones: C's garbled or missing lines are simply not read.

### Real chapters (Terry's change 3; judged by Whisper's transcripts)
OCR on every picture Reed's parser sees (B = PaddleOCR, C = Tesseract best; Dawnshard from its TEST copy, checksum
unchanged before and after):

| book | pictures | with text (B / C) | what's in them |
|---|---|---|---|
| Jekyll | 1 (cover) | 1 / 1 | the title |
| A Christmas Carol | 11 | 8 / 1 | covers and title page; hand-lettered titles under Leech's plates ("Marley's Ghost" read by B as "Marderys Shad.", "The Last of the Spirits" exactly) |
| The Call of the Wild | 1 (cover) | 1 / 0 | the title |
| Pride and Prejudice | 105 different pictures (+ decorated letters Reed already turns into text) | 82 / 67 | Hugh Thomson's drawings: a quotation per drawing, "[Copyright 1894 by George Allen.]", chapter headings drawn as pictures; Gutenberg's text already has most of them as sentences |
| Dawnshard | 8 different pictures, shown 26 times | 2 / 1 | the cover (title, author: not in a narrated chapter) and 2 stray marks (`"`, `b`) on the Larkin icon; **no text in any chapter picture** (the stray marks have < 3 letters, so never read) |

The decision, on every picture with text in a narrated window (the window: the measured sentences around it, cut
from the LibriVox MP3; all its sentences optional too):
| | B | C |
|---|---|---|
| OCR lines tried | 150 | 137 |
| placed | 4: "PRIDE AND PREJUDICE" (title page drawing, read at 1.6 s of file 1); "they entered the breakfast room" (chapter 20 caption) | 0 |
| placed where Whisper did NOT hear them (bar 0) | **0** | **0** |
| used by the path but turned down by the ears | 8 (LibriVox notices, "Chap 34", lines stretched over long text) | – |

What's NOT measured on real books: lines the narrator reads that weren't placed (no key; Whisper heard ~20 OCR lines'
words somewhere in their windows, almost all the same words as the book's own caption sentences, which get their times
as text).

## Task 3b: A and B on the emulator (26 Nov 2026; bench app `tools/experiment-3/ocrbench`, light emulator)
Flavors none / mlkit / paddle of one app (package `com.trnzdeus.reed.ocrbench.*`, never Reed's), release builds shrunk
as Reed ships, installed with `tools/device-test.sh -p tools/experiment-3/ocrbench …` (Reed's data checked unchanged
after every install). The Mac's memory pressure stayed normal (54–64% free): the speeds are indicative, as always.
3 rounds over the 15 pictures; speed = the median of the rounds, decoding the picture not counted.

| | A. ML Kit v2 bundled | B. PP-OCRv5 mobile (Kotlin port, onnxruntime 1.28.0) | bar |
|---|---|---|---|
| decision score, its own reading order | **89.7** | **97.3** (Mac 97.4) | the rule |
| … with B's reading order on A's lines (for fairness) | 96.7 | – | |
| handwriting CER: Caveat / Indie Flower / Dancing Script | 0.0 / 1.6 / 4.1 | 0.0 / 0.0 / 0.0 | |
| clipping / letter / ledger CER | 0.0 / 28.9 / 46.3 (order: its blocks) | 0.0 / 0.0 / 1.1 | |
| picture with no text | 7 false letters ("thhhhhh", the fence) | nothing | none |
| model load | 138 ms | 108 ms | ≤ 1 s |
| per picture: median / slowest | 19 / 44 ms | 122 / 631 ms (the clipping) | ≤ 1 s |
| peak memory of the bench process (PSS) | 130 MB | **235 MB** (404 MB before turning off onnxruntime's memory pool) | ≤ 400 MB |
| size added to Reed (arm64 release) | 13.8 MB (OCR library 11.1 MB + models + code) | 12.7 MB (two model files; onnxruntime is Reed's own) | ≤ ~20 MB |
| 16 KB pages | ok (libmlkit_google_ocr_pipeline.so, LOAD align 0x4000) | ok (Reed's onnxruntime) | ok |
| alignment proof on the device's own lines (messy copy) | 99/103, 0 unread placed | 103/103, 0 unread placed | ≥ 90%, 0 |
| network | **schedules uploads to `firebaselogging.googleapis.com/v0cc/log/batch`** (seen in logcat) | none | everything on the phone |

Fixes made in the bench before these numbers: ML Kit needs its classes kept from shrinking (it crashed on load); the
Kotlin port took box corners from pixel corners (boxes 3–5 px wider than OpenCV's; the clipping's columns merged) and
now uses edge-pixel centres like OpenCV.

## Results (26 Nov 2026)
**Winner by the rule: B, PaddleOCR PP-OCRv5 mobile (det + English rec) on Reed's onnxruntime.**
- Score: B 97.3 (device) / 97.4 (Mac) > A 89.7 (96.7 even with B's reading order) > C 82.3; B is the best outright, so
  the "within 2 points" preference isn't needed. Within 20 MB (12.7 MB) and 400 MB (235 MB). Open source (Apache 2.0),
  no new native library, nothing sent anywhere.
- Handwriting and the clipping (counted double): B 0.0% on all four; A 0–4.1%; C fails Dancing Script.
- The alignment: every bar met on TEST 51 (clean AND messy) and on the real chapters, with the "path and ears" rule
  (decide.py v3.1); sentence starts next to pictures go from up to 23 s off (Step 46 as today) to ≤ 76 ms.
- A (ML Kit) would also pass the size, speed, memory and 16 KB bars, but loses on accuracy (reading order, a false find)
  and phones home: not chosen.

**What it means for the build step** (proposed, not done):
- Port `decide.py` (path + ears) into :sync-engine next to `CtcAligner`, and B's pipeline (`ocrbench`'s Kotlin) into
  `:speech`, models loaded per batch, onnxruntime's pool off. Background, behind syncing, after the first chapter is
  usable; every picture (alt text and captions as extra candidates).
- Check the rule on a fresh illustrated public-domain book first (the real chapters were looked at while the rule was
  being made).
- The phone: the clipping takes 0.63 s here, so ~2.5 s on the Redmi (4×): fine for background work; memory to be
  measured in Reed's own process.

## Step 52 exam: a fresh illustrated book, the rule frozen (27 Nov 2026)
**The book:** Just So Stories (Gutenberg #32488, the illustrated 1912 edition) with Reynard T. Fox's solo LibriVox
reading. Nothing in Experiment 3 had seen it (docs/test-material.md "Book 6").

**What was frozen:** `decide.py` (path and ears v3.1), `optalign.py`, `engines.py`, `real_pictures.py` and `real_decide.py`, all unchanged since caa95ee (`git diff caa95ee` on them is empty).
- `tools/experiment-3/exam52.py` only points their own `main()` at the exam book and at a folder of its own.
- `PicturePlacesExport` gained an `EXP3_EXAM=1` switch for the book list.

**The answer key was built before the exam ran:** Whisper transcripts and `truth-files.tsv` (1,384 sentence starts).

**Run once, engine B:** `exam52.py pictures`, then `exam52.py decide --engine B` (19 s).

| | Result |
|---|---|
| Pictures with OCR text (≥ 3 letters) | 197 of 280 |
| Pictures inside narrated stretches tried | 19 (70 OCR lines) |
| Lines placed | 0 |
| **Unread lines placed (bar: 0)** | **0, passed** |
| Lines the path used but the ears rejected | 3 ("Piec", "Lanmr", "thr": OCR fragments of drawn lettering) |
| Pictures skipped | 191: the 190 page scans, which Reed's spine order puts after the licence where nothing is narrated, and the cover |

**What the 19 pictures hold:**
- the title page ("JVST SO STORIES / RVDYARD KIPLING", the edition's Roman V for U);
- the map ("all heere s slarke unknowne…");
- Kipling's lettering on his drawings (the Tabu marks, the "menu", "Binkie", "EAR");
- OCR mush from busy drawings ("THMRMFY", "HSSFFMYMHMR…").

The narrator reads none of these at the picture's place:
- He says "Just so stories by Rudyard Kipling" in his opening notice, *before* the title page's place, so not placing the title lines there is right.
- Whisper's best match for any tried line inside its window was 0.89, for "Piec", against "pieces" in the story's own text.

**What the exam did and didn't test:**
- **Precision (the safety bar): tested and passed.** 70 unread lines with real words and look-alike letters, and none was placed.
- **Recall: not tested.** No picture in this book has words that the narrator reads at the picture's place. So the exam can't show the rule finding read lines on a fresh book. TEST 51 (103/103) and Pride and Prejudice's 4 placed lines remain the only evidence of that. A future book with read picture text (a letter or a sign the narrator reads aloud) would close this gap.
- **No rule change was needed.** It placed nothing unread, so it stays v3.1.

**Found for Step 52:** scanned pages.
- This edition carries 190 scans of its own printed pages, and the narrator reads their text earlier in the story.
- Reed shows them at the book's end, after the licence, where nothing is narrated, so the rule never tried them.
- A book that put page scans *inside* the story would offer the same words twice: once as text, once as picture lines.
- Step 52's plan therefore skips picture lines that repeat the text right next to them (docs/plan-step-52-ocr.md, section 8).
