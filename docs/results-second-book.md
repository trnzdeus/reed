# Results: a second test book, Jekyll & Hyde (Step 39c, 15 Nov 2026)

Why: everything so far was tuned and measured on Dawnshard alone. The book, where it came from and how the copies are
made: docs/test-material.md. Emulator only, through tools/device-test.sh; the real Dawnshard's data was recorded
before and is identical after.

## Summary
| | Dawnshard | Jekyll & Hyde |
|---|---|---|
| Recording | studio M4B, two narrators (Kate Reading, Michael Kramer) | LibriVox home recording, one reader, 22 kHz mono MPEG-2 MP3 |
| Chapters from ten files | (one file with markers) | 10 of 10 matched; Gutenberg pages skipped |
| One file without markers: breaks found | 25 of 25 | 9 of 9 (+ no false credits) |
| … accuracy on the emulator (median) | 16–22 ms | 13 ms (worst 285 ms, inside the same silence) |
| … first chapter of a new book | 0.35–0.37 s | 0.35 s |
| Sentence sync, ear check sample (% within 0.5 s, median gap) | 95%, 12 ms (562 of 594) | 100%, 59 ms (24 of 24 recognised; 6 not recognised) |
| Sentence sync, all measured sentences | 93.4% (486) | **64.1% (661)**, median gap 71 ms |

The headline: the chapter finders now work on both books, but **sentence sync is much weaker on this narrator**.
The small ear check sample hid it (sentences that are badly off aren't "recognised", so they don't count as misses);
measuring every sentence showed it. See "Sentence sync" below.

## Test 1: several files (one MP3 per chapter)
- **Chapters:** all ten files matched to the ten chapters by the existing matcher (titles + lengths).
- **Text without audio:** the Gutenberg title page + contents and the licence are "not narrated". The licence used to
  count 2,915 words; Gutenberg's own `*** START OF …` / `*** END OF …` lines now bound what's counted (general to every
  Gutenberg book), so it counts 0.
