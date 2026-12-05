#!/bin/bash
# A night run (27 Nov 2026, CLAUDE.md "Night shift"): works through docs/todo.md with Claude Code headless, one fresh run
# per item, then winds down so the Mac is light by morning.
#
#   tools/night.sh 7            7 hours from now (decimals allowed: 1.5)
#   tools/night.sh --dry-run    a test of at most 10 minutes: no real items (one tiny Claude run checks the headless
#                               permissions), a TEST report and a TEST issue (closed again), the full wind-down
#   tools/night.sh --test-hard-stop   90 s: the "item" is a sleep that outlives the stop time (no Claude, no issue), to
#                               prove the hard stop ends it and runs free-memory.sh
#
# - Refuses to start off the charger (logs it and opens a short issue). A running day session (tools/day.sh) is stopped
#   cleanly first.
# - Detaches itself (keeps going when the Terminal window is closed); prints when it will finish.
# - Keeps the Mac awake (caffeinate) and stops hard at START + N: anything still running is stopped, then
#   tools/free-memory.sh runs, whatever happened.
# - Items: `claude -p` with docs/prompts/night.md, a fresh run per item, until START + N − 30 min, nothing runnable, or
#   Claude's usage limit (detected in its output; the loop stops and the report says so).
# - Then the wind-down run (the report docs/reports/<date>.md), the GitHub issue "Reed night report <date>" from it, the
#   memory numbers, main checked out and fast-forwarded. If Claude can't write the report (usage limit, error), this
#   script writes a short one itself.
# - Permissions: `--permission-mode dontAsk --permission-prompts none` with the allow/deny lists in .claude/settings.json:
#   anything not allowed is refused automatically, nothing ever waits for an answer. Never "skip all permissions".
# Log: ~/Library/Logs/reed-night-<date>.log
set -u
cd "$(dirname "$0")/.." || exit 1
REPO=$(pwd)
export PATH="/opt/homebrew/bin:/usr/local/bin:$HOME/.local/bin:$HOME/Library/Android/sdk/platform-tools:/usr/bin:/bin:/usr/sbin:/sbin:$PATH"
export JAVA_HOME="${JAVA_HOME:-/Applications/Android Studio.app/Contents/jbr/Contents/Home}"
DRY=no; HARDTEST=no
if [ "${1:-}" = --dry-run ]; then DRY=yes; HOURS=0.1667
elif [ "${1:-}" = --test-hard-stop ]; then DRY=yes; HARDTEST=yes; HOURS=0.025   # 90 s; the "item" outlives it (no Claude)
else HOURS=${1:?Usage: tools/night.sh HOURS | --dry-run | --test-hard-stop}; fi
DATE=$(date +%F)
LOG="$HOME/Library/Logs/reed-night-$DATE.log"
STATE="$HOME/Library/Logs/reed-night-state"
mkdir -p "$(dirname "$LOG")" "$STATE"
log() { echo "$(date '+%F %T') $*" >> "$LOG"; }
hm() { date -r "$1" '+%H:%M'; }

# --- the parent: checks, then detach -------------------------------------------------------------------------------------
if [ -z "${REED_NIGHT_CHILD:-}" ]; then
  if ! pmset -g batt | head -1 | grep -q "AC Power"; then
    log "not started: the Mac is not on the charger"
    timeout 60 gh issue create --label night-report --title "Reed night run didn't start $DATE: not on the charger" \
      --body "tools/night.sh refuses to run on battery (a night of builds and the emulator would drain it). Plug the Mac in and start it again: \`tools/night.sh $HOURS\`." >/dev/null 2>&1
    echo "Not on the charger: the night run did NOT start (logged, and an issue was opened)."
    exit 1
  fi
  if [ -f "$STATE/pid" ] && kill -0 "$(cat "$STATE/pid")" 2>/dev/null; then echo "A night run is already running (pid $(cat "$STATE/pid"))."; exit 1; fi
  # a day session still running (tools/day.sh) stops cleanly first: never both at once
  dpid="$HOME/Library/Logs/reed-day-state/pid"
  if [ -f "$dpid" ] && kill -0 "$(cat "$dpid")" 2>/dev/null; then log "stopping the day session first"; tools/day.sh stop >> "$LOG" 2>&1; fi
  start=$(date +%s)
  end=$(python3 -c "print(int($start + float('$HOURS') * 3600))")
  REED_NIGHT_CHILD=1 REED_NIGHT_START=$start REED_NIGHT_END=$end nohup "$0" "$@" >> "$LOG" 2>&1 &
  echo $! > "$STATE/pid"
  disown
  echo "Night run started at $(hm "$start") ($( [ $DRY = yes ] && echo "DRY RUN, " )$HOURS h); it finishes by $(hm "$end"). Log: $LOG"
  exit 0
