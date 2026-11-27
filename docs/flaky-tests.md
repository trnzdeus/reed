# Flaky tests (a test that failed and then passed on its one rerun)

One line per rerun: date, where (mac-emulator / github-emulator / cloud), the test. Written by tools/device-test.sh on the
Mac and collected from GitHub's emulator job ("FLAKY" lines) by tools/daily-report.sh. Rule: the same test three times in
a week → a to-do item to fix it (docs/todo.md, "added by <session>").

- 2026-11-27 github-emulator com.trnzdeus.reed.archive.ArchiveImportTest (ComicCantOpen; before the rerun rule existed)
