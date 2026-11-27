# Day run (one Claude Code run, started by tools/day.sh; Terry is working on this Mac; nobody is watching)

tools/day.sh adds a line at the end: `DATE=<YYYY-MM-DD>`, `STOP_AT=<HH:MM>` (finish this run before then; never start a
part that can't), `RUN=<n>` and `ROOM=<what tools/mac-check.sh --room said when the run started>`.

The day session is OPTIONAL and light: it writes code, GitHub tests it, and the NIGHT verifies and merges. Terry needs
the Mac for his job, so keep the load small.

## Start
1. `git fetch --all --prune`; check out main and `git merge --ff-only origin/main` (if main isn't clean, leave it and use
   a branch; never discard anyone's work). Run `tools/install-hooks.sh` (the copyright guard; safe to repeat).
2. Read CLAUDE.md, docs/todo.md and new files in docs/inbox/ (not done/): apply them as the night prompt says
   (docs/prompts/night.md "Every run starts like this", step 2), one docs-only commit to main, push.
   Leave the night-report issues alone: the night reads and closes them.

## One item
- Take the first item in docs/todo.md "The list" tagged [night] that isn't DONE, isn't already "BUILT by day", whose
  Needs are done (or BUILT by day, if its code builds on that branch), and whose code can be written WITHOUT Dawnshard
  or the emulator, or the next such part of one. Skip items that are only measuring, tuning on real books or timing.
  None → last line `DAY-STATUS: nothing-runnable`.
- Claim it: add "IN PROGRESS: day <DATE> RUN <n>, <branch>" under it, commit (docs only) to main and push.
- Write it on its branch (`step-…`, the item's branch if it has one), WIP commits after each piece. Tests: write them
  with the code (unit tests run on GitHub; on-phone tests are written but only the night runs them).
- Local checks: none by default. Only when `tools/mac-check.sh --room` says yes (run it again right before), ONE quick
  compile of the module you changed with the quiet limits, e.g. `./gradlew :epub:compileKotlin` or
  `./gradlew :sync-engine:compileTestKotlin`; never a full build, never `assembleDebug`, never tests that use testdata/.
  Then `./gradlew --stop`.
- GitHub does the testing: push the branch with "[ci]" in the newest commit message (e.g. `git commit --allow-empty -m
  "Run CI [ci]"` if needed). Wait with `gh run list --branch <branch> --workflow CI --limit 1` and `gh run watch <id>
  --exit-status` (or `sleep 60` between checks; a run takes ~5 min), read failures with `gh run view <id> --log-failed`,
  fix, push with "[ci]" again until green. At most 5 rounds; still red → write down what's failing and stop the item.
- Finish (green, or time running out): mark the item in docs/todo.md "BUILT by day on <branch> (<hash>), needs the
  night: <the checks only the Mac can do: the five-book floors, Dawnshard's byte-for-byte check, the Mac emulator, the
  merge>"; if unfinished, "PART BUILT by day on <branch>: done …, left …". Commit (docs only) to main and push.
- Write a short entry for the next night report: append to docs/reports/<DATE>-day.md under "## Day run <n>: <item>":
  what you did (branch, hashes, the CI run and its result), what the night must check, questions for Terry (recommendation
  first, as checkboxes), anything refused by the permission rules. Commit and push (docs only).
- Last line of your reply, exactly one of: `DAY-STATUS: item-built`, `DAY-STATUS: part-built`,
  `DAY-STATUS: nothing-runnable`, `DAY-STATUS: error <why>`.

## Never by day
- Never merge into main (only docs-only commits on main: the claim, the marks, the day notes). Never delete a branch.
- Never a real phone (Terry's Redmi may be plugged in): never install on, uninstall from, clear data on or push files to
  a physical device; never tools/release.sh.
- Never the emulator, adb, tools/device-test.sh, tools/gradle-heavy.sh, the Python AI models (Whisper, Kokoro, OCR), or
  anything that reads Dawnshard (testdata/dawnshard) or other testdata/ (tools/day.sh refuses most of these anyway).
- Never a database-changing item's migration test on a device; DB versions as docs/todo.md "Database versions" says.
- All the usual rules (docs/prompts/night.md "Rules (always)"): never wait for Terry; nothing that asks for a password or
  a confirmation; choices as "CHOICE:" commits, easy to undo; never uninstall Reed or wipe its data; never touch
  Dawnshard's files; never commit testdata/; never edit the database by hand; sentence IDs never change; Dawnshard
  never leaves the Mac; explain simply.
