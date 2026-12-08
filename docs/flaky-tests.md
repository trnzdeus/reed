# Flaky tests (a test that failed and then passed on its one rerun)

One line per rerun: date, where (mac-emulator / github-emulator / cloud), the test. Written by tools/device-test.sh on the
Mac and copied in by the night run from GitHub's emulator job ("FLAKY" lines). Rule: the same test three times in
a week → a to-do item to fix it (docs/todo.md, "added by <session>").

- 2026-11-27 github-emulator com.trnzdeus.reed.archive.ArchiveImportTest (ComicCantOpen; before the rerun rule existed)

W10b (5 Dec 2026): the PicturePassRun and TitleBreakRun lines below are NOT flaky tests and don't count. They are
on-request tests (they run only with their runner argument); device-test.sh's rerun dropped that argument, so the test
just skipped itself on the rerun and was wrongly counted as "passed on its rerun". Fixed: the rerun keeps the first run's
arguments, and a rerun where every test skipped counts as "failed again" (tools/rerun-check.py,
tools/test/test-rerun-check.sh). Whether those first-run failures were real is judged by their own items' runs.

- 2026-12-05 mac-emulator com.trnzdeus.reed.audio.PicturePassRun#chapters (NOT flaky: skipped on its rerun, W10b)
- 2026-12-05 mac-emulator com.trnzdeus.reed.audio.PicturePassRun#chapters (NOT flaky: skipped on its rerun, W10b)
- 2026-12-05 mac-emulator com.trnzdeus.reed.library.ImportTestBookRun#importIt (NOT flaky: a real failure, "already in
  the library", fixed in the maker; the rerun drops the on-request argument and only skipped. Don't count it.)
- 2026-12-05 mac-emulator com.trnzdeus.reed.audio.TitleBreakRun#everyBreakStartsAtItsHeardTitle (NOT flaky: skipped on its rerun, W10b)
- 2026-12-05 mac-emulator com.trnzdeus.reed.audio.TitleBreakRun#everyBreakStartsAtItsHeardTitle (NOT flaky: skipped on its rerun, W10b)
- 2026-12-05 mac-emulator com.trnzdeus.reed.audio.TitleBreakRun#everyBreakStartsAtItsHeardTitle (NOT flaky: skipped on its rerun, W10b)
- 2026-12-08 mac-emulator com.trnzdeus.reed.book.BookGesturesTest#scrollingUpALittleShowsTheBar