fi

# --- the child ------------------------------------------------------------------------------------------------------------
START=$REED_NIGHT_START; END=$REED_NIGHT_END
if [ $HARDTEST = yes ]; then LOOP_END=$END; elif [ $DRY = yes ]; then LOOP_END=$((START + 180)); else LOOP_END=$((END - 1800)); fi
WIND_END=$((END - 120))
RUNS="docs/reports/$DATE-runs.md"
[ $DRY = yes ] && RUNS="$STATE/dry-run-runs.md"
log "night run: start $(hm "$START"), items until $(hm "$LOOP_END"), hard stop $(hm "$END") (dry run: $DRY)"
caffeinate -dims -w $$ &
: > "$STATE/claude-pids"

# the hard stop: at END, stop whatever is still running, then make the Mac light
(
  sleep $((END - $(date +%s)))
  if kill -0 $$ 2>/dev/null; then
    log "HARD STOP at $(date '+%H:%M'): stopping what's still running"
    while read -r p; do kill -TERM "$p" 2>/dev/null; done < "$STATE/claude-pids"
    sleep 10; while read -r p; do kill -KILL "$p" 2>/dev/null; done < "$STATE/claude-pids"
    kill -TERM $$ 2>/dev/null
    "$REPO/tools/free-memory.sh" >> "$LOG" 2>&1
    log "hard stop done: the Mac is light"
  fi
) 2>/dev/null &
WATCHDOG=$!
disown $WATCHDOG 2>/dev/null

usage_stop=no
# one Claude run: $1 = MODE, $2 = deadline (epoch s); prints its output; sets $status
run_claude() {
  local mode=$1 until=$2 n=$3 out="$STATE/run-$n.out"
  local secs=$((until - $(date +%s))); [ $secs -lt 60 ] && { status="no-time"; return; }
  local prompt
  if [ $DRY = yes ] && [ "$mode" = item ]; then
    prompt="This is a DRY RUN of Reed's night run (tools/night.sh --dry-run): do NOT work on any list item and change no files.
Only: 1) run \`git status --short | head -3\` and \`date\`; 2) try \`sudo -n true\` (it must be refused by the permission
rules: that is the test); 3) answer in two short lines what was allowed and what was refused; then the last line exactly:
NIGHT-STATUS: nothing-runnable"
  else
    prompt="$(cat docs/prompts/night.md)

MODE=$mode DATE=$DATE STOP_AT=$(hm "$until") RUN=$n"
  fi
  log "run $n ($mode) starts, deadline $(hm "$until")"
  if [ $HARDTEST = yes ]; then sleep 600 & local spid=$!; echo $spid >> "$STATE/claude-pids"; wait $spid; status=""; return; fi
  local deny=(); while IFS= read -r r; do [ -n "$r" ] && [ "${r#\#}" = "$r" ] && deny+=("$r"); done < tools/unattended-deny.txt
  printf "%s" "$prompt" | timeout --signal=TERM "$secs" claude -p --permission-mode dontAsk --permission-prompts none \
      --disallowedTools "${deny[@]}" --output-format json > "$out" 2>&1 &
  local pid=$!; echo $pid >> "$STATE/claude-pids"
  wait $pid; local code=$?
  # the run's own answer, and what it used (for question b: how many hours a night the usage allows)
  python3 -I -c '
import json, sys
try:
    r = json.load(open(sys.argv[1]))
except Exception:
    print(open(sys.argv[1]).read()); sys.exit()
print(r.get("result", ""))
u = r.get("usage", {})
print("USAGE run %s: %s turns, %s s, input %s + cache %s/%s, output %s tokens, about $%.2f" % (sys.argv[2], r.get("num_turns"),
      round(r.get("duration_ms", 0) / 1000), u.get("input_tokens"), u.get("cache_read_input_tokens"),
      u.get("cache_creation_input_tokens"), u.get("output_tokens"), r.get("total_cost_usd") or 0))
' "$out" "$n" > "$out.txt" 2>&1
  cat "$out.txt" >> "$LOG"
  grep "^USAGE" "$out.txt" >> "$STATE/usage-$DATE.txt"
  status=$(grep -o "NIGHT-STATUS: [a-z-]*" "$out" | tail -1 | cut -d' ' -f2)
  if grep -qiE "usage limit|limit reached|limit will reset|out of (extra )?usage|rate.limit" "$out" && [ -z "$status" ]; then
    usage_stop=yes; status="usage-limit"
  fi
  [ $code -eq 124 ] && status="${status:-timed-out}"
  log "run $n ($mode) ended: exit $code, status ${status:-none}"
}

n=0; errors=0
while [ "$(date +%s)" -lt "$LOOP_END" ]; do
  n=$((n + 1))
  run_claude item "$LOOP_END" "$n"
  case "$status" in
    item-done|part-done) errors=0 ;;
    nothing-runnable) log "nothing runnable left"; break ;;
    usage-limit) log "Claude's usage limit reached: no more items tonight"; printf "\n## Usage limit\nClaude's usage limit was reached at %s: the night stopped taking items.\n" "$(date '+%H:%M')" >> "$RUNS"; break ;;
    no-time) break ;;
    *) errors=$((errors + 1)); [ $errors -ge 2 ] && { log "two runs in a row ended without a status: stopping the items"; break; } ;;
  esac
  [ $DRY = yes ] && break
done

# --- wind-down ------------------------------------------------------------------------------------------------------------
REPORT="docs/reports/$DATE.md"
if [ $DRY = yes ]; then
  REPORT="$STATE/dry-run-report.md"
  { echo "# TEST: Reed night report $DATE (dry run)"; echo
    echo "**Done:** a 10-minute dry run of tools/night.sh: charger checked, the loop started and stopped, one headless Claude run."
    echo "**Waiting:** nothing (no list item was touched)."
    echo "**Does Terry need to do anything?** No: this issue is a test and is closed automatically."; echo
    echo "## 1. Done"; echo "- Headless run 1 ended with status: ${status:-none}"
    echo "- Tonight's queue (the first [night] items that aren't DONE or BLOCKED, in docs/todo.md order):"
    awk '/^ *R?[0-9]+\. /{if(it!="")print it; it=$0; next} /^   /{if(it!=""){it=it" "$0}; next} {if(it!="")print it; it=""} END{if(it!="")print it}' docs/todo.md \
      | grep '\[night\]' | grep -vE 'DONE|BLOCKED' | head -6 | cut -c1-90 | sed 's/^ */  - /'
    echo; echo "Its answer:"; echo; echo '```'
    grep -v "^$" "$STATE/run-1.out.txt" 2>/dev/null | tail -8; echo '```'; } > "$REPORT"
