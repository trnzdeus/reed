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

## Questions for Terry
(Each night report repeats the open ones as checkboxes; tick one in the GitHub issue, or comment.)
1. **Start night runs automatically?** A launchd job at 00:30 that runs `tools/night.sh 7` if the Mac is on the charger,
   plus a wake schedule so a sleeping Mac wakes for it.
   - [ ] A (recommended): not yet: start `tools/night.sh 7` by hand for a week, then decide.
   - [ ] B: yes, set it up. What you'd type once (a session can't, it needs your password):
     `sudo pmset repeat wakeorpoweron MTWRFSU 00:25:00` (wake at 00:25 every day; undo: `sudo pmset repeat cancel`),
     then tell a night run "set up the automatic start" (it writes the launchd job). Also needed: macOS blocks background
     jobs from the Documents folder (seen with the folder sync on 27 Nov), so give ONE dedicated program access:
     `mkdir -p ~/bin && cp /bin/bash ~/bin/reed-night-bash`, then System Settings → Privacy & Security → Full Disk
     Access → "+" → `~/bin/reed-night-bash`.
   - Risks: with the lid closed and no external screen, a Mac may wake only briefly and sleep again (keep the lid open);
     a run left over in the morning (the hard stop at START + N and the morning watchdog guard against it); Claude usage
     used at night that you then miss at work (question 2).
   - Blocks nothing. Must wait for you.
2. **How many hours a night?** (default 7). Claude's usage limits are shared with your job. What can be measured: every
   headless run now logs its turns, time, tokens and the equivalent cost (~/Library/Logs/reed-night-state/usage-<date>.txt,
   in each night's Health section); not the limit itself, which Claude doesn't report until it's reached (night.sh then
   stops and says so).
   - [ ] A (recommended): 5 hours a night for the first week, then raise it if no night hits the usage limit and your
     working days aren't affected.
   - [ ] B: 7 hours from the start.
   - [ ] C: another number (comment).
   - Blocks nothing; with no answer the nights use what you start them with.
3. **GitHub minutes plan, after two weeks of measuring** (probably not needed: GitHub now runs only a second check on
   main and emulator runs on demand; ~570 of 2,000 used in November so far, most of it before the night shift).
   - [ ] A (recommended): stay on GitHub Free.
   - [ ] B: a small monthly budget for extra minutes ($0.006 a minute, e.g. a $5 cap).
   - [ ] C: GitHub Pro (~$4 a month, 3,000 minutes).
   - Decide by 11 Dec; nothing waits for it.
4. **Exact GitHub minutes in the reports** (now an estimate from the runs): type once in Terminal
   `gh auth refresh -h github.com -s user` (a browser page asks you to approve).
   - [ ] A (recommended): yes, once.
   - [ ] B: keep the estimate.

## Database versions
- v31 = Step 52 (pictures), merged 27 Nov 2026.
- v32 = 52c (moved starts next to read pictures), RESERVED.
- Only one database-changing item at a time.

## The list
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
5. [night] 52c, start moves next to read pictures (docs/plan-step-52c.md), database v32 (reserved), additive, with a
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
