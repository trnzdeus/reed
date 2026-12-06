# Sync problem reports inside Reed (W10)

Brief and design arrived 6 Dec 2026 from the Reed chat (docs/inbox/done/2026-12-06-design-sync-reports.md). The look is
docs/design.md "Sync problem reports" (built as a CHOICE). The draft outline that stood here is in the git history.

## Part 1: the brief (Terry, 5 Dec 2026; the weekend prompt's item 10, word for word)

10. Sync problem reports, kept inside Reed (new; Terry asked on 5 Dec). Write the plan to docs/plan-sync-reports.md first.
    a. A "Report a sync problem" button in the reader menu. First, fix on the phone: re-listen to the current chapter's
       opening, re-pair it, re-sync that chapter in the background, and offer "Tap where the narrator is" to lock the
       right spot (kept as a user correction).
    b. Every report is saved inside Reed in a "Sync reports" list (in Settings): book, chapter, date, what Reed tried,
       whether it worked, and a status (Fixed on phone / Still wrong / Exported). Reports stay until Terry deletes them.
    c. Reporting a book turns on "Detailed logging" for that book only (also a switch in the book's menu). While it's
       on, Reed records extra sync details as Terry reads and listens: chapter pairing decisions, sync status changes,
       chapter taps and jumps, where the highlight was vs. where he corrected it, timings and scores. No book text. It
       turns itself off after 14 days or when the report is marked fixed, is capped at 20 MB per book, works in the
       release build, and adds no internet permission.
    d. "Export reports" saves one file with the reports and logs to the phone's Downloads. A Mac tool,
       tools/fetch-reports.sh, run only when Terry types it with the phone plugged in, reads only that export file
       (read-only), copies it into local/reports/ (never committed) and prints a plain summary for Claude Code to
       diagnose.
    e. Use the existing look from design.md (same Material 3 components, no new style). If the database changes: next
       DB version, migration test, pinned backup. Tests: unit tests plus emulator tests with a public-domain book
       (report flow, fix on phone, tap-to-lock, logging on/off, 20 MB cap, auto-off, export file contents with no book
       text).
    f. Add "Try Report a sync problem on the phone" to "Needs Terry".

Why Terry wants it: apps can repair their own data (one book's pairing or timing), but a bug in Reed's code needs a
developer and an update. So the button tries a fix on the phone first, and only if that fails keeps a report with
detailed logs that Claude Code can read on the Mac. Nothing ever goes online (Reed has no internet permission).

Notes for the build (from the Reed chat):
- DB: W6 took v32, so W10 takes v33 if it needs tables (additive; migration test; pinned backup first).
- "Reader menu" in the brief = the entry points in design.md (the Book screen has no overflow menu; don't add one).
- "Tap where the narrator is" reuses "Narrator is here" (Step 38): same correction, same re-align, same Undo.
- "Re-pair it" reuses R3's chapter-opening listening check; "re-sync that chapter" reuses "Re-sync this chapter" (the
  old sync stays in use until the new one is finished).

## Build plan in parts (each part tested and committed on the step branch before the next)
1. **DB v33 (additive):** tables `sync_reports` (book, section, created, choice, note, tried, changed, status) and
   `sync_log` (book, time, kind, numbers only); a per-book logging switch with its end date. Migration test v32 → v33;
   pinned backup first (device-test.sh).
2. **Logging:** a `SyncLog` in :data, on only for books whose switch is on; events from pairing, sync status, jumps,
   corrections, speed / offset / output kind, versions. Cap 20 MB per book (oldest dropped), auto-off after 14 days or
   when fixed. Unit tests: the event types hold IDs, times and numbers only (no text field exists), the cap, auto-off.
3. **Try a fix:** the opening check (R3) for one chapter → re-pair if clear → re-sync (the old sync kept until ready);
   the result into the report. Unit tests on the decision; an emulator test with a public-domain TEST book.
4. **UI:** Aa "Sync looks wrong?", the Chapters long-press entry, the report panel, the toasts, the "Tap the sentence"
   pill (reuses Narrator is here), the Settings section, the Library long-press switch. Emulator tests: report flow,
   tap-to-lock, logging on/off.
5. **Export:** one zip to Downloads (MediaStore on Android 10+, the Save picker on 8–9), status → EXPORTED. Emulator
   test: the zip holds no book text (checked against the book's sentences).
6. **tools/fetch-reports.sh:** the one real phone only (refuses none / several / emulator), pulls only the export zip
   into local/reports/, prints a plain summary. Shell tests with a fake adb. Never run by a night or day run.
7. Docs, CLAUDE.md, phone-checklist items, "Try Report a sync problem on the phone" on Needs Terry.
