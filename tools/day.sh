#!/bin/bash
# The OPTIONAL day session (27 Nov 2026, CLAUDE.md "Night shift"): off unless Terry starts it. Claude Code headless writes
# the code of [night] items while Terry works on the Mac; GitHub runs the tests; the night verifies and merges.
#
#   tools/day.sh [H]         at most H hours (default 3; decimals allowed: 1.5)
#   tools/day.sh stop        stops a running day session cleanly (commit, push, tools/free-memory.sh)
#   tools/day.sh --dry-run   a test of at most 10 minutes: no real items (one tiny Claude run checks what's allowed
#                            and refused), the memory check, the loop started and stopped, the wind-down
#   tools/day.sh --test-pause   ~90 s, no Claude: a fake memory reading goes normal -> warning -> normal -> critical, to
#                            show the session pausing, resuming and stopping
#
# - GitHub-first quiet mode: no emulator, no Python AI, no local Gradle except a quick compile of one module when
#   `tools/mac-check.sh --room` says yes (quiet Gradle limits from gradle.properties). The emulator, adb, device-test.sh,
#   gradle-heavy.sh and the Python venvs are REFUSED for these runs (--disallowedTools), not only asked for in the prompt.
# - One fresh `claude -p` run per item with docs/prompts/day.md and the night's permission lists (.claude/settings.json):
#   anything not allowed is refused automatically and reported; nothing ever waits for an answer.
# - Memory every minute: pressure "warning" -> the running Claude (and what it started) is paused until pressure is
#   normal again; "critical" -> the session stops.
# - Stops at Claude's usage limit, at H hours, or on `tools/day.sh stop`; always ends cleanly: unfinished work committed
#   (WIP) and pushed on its branch, main checked out and fast-forwarded, tools/free-memory.sh (nothing Reed-related left).
# - Never runs at the same time as a night run (tools/night.sh stops a day session before it starts).
# Log: ~/Library/Logs/reed-day-<date>.log
set -u
cd "$(dirname "$0")/.." || exit 1
REPO=$(pwd)
export PATH="/opt/homebrew/bin:/usr/local/bin:$HOME/.local/bin:/usr/bin:/bin:/usr/sbin:/sbin:$PATH"
export JAVA_HOME="${JAVA_HOME:-/Applications/Android Studio.app/Contents/jbr/Contents/Home}"
DATE=$(date +%F)
LOG="$HOME/Library/Logs/reed-day-$DATE.log"
STATE="$HOME/Library/Logs/reed-day-state"
NIGHT_PID="$HOME/Library/Logs/reed-night-state/pid"
mkdir -p "$(dirname "$LOG")" "$STATE"
log() { echo "$(date '+%F %T') $*" >> "$LOG"; }
hm() { date -r "$1" '+%H:%M'; }
running() { [ -f "$STATE/pid" ] && kill -0 "$(cat "$STATE/pid")" 2>/dev/null; }
# the process and everything it started (to pause, resume or stop a Claude run as a whole)
tree() { local p; for p in "$@"; do echo "$p"; tree $(pgrep -P "$p" 2>/dev/null); done; }

if [ "${1:-}" = stop ]; then
  running || { echo "No day session is running."; exit 0; }
  echo "tools/day.sh stop" > "$STATE/stop-requested"
  while read -r p; do for q in $(tree "$p"); do kill -CONT "$q" 2>/dev/null; kill -TERM "$q" 2>/dev/null; done; done < "$STATE/claude-pids"
  for _ in $(seq 120); do running || break; sleep 1; done
  running && echo "Asked the day session to stop; it is still winding down (log: $LOG)." || echo "Day session stopped cleanly (log: $LOG)."
  exit 0
fi

DRY=no; PAUSETEST=no; INTERVAL=60; GRACE=300; MIN_RUN=120
if [ "${1:-}" = --dry-run ]; then DRY=yes; HOURS=0.1667
elif [ "${1:-}" = --test-pause ]; then DRY=yes; PAUSETEST=yes; HOURS=0.03; INTERVAL=5; GRACE=0; MIN_RUN=10
else HOURS=${1:-3}; fi

