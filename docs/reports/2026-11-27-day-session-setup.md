# Reed setup report, 27 Nov 2026 (18:15–18:35, Mac, quiet mode): your answers + the optional day session

**Done:** your four answers are recorded; the optional day session (`tools/day.sh`) is built, tested and merged
(3810aa7); CI on main passed.
**Waiting:** nothing. The day session stays off unless you start it.
**Does Terry need to do anything?** Only start the night run tonight: `tools/night.sh 5`.

## 1. Done
- **Your answers** (docs/todo.md "Answered", docs/decisions.md, CLAUDE.md): no automatic start (by hand for a week, then
  revisit); 5 hours a night for the first week; GitHub Free, decided again in two weeks; minutes stay an estimate (the gh
  login isn't widened).
- **eb1a6f8: the optional day session.**
  - `tools/day.sh H` (default 3 h) and `tools/day.sh stop`; one headless Claude run per item with docs/prompts/day.md.
  - It writes a [night] item's code on its branch, lets GitHub test it ("[ci]" in the commit), marks it "BUILT by day",
    never merges. The next night checks and merges that first, and its report says what the day did.
  - Light: no emulator, adb, device tests, heavy Gradle or Python AI (refused by the tool rules, not only asked); one
    quick compile only when `tools/mac-check.sh --room` (back again) says yes.
  - Memory checked every minute: "warning" pauses Claude until normal; "critical" stops the session.
  - Always ends cleanly: unfinished work pushed on its branch, main up to date, `tools/free-memory.sh`.
  - A night run stops a running day session before it starts.
- **ci.yml** also runs on branch pushes whose newest commit says "[ci]"; other branch pushes start nothing.

**Proof it works:**
- `tools/day.sh --test-pause` (fake memory readings): paused at "warning" (the job's state T), resumed at "normal" (S),
  stopped cleanly at "critical".
- `tools/day.sh --dry-run`: `git status` and `--room` allowed; `adb devices` and `sudo` refused; the loop stopped; the
  wind-down left nothing Reed-related running.
- `tools/day.sh stop` during a test: stopped cleanly in 6 s.
- CI on main (run 46003033082): green.

## 2. Needs your input
Nothing.

## 3. Problems found and how they were solved
- **The first pause test ended at once:** the "stop 5 minutes early" rule fired in a 2-minute test. Fix: smaller margins
  in test mode only.
- **A test run switched my working copy to main**, and its fake-memory timers kept running into the next test. Fix: test
  runs never touch git now, and the timers are stopped at the end. Nothing was lost.

## 4. Process corrections
- The day session is part of the night-shift setup, as you meant; it is off by default.

## 5. Health
- CI on main: green. Disk 230 GB free; memory 53% free, swap 216 MB; nothing Reed-related running.
- Not yet proven: a real "[ci]" branch run (the first day session will show it; it costs ~5 GitHub minutes).

## 6. Next
- Tonight: `tools/night.sh 5` takes item 3 (the contents fix).
- A day session only when you want one: `tools/day.sh 3`.

Lesson you can reuse: make the safety rule a hard rule. Telling the day session "don't use the emulator" is a request;
refusing the emulator commands in the tool settings makes it impossible to forget.
