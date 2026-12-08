# Operating plan: running Reed's night and weekend runs

A one-page sheet for Terry. The full rules live in CLAUDE.md ("Night shift") and docs/plan-weekend.md.

## Start a run
- A night: `tools/night.sh 5` (5 hours).
- Until a set time (weekend mode): `tools/night.sh --until "Wed 06:30"`.
- On battery it starts only with at least 50% charge; below 25% it winds down by itself.

## WHILE IT RUNS
```
tools/night-watch.sh      a live progress view in this Terminal window (refreshes every 5 s)
                          Ctrl+C or closing the window ends the VIEW only; the run goes on
tools/night.sh status     one line: what's running, what's next
tools/night.sh pause      park at a safe point and wait   (resume: tools/night.sh resume)
tools/night.sh stop       finish the current step, write the report, make the Mac light
```
From the phone: comment `status`, `pause`, `resume` or `stop` on the GitHub issue "Reed weekend run <date>".

What the live view shows (P1, 8 Dec 2026):
```
Reed weekend run · started Tue 22:28 · stops Wed 06:30
Time   [████░░░░░░░░░░░░░░░░]  about 1 h 32 min used · 6 h 30 min left
Jobs   [████████░░░░░░░░░░░░]  2 of 5 done · 0 blocked
Now    F3 Comic reader: momentum when panning and zooming
       [█████░░░░░░░░░░░░░░░]  about 41 min of its 3 h cap
       step 4 of 7: emulator gesture tests
Next   T2
Last   22:51 F2 done
Health heartbeat 1 min ago · on charger 92% · memory OK
```
- **Jobs** is exact: it counts the [night] items of docs/todo.md with night.sh's own rules (done, blocked, still to go,
  including items added during the run).
- **Time** and the item's **cap** bar say "about": nobody knows in advance how long a fix takes.
- **step k of n** is written by the Claude run itself at every step (tools/night-step.sh).
- Warnings in plain words when they apply: on battery, waiting for Claude's usage limit to reset, paused, a heartbeat
  older than 15 minutes, a stop on its way. With no run going it says when the last one ended, why, and the report's link.
- It only reads files on the Mac (no network) and uses about 1 ms of CPU per refresh.

## After a run
- The report arrives as a GitHub issue "Reed night report <date>" (or "Reed weekend report <date>"): tick boxes or
  comment to answer; the next run reads them.
- The log: ~/Library/Logs/reed-night-<date>.log.
