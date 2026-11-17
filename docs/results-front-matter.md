# Results: chapters in one audio file when front matter isn't read (Step 41i, 17 Nov 2026)

## The problem
- Pride and Prejudice joined into one MP3 found only **12 of 60** chapter breaks.
- The one-file finder (Step 39/39b) guessed each chapter's start from the file's start plus its share of the book's words.
- Its 4,893-word preface (the section "PRIDE. and PREJUDICE", whose heading is a picture with the alt text "PREFACE.")
  is never read by the narrator. It still counted, so every guess came out about 20 min late.

## The fix: match the pattern of chapter lengths to the long pauses
**`ChapterPattern`** (sync-engine, pure Kotlin) is new and runs before anything is decoded.

**The idea:**
- A narrator reads at a fairly steady pace, so the gaps between chapter breaks keep the proportions of the chapters' word
  counts (10 min, 4 min, 9 min, 6 min…).
- That sequence of gaps is looked for among the long pauses of the silence map (Step 39b), wherever it sits in the file.

**How it works:**
- Dynamic programming at chapter level, like the sentence aligner, places each break on a pause. A pause here is a quiet
  run of the map; the break goes 0.75 s before the voice comes back.
- The cost: (ln(audio length ÷ expected) ÷ 0.18)² per chapter, minus a bonus for a longer pause (chapter breaks are the
  long ones).
- **The pace comes from the audio:**
  - every pace from 0.25 to 0.60 s per word is tried (4% steps, then 1% round the best);
  - the one whose pattern fits best wins.
- **The reading may start anywhere in the first 10 min and end anywhere in the last 10 min.** Nothing assumes the audio
  starts where the text does.
- **Front and back matter is "optional": read or skipped, and the audio decides.**
  - A skipped section takes no time and costs a little. A read one must start and end on clear breaks (≥ 2 s).
  - Optional means:
    - **by name:** the contents entry, the section's name, or a heading or picture caption in its first 6 blocks says
      preface, introduction, foreword, dedication, acknowledg(e)ments, notes, appendix, afterword, glossary, about the
      author, illustrations, translator's/editor's note, bibliography or epigraph;
    - **by place:** before the first chapter-like section or after the last one, but only in a book with ≥ 3 chapter-like
      names (Jekyll's "STORY OF THE DOOR" alone doesn't count).
  - Title pages, contents, copyright and "Also by" stay left out, as before.
- **Breaks missing from the silence map:** up to 3 in a row can be bridged (each costs extra). Those breaks are placed by
  word share and are only rough guesses.

**Wiring (app):**
- `OneFilePlan` (pure, so the Mac tests run what the phone runs) makes the list of read-aloud sections, without the skipped
  ones.
- Its breaks on clear pauses become **first guesses** for `SingleFileChapters.Search` (σ = 5 s instead of the
  word-share guesses).
- Step 39b's confirmation still decodes a few seconds round each guess when a chapter is opened.
- Without a silence map (an M4A/M4B without markers), nothing changes.
- Chapter finder version 6 → 7.

## Made-up books (`ChapterPatternTest`, sync-engine)
Each has 20 chapters plus a 3,000-word preface and a 400-word afterword (both optional). The silence map holds chapter
breaks of 3–5 s among ordinary long pauses (1.2–1.9 s, about one a minute), and the narrator's pace varies ±12% from
chapter to chapter.

| case | result |
|---|---|
| preface (and afterword) **read** | both found as read, every chapter start within the 0.75 s lead-in |
| preface (and afterword) **skipped** | both found as not read, every chapter within the lead-in |
| a 5-minute spoken intro before the text | every chapter found |
| a fast narrator (0.26 s/word) and a slow one (0.56 s/word) | pace found from the audio; every chapter found |
| 3 chapter breaks missing from the silence map | bridged; the 3 are marked as rough guesses, all others exact |

Each takes 0.2–0.6 s on the Mac, including the test's own set-up.

## The five books joined into single files (`RealBookChaptersTest`, Mac)
Error = found start − the true join (or marker).

| book (silence map) | before | after | pattern |
|---|---|---|---|
| **Pride and Prejudice** | 12 of 60 found (check switched off) | **all 60 found: 59 within 1 s, 1 in a textless gap; median 737 ms**, worst 10.7 s | 320 ms/word, 18 ms; preface **skipped** |
| Dawnshard CBR | median 20 ms, 24 of 25 within 1 s | **unchanged** | 460 ms/word, 333 ms; Dedication, Acknowledgments, About the Author found **read** |
| Dawnshard VBR | median 19 ms, 24 of 25 | **unchanged** | as above |
| Jekyll & Hyde | median 5 ms, 9 of 9 | **unchanged** | no optional sections |
| A Christmas Carol | median 723 ms, 4 of 4 | **unchanged** (723 ms) | no optional sections |
| The Call of the Wild | median 1,509 ms, 3 of 6 within 1 s | median 1,513 ms, 3 of 6; no break lost | no optional sections |

The "windows only" checks (no silence map) are unchanged for all books.

**Notes:**
- **Dawnshard's test counts 25 breaks**: 26 chapters, so 25 joins between them. "26/26" in the pass mark means all of
  them, and nothing changed there. Its one miss (1.58 s) is the same as before (the Dedication's marker sits mid-silence,
  docs/results-single-mp3.md).
