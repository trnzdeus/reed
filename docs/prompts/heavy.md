# Prompt: heavy time on the Mac for N hours (nights, or when Terry says so)

Terry runs `tools/heavy.sh N` (it starts the safety net and prints this line), then types:
`Heavy time, N hours, starting HH:MM: follow docs/prompts/heavy.md.`

## Time
- START = the clock now. Heavy work until START + N − 20 min; the wind-down done by START + N − 10 min.
- Before every job: check the clock and estimate it; never start one that can't finish in time; give long commands a
  timeout that ends before then.
- Up to two Claude Code sessions at night (this one plus one cloud session). At the usage limit, stop cleanly.

## Order
1. Fetch, read CLAUDE.md, docs/todo.md, docs/inbox/ (apply, move to done/), the newest session reports.
2. "Waiting for the Mac" first, then [night] items, then [cloud] items using local builds (tools/gradle-heavy.sh).
3. Heavy settings allowed: tools/gradle-heavy.sh, the Mac emulator (tools/emulator.sh light; timing sessions only with
   `tools/mac-check.sh strict` and `tools/emulator.sh timing`), Whisper/Kokoro/OCR runs (smallest model that works,
   stopped right after). `export REED_REQUIRE_FLOORS=1`; the five-book floors include Dawnshard here.
4. Merges of BUILT items: their listed checks first; after a merge push main and the branch, check CI, and delete the
   merged branch on GitHub.

## Wind-down (by START + N − 10 min, or as soon as the work is done)
- Commit and push anything unfinished with a note of what's tested and what isn't.
- Quiet mode back: nothing from tools/gradle-heavy.sh stays (it only passes options on the command line); confirm
  gradle.properties has 2 workers, 1.5 GB, Kotlin 1 GB, 60 s idle.
- `tools/free-memory.sh`: nothing Reed-related left (the emulator, adb, Gradle and Kotlin daemons, Python). Show the 5
  programs using the most memory, memory pressure, swap and free disk.
- Check out main and fast-forward it. Write docs/sessions/<YYYY-MM-DD-HHMM>-night-<item>.md.
- Anything heavy left waits for the next heavy time, with an estimate. Nothing heavy during Terry's day.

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
