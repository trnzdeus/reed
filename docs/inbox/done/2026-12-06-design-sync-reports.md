# Inbox from the Reed chat, 6 Dec 2026: the W10 brief and design ("Report a sync problem")

Written by Claude in the Reed chat through the Mac link. This unblocks W10.

What to do with this file (night run, step 2 of docs/prompts/night.md):
1. Replace the DRAFT in docs/plan-sync-reports.md with Part 1 (the brief, word for word) plus your build plan in parts.
2. Add Part 2 to docs/design.md as a new section after "## Narrator is here".
3. Move this file to docs/inbox/done/ in the same docs-only commit.

---

## Part 1: the brief (Terry, 5 Dec 2026; this is the weekend prompt's item 10, word for word)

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

Notes for the build:
- DB: W6 took v32, so W10 takes v33 if it needs tables (additive; migration test; pinned backup first).
- "Reader menu" in the brief = the entry points below (the Book screen has no overflow menu; don't add one).
- "Tap where the narrator is" reuses "Narrator is here" (Step 38): same correction, same re-align, same Undo.
- "Re-pair it" reuses R3's chapter-opening listening check; "re-sync that chapter" reuses "Re-sync this chapter" (the
  old sync stays in use until the new one is finished).

---

## Part 2: the design section for docs/design.md

## Sync problem reports (W10, 6 Dec 2026; built as a CHOICE, Terry hasn't seen the look yet)

Only existing pieces: the small dark menu, the dark slide-up panel, option rows like "+ Import", the note text box, the
dark toast, the Settings panel sections. No new colours, no warning colours, no new screens.

**Where it starts (two places, ebook + audiobook books only).**
- Aa panel: under the Timing row, next to "Check timing…", a text button "Sync looks wrong?".
- Chapters panel: long-press a chapter → the small dark menu gains "Report a sync problem" (under "Re-sync this
  chapter"). It reports that chapter.
- Ebook-only, audiobook-only books and comics: not shown (nothing is synced).

**The report panel** (dark slide-up panel over the book, like the Note panel):
- Title "Sync problem" (Fraunces 22). Under it in mono: "CH 07 · 1:24:05" (the chapter and the audio time now).
- "What's wrong?" as four option rows (night background, 18 dp corners, a cream outline on the chosen one; one choice):
  "The highlight is ahead of the voice" · "The highlight is behind the voice" · "Wrong chapter or wrong text" ·
  "Something else".
- A text box "Add a note (optional)…" (the Note panel's box).
- Bottom row: "Cancel" (text button) and a cream "Try a fix" pill (disabled until a choice is made).

**Try a fix (on the phone, in this order, playback never stops):**
1. Re-listen: run the chapter-opening listening check (R3) on this chapter again, with the latest rules.
2. Re-pair: if the check says this audio belongs to a different section, re-pair it (the same decision rule as R3:
   listening wins only when clearly strong; otherwise SYNC UNSURE at chapter level).
3. Re-sync: re-sync the chapter in the background ("Re-sync this chapter"; the pill shows "PREPARING SYNC"; the old sync
   stays in use until the new one is ready).
While it works, the panel shows one line of mono progress ("LISTENING TO THE OPENING…", "RE-PAIRING…",
"RE-SYNCING CHAPTER 7…") over a thin progress line (the Chapters panel's preparing line). The reader can close the panel;
the fix carries on and ends with the toast below.
4. When it's done, the panel closes (if still open) and the dark toast says "Chapter 7 re-synced · is it right now?"
   with the action "Still wrong" (instead of Undo), for 6 s.
   - No tap → the report is "Fixed on phone".
   - "Still wrong" → a dark pill above the player (like "Back to narrator"): "Tap the sentence the narrator is reading"
     with a "Cancel" text button. The next tap on a sentence is "Narrator is here" (saved as a user correction, its usual
     toast "Narrator is here · re-aligned 14 sentences" with Undo). The report becomes "Still wrong" until the reader
     marks it fixed in Settings.
   - For "ahead" and "behind", step 4 offers the tap straight away (the toast reads "Chapter 7 re-synced · tap where the
     narrator is?" with the action "Tap").
5. If re-listening finds nothing to change and the re-sync gives the same timings: toast "Nothing to fix automatically ·
   report saved" and the report is "Still wrong".

**Every report is saved** (even after Cancel during a fix): book, chapter, date and time, the choice and note, what Reed
tried, what changed (re-paired from/to section numbers, timings moved or not), and the status.

**Settings panel, new section "Sync reports"** (after "Earphones"):
- One row per report, newest first: the book title (Manrope 14.5, 600); under it mono "CH 07 · 6 DEC · HIGHLIGHT AHEAD";
  on the right the status in mono in the secondary colour ("FIXED ON PHONE" / "STILL WRONG" / "EXPORTED"); when the
  book's detailed logging is on, a second mono line "LOGGING ON · UNTIL 20 DEC".
- Tap a row → the small dark menu: "Open the book there" (page and audio jump to that place together) · "Mark as fixed"
  or "Still wrong" · "Detailed logging: On / Off" · "Delete report" (toast with Undo).
- Under the list: a text button "Export reports" and a mono note "ONE FILE TO DOWNLOADS · NO BOOK TEXT".
- Empty state, one plain sentence: "No sync reports. If the highlight and the voice ever disagree, use Aa › Sync looks
  wrong?"

**Detailed logging (per book).**
- Turned on by a report for that book, and switchable in the book's menu (long-press the book in the Library: "Detailed
  sync logging · On / Off") and in the report row's menu.
- Records, for that book only, while reading and listening: chapter pairing decisions (with scores), sync status
  changes (preparing / synced / unsure / guess), chapter taps and every jump (from where to where, text and audio),
  where the highlight was vs. where the reader corrected it, playback speed and timing offset, audio output kind,
  the engine/finder/landmark/word-rule versions, and timings. Sentence IDs and audio times only: NO book text (no
  sentences, words, heard words or titles from inside the book; the book's own title is fine).
- Turns itself off after 14 days, or when its report is marked fixed. Capped at 20 MB per book (oldest entries dropped
  first). Works in the release build. Stored in Reed's own app storage. No internet permission.

**Export.**
- "Export reports" writes one file `reed-sync-reports-YYYY-MM-DD.zip` to the phone's Downloads: on Android 10 and newer
  straight to Downloads (no permission needed); on Android 8–9 through Android's own "Save" picker opened at Downloads
  (no storage permission added). Inside: one JSON per report plus that book's logs, the device model, Android and Reed
  versions. No book text.
- After export, those reports' status becomes "EXPORTED" (unless "Fixed on phone"), and the toast says "Exported ·
  Downloads › reed-sync-reports-2026-12-06.zip".

**The Mac tool `tools/fetch-reports.sh`** (run only when Terry types it, with the phone plugged in):
- Finds the one plugged-in real phone (refuses if there is none, or more than one, or only the emulator), pulls only
  `/sdcard/Download/reed-sync-reports-*.zip` (read-only; never deletes or changes anything on the phone), copies it to
  `local/reports/` (git-ignored, refused by the commit check), unzips it there and prints a plain summary per report
  (book, chapter, choice, what Reed tried, status, the pairing table with scores, the jumps around the reported time).
- It is the only tool besides `tools/release.sh --to-phone` allowed to touch the phone, and only when Terry runs it.

**Why it's a CHOICE.** Terry asked for the feature (the brief above) but hasn't seen this look. Put the entry points,
the toast wording and the Settings section on "Choices I made", with how to change each.
