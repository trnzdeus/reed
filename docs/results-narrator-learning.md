# Results: narrator learning (Step 41, 15 Nov 2026)

Fix B from docs/diagnosis-second-book.md (CLAUDE.md Step 5, item 4). The sealed third book wasn't touched.

**Pass/fail, written down before any result was looked at:**
- "Helps a book" means at least +0.5 points of sentence starts within 0.5 s on a set never tuned on (Dawnshard
  held-out, Jekyll).
- Keep only if it helps at least one book, the other drops no more than 1 point, and word timing (following and shape)
  on neither book gets more than 5 ms worse.
- Experiment 1 and the floors pass.
- Preparing ≥ 12× real time.

**All met. Kept as engine v8.**

## 1. Dawnshard's answer keys, re-measured
- The opening-quote bug fixed in Step 40c also hit Dawnshard's ear check: dialogue lines starting with a quote were
  "not recognised" and left out.
- Both keys were re-measured with the fixed tool:
  - same sentences, same method for every one;
  - `RESYNC=false`, so Dawnshard wasn't re-synced;
  - temporary clips, deleted afterwards.
- The Step 40 keys are kept as `*-40.tsv`.

| key | before | now |
|---|---|---|
| Tuning set (`truth.tsv`, evenly spread, 30 per chapter) | 486 sentences | **558** (+72, mostly dialogue) |
| Held-out set (`truth-heldout.tsv`, three fresh samples, tuning sentences removed) | 462 | **544** (+82) |
| Word starts, tuning / held-out | 3,109 / 3,017 | 3,278 / 3,112 |

**Fair baseline, engine v7 on today's keys:** Dawnshard tuning **95.9%** (old key 93.4%), held-out **95.4%** (old
94.2%), Jekyll **91.5%** (key unchanged since Step 40c). The dialogue now measured is mostly easy short lines, and the
ear check says 96% "correct" on both keys.

