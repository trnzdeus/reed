# Reed to-do list: work top to bottom

## How to use this list
- **Tags:** [night] = a night run on the Mac (`tools/night.sh N`, docs/prompts/night.md). [terry] = Terry's decision or
  hands. [chat] = Claude in the Reed chat; its results arrive in docs/inbox/.
- **Which item:** the first one that isn't DONE, whose "Needs" are done. Claim it in a commit ("IN PROGRESS: night <date>
  RUN <n>, <branch>"), finish it (when "Done when" is met: "DONE <date>, <hash>: <one line>"), and split big items into
  parts that each end tested and pushed. Never start a part that can't finish before the night's stop time.
- **Never wait for Terry:** questions go into the night report (and "Questions for Terry" below) with your recommendation
  first, as checkboxes; a technical, easy-to-undo one may go ahead as a "CHOICE:" commit if unanswered, anything users
  see or hard to undo waits.
- **Don't reorder or add big items** without Terry; small follow-ups may be added, marked "added by <date>".
- **Day sessions (optional, only when Terry starts `tools/day.sh`):** a day session may write the code of a [night] item
  first (on its branch, tested on GitHub with "[ci]"), marked "BUILT by day on <branch>, needs the night: <checks>". The
  night always verifies it on the Mac (floors, Dawnshard, the emulator) and merges it; a day session never merges.

## Questions for Terry
(Each night report repeats the open ones as checkboxes; tick one in the GitHub issue, or comment.)
1. **Claude's sign-in for unattended runs** (seen 27 Nov: every headless run prints "this sign-in can end at any time
   from now until 2026-11-30 … use claude setup-token for unattended jobs"). If it lapses, night runs fail at the start
   (the morning watchdog would then report "No night run").
   - [ ] A (recommended): type `claude setup-token` once in Terminal (it opens a browser page to approve; the long-lived
     token it makes is for this Mac's unattended runs). Then tell a session, and it checks a night run still works.
   - [ ] B: sign in again with `claude auth login` whenever it lapses.
   - Blocks nothing yet; must wait for you (it needs your login).

## Answered
- 27 Nov 2026, the four setup questions (Terry):
  1. Start night runs automatically? **A: not yet.** Terry starts `tools/night.sh` by hand for a week, then we revisit
     (around 4 Dec). No pmset wake schedule, no Full Disk Access.
  2. Hours a night? **A: 5 hours** for the first week (`tools/night.sh 5`), then decide from the usage numbers in the
     reports' Health sections.
  3. GitHub minutes plan? **A: stay on Free**; decide again in two weeks (around 11 Dec).
  4. Exact GitHub minutes? **B: keep the estimate** (`tools/minutes.sh`). The gh login's permissions are NOT widened (the
     unattended runs use it); GitHub's billing page shows exact numbers if ever needed.

## Database versions
- v31 = Step 52 (pictures), merged 27 Nov 2026.
- v32 = R3 (the chapter-opening listening check) IF it needs a database change (5 Dec 2026); otherwise unused.
- v33 = 52c (moved starts next to read pictures), RESERVED (was v32 until 5 Dec).
- Only one database-changing item at a time.

## The list
Razorblade Tears first (Terry, 5 Dec 2026): R1–R4 come before every other item; plan and rules: docs/plan-razorblade.md
(local-only files, no book text in anything committed or posted).

R1. [night] Diagnose Razorblade Tears, no app code changes (docs/plan-razorblade.md "R1"). Done when
    docs/diagnosis-razorblade.md (committed, no book text) and local/razorblade-tears/diagnosis-full.md (local) answer
    every R1 question.
R2. [night] Safety fixes: the sweep only in confidently synced chapters; every chapter jump moves text AND audio
    (docs/plan-razorblade.md "R2"). Not blocked by R1 (if R1 failed, still do R2). Branch step-r2-sync-safety. Done when
    the unit + emulator tests (a public-domain book), the five floors and Dawnshard's byte-for-byte check pass; then merge.
