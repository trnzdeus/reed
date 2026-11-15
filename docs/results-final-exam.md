# The final exam: engine v8 on the sealed third book (Step 41b, 15 Nov 2026)

**Verdict: below the bar. 68.6% of sentence starts within 0.5 s (bar: PASS ≥ 90%, acceptable ≥ 85%). All 7
chapters found. The engine is still overfitted to gated studio-quiet recordings, so per the rule a diagnosis follows
(docs/diagnosis-third-book.md) and nothing was changed.**

The book: The Call of the Wild (Jack London), Project Gutenberg #215 + Tom Crawford's solo LibriVox reading (7 MP3s, one
per chapter, 3 h 34 min). It was sealed in Step 40b and never measured, imported or tuned on before this step. No engine
or app code was changed in this step.

## 1. The answer key, built first
- **Built before any engine run, without the chapter finder:**
  - Whisper DTW transcripts of the 7 files (the same setup as Jekyll);
  - every sentence of the EPUB from the app's own parser (`AlignerTextTool#allSentences`);
  - `tools/earcheck/transcript_truth.py --book` lines each file's transcript up against the whole book. Every sentence
    whose first word sits in a run of 3+ exact matches gets Whisper − 110 ms, snapped to the voice onset at 1 ms, no
    calibration (the same method as Jekyll's and Dawnshard's keys).
- **Result:** 1,538 of the EPUB's 1,839 sentences measured (the rest: Gutenberg's front and back matter, not read
  aloud). Fingerprints when fixed: `truth-files.tsv` md5 `46a14468…`, `words-files.tsv` md5 `be5673d3…`.
- **Mapping:** after the app's export, mapped to whole-book time with each file's start. 1,534 of the 1,686 sentences
  the app aligns are measured (91%). 20 rows matched outside their chapter were left out (chapter titles also read in
  the next file's notice).
- **The key is trustworthy:**
  - the app's own saved sync scores 69.0% against it, the same as the Mac run (68.6%);
  - on correct sentences Reed is +22 ms from it (Jekyll +26 ms), so there's no offset;
  - a spot check on the emulator: "While Perrault packed the camp outfit…" is truly at 49.2 s into chapter 4, and
    Reed has it at 49.5 s.

## 2. Multi-file book (as imported in the app)
- **Chapter finding:** all 7 files matched to the 7 chapters by title and length. Gutenberg's title page, contents and
  licence are "not narrated".
- **LibriVox notices:** skipped in every chapter. The first text sentence after each notice is placed within 0.2 s
  (e.g. chapter 2: 16.2 s vs true 16.1 s).
- **Speed:** 50–55× real time per chapter on the emulator, with narrator learning (the rule asks ≥ 12×).

**Sentence starts and word timing (engine v8, as the app runs it):**
| | sentence starts within 0.5 s | median gap | words: following / shape |
|---|---|---|---|
| Dawnshard held-out (tuned on its sibling set) | 95.6% | 12 ms | 244 / 101 ms |
| Jekyll & Hyde (checked on, never tuned) | 93.4% | 29 ms | 368 / 171 ms |
| **The Call of the Wild (never seen)** | **68.6%** (1,052 / 1,534) | 82 ms | **594 / 132 ms** |

The shape of the sweep inside a sentence is fine (132 ms, between the other two). The large "following" error comes from
wrong sentence starts.

**Per chapter:** 79%, 80%, 67%, 53%, 83%, 71%, 47%. Chapters 4 and 7 contain long losses of place: 46 and 69 measured
sentences in a row, up to 41 s off.

**What narrator learning learned about this voice:**
- sentence-end pauses 450–520 ms (shorter than any narrator so far);
- paragraph pauses 750–1,090 ms;
- clause pauses 320–450 ms;
- comma pauses **390–525 ms** (about as long as his sentence pauses);
- pace 21.3–21.8 frames per unit.

Part of that is real: he pauses generously at commas. Part is an artefact: see the diagnosis.

## 3. One CBR file without markers
The 7 files joined into one 64 kbit/s CBR MP3 with no tags or chapters, run through the app's chapter-finding code on the
Mac:
- **Every break found** (6 of 6), each inside the stretch with no book text, between the last book word of one chapter
  and the first book sentence of the next.
- **Median 1.5 s from the join, worst 5.8 s.** Each LibriVox file ends with a spoken outro ("End of chapter 3 …") and
  the next starts with a notice, so the text-less stretch around a join is 20–40 s. Reed often puts the break before
  the outro; for sync that's as right, because no book text moves to the wrong chapter.
- **The CBR quiet-frame rule** (chosen on Dawnshard in Step 39b), its third check: it marked only 9 quiet stretches,
  because this recording's joins are short and not digitally silent. Two breaks came straight from the map, the rest
  from decoding windows: 19 min of the 214 decoded (29 min without the map). It works, but helps less here.

## 4. End to end on the emulator (tools/device-test.sh)
- **Before:** Dawnshard's data recorded.
- **Import:** pushed the EPUB copy "The Call of the Wild - TEST multi-file 41b" and the 7 MP3s, imported, switched the
  book to Automatic. All 7 chapters were prepared in the background (engine v8, 50–55×).
- **Checked:**
  - the Chapters panel listed the 7 chapters, all ready;
  - chapter 4 played with the highlight on the right sentence (see the spot check above).
- **Removed** only the test book (the panel read "Remove The Call of the Wild - TEST multi-file 41b?") and deleted the
  pushed files.
- **After:** Dawnshard's snapshot is **identical** to before.

## 5. Regression checks
- **Added:** `RealBookChaptersTest` now covers the third book's chapter finding: the one-file finder (windows only, and
  with the silence map), "every break inside the text-less stretch, median ≤ 2 s from the join", and "seven files ↔
  seven chapters".
- **Not added:** a sentence-start floor for this book. The rule for a result below 85% is diagnose and stop. A floor at
  today's 68.6% − 2 would lock in an overfitted result; it belongs to the step that fixes it.
