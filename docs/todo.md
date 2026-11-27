# Reed to-do list: work top to bottom

## How to use this list
- **Tags:** [cloud] = a cloud session (or the Mac fallback by day, docs/prompts/day.md). [night] = the Mac in heavy time
  (Dawnshard, the Mac emulator, timing; docs/prompts/heavy.md). [terry] = Terry's decision or hands. [chat] = Claude in
  the Reed chat; its results arrive in docs/inbox/.
- **Which item:** the first one that isn't DONE or claimed, whose "Needs" are done, and that fits the session (its tag,
  and the time left).
- **Claim it first:** add "IN PROGRESS: <cloud|day|night>, <branch>, <YYYY-MM-DD HH:MM>" under it in a docs-only commit to
  main and push; on a conflict fetch, rebase and retry. Never take a claimed item.
- **Finish it:** when its "Done when" is met, mark it "DONE <date>, <hash>: <one-line result>". Or mark it "BUILT on
  <branch>, waiting for the night: <checks>" and copy those checks into "Waiting for the Mac".
- **Big items:** split into parts that each end tested and pushed. Never start a part that can't finish in the time left.
- **Never wait for Terry:** questions go into "Questions for Terry", each with your recommendation, what it blocks, and
  whether it may go ahead as an easy-to-undo CHOICE (technical choices) or must wait (anything users see, anything hard
  to undo).
- **Don't reorder or add big items** without Terry; small follow-ups may be added, marked "added by <session>".
- **Stop** on Terry's "stop", at the end of the time window, at the usage limit, or when nothing runnable is left, and
  finish cleanly (commit, push, tick, session report).

