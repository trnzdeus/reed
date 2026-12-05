# Step 52c results: sentence starts next to read pictures (night 2026-12-05, run 7)

Plan: docs/plan-step-52c.md. Database v32 (`picture_starts`, additive).

## What was built
- sync-engine `pictures/PictureStartRule` (v1): the first sentence after a picture with a read line gets its first
  word's frame (from the picture pass's own path) as its start, only if: not corrected by the listener (or next to a
  correction, or a kept landmark); its first 3 words timed in order; the ears hear them (similarity ≥ 0.75, ≥ 3 letters);
  after the last read line's words; later than its current start (the highlight never goes back); before the next
  sentence's start; more than 300 ms. Unit tests: `PictureStartRuleTest`.
- `PicturePass`: saves the moves in its one transaction (sync map start = new, `aligned_ms` = the aligner's start, a
  `picture_starts` row), forgets the word pieces overlapping each move's window and marks the word pass incomplete, so
  the queue redoes just those pieces. Switch: `PicturePass.MOVE_STARTS`.
- Word pass: text windows use the moved start. Step 47 (`correctStarts`): a moved sentence is fixed (never moved back
  or crossed) and keeps its row.
- A chapter synced again forgets its moves; if it had any, its picture pass is redone (`SyncDao.saveChapter`). A move
  counts only while `aligned_ms` still equals its `from_ms` (e.g. "Narrator is here" ends it).
- Migration 31 → 32 tests (`MigrationTest`): every existing row identical; the app's own opening of a v31 file.

## Measurements
TEST 51, one MP3 per chapter (`tools/make-test51-chapters.py`, imported with ImportTestBookRun as "Reed Test Pictures
TEST 51"; prepared and run with PicturePassRun `prepare=true`, emulator, under "warning" memory pressure):

| Sentence after a read picture | Before (aligner) | After 52c | True (pieces.tsv) | Error before → after |
|---|---|---|---|---|
| "She folded the letter twice…" | 22.53 s | 42.73 s | 42.475 s | 19.9 s early → 255 ms late |
| "The second had been pushed…" | 65.99 s | 71.55 s | 71.200 s | 5.2 s early → 350 ms late |
| "The third was written…" | 75.87 s | 83.81 s | 83.425 s | 7.6 s early → 385 ms late |
| "Margaret read it twice…" | 92.15 s | 98.33 s | 97.925 s | 5.8 s early → 405 ms late |
| "The rest of the article…" | 119.37 s | 135.49 s | 135.025 s | 16.3 s early → 461 ms late |

- Target (≤ 0.5 s for all five): met. All five heard 3 of 3 words (similarity 1.00). The new starts sit 0.25–0.46 s
  after the answer key's piece starts every time: the key's pieces begin at the synthesised clip's start (the TTS adds
  a little lead-in), so part of this is the key, not Reed. Worth a look with the ear check later.
- After each move, the word pass redid only the pieces around the window (3–4 pieces, ~1.3 s per chapter) and Step 47's
  starts at its end kept every move (`map` = the new start, `aligned_ms` = the aligner's start).
- No other chapter moved anything (chapters 4–13: no read picture with a sentence after it in the same chapter, or the
  rule said no). Peak memory 460 MB (the picture pass's model loads, unchanged from Step 52).
- Computer tests: app 274, archive 15, data 68, epub 64, sync-engine 187; 0 failed; all five floor books ran (none
  worse: the aligner is untouched).
- Dawnshard's sync tables byte-for-byte identical before and after (64,408 lines, 5,706 sync map rows).
- Migration 31 → 32 on the emulator: both new MigrationTest tests pass; Reed's own database moved to v32 (backup first;
  v31 already pinned).

## Not done / open
- No playback test over a moved start: the "never back" promise rests on the rule (a move is always later).
- A chapter whose read picture's sentence was NOT moved (e.g. PAST_NEXT) and is later synced again doesn't redo its
  picture pass (only chapters with moves do).
- Plan question (moved start as an anchor for re-aligning the sentences after it): left as a single correction.
