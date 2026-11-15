# Results: a fair answer key, clause pieces and file-start titles (Step 40c, 15 Nov 2026)

Fixes D, A and C from docs/diagnosis-second-book.md. B (narrator learning) is Step 41. The sealed third book wasn't
touched.

**Pass/fail, written down before any result was looked at:**
- Dawnshard held-out ≥ 93.2%;
- each fix kept only if it raises Jekyll (target ≈ 85%);
- sweep word-start error on both books not worse by more than 5 ms (following and shape);
- Experiment 1 and every floor pass;
- preparing ≥ 12× real time on the emulator.

**All met. Kept as engine v7.**

## D: Jekyll's answer key re-measured, for every sentence
- **Method:** the ear check's own (`tools/earcheck/transcript_truth.py`):
  1. Find each sentence's first word in the Whisper DTW transcript of its file, inside a run of 3+ exactly matching
     words.
  2. Take its time minus Whisper's 110 ms delay.
  3. Snap it to the nearest quiet→voice point within 0.6 s, judged on 6 s around it, at 1 ms.
  4. No extra calibration. The Step 39c key had +91 ms and covered 661 sentences; it's kept as `truth-39c.tsv`.
- **A bug found on the way, in the measuring tools, not the engine:** when Whisper writes an opening quote mark as its
  own piece, the word after it was glued onto the word before ("affection" + "I" → "affectioni"). Almost every line of
  dialogue failed to match because of it. Fixed in `wordtimes.py` and `earcheck.py`. `words.tsv` was re-made (23,709
  word starts; the old one is kept as `words-40.tsv`). Dawnshard's word files from Step 40 were made with the bug: they
  simply have fewer dialogue words, and what's there is right.
- **Coverage:** **1,074 of 1,123 sentences** (96%), against 661 before. 49 couldn't be found clearly in the transcript.
- **Checks:**
  - On the 654 sentences both keys share, the new key sits 88 ms earlier (the old calibration). 492 agree within 0.1 s.
  - On correct sentences, Reed minus the truth is now +26 ms (it was −64 ms; Dawnshard is about +2 ms).
  - Of the 38 "truth unsure" misses in Step 40b, 22 are now correct.
- **New baseline, engine v6:** **79.1%** (849 of 1,074) within 0.5 s, median gap 36 ms (75.7% on the old 654-sentence
  subset). Every comparison below uses this key.

## A: semicolon and colon clauses as their own pieces
- Each clause after `; ` or `: ` is placed in the audio like a sentence of its own: the same pause, merge and length
  rules, and **no new setting**. Dawnshard has one semicolon in 5,706 sentences, so its tuning set couldn't inform a
  new setting; adding none means nothing was tuned to Jekyll.
- A sentence still starts where its first clause starts.
- **Sentence IDs don't change.** Clause starts are extra time points, stored in a new table `sync_clauses` (database
  v20; the migration only adds the table). They're saved and replaced together with each chapter's sync, kept exactly
  through "Narrator is here" and its Undo (in the correction's existing Undo text, so existing corrections are
  untouched), and deleted with the book.
- **The sweep and the Narrator chip:** clause starts anchor the eye-flow sweep and the Narrator chip inside long
  sentences. Between anchors the usual word weights spread the time. Sentences without clauses work exactly as before.

## C: titles at the start of a file
- **What was wrong:** in Jekyll files 05 and 10, the narrator runs the LibriVox notice straight into the chapter title
  ("…by Robert Louis Stevenson. Chapter 10, Henry Jekyll's Full Statement of the Case.") with almost no pause. The
  long pause comes only after the title. Starting the title right after a short pause looked worse to the aligner than
  starting at the very first sound, so it laid the text over the notice. The other 8 files were already right.
- **Tried and rejected:**
  - Judging the very first sound like an ordinary sentence pause: no effect at all.
  - A penalty for paragraph-long pauses inside a sentence: Dawnshard's tuning set scored the same at every weight, so
    choosing one would have been tuning on Jekyll.
