# Step 52: PaddleOCR built into Reed (27 Nov 2026, heavy window; NOT merged, waiting for Terry's yes)

Branch `step-52-ocr`. Plan: docs/plan-step-52-ocr.md. No visible change except one credit line in Settings (a CHOICE
commit). Database version 31 (additive).

## Terry's three questions and the answers built (each a CHOICE, easy to change)
1. **Books already in the Library: read in the background, or only when opened?** Built: in the background, last, in
   Automatic mode only, like older engines' chapters (`SyncPlan.PICTURES_IN_BACKGROUND = true`). Change: set it to false
   (one line); then only the chapter you play or open, the next one, and chapters you ask for get their pictures read.
2. **A "Read words in pictures" switch now, or with 52b's mockup?** Built: no switch now (no visible change); the
   developer switch `ReedApplication.PICTURES_ON` turns the whole stage off in one line. A user switch comes with 52b's
   mockup.
3. **Is +12.7 MB to the APK fine?** Built: yes, the models ship in the APK, downloaded by Gradle with checksums (never at
   run time). Measured size: see below.

## What differs from the plan (and why)
- The picture pass runs AFTER a chapter's word pass, as its own quiet queue stage, for every chapter (the plan had it
  before the word pass, and "just before the background sync" for later chapters). Reason: in this first build it never
  changes the sync map, so it doesn't need to come first, and a separate stage is the easiest to switch off and can't
  slow any sync.
- Moving the sentence starts next to a read picture line (plan §3) is NOT built yet: read lines get their own times
  (`picture_line_timings`), and the sync map is never written. Precision first; the start moves come with the next round.
- A third new table, `picture_chapters` (which chapters are done, plus the developer numbers), instead of a column on
  `synced_chapters`: purely additive, and a re-sync doesn't lose it.

## Results
(filled in below as the checks finish)
