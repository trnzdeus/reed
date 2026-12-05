# The weekend run (from Sat 5 Dec 2026 until Mon 06:30)

Terry gave the Mac to Reed for the weekend: `tools/night.sh --until "Mon 06:30"` works through docs/todo.md "The list"
top to bottom, unattended, and ends with a clean Mac before Monday. This file holds the caps and the weekend rules; how
the run itself behaves is in tools/night.sh's header and CLAUDE.md "Night shift".

## Time caps (also written into each item as "Cap Nh"; night.sh reads them)
| Item | Cap | Why that size |
|---|---|---|
| R1 Diagnose Razorblade Tears | 4 h | the listening check over 47 tracks + two code traces, no app code |
| R2 Safety fixes | 4 h | two rules, unit + emulator tests, the five floors |
| R3 Listening check in Reed (+ 52d part 2) | 6 h | the biggest: matcher, engine stage, maybe a DB version, background re-check |
| R4 Re-check and hand over | 3 h | tests, docs, release notes, the phone message |
| W5 Watchdog: one reused issue | 2 h | one workflow + night.sh closing it |
| W6 52c picture starts | 5 h | a DB version, migration test, TEST 51 |
| W7 The rest of 52d | 5 h | the contents fix and its book checks |
| W8 52b picture moment | 5 h | UI to the prototype v14 look, screenshots |
| W9a Polish round | 5 h | several small UI fixes |
| W9b Part F landmarks | 5 h | redesign + tuning set + floors |
| W9c Older Android (API 26) | 3 h | a new AVD, the tests, small fixes |
| W9d Baseline Profile | 4 h | the profile, R8 check |
| W10 Sync problem reports | 6 h | plan, DB, UI, logging, export, fetch tool |
| W11 Final re-test | 4 h | everything on main, the GitHub emulator job once |
Total ~61 h of caps for ~43 h of weekend: the run won't finish everything; it goes in this order, and Claude's usage
limits (the run waits for each reset) will take a good share of the time.

## Weekend rules (on top of docs/prompts/night.md and docs/plan-razorblade.md)
- Razorblade Tears and Dawnshard are local only: never committed or uploaded; never any book text in an issue, comment,
  PR, commit message or any log that leaves the Mac (chapter numbers, titles, times, scores and counts are fine).
- testdata/ is read-only; local notes go to local/ (git-ignored, refused by the copyright guard).
- Never the phone: every adb call targets the emulator (tools/emulator-serial.sh). tools/release.sh and
  tools/fetch-reports.sh only when Terry types them.
- Heavy settings are allowed (tools/gradle-heavy.sh, the Mac emulator), one heavy thing at a time: never the emulator,
  the speech model and a big Gradle build together. night.sh runs tools/mac-check.sh between items (and free-memory.sh
  plus a 5-minute wait when the Mac is swapping).
- GitHub Actions minutes: `tools/minutes.sh` before each push; keep at least 400 minutes for the rest of the month (if
  fewer than ~600 are left, batch merges and push less often). The GitHub emulator job runs ONCE, in W11.
- Settings are tuned on tuning material only; sentence IDs never change; every DB change gets a new version, a migration
  test and a pinned backup. Merge only when all tests pass and every book stays at or above its floor; otherwise leave
  the branch unmerged and say why.
- Never wait for Terry: what needs him goes on "Needs Terry" (docs/reports/<date>-needs-terry.md, shown at the top of
  the weekend issue); each easy-to-undo choice on "Choices I made" (docs/reports/<date>-choices.md: the choice, the other
  option, a one-line way to switch).

## Estimate (5 Dec)
Likely by Monday: R1, R2, R3 (perhaps in parts), R4, W5. Possible: W6, W7. Unlikely this weekend: W8–W11 (they stay
first in the list for the next nights).