R3. [night] Chapter-opening listening check inside Reed (docs/plan-razorblade.md "R3"). Needs R1. Branch
    step-r3-listen-check; may take v32 (see "Database versions"). Done when Razorblade (local regression book) pairs every
    chapter and catches every extra track, the five floors hold, memory bars met; then merge. In parts.
R4. [night] Re-check and hand over (docs/plan-razorblade.md "R4"). Needs R2 and R3 to have been TRIED (re-check what
    merged). Done when main is green (tests, floors, 16 KB, CI), docs updated, and the night report has the choices list
    and Terry's morning to-do. No release APK.

0. [night] This setup (night shift: tools/night.sh, the night prompt, permissions, reports through GitHub issues, the
   morning watchdog). DONE 27 Nov 2026 (docs/reports/2026-11-27-setup.md).
1. [terry] Reed folder connected to the Reed chat. DONE 27 Nov 2026 (works for messages sent from the Claude desktop app
   on this Mac).
2. [terry] GitHub notifications on your phone for the reed repo (the GitHub mobile app; the repo set to "Watching"), so
   night reports arrive as notifications.
3. [night] 52d part 1, the contents fix (docs/plan-step-52d.md). Branch step-52d-chapters. Done when the unit tests, the
   five books' chapter tests, the five-book floors (Dawnshard included), Dawnshard's byte-for-byte check and Just So
   Stories (12 of 12 files paired) pass; then merge.
4. [night] 52d part 2: re-find later chapters with the picture pass's decisions plus spoken chapter titles (on all books
   once measured). Needs 3. Done when TEST 51 gets all 13 chapters right, the same checks pass and a Mac emulator check
   is green; then merge.
5. [night] 52c, start moves next to read pictures (docs/plan-step-52c.md), database v33 (reserved; v32 may go to R3), additive, with a
   migration test; no extra re-align after a moved start at first (Terry, 27 Nov). Needs 4. Done when the tests, the five
   floors (none worse), Dawnshard byte-for-byte, TEST 51 and the Mac emulator migration 31 → 32 (pinned backup first:
   ~/.reed-backups-pinned) pass; then merge and delete ~/reed-step52-rollback/.
6. [terry][chat] 52b look: Terry confirms the picture moment in the prototype ("Hear the picture"); Claude in the chat
   writes its design.md section into docs/inbox/.
7. [night] 52b build per docs/design.md, with screenshots in the night report. Needs 5 and 6. Merge only after Terry has
   ticked "looks right" in the report.
8. [chat][terry] Fold8 big-screen layouts mockup: the wide inside screen; the cover screen = the phone layout; tabletop
   posture; comics' two-page spreads; every screen at any size, in either orientation and in split screen. Terry
   confirms.
9. [night] Fold8 layouts build, in parts, on the Mac's foldable emulator; folding keeps the place, playback, open panel
   and selection; one "[emulator]" run with an Android 17 image before the last merge. Needs 8.
10. [chat][terry] Polish mockup round: Find in this book, badge legibility on light covers, a Credits and licences screen,
    clean chapter titles (numbering that skips front matter), and the default for "How should Reed prepare your books?"
    (Automatic or "I'll pick").
11. [night] Polish build from 10, in parts. Needs 10.
12. [night] Part F: landmarks still let 3–17% of clips shifted by ±20 s through (docs/decisions.md). Redesign, tuned on
    Dawnshard's tuning set only; five-book floors.
13. [night] Older-Android check: an "[emulator]" run on the Redmi's Android version (12); fix what breaks.
14. [night] Baseline Profile once the screens are final (include the :archive helper's start path). Needs 9 and 11.
15. [night] Final re-test of all books and one whole-app timing session (Terry restarts the Mac before that night's run).
16. [terry] Phone round: the Redmi and the Fold8, docs/phone-checklist.md item by item; fix what it finds.

Optional, for Terry to decide later: onnxruntime memory trim.