- **The Pride and Prejudice median is 0.74 s, not ~0.1 s:**
  - every one of its 59 breaks sits 0.71–0.75 s before the join;
  - that is the fixed 0.75 s lead-in from Step 39b (a found chapter starts 0.75 s before the voice comes back; it was
    measured on Dawnshard's publisher markers);
  - in LibriVox files the voice starts right at the join, so the lead-in alone is the whole error;
  - the right break was found every time, but the ~0.1 s mark as written is **not met**;
  - I didn't change the lead-in to meet the mark: it's 1 constant fitted to another book, and the sentence aligner places
    the first sentence on the voice anyway.
  - The worst break (10.7 s) is Chapter LXI's start, inside a 10 s gap with no book text (LibriVox's "End of chapter" +
    the next file's notice), which counts as found.
- **The Call of the Wild's median got 4 ms worse** (1,509 → 1,513 ms), below the 10 ms loudness frame. Strictly, that
  misses "no median worse".
  - Chapters II and III moved by 2 and 4 ms (frame alignment); Chapter IV is unchanged (−5,783 ms).
  - Chapter V moved from −286 to −730 ms: a different spot in the same pause, now 0.73 s before the voice like Chapters VI
    and VII. Still within 1 s.
  - No break was lost; 3 of 6 within 1 s, as before. Its large misses (II, III, IV) are as before Step 41i.
- **A Christmas Carol** decoded less audio than before (the pattern's guesses were close enough to confirm at once).
- **Pride and Prejudice without a silence map** (`prideAndPrejudiceWindowsOnly`) **stays switched off**:
  - with no map, there's no pattern of pauses to match without decoding the whole file, so the unread preface still
    shifts every guess;
  - this only affects an M4A/M4B without markers;
  - a possible follow-up: a silence map for M4A from the sizes of its audio packets, like the MP3 one.

**Speed of the pattern step:** 0–333 ms on the Mac (Dawnshard's dense map is the slowest); the emulator below.

## Emulator (tools/device-test.sh, cold-restarted first)
- **Setup:**
  - imported "Pride and Prejudice - TEST one-file 41i" (a copy of the EPUB with its own title) with the joined
    `pp-one-test.mp3` (310 MB, 10 h 46 min);
  - MP3 frame index: 6.3 s (once, on import).
- **The log:** "One file: chapter pattern fitted in **245 ms** at 320 ms per word; front/back matter PRIDE. and
  PREJUDICE; not read: PRIDE. and PREJUDICE; 60 firm guesses".
- **The Chapters panel:** 61 chapters "Chapter I"… with sensible lengths (e.g. XXX 6:20, XLIII 24:57); no preface.
- **Opened Chapter XXX first:**
  - ready to sync in **1,884 ms** (the first chapter in a new book; mark ≤ ~3 s);
  - both its breaks were found on the first candidate, 9 s of audio decoded.
  - Most of the time was the decoder's first start-up in the app. The guesses themselves were exact.
- **Play:**
  - it played from 16,765.5 s, highlighting "SIR WILLIAM stayed only a week at Hunsford…", the chapter's first sentence,
    which then moved on with the narrator;
  - the true join is 16,766.2 s, so Reed starts 0.72 s early: the lead-in.
- **Opened Chapter XLII next:** ready in **218 ms** (mark ≤ ~1.5 s).
- **Every break found on the emulator vs the joins:**

  | chapter starting | 2 | 30 | 31 | 32 | 41 | 42 | 43 |
  |---|---|---|---|---|---|---|---|
  | found − join (ms) | −712 | −718 | −716 | −711 | −712 | −723 | −719 |

- **Seen, not changed (as before this step):** after jumping to Chapter XLII, the mini player said "Ch 41". The top line
  on the page was the picture caption above the heading, which belongs to the end of Chapter XLI.
- **Clean-up:**
  - removed the test book through the Remove panel, which named it exactly ("Remove Pride and Prejudice - TEST one-file
    41i?");
  - deleted the pushed files.
- **Dawnshard: identical before and after**, checked on: reading place 10:305, speed 1.75×, highlight, correction, Timing,
  word index, sync map, clause and habits fingerprints, chapters.

## Also fixed
The chapter finder's log line showed the guess's spread as worked out *after* the break was found ("± 2041 s"). It now
shows the spread it had when it started listening (σ 5 s for a pattern guess). This changes the log only.

## Checks
- **Unit tests:** 357, 0 failures, including Experiment 1 and every floor. 3 skipped: the Pride and Prejudice
  windows-only target and two on-request Mac tools.
- The other Pride and Prejudice one-file check (with the silence map) is back on and passes.
- **Emulator tests** (tools/device-test.sh): data 82 of 82 and app 67 of 68 on the first run. The miss was
  `BookGesturesTest.scrollingUpALittleShowsTheBar` (a Book-screen scroll gesture; this step doesn't touch that code). Run
  again on its own, all 7 gesture tests passed, so it's a timing miss on the busy emulator. Watch it in later runs.
- **Dawnshard** was checked identical again after the emulator tests' installs.
