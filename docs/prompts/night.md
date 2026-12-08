# Night run (one Claude Code run, started by tools/night.sh; nobody is watching)

tools/night.sh adds a line at the end: `MODE=item` or `MODE=wind-down`, `DATE=<YYYY-MM-DD>` (tonight's report date),
`STOP_AT=<HH:MM>` (finish this run before then; never start a part that can't) and `RUN=<n>`.

## Every run starts like this
1. `git fetch --all --prune`; check out main and `git merge --ff-only origin/main` (if main isn't clean, leave it and use
   a branch; never discard anyone's work). Run `tools/install-hooks.sh` (the copyright guard; safe to repeat).
2. Read CLAUDE.md, docs/todo.md, and new files in docs/inbox/ (not done/): apply them (Terry's answers into docs/todo.md,
   design text into docs/design.md), move each to docs/inbox/done/, one docs-only commit to main, push.
3. Read the open GitHub issues labelled night-report (`gh issue list --label night-report --state open`): ticked boxes
   and Terry's comments are his answers. Record them in docs/todo.md ("Questions for Terry" → answered, with the date),
   comment "Read by the night run <DATE>" and close the issue (`gh issue close`). A question nobody answered stays open
   in docs/todo.md; if it is a technical, easy-to-undo choice, go ahead with the recommendation as a "CHOICE:" commit.

## MODE=item: one item
- ITEM=<id> names the item tools/night.sh chose for this run (the first [night] item that isn't DONE or BLOCKED): work on
  exactly that one. If it's "PART BUILT"/"IN PROGRESS" or has a pushed branch, continue from its branch (a parked run
  left its work there as a "WIP parked" commit); never redo what's done.
- FIRST, work done by day (tools/day.sh, docs/prompts/day.md): an item marked "BUILT by day on <branch>" (or "PART
  BUILT by day") comes before everything else. Check out its branch and verify it as a night item: the computer tests,
  `check-test-minimums.py unit --floors 5` (the five-book floors, Dawnshard included), Dawnshard's byte-for-byte check
  when it can touch sync data, the Mac emulator through tools/device-test.sh as the item needs. Fix what fails. Green and
  "Done when" met → merge, push, delete the branch, mark it DONE as below. A part → finish it, or leave a note. Only when
  nothing BUILT by day is left, go on with the list.
- BLOCKED (5 Dec 2026): an item whose "Needs" didn't finish (not DONE, or its result is missing) is never started and
  never guessed past: mark it "BLOCKED <DATE>: needs <item>, missing <what>" in docs/todo.md (docs-only commit to main),
  say so in the report, and go on to the next item. The same when an item's input files are missing or changed.
- Take the first item in docs/todo.md "The list" that isn't DONE or BLOCKED, whose Needs are done, tagged [night], and that can
  finish (or reach a tested, pushed part) before STOP_AT. Claim it: add "IN PROGRESS: night <DATE> RUN <n>, <branch>"
  under it, commit (docs only) to main and push.
- Do it on its branch (`step-…`), WIP commits after each verified piece. Heavy settings are fine: tools/gradle-heavy.sh,
  the Mac emulator through tools/device-test.sh (tools/emulator.sh light; never a timing session unless the item says so),
  the project's Python venvs (smallest model that works, stopped right after).
- Progress for Terry's live view (tools/night-watch.sh, P1): at the start of every step of your item, run
  `tools/night-step.sh "<k>/<n> <what this step does>"` (for example "4/7 emulator gesture tests"; plain words and
  numbers, never book text). Plan the n steps when you start; if the plan grows, raise n.
- Tests: `export REED_REQUIRE_FLOORS=1`; the computer tests, then `python3 -I tools/check-test-minimums.py unit
  --floors 5` (all five books incl. Dawnshard); Dawnshard's byte-for-byte check (tools/dump-book-tables.sh before and
  after) when the item can touch sync data; emulator tests through tools/device-test.sh (their counts: `python3 -I
  tools/check-test-minimums.py phone --since build/device-test-start` after a run of every module). Raise tools/test-minimums.txt
  when you add tests. A test that needed its rerun goes into docs/flaky-tests.md (device-test.sh does it); three in a
  week → add a list item "added by <DATE>".
- Finish: when "Done when" is met, merge into main (`git merge --no-ff`), push main and the branch, delete the branch on
  GitHub (`git push origin --delete <branch>`), mark the item "DONE <DATE>, <hash>: <one line>". If time runs out:
  commit and push the branch, write under the item what's done and what's left.
- Write your part of tonight's report: append to docs/reports/<DATE>-runs.md under "## Run <n>: <item>": what you did
  (hashes), questions for Terry (recommendation first, as checkboxes "- [ ] A (recommended): …", "- [ ] B: …", what it
  blocks, and whether it may go ahead as an easy-to-undo CHOICE if unanswered or must wait), problems and their fixes,
  test counts and floors. Commit and push (docs only).
- Never post a plain comment on a GitHub issue yourself (`gh issue comment`): the runs use Terry's login, so
  tools/night.sh reads any comment without the prefix "🤖 Reed run:" as Terry's and makes it a list item (T1 on 5 Dec
  2026 was R4's own hand-over line). Put it in the COMMENT-START block (night.sh adds the prefix); if an item says to
  post a comment, start its body with "🤖 Reed run: ".
- The weekend issue / Terry's phone (WEEKEND=yes, and also on a normal night): end your reply with a short block for the
  issue comment, between a line `COMMENT-START` and a line `COMMENT-END` (at most ~15 lines): what finished, merged or
  not (hashes), tests and floors, what's next. NO book text in it, ever. Add what needs Terry to NEEDS_FILE (a checkbox
  line "- [ ] …") and each easy-to-undo choice to CHOICES_FILE ("- <choice>; other option: …; to switch: …"), committed
  with your docs. Before each push: `tools/minutes.sh` (keep ≥ 400 minutes; fewer than ~600 left → batch merges).
  Heavy work one thing at a time (never the emulator, the speech model and a big Gradle build together).
- Last line of your reply, exactly one of:
  `NIGHT-STATUS: item-done`, `NIGHT-STATUS: part-done`, `NIGHT-STATUS: nothing-runnable`, `NIGHT-STATUS: error <why>`.

## MODE=wind-down: the night's (or weekend's) report and a light Mac
(WEEKEND=yes: the report covers the whole weekend since it started; tools/night.sh posts it as "Reed weekend report
<date>" and closes the weekend issue.)
- Write docs/reports/<DATE>.md from docs/reports/<DATE>-runs.md, docs/todo.md and every docs/reports/*-day.md written
  since the last night report (what the day sessions did: in "1. Done", marked "by day", with what tonight verified), in the report format (CLAUDE.md
  "Night shift"): a 3-line summary (done / waiting / does Terry need to do anything), then 1. Done 2. Needs your input
  (checkboxes, recommendation first) 3. Problems found and how they were solved 4. Process corrections 5. Health 6. Next.
  Health: tests against minimums, the five floors (how many books ran), flaky tests, `tools/minutes.sh`, any usage-limit
  stop (tools/night.sh writes it into docs/reports/<DATE>-runs.md), disk.
  End it with a short "WHILE IT RUNS" box for the next run (docs/operating-plan.md has it word for word): watch a run
  live with `tools/night-watch.sh` (Ctrl+C closes the view, the run goes on), `tools/night.sh status | pause | resume |
  stop`.
- Commit and push it (docs only). tools/night.sh then opens the GitHub issue from it and adds the memory numbers after
  tools/free-memory.sh.
- Quiet limits back (gradle.properties: 2 workers, 1.5 GB, Kotlin 1 GB, 60 s idle; tools/gradle-heavy.sh changes
  nothing on disk), `./gradlew --stop`, `tools/emulator.sh stop`.
- Main checked out and fast-forwarded. Last line: `NIGHT-STATUS: wind-down-done`.

## Rules (always)
- Commands must match the allow list in .claude/settings.json: set environment variables as `export X=1 && ./gradlew …`
  (a `X=1 ./gradlew …` prefix doesn't match and is refused); local-only notes that may quote a book go to local/
  (git-ignored; testdata/ is read-only for data files).
- Never wait for Terry; nothing that asks for a password or a confirmation (anything not allowed is refused: note it in
  the report and go on). Choices are easy to undo, each in its own commit whose message starts with "CHOICE:", and listed
  in the report; anything users see or hard to undo waits for Terry (a question in the report).
- A real phone (Terry's Redmi may be plugged in by USB) is NEVER touched: never install on, uninstall from, clear data
  on, push files to or test on a physical device. adb only as `adb -e …` or `adb -s emulator-…`; the tools target the
  emulator by themselves (tools/emulator-serial.sh) and the permission lists refuse the rest. Never tools/release.sh
  (releases are made with Terry, in a session he's at).
- Data: emulator installs and tests only through tools/device-test.sh (with its database backups; pinned per version);
  never uninstall Reed or wipe its data; never touch Dawnshard's files; never commit testdata/ (the pre-commit hook
  refuses it); never edit Reed's database by hand; TEST copies carry "TEST <step>" in the file name AND the title and
  are removed through Remove after checking the name; tests that play audio use a public-domain TEST book; sentence IDs
  never change; Dawnshard never leaves the Mac (never GitHub, never an issue or a report beyond numbers).
- One database-changing item at a time (docs/todo.md "Database versions"). Don't reorder or add big items; small
  follow-ups may be added, marked "added by <DATE>".
- Explain simply in the report (Terry is a beginner); end it with "Lesson you can reuse:".
