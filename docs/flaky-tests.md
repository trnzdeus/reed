# Flaky tests (a test that failed and then passed on its one rerun)

One line per rerun: date, where (mac-emulator / github-emulator / cloud), the test. Written by tools/device-test.sh on the
Mac and copied in by the night run from GitHub's emulator job ("FLAKY" lines). Rule: the same test three times in
a week → a to-do item to fix it (docs/todo.md, "added by <session>").

- 2026-11-27 github-emulator com.trnzdeus.reed.archive.ArchiveImportTest (ComicCantOpen; before the rerun rule existed)
- 2026-12-05 mac-emulator com.trnzdeus.reed.audio.PicturePassRun#chapters
- 2026-12-05 mac-emulator com.trnzdeus.reed.audio.PicturePassRun#chapters
- 2026-12-05 mac-emulator com.trnzdeus.reed.library.ImportTestBookRun#importIt (NOT flaky: a real failure, "already in
  the library", fixed in the maker; the rerun drops the on-request argument and only skipped. Don't count it.)
- 2026-12-05 mac-emulator com.trnzdeus.reed.audio.TitleBreakRun#everyBreakStartsAtItsHeardTitle
- 2026-12-05 mac-emulator com.trnzdeus.reed.audio.TitleBreakRun#everyBreakStartsAtItsHeardTitle
- 2026-12-05 mac-emulator com.trnzdeus.reed.audio.TitleBreakRun#everyBreakStartsAtItsHeardTitle
