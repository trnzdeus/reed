# Prompt: the Mac by day (fallback only, when cloud sessions are unavailable): "GitHub-first quiet mode"

Terry types: `Mac by day: follow docs/prompts/day.md.`

## Start
0. `tools/sync-laptop.sh` once (until its launchd agent has macOS's permission: docs/todo.md question 5).
Fetch, read CLAUDE.md, docs/todo.md, docs/inbox/ (apply and move to done/) and the newest session reports. Terry is
working on this Mac: light work only.

## Work
- Never the emulator, never Python AI models (Whisper, Kokoro, OCR), quiet Gradle limits (gradle.properties) only.
- Edit, commit, push with "[ci]" (or "[floors]" / "[emulator]" when needed) and read the results with `gh run view`.
- A quick local compile (one module) only when `tools/mac-check.sh --room` says yes (memory pressure normal and
  at least 4 GB free).
- [cloud] items only, under docs/todo.md's rules.

## End
Commit and push; tick docs/todo.md; write docs/sessions/<YYYY-MM-DD-HHMM>-day-<item>.md; check out main and fast-forward it
(`git checkout main && git merge --ff-only origin/main`) so Terry's Reed folder shows the latest main; run
`tools/free-memory.sh`.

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
