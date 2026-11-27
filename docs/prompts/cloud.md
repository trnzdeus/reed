# Prompt: a Reed cloud session (Claude Code on Anthropic's machines, environment "Reed")

Terry types: `Follow docs/prompts/cloud.md.` (or a scheduled task does)

## Start
1. `git fetch --all`; check out main and pull. Read CLAUDE.md, docs/todo.md, new files in docs/inbox/ (apply them:
   answers into docs/todo.md, design text into docs/design.md; move each to docs/inbox/done/; one docs-only commit), and
   the newest 3 files in docs/sessions/.
2. `tools/cloud-setup.sh` (SDK, NDK, hooks, CMUdict), then `tools/fetch-testpack.sh`. If the test pack can't be
   downloaded, use the committed fallback (CLAUDE.md "Sessions: cloud, Mac and GitHub") and say so in the report.
3. `export REED_REQUIRE_FLOORS=1` for the whole session (missing floor data is a failure, not a skip).
4. Usage: by day this is the ONLY Claude Code session (Terry's usage is shared with his work). At the usage limit, stop
   cleanly (commit, push, report) so the next session picks up.

## Work
- Take [cloud] items from docs/todo.md under its rules ("How to use this list"): claim first (docs-only commit to main),
  work on the item's branch, split big items into parts that each end tested and pushed.
- Tests before every push: the computer tests (`./gradlew :sync-engine:test :epub:test :data:testDebugUnitTest
  :speech:testDebugUnitTest :archive:testDebugUnitTest :app:testDebugUnitTest`), then
  `python3 -I tools/check-test-minimums.py unit --floors 4` (the four floors and TEST 51 run here, free). Raise
  tools/test-minimums.txt when you add tests.
- GitHub only when it adds something: "[emulator]" in a commit message for on-phone tests (at most ~3 a day), "[ci]" or
  "[floors]" only when a second opinion is needed. Read results with `gh run view`.
- After each item: a two-line update in the conversation (what's done, what's next).
- Items that need the Mac (Dawnshard, the Mac emulator, timing): mark them "BUILT on <branch>, waiting for the night:
  <checks>" and copy the checks into "Waiting for the Mac".

## End
Commit and push everything; tick or update docs/todo.md; write docs/sessions/<YYYY-MM-DD-HHMM>-cloud-<item>.md in the
report format (CLAUDE.md "Sessions": a 3-line summary, then the 8 headings).

## Rules for every session (unattended)
- Never wait for Terry: no questions, no plan mode, no waiting for a yes. Questions go into docs/todo.md "Questions for
  Terry", each with your recommendation, what it blocks, and whether it may go ahead as an easy-to-undo CHOICE.
- Never run anything that asks for a password or a confirmation (sudo, admin installers, interactive prompts); use
  non-interactive flags.
- Choices: easy to undo, each in its own commit whose message starts with "CHOICE:", listed in the report. Anything users
  see, or hard to undo: build the option that is easiest to switch later, or wait (a question).
- Data rules: emulator installs and tests only through tools/device-test.sh (with its backups); never uninstall Reed or
  wipe its data; never touch Dawnshard's files; never commit testdata/ (the pre-commit hook refuses it); never edit
  Reed's database by hand; TEST copies carry "TEST <step>" in the file name AND the title and are removed through Remove
  after checking the name; tests that play audio use a public-domain TEST book; sentence IDs never change; Dawnshard never
  leaves the Mac (never the cloud, never GitHub).
- Small commits; WIP on a branch, never on main until the item is done. Edits to docs/todo.md stay small (claims, ticks):
  fetch, rebase and retry on a conflict.
- One database-changing item at a time (docs/todo.md "Database versions").
- Explain simply in reports; end with "Lesson you can reuse:".
