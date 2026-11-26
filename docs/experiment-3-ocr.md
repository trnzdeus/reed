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

## Results
(filled in after measuring)