- **Audio without text:** every LibriVox file starts with a ~25 s notice ("Chapter 2 of … This is a LibriVox
  recording …"). Found: only the book's first chapter was allowed an intro (60 s start window); every other chapter had
  3 s (right for Dawnshard's markers), so chapters 2–10 put their first 3 sentences inside the notice. Fixed: a chapter
  that starts its own audio file may begin with an intro (60 s window). Chapters inside one file keep 3 s.
- **Title tags:** LibriVox writes `Dr. Lanyon\'s Narrative`; the backslash is now dropped.
- **Sync speed (emulator):** 55–57× real time per chapter (92× for the first while the Mac was idle; 9–13× during a
  run when the Mac was swapping 8 GB, which is the Mac, not the app). Above the 12× the speed rule asks.

## Test 2: one CBR file without markers (Step 39b's finder)
**Measurements (Mac, the app's own code on loudness from ffmpeg):**
| | windows only (Step 39) | silence map (Step 39b, before 39c) | silence map (39c) |
|---|---|---|---|
| Read-aloud sections | 12 (title page + licence counted) | 12 | 10 |
| Breaks right | 0 of 9 (every one shifted by a chapter) | 0 of 9 | 9 of 9 |
| Audio decoded, whole book | 90 min | 90 min | **1 min** |
| Chapter opened first | 570 s | 570 s | 22 s |

**Accuracy:** median 5 ms, worst 19 ms on the Mac; median 13 ms, worst 285 ms on the emulator. Measured against where
Reed starts a chapter: 0.75 s before the voice comes back after the join (each join sits in a 6–8 s silence: the end of
one file, then 1.2–1.7 s of the next file's lead-in). Every found start is inside the join's own silence.

**Speed (emulator):** index with silence map 372–403 ms for 81 MB; the first chapter of a newly imported book 353 ms
(4.6 s before the edge fix below); every other chapter 0.28–0.54 s.

**What had to change (all general, none tuned to this book):**
1. *Read-aloud sections:* the Gutenberg word rule above (title page then counts 57 words and is skipped as "a short
   page named like the book"; the licence counts 0).
2. *The global-gain rule didn't work here.* Measured: speech has gain ~160, room-tone pauses ~120 (so "33 below the
   median" works), but the joins are **digital silence**, which LAME stores with **no sound data at all and the top
   gain (210)**. Gain alone covered 3 of 9 joins. New rule, on both books: a frame with no sound data
   (`part2_3_length` = 0) counts as silent; otherwise gain ≥ 33 below the file's median. Dawnshard unchanged (its CBR
   copy has almost no such frames: 3 runs); Jekyll 28 → 121 quiet runs, all 9 joins covered.
3. *MPEG-2 frames:* the index read the gain only from MPEG-1 frames; 22,050 Hz files are MPEG-2 (one granule, a
   shorter side-info start). Now both (index version 4).
4. *The book's edges:* LibriVox's intro runs straight into chapter 1, so there's no clear break at the start. The finder
   used to take a merely long pause anywhere, here a 1.4 s sentence pause 2:56 into the story, cutting the start off as
   "credits". Now at the edges a weak pause is never taken: no clear break means no credits (chapter 1 starts at 0:00;
   the last runs to the end). With a silence map showing no candidate, that's decided without decoding (4.6 s → 0 s).
5. *Empty credits:* not listed in the Chapters panel and not counted in numbering ("Chapter 1 of 10", not "2 of 12").
6. *Tool:* `tools/mp3-loudness.py` cut 220-sample blocks at 22,050 Hz (10 ms = 220.5 samples), drifting 23 s over the
   book; such rates are now doubled first.

## Sentence sync (the ear check and beyond)
| sample | Jekyll | Dawnshard |
|---|---|---|
| 30 spread evenly (`OFFSET=0.5 run.sh 3`) | 24 recognised, 24 correct (100%), median gap 59 ms (signed +59) | (30 per chapter) 562 of 594 correct (95%), median 12 ms (signed −1) |
| 30 at chapter starts (heading, first sentence, one mid), before the intro fix | 11 recognised, 9 correct | |
| same, after the intro fix | 21 recognised, 11 correct; misses 1–3 s at the first two sentences | |
| every sentence measurable from the transcripts (661 of 1,123) | 64.1% within 0.5 s, median gap 71 ms | 93.4% of 486 (ear check truth) |

Per chapter (Jekyll, within 0.5 s): 59/66, 61/85, 19/24, 30/35, 38/52, 21/40, 15/17, 98/122, 49/64, **34/156**.

**Update (Step 40b, docs/diagnosis-second-book.md):** the explanation below was a guess and is wrong. She pauses
*longer* than Dawnshard's narrators before sentences; the real cause is long pauses at semicolons and colons (median
455 ms), which Dawnshard's text doesn't have.

**Why (first guess):** this reader often runs one sentence into the next ("…daily growing more unwelcome. It was on this side…")
and pauses at commas instead. The aligner, tuned on Dawnshard (engine v4: a too-short pause counts heavily against a
sentence end), then picks comma pauses, falls behind by 20–50 s in long stretches, and catches up later. The text and
the reading match (checked word by word), so it's not an edition difference. The old v3 settings are worse still
(34%), so v4 helped here too; it's just not enough for this narrator. **Not tuned in this step** (it would be tuning on
one book again); `RealBookAlignmentTest` now guards both books, so the next aligner step can be judged fairly. Likely
fix: narrator learning (CLAUDE.md Step 5 item 4), and chapter-start handling for readers who go straight from the
heading into the text (0.15 s pause where the aligner expects a paragraph pause).

## The regression check (Mac, skipped on CI)
- `RealBookAlignmentTest` (sync-engine): aligns every exported chapter of both books with today's settings and scores
  them against `truth.tsv`. Floors: Dawnshard 91.4%, Jekyll 62.1% (today minus 2 points). Raise a floor when a change
  makes that book clearly better.
- `RealBookChaptersTest` (app, was SingleMp3DawnshardTest): the one-file finder on Dawnshard VBR, Dawnshard CBR and Jekyll
  CBR, with and without the silence map; the ten Jekyll files against the ten chapters.
- `Mp3IndexTest`: silence-map coverage for all three files.

## Clean-up
Both test books removed through the app (the panels read "Remove The Strange Case of Dr. Jekyll and Mr. Hyde - TEST
one-file 39c?" and "… - TEST multi-file 39c?"), the pushed files deleted, the real Dawnshard's data identical to before.