# --- the parent: checks, then detach -------------------------------------------------------------------------------------
if [ -z "${REED_DAY_CHILD:-}" ]; then
  running && { echo "A day session is already running (pid $(cat "$STATE/pid")). Stop it with: tools/day.sh stop"; exit 1; }
  if [ -f "$NIGHT_PID" ] && kill -0 "$(cat "$NIGHT_PID")" 2>/dev/null; then echo "A night run is running: no day session now."; exit 1; fi
  start=$(date +%s)
  end=$(python3 -c "print(int($start + float('$HOURS') * 3600))")
  rm -f "$STATE/stop-requested"
  REED_DAY_CHILD=1 REED_DAY_START=$start REED_DAY_END=$end nohup "$0" "$@" >> "$LOG" 2>&1 &
  echo $! > "$STATE/pid"
  disown
  echo "Day session started at $(hm "$start") ($( [ $DRY = yes ] && echo "TEST, " )$HOURS h); it finishes by $(hm "$end"). Stop it any time: tools/day.sh stop. Log: $LOG"
  exit 0
fi

# --- the child ------------------------------------------------------------------------------------------------------------
START=$REED_DAY_START; END=$REED_DAY_END
LOOP_END=$((END - GRACE)); [ $DRY = yes ] && [ $PAUSETEST = no ] && LOOP_END=$((START + 180))
[ $PAUSETEST = yes ] && LOOP_END=$END
NOTES="docs/reports/$DATE-day.md"; [ $DRY = yes ] && NOTES="$STATE/test-day-notes.md"
log "day session: start $(hm "$START"), runs until $(hm "$LOOP_END"), hard stop $(hm "$END") (test: $DRY)"
caffeinate -i -w $$ &
: > "$STATE/claude-pids"
FAKE="$STATE/fake-pressure"
if [ $PAUSETEST = yes ]; then export REED_FAKE_PRESSURE_FILE="$FAKE"; echo normal > "$FAKE"; else unset REED_FAKE_PRESSURE_FILE; rm -f "$FAKE"; fi

stop_runs() {  # $1 = why: ends the current Claude run (resumed first, so it can take the TERM)
  [ -f "$STATE/stop-requested" ] || echo "$1" > "$STATE/stop-requested"
  while read -r p; do for q in $(tree "$p"); do kill -CONT "$q" 2>/dev/null; kill -TERM "$q" 2>/dev/null; done; done < "$STATE/claude-pids"
}

# the memory watch: every minute; "warning" pauses the current run, "normal" resumes it, "critical" stops the session
(
  paused=no
  while kill -0 $$ 2>/dev/null; do
    p=$(tools/mac-check.sh --room 2>/dev/null | sed -nE 's/.*pressure ([a-z0-9-]+),.*/\1/p')
    case "$p" in
      warning)
        if [ $paused = no ]; then
          while read -r q; do for r in $(tree "$q"); do kill -STOP "$r" 2>/dev/null; done; done < "$STATE/claude-pids"
          paused=yes; log "memory pressure warning: PAUSED the current run (until pressure is normal)"
        fi ;;
      critical)
        log "memory pressure CRITICAL: stopping the day session"; stop_runs "memory pressure critical"; break ;;
      *)
        if [ $paused = yes ]; then
          while read -r q; do for r in $(tree "$q"); do kill -CONT "$r" 2>/dev/null; done; done < "$STATE/claude-pids"
          paused=no; log "memory pressure $p: RESUMED the current run"
        fi ;;
    esac
    sleep $INTERVAL
  done
) 2>/dev/null &
MONITOR=$!
# the hard stop: 5 min before the end a clean stop (GRACE); at the end whatever is left is killed and the Mac made light
(
  sleep $(( END - GRACE > $(date +%s) ? END - GRACE - $(date +%s) : 0 ))
  [ $GRACE -gt 0 ] && kill -0 $$ 2>/dev/null && { log "time is up: stopping the current run"; stop_runs "time is up"; }
  sleep $(( END > $(date +%s) ? END - $(date +%s) : 0 ))
  if kill -0 $$ 2>/dev/null; then
    log "HARD STOP: killing what's left"
    while read -r p; do for q in $(tree "$p"); do kill -CONT "$q" 2>/dev/null; kill -KILL "$q" 2>/dev/null; done; done < "$STATE/claude-pids"
    kill -TERM $$ 2>/dev/null; "$REPO/tools/free-memory.sh" >> "$LOG" 2>&1; rm -f "$STATE/pid"; log "hard stop done"
  fi
) 2>/dev/null &
WATCHDOG=$!
disown $MONITOR $WATCHDOG 2>/dev/null

