# The second final exam: engine v9 on the sealed fourth book (Step 41d, 15 Nov 2026)

**Verdict: FAIL. 0.0% of sentence starts within 0.5 s (bar: PASS ≥ 90%, acceptable ≥ 85%), and the chapters were not
found correctly. Per the rule, a diagnosis follows (docs/diagnosis-fourth-book.md) and nothing was changed.**

The book: A Christmas Carol (Charles Dickens), Project Gutenberg #46 + Jeff Robinson's solo LibriVox reading (5 MP3s,
one per stave, 2 h 39 min). It was sealed in Step 41c, before engine v9 was written. No engine or app code was changed
in this step.

## 0. Untouched since sealing
The six files' md5 fingerprints match the ones recorded in Step 41c (`e6e4d753… c119ca04… ad5ed8f9… 45f3bde9… 4e299571…
d3bdf8b4…`).

## 1. The answer key, built first
- **Before any engine run:**
  - Whisper DTW transcripts of the 5 files (the same command as the other books, names in the prompt);
  - every EPUB sentence from the app's parser (`AlignerTextTool#allSentences`);
  - `tools/earcheck/transcript_truth.py --book`: a run of 3+ exact matches, Whisper − 110 ms, snapped to the voice onset,
    no calibration.
- **Result:** 1,679 of the EPUB's 1,958 sentences measured (the rest are Gutenberg pages, not read aloud). Fixed with
  fingerprints `truth-files.tsv` md5 `bbe8d460…`, `words-files.tsv` md5 `3780d360…`.
- **Mapping:** to whole-book time with each file's start from the app's export. A sentence counts only in the audio
  chapter whose text contains it: 1,661 measured starts. 26 were left out; they were heard in stave 4's file, but their
  text was given to chapter 5 (see 2).

## 2. Multi-file book (as imported in the app)
**Chapter finding: failed.** This EPUB puts staves 1–4 in **one** XHTML file (with Gutenberg's front pages) and the last
24 sentences of stave 4 plus stave 5 in a second one.
- **The Chapters panel**, which works from the table of contents, shows five rows with the right lengths:
  - "There are several editions of this…" (Gutenberg's front page, not "Stave One");
  - "STAVE TWO.", "STAVE THREE.", "STAVE FOUR.";
  - "The Last of the Spirits" (a picture caption that opens the second file, inside stave 4).
- **But syncing works on whole EPUB files.** The log for audio chapters 1–4 reads "pages 1..1, **1592 sentences**": each
  stave's 30–45 min file was aligned against the whole of staves 1–4. Chapter 5 got the second file, which begins with
  24 sentences that are in stave 4's audio.
- **The saved sync keeps one start per sentence,** so the last chapter prepared (stave 4) overwrote staves 1–3's
  placements.
- **On screen:**
  - tapping "STAVE THREE." in the Chapters panel opened Gutenberg's front page with "Ch 4" in the player;
  - playing put the highlight on "Release date: August 11, 2004" while stave 4's LibriVox notice played.
- **LibriVox notices:** can't be judged, because the text given to each file was wrong.

**Sentence starts and word timing (engine v9, as the app runs it, on the Mac):**
| | sentence starts within 0.5 s | median gap | words: following / shape |
|---|---|---|---|
| Dawnshard held-out | 95.6% | 12 ms | 245 / 101 ms |
| Jekyll & Hyde | 94.5% | 29 ms | 365 / 171 ms |
| The Call of the Wild | 91.9% | 27 ms | 263 / 126 ms |
| **A Christmas Carol (never seen)** | **0.0%** (0 / 1,661) | 457 s | 489,636 / 107 ms |

- **Per chapter:** 0/387, 0/360, 0/371, 0/345, 0/198.
- **The app's own saved sync agrees:** stave 4 0/345 (median 738 s off), stave 5 0/198 (median 63 s off, all late,
  pushed by the 24 sentences from stave 4). Staves 1–3 have no saved starts of their own left to check (overwritten).
- **The sweep's shape inside a sentence** (107 ms) is fine. The "following" error comes from the wrong text per chapter.

**The recording, as v9 measured it:**
- noise floor −59 to −58 dB (room noise, not muted);
- quiet below −53 to −51 dB;
- shortest pause **60–70 ms**;
- 52 pauses per minute.

**Narrator learning learned nothing:** "too few confident sentences" in every chapter, as expected when the text doesn't
fit the audio.

**Speed:** 53–55× real time per chapter on the emulator, at background priority (the rule asks ≥ 12×).

## 3. One CBR file without markers
The 5 files joined into one 64 kbit/s CBR MP3, with no tags or chapters (`carol-one-test.mp3`, joins in
`carol-joins.json`), run through the app's chapter-finding code on the Mac:
- **Only 1 of 4 breaks looked for.** The finder sees two narrated EPUB files, so it expects one inner break. It found that
  one at 8,757.8 s; the true join is at 8,758.5 s (0.7 s; with and without the silence map).
- **The other three joins** (between staves 1–2, 2–3 and 3–4) can't be found, because the text isn't split there.

## 4. End to end on the emulator (tools/device-test.sh)
- **Before:** Dawnshard's data recorded.
- **Import:** pushed "A Christmas Carol - TEST multi-file 41d" and the 5 MP3s, imported, switched the book to Automatic;
  all 5 chapters prepared.
- **Checked:**
  - the Chapters panel lists 5 chapters, all ready;
  - stave 3 opened the wrong text and stave 4's audio (see 2).
- **Removed** only the test book (the panel read "Remove A Christmas Carol - TEST multi-file 41d?") and deleted the
  pushed files.
- **After:** Dawnshard's snapshot is **identical** to before.

## 5. Regression checks
- **No sentence-start floor:** the book failed.
- **Chapter-finding checks added to `RealBookChaptersTest`, but marked `@Ignore`:**
  - `carolWindowsOnly` and `carolSilenceMap`: the one-file finder; every break inside the text-less stretch, median ≤ 2 s
    (the third book's rule);
  - `carolFiveFilesMatchTheFiveStaves`: each file matched to its own stave.
- They fail today, so they wait as the targets for the fix rather than locking in today's behaviour. Remove the
  `@Ignore` when the fix lands.
