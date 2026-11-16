# Results: sync by the book's real chapters (Step 41e, 16 Nov 2026)

Cause 1 of docs/diagnosis-fourth-book.md: A Christmas Carol's EPUB puts staves 1–4 in one file. Reed synced whole EPUB
files, so every stave's audio got four staves of text (0%). No pause-rule change in this step (that's 41f).

**Result:**
- Chapters are now table-of-contents **sections**: part of a file, a whole file, or several files.
- **A Christmas Carol:** the chapter checks pass (they were `@Ignore`d) and sentence starts went from 0.0% to **48.0%**
  (exactly the Step 41d "right text" what-if; the rest is the pause rule, Step 41f).
- **The Call of the Wild:** unchanged (91.9%).
- **Dawnshard:** unchanged; its saved data and sync are identical, and nothing was re-synced.
- **Sentence IDs did not change**, so no saved place needed migrating.

## 0. The fifth sealed book (first, before any code)
**Pride and Prejudice:** Gutenberg #1342, with 61 chapters in 7 XHTML files and contents links pointing at anchors
inside the files, plus Karen Savage's solo LibriVox reading (61 files).

The only checks made, on the first 20 s of one file:
- room noise at −60 dB (not muted);
- a 211 Hz voice, unlike the other four narrators.

Sources and fingerprints are in docs/test-material.md (`testdata/pride-and-prejudice.md5`). The files were checked
unchanged at the end of the step. It has not been imported, transcribed, measured further or listened to.

## 1. What changed
**Sections from the table of contents** (`BookSections.of`, app):
1. **With a table of contents:** each entry starts a section where its link points (the `#anchor` inside the file, or the
   file's start) and runs to where the next one starts.
   - A nested entry whose name doesn't look like a chapter (Carol's "MARLEY'S GHOST.", a picture caption) stays part of
     its chapter.
   - Nested chapters ("Chapter 1" under "Part One") still count as chapters.
2. **Without a table of contents:** a file with two or more chapter-like headings ("Chapter …", "Stave …", a number, a
   roman numeral…) at the same level is split at them. Every other file is a section of its own.
3. Named pages left out of the contents (Dawnshard's Dedication) stay sections of their own, as before.
4. No section runs past Gutenberg's "*** END OF …" line. Before, Stave Five's text ran 10 sentences into the closing
   notice.

**The EPUB reader** keeps each link's `#anchor` and records which sentence every element id points at. Sentence
numbering is untouched.

**Sentence IDs are unchanged** (file index + sentence number). A chapter is a range of them, `[start, end)`. So
bookmarks, highlights, notes, the reading place, "Narrator is here" corrections, clause times and the word index all
stay exactly as they were.

**Everything that asked "which page?" now asks "which sentence?":**
- the sync's text (`ChapterSyncer.chapterSentences` gives a chapter only its own sentences; the log says
  "text 1:56–1:459");
- the sync map's load and save (by sentence range, so two chapters in one file never wipe each other's rows);
- "Narrator is here";
- the shared bookmark ↔ audio;
- the word card's Narrator chip;
- "No audio for this part" (the first sentence on screen);
- the chapter you're reading;
- the Chapters panel (opens each chapter at its own first sentence);
- the top bar's chapter label;
- chapter-level following (to where the chapter starts);
- all three audio adapters (M4B markers, one file per chapter, one file without markers).

