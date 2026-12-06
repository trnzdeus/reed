# W10: sync problem reports inside Reed (6 Dec 2026)

Plan and brief: docs/plan-sync-reports.md. Look: docs/design.md "Sync problem reports" (built as a CHOICE: Terry hasn't
seen it). Decision: docs/decisions.md "W10".

## What it does (in plain words)
When the highlight and the voice disagree, Reed now has a button for it: Aa → **Sync looks wrong?**, or long-press a
chapter in the Chapters panel → **Report a sync problem**. You say what's wrong (ahead, behind, wrong text, something
else), optionally type a note, and tap **Try a fix**. Reed then, on the phone and without stopping playback:
1. listens to that chapter's opening again (the listening check from R3, with today's rule),
2. re-pairs the chapter with other text if the listening clearly says it belongs elsewhere,
3. re-syncs the chapter in the background (the old timings stay in use until the new ones are ready),
4. compares: was it re-paired? did sentence starts move by more than 50 ms?
A toast then asks "is it right now?". "Still wrong" (or "Tap" when you said ahead / behind) shows a pill: "Tap the
sentence the narrator is reading": that tap is a normal "Narrator is here" correction (same re-align, same Undo).

Every report is kept (Settings → **Sync reports**) with what Reed tried and how it ended, until you delete it. Reporting
turns on **detailed logging** for that book only (also a switch in the book's Library long-press menu): numbers only
(pairing verdicts and scores, sync results and timings, jumps, corrections vs where the highlight was, speed, Timing
offset and output kind, versions). It turns itself off after 14 days or when the report is marked fixed, and is capped
at 20 MB per book. **Export reports** writes one zip to Downloads; on the Mac `tools/fetch-reports.sh` copies it (read
only) into local/reports/ and prints a summary Claude Code can diagnose.

## Built (branch step-w10-sync-reports)
- DB v33 (additive): `sync_reports` (no foreign key: reports outlive their book), `sync_log` (numbers only, indexed by
  book), `sync_logging` (the per-book switch, removed with its book). Migration test 32 → 33 + the app opening a v32
  file, every row kept.
- :data: `SyncLogRules` (the rules, Mac-tested), `SyncLogEvent` (a kind + named numbers; keys are short code names, so
  text can't get in), `SyncReports` (store, 14-day switch, 20 MB cap with the oldest dropped first), `SyncReportExport`
  (the zip: about.json, one report-<id>.json per report, one log-<n>.tsv per book).
- :app: `SyncFixer` (Try a fix), `SyncLog` (the app-wide hook; log points in OpeningPass, AppSyncSource, NarratorHere,
  ReedAudioPlayer.jumpWithPage / setSpeed, the Timing save), the report panel + tap-to-lock pill (`SyncReportPanel.kt`),
  Aa and Chapters entry points, Settings → Sync reports (`SyncReportsSection.kt`), the Library switch, the exporter
  (`SyncReportExporter`: MediaStore Downloads on Android 10+, Android's Save picker on 8–9; no permission added).
- tools/fetch-reports.sh + tools/sync-reports-summary.py (the one real phone only; refuses none / several / emulator;
  pulls only reed-sync-reports-*.zip; refused inside night and day runs and by tools/unattended-deny.txt); 26 checks with
  a fake adb (tools/test/test-fetch-reports.sh, also on CI).

## Small differences from the design (easy to change)
- The toast shows for the shared toast's usual time, not 6 s (one toast for the whole Book screen).
- In Settings, "Report deleted · Undo" and "Exported · Downloads › …" appear as a mono line under Export inside the
  panel (the panel would cover the toast).
- "Open the book there" moves the book's shared place and its audio to the report's sentence / time, then opens it.

## Tests
See the run's report (docs/reports/2026-12-06-runs.md, Run 5) for the numbers.