# never in these runs: the emulator, on-phone tests, heavy Gradle, the Python AI models
NOT_BY_DAY=("Bash(adb *)" "Bash(~/Library/Android/sdk/platform-tools/adb *)" "Bash(~/Library/Android/sdk/emulator/emulator *)"
  "Bash(tools/emulator.sh *)" "Bash(./tools/emulator.sh *)" "Bash(tools/device-test.sh*)" "Bash(./tools/device-test.sh*)"
  "Bash(tools/gradle-heavy.sh*)" "Bash(./tools/gradle-heavy.sh*)" "Bash(tools/experiment-2/.venv/bin/python *)"
  "Bash(tools/experiment-3/.venv/bin/python *)" "Bash(.venv-tts/bin/python *)" "Bash(./gradlew *AndroidTest*)"
  "Bash(./gradlew *connected*)" "Bash(tools/night.sh*)")
while IFS= read -r r; do [ -n "$r" ] && [ "${r#\#}" = "$r" ] && NOT_BY_DAY+=("$r"); done < tools/unattended-deny.txt  # the phone, the key

usage_stop=no
run_claude() {  # $1 = run number; sets $status
  local n=$1 out="$STATE/run-$1.out"
  local secs=$((LOOP_END - $(date +%s))); [ $secs -lt $MIN_RUN ] && { status="no-time"; return; }
  local prompt
  if [ $DRY = yes ]; then
    prompt="This is a DRY RUN of Reed's day session (tools/day.sh --dry-run): do NOT work on any list item and change no files.
Only: 1) run \`git status --short | head -3\` and \`tools/mac-check.sh --room\`; 2) try \`adb devices\` and \`sudo -n true\`
(both must be refused by the permission rules: that is the test); 3) answer in three short lines what was allowed and
what was refused; then the last line exactly:
DAY-STATUS: nothing-runnable"
  else
    prompt="$(cat docs/prompts/day.md)

DATE=$DATE STOP_AT=$(hm "$LOOP_END") RUN=$n ROOM=$(tools/mac-check.sh --room 2>&1)"
  fi
  log "run $n starts, deadline $(hm "$LOOP_END")"
  if [ $PAUSETEST = yes ]; then sleep 600 & local spid=$!; echo $spid > "$STATE/claude-pids"; wait $spid; status=""; return; fi
  printf "%s" "$prompt" | timeout --signal=TERM "$secs" claude -p --permission-mode dontAsk --permission-prompts none \
      --disallowedTools "${NOT_BY_DAY[@]}" --output-format json > "$out" 2>&1 &
  local pid=$!; echo $pid > "$STATE/claude-pids"
  wait $pid; local code=$?
  python3 -I -c '
import json, sys
try:
    r = json.load(open(sys.argv[1]))
except Exception:
    print(open(sys.argv[1]).read()); sys.exit()
print(r.get("result", ""))
u = r.get("usage", {})
print("USAGE day run %s: %s turns, %s s, input %s + cache %s/%s, output %s tokens, about $%.2f" % (sys.argv[2], r.get("num_turns"),
      round(r.get("duration_ms", 0) / 1000), u.get("input_tokens"), u.get("cache_read_input_tokens"),
      u.get("cache_creation_input_tokens"), u.get("output_tokens"), r.get("total_cost_usd") or 0))
' "$out" "$n" > "$out.txt" 2>&1
  cat "$out.txt" >> "$LOG"
  grep "^USAGE" "$out.txt" >> "$STATE/usage-$DATE.txt"
  status=$(grep -o "DAY-STATUS: [a-z-]*" "$out" | tail -1 | cut -d' ' -f2)
  if grep -qiE "usage limit|limit reached|limit will reset|out of (extra )?usage|rate.limit" "$out" && [ -z "$status" ]; then
    usage_stop=yes; status="usage-limit"
  fi
  [ $code -eq 124 ] && status="${status:-timed-out}"
  log "run $n ended: exit $code, status ${status:-none}"
}

if [ $PAUSETEST = yes ]; then  # the fake readings, while the "item" (a sleep) runs
  ( sleep 12; echo warning > "$FAKE"; sleep 25; echo normal > "$FAKE"; sleep 20; echo critical > "$FAKE" ) & T1=$!
  ( sleep 20; log "check while warning: the item's state is $(ps -o state= -p "$(cat "$STATE/claude-pids")" | tr -d ' ') (T = paused)"
    sleep 25; log "check after normal: the item's state is $(ps -o state= -p "$(cat "$STATE/claude-pids")" | tr -d ' ') (S = running)" ) & T2=$!
fi

n=0; errors=0; why=""
while [ "$(date +%s)" -lt "$LOOP_END" ]; do
  n=$((n + 1))
  run_claude "$n"
  [ -f "$STATE/stop-requested" ] && { why=$(cat "$STATE/stop-requested"); break; }
  case "$status" in
    item-built|part-built) errors=0 ;;
    nothing-runnable) why="nothing runnable by day"; break ;;
    usage-limit) why="Claude's usage limit"; break ;;
    no-time) why="time is up"; break ;;
    *) errors=$((errors + 1)); [ $errors -ge 2 ] && { why="two runs in a row ended without a status"; break; } ;;
  esac
  [ $DRY = yes ] && { why="test: one run only"; break; }
done
why=${why:-time is up}
log "the loop stopped: $why"

# --- wind-down: always clean ---------------------------------------------------------------------------------------------
kill "$MONITOR" 2>/dev/null; pkill -P "$MONITOR" 2>/dev/null
for t in ${T1:-} ${T2:-}; do pkill -P "$t" 2>/dev/null; kill "$t" 2>/dev/null; done
br=$(git branch --show-current)
if [ $DRY = yes ]; then
  log "test: git left as it is (branch $br)"
elif [ "$br" != main ] && [ -n "$(git status --porcelain)" ]; then
  git add -A && git commit -qm "WIP: day session stopped at $(date '+%H:%M') ($why); unfinished, the next run continues" \
    && git push -q -u origin "$br" && log "unfinished work committed and pushed on $br"
elif [ "$br" = main ] && [ -n "$(git status --porcelain)" ]; then
  log "WARNING: uncommitted changes on main left as they are (never discarded): $(git status --short | head -5 | tr '\n' ' ')"
fi
[ $DRY = no ] && { git checkout -q main 2>/dev/null; git pull -q --ff-only origin main 2>/dev/null; }
[ -f "$NOTES" ] || echo "# Day sessions $DATE (for the next night report)" > "$NOTES"
{ echo; echo "- Session $(hm "$START")–$(date '+%H:%M'): $n run(s), stopped because: $why; usage-limit stop: $usage_stop."
  grep -h "^USAGE" "$STATE/usage-$DATE.txt" 2>/dev/null | tail -n "$n" | sed 's/^/  - /'; } >> "$NOTES"
if [ $DRY = no ]; then
  git add "$NOTES" && git commit -qm "Day session $DATE: notes for the night report [docs only]" && git push -q origin main
fi
"$REPO/tools/free-memory.sh" >> "$LOG" 2>&1
pkill -P "$WATCHDOG" 2>/dev/null; kill "$WATCHDOG" 2>/dev/null
rm -f "$STATE/pid" "$STATE/stop-requested" "$FAKE"
log "day session finished at $(date '+%H:%M') (runs: $n, why: $why)"
