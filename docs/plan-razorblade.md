# Plan: Razorblade Tears (night items R1–R4, from 5 Dec 2026)

Terry's own copy of Razorblade Tears (EPUB + one M4B) synced wrongly on the Redmi: the flowing highlight ran before the
narrator began, and tapping chapter 3 in the Chapters panel moved the text but not the audio. These four night items
find out why, make Reed safe whatever the cause, and teach Reed to check each chapter's opening by listening.

## Rules for every item here (on top of docs/prompts/night.md)
- Razorblade Tears and Dawnshard are Terry's own copyrighted copies: LOCAL ONLY. Never commit them, upload them, or put
  them (or any part of them) in a GitHub issue, PR, commit message or any log that leaves the Mac.
- NO BOOK TEXT (sentences, paragraphs, heard words) in anything committed or posted. Chapter numbers, chapter titles,
  times, scores and word counts are fine. Anything with text goes to local/razorblade-tears/ (git-ignored and refused by
  the copyright guard; the night's permission rules keep testdata/ read-only for data files, so notes can't go there).
- The files: testdata/razorblade-tears/razorblade-tears.epub and .m4b (sizes and SHA-256 in FILES.txt there). Check the
  SHA-256s before using them; if a file is missing or differs, the item is BLOCKED (never fetch or rebuild them).
- Never the phone. Never edit Reed's database by hand. Never uninstall Reed or wipe its data. Dawnshard: engine checks
  only, never its saved place, a few seconds of playback at most.
- Dependencies: an item whose "Needs" didn't finish stops cleanly before starting, is marked
  "BLOCKED <DATE>: <which item, what's missing>" in docs/todo.md, and the night goes on to the next item. Never guess past
  a missing result.

## What we already know (first look, 5 Dec, metadata only)
- Audio: one M4B, AAC 44.1 kHz stereo (no DRM), 12:00:25, 47 chapter markers named only "Chapter 1" … "Chapter 47".
- Ebook: 54 contents entries: 4 front matter (Title Page, Copyright Notice, Dedication, Epigraph), 45 chapters
  ("Chapter One" … "Chapter Forty-Five"), 5 back matter (Acknowledgments, Also by, About the Author, Newsletter
  Sign-up, Copyright).
- Words per minute (the ebook chapter's words ÷ the marker's length):
  - paired by marker NAME (marker "Chapter N" = ebook Chapter N): median 143 but range 27–1,063, spread 195: wrong;
  - SHIFTED by one (marker N+1 = ebook Chapter N; marker 1, 0:28 long, and marker 47, 0:48 long, are extra audio,
    probably opening and closing credits): range 117–153, spread 8: almost certainly right.
- So marker "Chapter 3" (0:04:05, 18.0 min) holds the ebook's Chapter Two (2,450 words). If any part of Reed pairs the
  M4B's markers with sections by their NAME or NUMBER, it is off by one, and a chapter jump can disagree with what plays.
  Full table: local/razorblade-tears/first-look.md (local).

## R1 [night] Diagnose (no app code changes). Output: docs/diagnosis-razorblade.md
1. Reed's own import and chapter finder on the testdata copy, with the JVM-side tools of the five-book exams
   (RealBookChaptersTest / the ChapterFinder and section code in :sync-engine and :app unit tests; the emulator only
   for a piece that runs only on Android, through tools/device-test.sh with a "TEST R1" copy, removed after checking its
   name). Print every audio chapter (marker title, start, length), the ebook section Reed pairs it with, and the status
   Reed gives each (synced / unsure / guess / still preparing). Say exactly which code decides the pairing and whether it
   uses marker order, marker names/numbers, or lengths.
2. Listening check (Terry's idea, 4 Dec), per audio chapter:
   - skip the leading silence or music (the first speech after the marker's start, from the loudness frames), take ~30 s,
     transcribe with Reed's own speech model (:speech, Conformer-CTC int8 via onnxruntime's desktop build on the Mac;
     one chapter at a time, the model loaded once, the JVM under 2 GB: tools/gradle-heavy.sh is not needed);
   - compare what was heard with every ebook section's title and first sentences, normalised first ("Chapter Three" =
     "3" = "III"; case and punctuation ignored; close-enough matches for misheard names, e.g. a word-level similarity);
   - record per chapter: the best section, its score, the second-best score, and whether it agrees with Reed's pairing;
     flag tracks that match no section (credits, intro, outro).