**The one-file finder:** a short section (under 100 words) that shares its file with other sections is front matter
(Gutenberg's title page split into "IN PROSE", "A Ghost Story of Christmas"…, a note, a list of pictures), not a chapter
break you could hear. A short section with a file of its own (Dawnshard's Dedication) still counts, as before.

**Database v22** (additive only):
- `audio_chapters` + `start_sentence`, `end_sentence`;
- `synced_chapters` + the text range it was synced with and its word count.

The chapter finder version went 4 → 5, so books are matched once more. A sync saved before v22 still counts for a
chapter of whole files, so Dawnshard wasn't re-synced. The engine stays v9.

## 2. "Sync unsure" (don't pretend)
- **The rule** (`SectionCheck`, by principle, not tuned): words per minute of audio outside **75–320**. Audiobooks are
  read at about 130–180 and hardly ever outside 100–230. It's only judged for chapters of ≥ 2 min and ≥ 200 words.
- **When unsure:**
  - the chapter is still synced (for the log), but the page follows at chapter level with no sentence highlight;
  - the pill says "Ch 2 · SYNC UNSURE" in the same place and style as "PREPARING SYNC";
  - the log says why.
- **docs/design.md:** a "Sync unsure" section.
- **Every real chapter this step synced is well inside the range:**

  | book | words per minute | unsure? |
  |---|---|---|
  | A Christmas Carol | 174–183 | none |
  | The Call of the Wild | 145–150 | none |
  | Carol in Step 41d (four staves per file) | 708 | would have been |

- **A deliberate mismatch on the emulator:** Carol's EPUB with stave 1's audio and stave 5's audio retagged "Stave 02".
  - The matcher paired the 12.9 min file with STAVE TWO.
  - The log said "sync unsure: 6,160 words in 12.9 min = 477 wpm (narrators: 75–320); following at chapter level".
  - The pill read "Ch 2 · SYNC UNSURE".
  - The page sat at the start of Stave Two with no highlight.

## 3. A Christmas Carol and The Call of the Wild, re-run
**Chapter finding (Mac, `RealBookChaptersTest`; the three Carol checks no longer `@Ignore`d):**

| check | before (41d) | now |
|---|---|---|
| five files ↔ five staves | "There are several editions…", STAVE TWO.–FOUR., "The Last of the Spirits" | **STAVE ONE. … STAVE FIVE.** |
| one joined file, windows only | 1 of 4 breaks looked for | **4 of 4**, median 0.6 s, worst 0.7 s from the joins |
| one joined file, silence map | 1 of 4 | **4 of 4**, median 0.7 s, worst 0.7 s |

Dawnshard, Jekyll and The Call of the Wild: every chapter check passes, unchanged.

**On the emulator:** imported "A Christmas Carol - TEST multi-file 41e" (5 MP3s) and "The Call of the Wild - TEST
multi-file 41e" (7 MP3s), Automatic. Each stave reads its own text:

| stave | text | words | audio | wpm |
|---|---|---|---|---|
| 1 | 1:56–1:459 | 6,418 | 36.9 min | 174 |
| 2 | 1:459–1:838 | 6,160 | 33.7 min | 183 |
| 3 | 1:838–1:1227 | 8,208 | 46.0 min | 179 |
| 4 | 1:1227–2:24 (across two files) | 5,360 | 29.4 min | 183 |
| 5 | 2:24–3:0 | 2,298 | 12.9 min | 178 |

The Call of the Wild's 7 chapters are whole files, as before. Their exported text is byte-for-byte the Step 41b one.

**Sentence starts (Mac, engine v9 as the app runs it, scored once against the existing answer keys):**

| | before (41d) | now | per chapter | median gap | words following / shape |
|---|---|---|---|---|---|
| A Christmas Carol | 0.0% (0/1,661) | **48.0%** (803/1,672) | 18/381, 160/358, 276/369, 232/366, 117/198 | 666 ms | 768 / 117 ms |
| The Call of the Wild | 91.9% | **91.9%** (1,409/1,534) | unchanged | 27 ms | 263 / 126 ms |
| Dawnshard held-out, Jekyll | 95.6%, 94.5% | unchanged | | | |

- Carol's 48.0% is exactly the Step 41d what-if with the right text per stave.
- The remaining misses are the pause rule (Step 41c's 6 dB noise margin chops this narrator's pauses; without it the
  what-if gave 96.3%). That's Step 41f.
- Its first stave (18/381) also has the preface read before "STAVE ONE." (now a front-matter section, not narrated)
  inside the 60 s start window.

**On screen (Carol):**
- The Chapters panel shows STAVE ONE … STAVE FIVE.
- Tapping Stave Three opens at "STAVE THREE." with "Ch 3 · 45:57 left", and the top bar says "STAVE THREE.". This label
  was fixed in this step; it first still said "THE LAST OF THE SPIRITS.", the last entry in that file.
- Playing, the highlight follows Stave Three's own text, with no SYNC UNSURE. At 33 s it was two sentences ahead of the
  narrator (on 1:844 while 1:842 was being read): the 41f pause problem, not a chapter problem.

**Speed:** 49–55× real time per chapter at background priority (the rule asks ≥ 12×).

## 4. Checks
- **New tests:**
  - **:epub:** anchors kept from the contents; every id → its sentence (a block, a picture before a heading, inside a
    paragraph, at the end).
  - **App, `TocSectionsTest`:**
    - three chapters in one file (with a nested subtitle and caption);
    - a chapter running across two files plus an unlisted continuation file;
    - no contents, so split at "Chapter" headings (and no split with only one);
    - whole files;
    - the real books: Dawnshard's sections identical to the old ones; Jekyll's and The Call of the Wild's story
      chapters identical.
  - **App, `ChapterSyncTest`:** the same cases as before, now by sentence, plus Carol's five staves (sentences inside a
    shared file lead to their own chapter).
  - **`ChapterTextTest`:**
    - a sync saved before v22 still fits a whole-file chapter, not a part of a file;
    - a saved range fits only that range.
  - **`SectionCheckTest`** (the 75–320 rule and the minimum sizes); **`PlayerPillTest`** (the "SYNC UNSURE" label).
  - **Data:**
    - `MigrationTest.version21To22…`: every saved place kept; old syncs have no range or word count;
    - `SyncStoreTest`: two chapters in one file keep each other's sync.
- **All unit tests:** 268 (2 skipped: Mac tools that run only on request), including Experiment 1 and every floor.
- **Emulator tests:** app 67, data 82, all pass.

## 5. Dawnshard (emulator, tools/device-test.sh)
- **Before:** reading place 10:305, speed 1.75×, 1 highlight, no bookmarks or notes, 1 correction, Timing bluetooth = 0
  and speaker = 0, word index 56,182, 5,706 sentence starts, 47 clause starts, 21 narrator habits, 24 chapters at
  engine 9.
- **After installing** (database 21 → 22) and after all the testing: **identical** in every one of these, plus the sync
  map, clause and habits fingerprints and the synced chapters. Only the database version changed.
- **Its chapters:** found again with the new rules, they came out the same (all whole files; `start_sentence` 0,
  `end_sentence` none). The background queue said "nothing left": no re-sync.
- **One slip on my side:** during the imports, a batch of taps meant for the file picker landed on Dawnshard's open book
  and player sheet instead. I checked at once: its data was identical and nothing had played. From then on I did the
  imports one screenshot at a time.
- **Clean-up:** the three test books were removed through the Remove panel, which named each exactly:
  - "A Christmas Carol - TEST mismatch 41e";
  - "The Call of the Wild - TEST multi-file 41e";
  - "A Christmas Carol - TEST multi-file 41e".

  The pushed files were deleted.