## 2. What it does
After a chapter is aligned (today's two passes), Reed measures **this chapter's narrator** from the sentences it placed
with confidence:
- the typical pause after a sentence, a paragraph and a clause (`;` `:`);
- the pause per comma or dash;
- the speaking pace.

It then aligns the chapter **a third time** with those expectations.

- **Confident sentences only:**
  - it starts on a clear pause, and so does the next one (at least half the expected pause);
  - its length is within 0.7–1.4× the expected length;
  - it isn't inside a stretch said in one breath, the chapter's first or last sentence, or within 2 sentences of a
    "Narrator is here" correction;
  - fewer than 20 confident sentence ends means nothing is learned from that chapter.
- **Keeping the tuned meaning:** the tuned expectations (35 / 90 frames) are scaled by how this narrator's typical
  pauses compare with Dawnshard's. Dawnshard's typical values were measured once (sentence 620 ms, paragraph 1,060 ms),
  so on a Dawnshard-like narrator nothing moves.
  - A clause end gets its own expectation (this narrator's clause/sentence ratio).
  - The comma pause becomes "units per comma".
  - The pace replaces the chapter-wide estimate.
- **Per chapter, with a prior:** narrators can change between chapters, so habits are learned per chapter. The book's
  other chapters prepared so far act as a starting guess: w × theirs + (1 − w) × this chapter's.
- Sentence IDs, clause starts, corrections and Undo work exactly as in Step 40c. "Narrator is here" re-aligns with the
  same expectations the chapter's sync used, which are saved per chapter in the new `narrator_habits` table
  (database v21).

**What it learned** (pauses in ms; Dawnshard's two narrators come out clearly different):
| | sentence end | paragraph end | clause end | per comma | pace (frames per unit) |
|---|---|---|---|---|---|
| Dawnshard, Michael Kramer's chapters (Prologue, 3, 7, 11, 13, 15) | 540–630 | 860–1,000 | – | **50–150** | 22.1–23.2 |
| Dawnshard, Kate Reading's chapters | 540–720 | 860–1,190 | 460–590 (2 chapters) | **230–460** | 21.8–24.1 |
| Jekyll & Hyde (Kristin Hughes) | 520–850 (typical 750) | 890–1,320 | 380–580 (typical 490) | 170–330 | 19.4–22.0 |

Jekyll's narrator pauses about 65% as long at a clause as at a sentence end. Before this step the engine expected the
same pause at both.

## 3. The blend setting (chosen on Dawnshard's tuning set only)
| w (how much the book's other chapters count) | 0 | 0.25 | 0.5 | 0.75 |
|---|---|---|---|---|
| Dawnshard tuning | 94.6% | 95.0% | **95.2%** | 95.2% |

0.5 and 0.75 tie. The rule fixed before looking says take the middle value in a tie, so **w = 0.5**. For the record
(not used to choose), Jekyll was 93.9 / 93.9 / 93.4 / 92.7%.

## 4. The verdict
| | Dawnshard tuning | Dawnshard held-out | Jekyll |
|---|---|---|---|
| v7 (baseline) | 95.9% | 95.4% | 91.5% |
| **v8, narrator learning (w = 0.5)** | 95.2% | **95.6%** (+0.2) | **93.4%** (+1.9) |

Word starts inside sentences (median; following / shape):
| | Dawnshard tuning | Dawnshard held-out | Jekyll |
|---|---|---|---|
| v7 | 234 / 98 ms | 245 / 100 ms | 374 / 172 ms |
| v8 | 236 / 98 ms | 244 / 101 ms | **368 / 171 ms** |

- **Jekyll:** +1.9 points (it "helps"; the bar was +0.5). Word timing slightly better.
- **Dawnshard held-out:** +0.2 points (no drop). Word timing within 1 ms.
- **Honestly:** on Dawnshard's *tuning* set every learning setting is a little below v7 (−0.7 points at w = 0.5).
  Dawnshard's narrators already match the tuned expectations, so there is little to learn there. The gain is on the
  narrator the engine wasn't tuned on, which is what narrator learning is for.

## Checks
- Experiment 1 regression test: passes.
- New engine tests (`NarratorLearningTest`):
  - it learns known pauses and pace from a made-up chapter;
  - a clean chapter stays exactly placed;
  - expectations scale with the narrator;
  - too few confident sentences teach nothing;
  - sentences near a correction are left out;
  - the blend works.
- New floors (`RealBookAlignmentTest`, run with learning as in the app, today − 2): Dawnshard tuning 95.2%, held-out
  95.6%, Jekyll 93.4%.
- Database tests: `MigrationTest.version20To21…`, `BookStorageTest` (habits go with their book), `SyncStoreTest`
  (habits saved with a chapter's sync and replaced by a re-sync).
- All unit tests (sync-engine, app, epub, data) and all emulator tests pass.

## Speed
- **Full speed:** a dry run of Dawnshard's longest chapter (27.6 min) prepares at **84.7×** real time (v7: 86.6×). The
  three alignment passes take 1,792 ms (v7: 1,203 ms); decoding (17.5 s) still dominates.
- **Background:** re-syncs ran at 44–48× on background priority. The 13 s and 57 s credits chapters ran at 15× and 28×,
  as before.
- The 4× rule asks for at least 12×.

## Emulator check
Through tools/device-test.sh only.
- **Installing the new build:** the database went from v20 to v21 on the real data (backed up first).
- **Re-prepared:** all 24 Dawnshard chapters were redone as engine 8 in the background, without playing anything. 21
  chapters learned habits; the 3 shortest had too few confident sentences, so they used the book's other chapters.
- **Before vs after:**
  - bookmarks, highlights, notes, reading place, speed, Timing profiles, chapters and the correction are **identical**;
  - only the sync rows, clause rows and the new habits changed. 5,553 of 5,706 sentence starts didn't move;
    5,581 moved ≤ 0.1 s; 36 moved more than 2 s.
- **The correction:** "Narrator is here" at 10:287 (4,701.3 s) still holds; the sentence runs 4,700.2–4,703.0 s.
- **Example log line:** "Audio chapter 10 narrator: sentence pause 630 ms, paragraph 1000 ms, clause -, comma 150 ms
  …" (a Michael Kramer chapter: short comma pauses).