3. Why the flowing highlight ran before the narrator began: which status that chapter had; what the highlight does
   while a chapter is still preparing, unsure or a guess; what changes on a slower phone where sync may not be finished
   when playback starts (follow the code: the player position → the sweep's timing source → its fallbacks).
4. Why tapping chapter 3 moved the text but not the audio: trace the chapter-jump path end to end (Chapters panel tap →
   view model → reader scroll → player seek), and the same for next/previous chapter and the other jumps.
5. Also answer: does this narrator announce chapter titles, numbers, or nothing? How many audio tracks are credits or
   extras?
- Committed: docs/diagnosis-razorblade.md: causes, code paths (file:line), chapter numbers, times, scores and counts;
  NO book text. Local only: local/razorblade-tears/diagnosis-full.md (the heard words and first sentences).
- Done when both files exist and every question above has an answer (or "couldn't find out, because …").

## R2 [night] Safety fixes (whatever R1 finds; if R1 failed, still do R2). Branch step-r2-sync-safety
- Rule 1: the flowing word highlight runs ONLY in a chapter that is confidently synced. While a chapter is preparing,
  unsure or a guess: no sweep; chapter-level follow with the existing "Preparing sync…" / SYNC UNSURE look (no new
  design). Once the chapter is synced, the sweep starts at the right word (never from the chapter's start).
- Rule 2: every chapter jump (a Chapters panel tap, next/previous chapter, any other jump) moves the text AND the audio
  together, to the audio start paired with that section. If the pairing is unsure: both to the best estimate, and SYNC
  UNSURE. The audio never stays in the old chapter.
- Tests: unit tests for both rules; emulator tests (tools/device-test.sh) with a PUBLIC-DOMAIN book (never Razorblade,
  never Dawnshard), covering "playback starts before sync finishes" and "tap a chapter while playing / paused / still
  preparing". Raise tools/test-minimums.txt.
- Merge only if all tests pass and all five books stay at or above their floors (REED_REQUIRE_FLOORS=1,
  `check-test-minimums.py unit --floors 5`), plus Dawnshard's byte-for-byte check.

## R3 [night] Chapter-opening listening check inside Reed. Needs R1. Branch step-r3-listen-check
- Build what R1 tested into the sync engine, on the phone: for each audio chapter (for single-file audiobooks such as
  Dawnshard: each chapter start the finder found), listen to ~30 s after the leading silence or music, transcribe with the
  on-device model, normalise, match against section titles and first sentences; tracks that match nothing are extra
  audio (no text).
- Decision: labels/order and listening agree → synced. They disagree → listening wins only when its match is clearly
  strong (best score well above the second best). The margin is chosen on tuning material only (the five books' chapter
  openings; never Razorblade) and written into docs/decisions.md with its number. Otherwise SYNC UNSURE at chapter
  level, no sweep.
- Phone limits: background bursts, the model loaded only for the burst; ≤ 250 MB steady while playing, ≤ 400 MB peaks.
  After the update, books already imported get the check in the background, keeping places, corrections and sentence
  IDs (they never change).
- Database: if it changes, R3 takes v32 (52c moves to v33; docs/todo.md "Database versions"), with a migration test and
  a pinned backup of v31 (tools/device-test.sh pins it).
- Checks: Razorblade Tears becomes the sixth LOCAL regression book (a test that skips without testdata, like the five):
  every audio chapter paired with the right section, every credits/extra track caught. The five books stay at or above
  their floors; Dawnshard engine only.
- Big item: split into parts that each end tested and pushed on the branch (e.g. a: the matcher + normaliser with unit
  tests and the margin from the tuning books; b: the engine stage and the decision; c: the background re-check and
  memory). Merge only when every check passes; otherwise leave the branch unmerged and say why in the report.

## R4 [night] Re-check and hand over. Needs R2 and R3 to have been tried (if one didn't merge, re-check what did)
- Full test run on main, the five floors, the 16 KB check, CI green on main; the emulator job on main once
  (`gh workflow run emulator.yml`, ~28 min) only if R2 or R3 merged.
- Docs: CLAUDE.md (the sync section: the listening check, the highlight and jump rules), docs/decisions.md, docs/todo.md.
- NO release APK tonight (it needs the Keychain and the phone): Terry does it in the morning.
- The night report issue must also include: "Choices I made" (each choice, the other option, a one-line way to switch)
  and a morning to-do for Terry:
  (a) plug in the Redmi and run `tools/release.sh` (new version and notes first) then `tools/release.sh --to-phone
      c427823c`, and install from Files → Downloads;
  (b) a 3-chapter spot check on the phone: which chapters to tap and what to listen for (chapter numbers only).
- No book text anywhere in the issue.