## Questions for Terry
1. **[terry] One line so the reports show exact GitHub minutes** (now an estimate from the runs): in Terminal,
   `gh auth refresh -h github.com -s user` (a browser page asks you to approve). Recommendation: yes, once. Blocks
   nothing (the estimate works). Must wait for you (it's your login).
2. **GitHub minutes plan, after a week of measuring** (about 570 of 2,000 used so far in November). Options: stay on Free;
   a small monthly budget for extra minutes ($0.006 a minute, e.g. a $5 cap ≈ 830 minutes); GitHub Pro (~$4 a month,
   3,000 minutes); or make the repo public (free minutes, but the code is visible to everyone). Recommendation: stay on
   Free for now (cloud sessions run the tests for free; GitHub runs only on main, "[ci]" and "[emulator]"); if a week
   shows more than ~1,600 a month, a $5 budget cap. Not the public repo (Dawnshard never goes there anyway, but the code
   would). Blocks nothing; decide by 4 Dec.
3. **A scheduled cloud session every morning** (Claude Code scheduled tasks), running docs/prompts/cloud.md, so you don't
   start it. Recommendation: yes once item 1 below works: weekdays at 09:00 IST, one session (your usage is shared with
   work, so it ends at the usage limit and the next day picks up). Blocks nothing. Must wait for you (your account).
4. **An automatic night heavy run on the Mac via launchd** (only when plugged in, lid open and idle 30+ min; runs
   docs/prompts/heavy.md with the safety net built in).
   - Permission mode: it runs with nobody watching, so it needs Claude Code's non-interactive mode with an allowlist
     (accept edits + only Reed's own tools, git, gh and Gradle allowed), NOT "skip all permissions".
   - Risks: anything heavy left running in the morning (the safety net and tools/free-memory.sh stop it); a Mac that
     sleeps mid-run (caffeinate; the emulator froze twice when the Mac slept); usage at night competing with a cloud
     session (one cloud session at most at night).
   - One-time steps for you: approve the allowlist once in Claude Code's settings; run `tools/night.sh --install` (to be
     written, like sync-laptop.sh's agent); keep the Mac on the charger at night.
   - Recommendation: after a week of manual heavy runs with `tools/heavy.sh N`, when they've gone smoothly. Must wait
     for you.

5. **[terry] Let the folder sync run by itself every 15 minutes.** tools/sync-laptop.sh works (tested 27 Nov: an inbox
   file went to main and main was fast-forwarded), and its launchd agent is installed, but macOS blocks it: the Reed
   folder is in Documents, which macOS's privacy protection keeps from background jobs ("Operation not permitted" in
   ~/Library/Logs/reed-sync.log). Options:
   - (recommended) give ONE dedicated program the access, not all of bash: in Terminal
     `mkdir -p ~/bin && cp /bin/bash ~/bin/reed-sync-bash`, then System Settings → Privacy & Security → Full Disk Access →
     "+" → choose `~/bin/reed-sync-bash` (Touch ID / password); then tell a session "the sync program has access" and it
     points the agent at that program;
   - or move the Reed folder out of Documents (e.g. ~/Code/Reed): no permission needed, but every path and Claude Code's
     project memory for the folder move with it;
   - or leave it: Mac sessions run tools/sync-laptop.sh themselves at their start and end (the prompts say so), so the
     folder still catches up whenever the Mac works.
   Blocks nothing. Must wait for you (macOS asks for your password).

## Waiting for the Mac
(none)

## Database versions
- v31 = Step 52 (pictures), merged 27 Nov 2026.
- v32 = 52c (moved starts next to read pictures), RESERVED.
- Only one database-changing item at a time.

## The list
0. [cloud] This setup (test pack, model mirror, CI that can't lie, reports, prompts, folder sync). DONE 27 Nov 2026 by
   the Mac session (docs/sessions/2026-11-27-1603-day-setup.md).
1. [terry] Cloud environment "Reed" set up: the Claude GitHub App on trnzdeus/reed only; setup script
   `tools/cloud-setup.sh`; Custom network domains (CLAUDE.md "Sessions"). Done when the first cloud session runs
   tools/cloud-setup.sh and the computer tests pass.
2. [terry] Reed folder connected to the Reed chat. DONE 27 Nov 2026.
3. [cloud] 52d part 1, the contents fix (docs/plan-step-52d.md: nested story lists under a title page; page-number lists
   never make sections). Branch step-52d-chapters. Done when the unit tests, the five books' chapter tests, the four floors
   and Just So Stories (12 of 12 files paired) pass and it's pushed; Mac checks listed in "Waiting for the Mac".
4. [cloud] 52d part 2: re-find later chapters with the picture pass's decisions plus spoken chapter titles (on all books
   once measured). Needs 3. Done when TEST 51 gets all 13 chapters right, the same checks pass, and an "[emulator]" run
   is green.
5. [night] 52d Mac checks and merge: Dawnshard's floors and its byte-for-byte check (tools/dump-book-tables.sh), then
   merge. Needs 4.
6. [cloud] 52c, start moves next to read pictures (docs/plan-step-52c.md), database v32 (reserved), additive, with a
   migration test; no extra re-align after a moved start at first (Terry, 27 Nov). Branch step-52c-starts. Needs 4 (it
   may run at night alongside 5); rebase onto main after 5 merges. Done when the tests, the four floors (none worse),
   TEST 51 and an "[emulator]" run are green.
7. [night] 52c Mac checks and merge: rebase if needed, its tests, Dawnshard's floors and byte-for-byte check, the Mac
   emulator migration 31 → 32 (pinned backup first: ~/.reed-backups-pinned), then merge. Then delete
   ~/reed-step52-rollback/. Needs 5 and 6.
8. [terry][chat] 52b look: Terry confirms the picture moment in the prototype ("Hear the picture"); Claude in the chat
   writes its design.md section into docs/inbox/.
9. [cloud] 52b build per docs/design.md, with an "[emulator]" run and screenshots as artifacts. Needs 7 and 8. Merge only
   after Terry has seen the screenshots.
10. [chat][terry] Fold8 big-screen layouts mockup: the wide inside screen; the cover screen = the phone layout; tabletop
    posture; comics' two-page spreads; every screen at any size, in either orientation and in split screen. Terry
    confirms.
11. [cloud] Fold8 layouts build, in parts; folding keeps the place, playback, open panel and selection. Checks:
    "[emulator]" runs with a foldable profile and an Android 17 image; a [night] look on the Mac's foldable emulator
    before the last merge. Needs 10.
12. [chat][terry] Polish mockup round: Find in this book, badge legibility on light covers, a Credits and licences screen,
    clean chapter titles (numbering that skips front matter), and the default for "How should Reed prepare your books?"
    (Automatic or "I'll pick").
13. [cloud] Polish build from 12, in parts. Needs 12.
14. [night] Part F: landmarks still let 3–17% of clips shifted by ±20 s through (docs/decisions.md). Redesign, tuned on
    Dawnshard's tuning set only; five-book floors.
15. [cloud] Older-Android check: a GitHub emulator run on the Redmi's Android version (12); fix what breaks.
16. [cloud] Baseline Profile once the screens are final (include the :archive helper's start path); generated on
    GitHub's emulator, or [night] on the Mac if that fails. Needs 11 and 13.
17. [night] Final re-test of all books and one whole-app timing session (fresh restart, the watchdog).
18. [terry] Phone round: the Redmi and the Fold8, docs/phone-checklist.md item by item; fix what it finds.

Optional, for Terry to decide later: onnxruntime memory trim.
