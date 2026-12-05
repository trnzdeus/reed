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
(filled in below by the run)
