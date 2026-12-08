# RW1 results: Rhythm of War as the seventh local regression book (night 2026-12-08)

Plan: docs/plan-rhythm-of-war.md "RW1". No app code changed. Terry's files checked first (both SHA-256s match
testdata/rhythm-of-war/FILES.txt). Numbers only; no book text.

## The answer key and the regression check
- `OpeningTuningExport` (app, Mac only) now exports Rhythm of War with Reed's own import path (M4B markers →
  ChapterFinder → BookSections → ChapterMatcher), as it did Razorblade Tears.
- `OpeningListenStudy.rhythmOfWarPairsAsTheAnswerKey` (sync-engine, Mac only; skips without the files, so never on CI)
  hears every audio chapter's opening with Reed's model, pairs with listening and compares with the answer key
  local/rhythm-of-war/answer-key.tsv (audio chapter → section name, SYNC UNSURE or not). Written on 8 Dec from Reed's
  pairing and checked by ear: 123 of 136 paired right, 120 of them with the right status. The 13 + 3 known misses are
  listed in the test (docs/diagnosis-rhythm-of-war.md). Every other chapter must stay exactly as in the key; the known
  misses may change, so a fix can make them right (then the key and the two lists are updated).
- Run it: `./gradlew :app:testDebugUnitTest --tests '*OpeningTuningExport*' && ./gradlew :sync-engine:test --tests
  '*OpeningListenStudy*'` (the heard openings are saved in local/r3/rhythm-of-war-heard.tsv and reused).

## Full sync of two sample chapters on the Mac (for phone estimates)
`RhythmOfWarSampleExport` (app) + `RhythmOfWarSyncTiming.timeTwoChapters` (sync-engine, `REED_RW1_TIMING=1`): audio
chapters 5 (44.0 min, ~143 words a minute, pace group B) and 12 (46.1 min, ~134, group A), the app's stages in order.
Heavy Gradle limits; Mac M-series, 16 GB; memory pressure normal.

| stage (per hour of audio) | wall time | CPU time | notes |
|---|---|---|---|
| decode + loudness | 1.7 s | 0.6 s | ffmpeg, the Mac's stand-in for MediaCodec (the phone's decode is much slower) |
| sentence sync (aligner) | 1.7 s | 2.5 s | track 5: the aligner guessed (see below) |
| landmarks | 9.1 s | 15.3 s | 59 and 70 landmarks kept |
| word pass | 43.1 s | 87.3 s | every word timed in both chapters |
| **all** | **55.6 s** | **105.7 s** | **65× real time** |

- Whole book (57.4 h) at this speed: ~53 min of Mac time.
- Memory: the test's Java process peaked at ~910 MB resident. Not comparable with the phone: a Java test process keeps
  garbage until its 3 GB heap fills, and this test holds the whole chapter's audio (16 kHz, ~170 MB), which the app never
  does (it decodes in small pieces). The app's own memory is measured on the emulator and phone (Step 45: landmark peaks
  319 MB PSS).
- For the phone round: compare the app's logged "× real time" per chapter on the Redmi with these Mac numbers.

## What came out wrong (docs/diagnosis-rhythm-of-war.md)
1. The four groups of three interludes are one section each: 12 tracks get three interludes' text or none.
2. The closing credits (track 136) are paired with "About the Author" (doubted, so no highlight).
3. Three rightly paired chapters are SYNC UNSURE: one because its name ends in "Music", two because they start with a
   Part page read from pictures.
4. The sentence aligner guesses (spreads sentences evenly) in 7 rightly paired chapters until the landmark pass fixes
   them (seen on track 5: 70 landmarks, every word timed afterwards).
Fix items RW4 and RW5 come after RW3 in docs/todo.md.

## Tests
- Computer tests (forced re-run): 669 ran, 0 failed (app 309, archive 15, data 77, epub 64, sync-engine 204); five-book
  floors: 5 of 5 books ran, all at their floors; Razorblade 47 of 47. Minimums unchanged (the new tests only run on the
  Mac; on CI they skip).
- No app code changed, so no emulator run and no Dawnshard byte-for-byte check were needed.