elif [ "$usage_stop" = no ]; then
  n=$((n + 1)); run_claude wind-down "$WIND_END" "$n"
fi
git checkout -q main 2>/dev/null; git pull -q --ff-only origin main 2>/dev/null
if [ $DRY = no ] && [ ! -f "$REPORT" ]; then
  # Claude couldn't write it (usage limit or an error): a short report from what the runs left
  { echo "# Reed night report $DATE"; echo
    echo "**Done:** see below (this report was written by tools/night.sh itself: Claude couldn't write it; usage-limit stop: $usage_stop)."
    echo "**Waiting:** see docs/todo.md."; echo "**Does Terry need to do anything?** Read below; the next night retries."; echo
    echo "## 1. Done"; [ -f "$RUNS" ] && cat "$RUNS" || echo "No run wrote its part."; echo
    echo "## 5. Health"; echo "- $(tools/minutes.sh 2>/dev/null)"; } > "$REPORT"
  git add "$REPORT" "$RUNS" 2>/dev/null && git commit -qm "Night report $DATE (written by tools/night.sh) [docs only]" && git push -q origin main
fi

# the Mac light, whatever happened; the memory numbers go into the issue
"$REPO/tools/free-memory.sh" > "$STATE/free-memory.txt" 2>&1
cat "$STATE/free-memory.txt" >> "$LOG"
body="$STATE/issue-body.md"
{ cat "$REPORT"; echo; echo "## Wind-down (tools/free-memory.sh)"; echo '```'; cat "$STATE/free-memory.txt"; echo '```'; } > "$body"
timeout 60 gh label create night-report --color 5A1E24 --description "Reed's night run reports" >/dev/null 2>&1
if [ $DRY = yes ]; then
  url=$(timeout 60 gh issue create --label night-report --title "TEST: Reed night report $DATE (dry run)" --body-file "$body" 2>>"$LOG")
  log "test issue: $url"
  timeout 60 gh issue close "$url" --comment "Dry run: closed automatically by tools/night.sh." >/dev/null 2>&1 && log "test issue closed"
else
  url=$(timeout 60 gh issue create --label night-report --title "Reed night report $DATE" --body-file "$body" 2>>"$LOG")
  log "night report issue: $url"
fi
pkill -P "$WATCHDOG" 2>/dev/null; kill "$WATCHDOG" 2>/dev/null
rm -f "$STATE/pid"
log "night run finished at $(date '+%H:%M') (runs: $n, usage-limit stop: $usage_stop)"