- **Kept (general, no new number):** where a file may start with an intro (the 60 s start window) and the first
  sentence is a title, the text after the title is placed first. The title then goes just before the speech in front
  of the text's first pause (at most 6 s before it). Titles at a file's start are often read inside the announcement,
  or not at all. Inside one file (the 3 s window) nothing changes.

## The verdict
| | Dawnshard tuning | Dawnshard held-out | Jekyll (fair key, 1,074) |
|---|---|---|---|
| v6 (baseline) | 93.2% | 94.2% | 79.1% (median gap 36 ms) |
| + A clause pieces | 93.4% | 94.2% | **90.7%** (+11.6) |
| + C titles at file starts | 93.2% | 94.2% | 79.8% (+0.7) |
| **A + C = engine v7** | **93.4%** | **94.2%** | **91.5%** (+12.4; median gap 30 ms) |

Word starts inside sentences (median error; "following" = the sweep over Reed's own sentence spans and clause anchors,
"shape" = the sweep's shape between the first and last heard word):
| | Dawnshard tuning | Dawnshard held-out | Jekyll |
|---|---|---|---|
| v6 following / shape | 239 / 100 ms | 248 / 99 ms | 630 / 190 ms |
| v7 following / shape | 239 / 100 ms | 250 / 98 ms | **374 / 172 ms** |

- Dawnshard held-out "following" is 2 ms worse, inside the 5 ms line. Everything else is the same or better.
- Jekyll's target was about 85%; it reached 91.5%. (The Step 40b estimates said 87–88%, but those were on the old key.)

## Checks
- **Experiment 1 regression test (made-up chapters):** passes, unchanged. The made-up chapters have no semicolons or
  titles.
- **New engine tests (`ClausesTest`):**
  - clause splitting;
  - a clause pause going to its clause while sentence starts stay;
  - the sweep hitting clause anchors exactly and never moving backwards;
  - a title at a file's start not deciding where the text starts.
- **New floors (`RealBookAlignmentTest`, today − 2):** Dawnshard tuning 93.4%, held-out 94.2%, Jekyll 91.5%.
- **Database tests:**
  - `MigrationTest.version19To20…`: the new table is empty, and the sync map, the correction (its Undo text included)
    and the bookmark are kept;
  - `BookStorageTest`: clause rows go with their book;
  - `LandmarkStoreTest`: clause starts change with a correction and come back exactly with Undo; old Undo texts still
    read.
- **All unit tests (sync-engine, app, epub, data) and all emulator tests pass.** One UI test, `BookGesturesTest`
  ("scrolling back up a little shows the bar"), failed once while Reed was re-preparing Dawnshard in the background and
  passed on a rerun. It builds its own screen and doesn't touch sync.

## Speed
- **Full speed:** a dry run of Dawnshard's longest chapter (27.6 min, 334 sentences) prepares at **86.6×** real time;
  v6 was 87.4×. The aligner took 1,203 ms (v6 1,171 ms).
- **Background:** the re-syncs ran at 44–48× on background priority. The 13 s and 57 s credits chapters ran at 15× and
  27×, where fixed costs dominate, as before.
- The 4× rule asks for at least 12×.

## Emulator check
Through tools/device-test.sh only.
- **Installing the new build:** the database went from v19 to v20 on the real data (backed up first).
- **Re-prepared:** all 24 Dawnshard chapters were redone as engine 7 in the background, in Automatic mode, without
  playing anything.
- **Before vs after:**
  - bookmarks, highlights, notes, reading place, speed, Timing profiles, chapters and the correction (landmarks
    fingerprint) are **identical**;
  - only the sync rows changed, plus 47 new clause rows. 5,687 of 5,706 sentence starts didn't move at all; 13 moved by
    more than 2 s.
- **The correction:** "Narrator is here" at sentence 10:287 (4,701.3 s) still holds; the sentence runs
  4,700.2–4,703.0 s.
