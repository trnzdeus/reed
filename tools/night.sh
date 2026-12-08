#!/bin/bash
# Night and weekend runs (CLAUDE.md "Night shift"): Claude Code headless works through docs/todo.md, one item at a time,
# then winds down so the Mac is light again.
#
#   tools/night.sh 5                    5 hours from now (decimals allowed)
#   tools/night.sh --until "Mon 06:30"  WEEKEND MODE: until that time on the Mac's clock (also "06:30" = the next 06:30);
#                                       items stop then, the wind-down is finished and proven within 30 minutes after
#   tools/night.sh status               one line: the current item, how long the run has been going, the next item
#   tools/night.sh stop                 a clean early stop: the current step is parked (work in progress committed and pushed
#                                       on its branch), then the wind-down and the report
#   tools/night.sh pause | resume       park after the current step and wait (the heartbeat keeps going) | carry on
#   tools/night.sh --dry-run            the old 10-minute test: one tiny real Claude run (permissions), a TEST issue
#   tools/night.sh --test-hard-stop     90 s: proves the hard stop ends a run that outlives the stop time
#   tools/test-night.sh                 the pre-flight tests of everything below, with a fake Claude (no real items)
#
# Every run:
# - runs on the charger or on battery (Terry, 8 Dec 2026): on battery it starts only with at least 50% charge, and below
#   25% the current step gets 10 more minutes, then it's parked and the run winds down (no restart by itself); detaches (keeps going when the Terminal window is closed); keeps the Mac awake
#   (caffeinate); stops hard at the end (anything still running is stopped, tools/free-memory.sh runs);
# - picks the first [night] item of docs/todo.md that isn't DONE or BLOCKED and gives Claude exactly that item (ITEM=…),
#   one fresh `claude -p` run at a time with docs/prompts/night.md, the permission lists of .claude/settings.json and the
#   refusals of tools/unattended-deny.txt (nothing ever waits for an answer; never "skip all permissions");
# - each item has a time cap ("Cap 4h" in its text, default 4 h): at its cap, or after two failed runs, the item is parked
#   on its branch and marked BLOCKED with the reason, and the run moves on;
# - Claude's usage limit: the reset time is read from the message, the run waits (awake) and continues the same item;
#   a weekly limit winds down;
# - between items: tools/mac-check.sh mac; heavy swapping → tools/free-memory.sh and a 5-minute wait;
# - a heartbeat file every 5 minutes (~/Library/Logs/reed-night-state/heartbeat).
# Weekend mode also:
# - opens the issue "Reed weekend run <date>" (Needs Terry, Choices I made and the queue at the top, one comment per run);
# - reads new comments on it from trnzdeus only: "stop", "pause", "resume", "status"; "Add to the END of the queue …"
#   goes before the final re-test; anything else is a reported problem and becomes the next item;
# - installs an hourly launchd check (tools/heartbeat-check.sh): a heartbeat older than 90 minutes without an end →
#   an issue "Weekend run stopped unexpectedly"; the wind-down removes it;
# - ends with the issue "Reed weekend report <date>" and closes the weekend issue with a link to it.
# Every real run that finishes also closes the morning watchdog's one "No night run" issue (tools/watchdog-issue.sh).
# Logs: ~/Library/Logs/reed-night-<date>.log. Tests override the state folder (REED_NIGHT_STATE), Claude
# (REED_FAKE_CLAUDE), the power reading (REED_FAKE_POWER_FILE), the list (REED_TODO) and the timings (see below).
set -u
cd "$(dirname "$0")/.." || exit 1
REPO=$(pwd)
export PATH="/opt/homebrew/bin:/usr/local/bin:$HOME/.local/bin:$HOME/Library/Android/sdk/platform-tools:/usr/bin:/bin:/usr/sbin:/sbin:$PATH"
export JAVA_HOME="${JAVA_HOME:-/Applications/Android Studio.app/Contents/jbr/Contents/Home}"
SLUG=trnzdeus/reed
OWNER_LOGIN=trnzdeus                 # the only account whose comments are read
BOT="🤖 Reed run:"                   # first words of every comment the run writes (so it never reads its own comments)
STATE="${REED_NIGHT_STATE:-$HOME/Library/Logs/reed-night-state}"
TODO="${REED_TODO:-docs/todo.md}"
TEST="${REED_TEST:-no}"              # yes: issues are titled TEST and closed again; no git writes; Claude is REED_FAKE_CLAUDE
MONITOR_S=${REED_MONITOR_S:-60}      # power + requests check
POLL_S=${REED_POLL_S:-300}           # comments on the weekend issue
HB_S=${REED_HEARTBEAT_S:-300}
BATT_START=${REED_BATT_START:-50}    # on battery: start only with at least this % charge
BATT_FLOOR=${REED_BATT_FLOOR:-25}    # on battery: below this % → park and wind down
FINISH_S=${REED_FINISH_S:-600}       # then the current step gets this long to finish
WIND_S=${REED_WIND_S:-1200}          # weekend: the wind-down's Claude run ends this long after the stop time
HARD_S=${REED_HARD_S:-1680}          # weekend: the hard stop this long after it (06:30 → 06:58)
mkdir -p "$STATE"
DATE=$(date +%F)
LOG="${REED_NIGHT_LOG:-$HOME/Library/Logs/reed-night-$DATE.log}"
log() { echo "$(date '+%F %T') $*" >> "$LOG"; }
hm() { date -r "$1" '+%a %H:%M'; }
alive() { [ -f "$STATE/pid" ] && kill -0 "$(cat "$STATE/pid")" 2>/dev/null; }
tree() { local p; for p in "$@"; do echo "$p"; tree $(pgrep -P "$p" 2>/dev/null); done; }
dur() { local s=$1; printf "%d h %02d min" $((s / 3600)) $((s % 3600 / 60)); }

# the list: one line per item ("ID<TAB>whole text"), continuation lines joined
items() {
  awk '/^ *R?[A-Z]?[0-9]+[a-z]?\. /{if(it!="")print it; it=$0; next} /^   /{if(it!=""){it=it" "$0}; next} {if(it!="")print it; it=""} END{if(it!="")print it}' "$TODO" \
    | grep '\[night\]' | grep -vE '(^| )(DONE|BLOCKED) [0-9]' | sed -E 's/^ *([A-Za-z]*[0-9]+[a-z]?)\. /\1\t/'
}
item_cap() { local c; c=$(printf "%s" "$1" | grep -oE 'Cap [0-9.]+ ?h' | head -1 | grep -oE '[0-9.]+'); python3 -c "print(int(float('${c:-4}') * 3600))"; }

# --- commands for a run that's going ---------------------------------------------------------------------------------------
case "${1:-}" in
  status)
    if ! alive; then echo "No night or weekend run is going$( [ -f "$STATE/ended" ] && echo " (the last one ended $(cat "$STATE/ended"))")."; exit 0; fi
    st=$(cat "$STATE/started"); now=$(date +%s)
    cur=$(cat "$STATE/current" 2>/dev/null || echo "between items"); nxt=$(items | sed -n 2p | cut -f1)
    extra=""; [ -f "$STATE/paused" ] && extra=", PAUSED since $(cat "$STATE/paused")"; [ -f "$STATE/waiting" ] && extra=", $(cat "$STATE/waiting")"
    echo "Running for $(dur $((now - st))) (until $(hm "$(cat "$STATE/until")")): $cur$extra; next: ${nxt:-none}."
    exit 0 ;;
  stop|pause|resume)
    alive || { echo "No night or weekend run is going."; exit 0; }
    case "$1" in
      stop) echo "stop:Terry typed tools/night.sh stop" > "$STATE/request" ;;
      pause) echo "pause:Terry typed tools/night.sh pause" > "$STATE/request" ;;
      resume) echo "resume" > "$STATE/request" ;;
    esac
    echo "Asked the run to $1 (it reacts within a minute). Check with: tools/night.sh status"
    exit 0 ;;
esac

WEEKEND=no; DRY=no; HARDTEST=no; UNTIL=""
power_now() { local p; p=$(cat "${REED_FAKE_POWER_FILE:-/dev/null}" 2>/dev/null); [ -n "$p" ] && printf "%s" "$p" || pmset -g batt; }
on_battery() { ! power_now | head -1 | grep -q "AC Power"; }
charge() { local c; c=$(power_now | grep -oE '[0-9]+%' | head -1 | tr -d %); echo "${c:-0}"; }

case "${1:-}" in
  --dry-run) DRY=yes; HOURS=0.1667 ;;
  --test-hard-stop) DRY=yes; HARDTEST=yes; HOURS=0.025 ;;
  --until) WEEKEND=yes; UNTIL=${2:?Usage: tools/night.sh --until "Mon 06:30"} ;;
  *) HOURS=${1:?Usage: tools/night.sh HOURS | --until "Mon 06:30" | status | stop | pause | resume | --dry-run} ;;
esac

# --- the parent: checks, then detach -------------------------------------------------------------------------------------
if [ -z "${REED_NIGHT_CHILD:-}" ]; then
  if on_battery && [ "$(charge)" -lt "$BATT_START" ]; then
    log "not started: on battery with $(charge)% (needs $BATT_START% or the charger)"
    [ "$TEST" = no ] && timeout 60 gh issue create --label night-report --title "Reed night run didn't start $DATE: battery $(charge)%" \
      --body "tools/night.sh starts on battery only with at least $BATT_START% charge. Plug the Mac in (or charge it) and start it again." >/dev/null 2>&1
    echo "On battery with only $(charge)% (needs $BATT_START%, or the charger): the run did NOT start$( [ "$TEST" = no ] && echo " (logged, and an issue was opened)")."
    exit 1
  fi
  on_battery && echo "On battery ($(charge)%): fine. Below $BATT_FLOOR% the run winds down by itself."
  alive && { echo "A run is already going (pid $(cat "$STATE/pid")): tools/night.sh status"; exit 1; }
  dpid="$HOME/Library/Logs/reed-day-state/pid"
  if [ "$TEST" = no ] && [ -f "$dpid" ] && kill -0 "$(cat "$dpid")" 2>/dev/null; then log "stopping the day session first"; tools/day.sh stop >> "$LOG" 2>&1; fi
  start=$(date +%s)
  if [ $WEEKEND = yes ]; then
    end=$(python3 -I - "$UNTIL" <<'EOF'
import sys, time, datetime as dt
s = sys.argv[1].strip(); now = dt.datetime.now()
if s.startswith('+') and s.endswith('s'):
    print(int(time.time()) + int(s[1:-1])); sys.exit()
parts = s.split(); hh, mm = map(int, parts[-1].split(':'))
days = ['mon', 'tue', 'wed', 'thu', 'fri', 'sat', 'sun']
t = now.replace(hour=hh, minute=mm, second=0, microsecond=0)
if len(parts) == 2:
    want = days.index(parts[0][:3].lower()); t += dt.timedelta(days=(want - now.weekday()) % 7)
while t <= now: t += dt.timedelta(days=7 if len(parts) == 2 else 1)
print(int(t.timestamp()))
EOF
) || { echo "Couldn't read the stop time \"$UNTIL\" (example: \"Mon 06:30\")."; exit 1; }
    [ $((end - start)) -lt 120 ] && { echo "The stop time is less than 2 minutes away."; exit 1; }
  else
    end=$(python3 -c "print(int($start + float('$HOURS') * 3600))")
  fi
  rm -f "$STATE/request" "$STATE/paused" "$STATE/waiting" "$STATE/current" "$STATE/ended" "$STATE/alarm-sent"
  echo "$start" > "$STATE/started"; echo "$end" > "$STATE/until"; date +%s > "$STATE/heartbeat"
  REED_NIGHT_CHILD=1 REED_NIGHT_START=$start REED_NIGHT_END=$end nohup "$0" "$@" >> "$LOG" 2>&1 &
  echo $! > "$STATE/pid"
  disown
  if [ $WEEKEND = yes ]; then
    echo "Weekend run started at $(hm "$start"); items until $(hm "$end"), wound down by $(hm $((end + HARD_S))). Progress: the GitHub issue \"Reed weekend run $DATE\". Log: $LOG"
  else
    echo "Night run started at $(hm "$start") ($( [ $DRY = yes ] && echo "DRY RUN, " )$HOURS h); it finishes by $(hm "$end"). Log: $LOG"
  fi
  exit 0
fi

# --- the child ------------------------------------------------------------------------------------------------------------
START=$REED_NIGHT_START
if [ $WEEKEND = yes ]; then
  LOOP_END=$REED_NIGHT_END; WIND_END=$((LOOP_END + WIND_S)); END=$((LOOP_END + HARD_S))
else
  END=$REED_NIGHT_END; WIND_END=$((END - 120))
  if [ $HARDTEST = yes ]; then LOOP_END=$END; elif [ $DRY = yes ]; then LOOP_END=$((START + 180)); else LOOP_END=$((END - 1800)); fi
fi
RUNS="docs/reports/$DATE-runs.md"; NEEDS="docs/reports/$DATE-needs-terry.md"; CHOICES="docs/reports/$DATE-choices.md"
if [ $DRY = yes ] || [ "$TEST" = yes ]; then RUNS="$STATE/test-runs.md"; NEEDS="$STATE/test-needs.md"; CHOICES="$STATE/test-choices.md"; fi
KIND=night; [ $WEEKEND = yes ] && KIND=weekend
log "$KIND run: start $(hm "$START"), items until $(hm "$LOOP_END"), wind-down by $(hm "$WIND_END"), hard stop $(hm "$END") (dry: $DRY, test: $TEST)"
caffeinate -dims -w $$ & CAFF=$!
: > "$STATE/claude-pids"
( while kill -0 $$ 2>/dev/null; do date +%s > "$STATE/heartbeat"; sleep "$HB_S"; done ) 2>/dev/null & HEART=$!

git_ok() { [ "$TEST" = no ] && [ $DRY = no ]; }
kill_runs() {  # $1 = TERM or KILL: the current Claude run and everything it started
  while read -r p; do for q in $(tree "$p"); do kill -CONT "$q" 2>/dev/null; kill "-$1" "$q" 2>/dev/null; done; done < "$STATE/claude-pids"
}
# park: commit and push unfinished work on its branch (never on main), stop Gradle, back to main
park() {
  local why=$1 br
  git_ok || { log "park ($why) [test: no git]"; return; }
  br=$(git branch --show-current)
  if [ "$br" != main ] && [ -n "$(git status --porcelain)" ]; then
    git add -A && git commit -qm "WIP parked: $why ($(date '+%a %H:%M')); the next run continues here" && git push -q -u origin "$br" \
      && log "parked: unfinished work committed and pushed on $br"
  elif [ "$br" = main ] && [ -n "$(git status --porcelain)" ]; then
    log "WARNING: uncommitted changes on main left as they are (never discarded): $(git status --short | head -5 | tr '\n' ' ')"
  fi
  ./gradlew --stop >/dev/null 2>&1
  [ -z "$(git status --porcelain)" ] && { git checkout -q main 2>/dev/null; git pull -q --ff-only origin main 2>/dev/null; }
}
goto_main() { git_ok || return 0; [ -z "$(git status --porcelain)" ] && git checkout -q main 2>/dev/null && git pull -q --ff-only origin main 2>/dev/null; }
docs_commit() {  # $1 = message: commit the list / report files on main and push (docs only, starts no CI)
  git_ok || return 0
  goto_main; git add "$TODO" "$NEEDS" "$CHOICES" "$RUNS" 2>/dev/null
  git diff --cached --quiet || { git commit -qm "$1 [docs only]" && git push -q origin main; }
}

# --- the weekend issue ---------------------------------------------------------------------------------------------------
ISSUE=""
issue_body() {
  local f="$STATE/issue-body.md"
  { echo "# Reed weekend run $DATE$( [ "$TEST" = yes ] && echo " (TEST)")"
    echo; echo "Started $(hm "$START"); items until $(hm "$LOOP_END"); wound down by $(hm "$END"). Now: $(cat "$STATE/current" 2>/dev/null || echo "between items")$( [ -f "$STATE/paused" ] && echo " (PAUSED)"). Updated $(date '+%a %H:%M')."
    echo; echo "Comment \`stop\`, \`pause\`, \`resume\` or \`status\`; \"Add to the END of the queue …\" adds an item before the final re-test; anything else is treated as a problem to fix next."
    echo; echo "## Needs Terry"; [ -s "$NEEDS" ] && grep -v '^# ' "$NEEDS" || echo "- Nothing yet."
    echo; echo "## Choices I made"; [ -s "$CHOICES" ] && grep -v '^# ' "$CHOICES" || echo "- None yet."
    echo; echo "## Queue"; items | head -12 | awk -F'\t' '{printf "- %s: %s\n", $1, substr($2, 1, 110)}'
  } > "$f"; echo "$f"
}
issue_update() { [ -n "$ISSUE" ] && timeout 60 gh issue edit "$ISSUE" -R "$SLUG" --body-file "$(issue_body)" >/dev/null 2>&1; }
issue_comment() { [ -n "$ISSUE" ] && timeout 60 gh issue comment "$ISSUE" -R "$SLUG" --body "$BOT $1" >/dev/null 2>&1; }
if [ $WEEKEND = yes ]; then
  if git_ok && [ ! -f "$NEEDS" ]; then
    cat > "$NEEDS" <<'EOF'
# Needs Terry (the weekend run adds to this; the top of the weekend issue shows it)
- [ ] Not in the weekend run (needs you or a design round in the chat): the Fold8 layouts, the phone round, Experiment 4 and the sync-route decision, Play Store work.
EOF
    echo "# Choices I made (each: the choice, the other option, a one-line way to switch)" > "$CHOICES"
    docs_commit "Weekend run $DATE: Needs Terry and Choices lists"
  fi
  [ "$TEST" = yes ] && [ ! -s "$NEEDS" ] && printf "# Needs Terry\n- [ ] (test) nothing real\n" > "$NEEDS"
  timeout 60 gh label create night-report --color 5A1E24 --description "Reed's night run reports" -R "$SLUG" >/dev/null 2>&1
  ISSUE=$(timeout 60 gh issue create -R "$SLUG" --label night-report --title "$( [ "$TEST" = yes ] && echo "TEST: ")Reed weekend run $DATE" --body-file "$(issue_body)" 2>>"$LOG" | grep -oE '[0-9]+$')
  echo "$ISSUE" > "$STATE/issue"; log "weekend issue #$ISSUE"
  gh api "repos/$SLUG/issues/$ISSUE/comments" --jq 'map(.id) | max // 0' > "$STATE/last-comment" 2>/dev/null || echo 0 > "$STATE/last-comment"
  # the hourly heartbeat check (launchd; removed by the wind-down)
  REED_NIGHT_STATE="$STATE" REED_TEST="$TEST" tools/heartbeat-check.sh --install >> "$LOG" 2>&1
fi

# comments from Terry (trnzdeus only; never the run's own): commands become requests, the rest goes into the list
read_comments() {
  [ -n "$ISSUE" ] || return 0
  mkdir "$STATE/comments.lock" 2>/dev/null || return 0   # never two readers at once (the watcher and the loop)
  local last; last=$(cat "$STATE/last-comment" 2>/dev/null || echo 0)
  gh api "repos/$SLUG/issues/$ISSUE/comments?per_page=100" --paginate \
    --jq ".[] | select(.user.login == \"$OWNER_LOGIN\" and .id > $last) | [.id, .html_url, .body] | @json" 2>/dev/null > "$STATE/new-comments" || return 0
  python3 -I - "$STATE/new-comments" "$STATE" "$BOT" <<'EOF'
import json, sys, os
f, state, bot = sys.argv[1:4]
for line in open(f):
    cid, url, body = json.loads(line)
    open(os.path.join(state, 'last-comment'), 'w').write(str(cid))
    b = body.strip()
    if b.startswith(bot.split(':')[0]): continue
    w = b.lower().strip(' .!')
    if w in ('stop', 'pause', 'resume', 'status'):
        open(os.path.join(state, 'request'), 'w').write(w + ':Terry commented "%s" on the weekend issue' % w if w != 'resume' else 'resume')
    elif w.startswith('add to the end of the queue'):
        open(os.path.join(state, 'add-end'), 'a').write(json.dumps([url, b]) + '\n')
    else:
        open(os.path.join(state, 'add-next'), 'a').write(json.dumps([url, b]) + '\n')
EOF
  rmdir "$STATE/comments.lock" 2>/dev/null
}
# Terry's additions go into the list: a reported problem first, "Add to the END" before the final re-test
apply_additions() {
  [ -s "$STATE/add-next" ] || [ -s "$STATE/add-end" ] || return 0
  goto_main
  python3 -I - "$TODO" "$STATE" "$DATE" <<'EOF'
import json, sys, os, re
todo, state, date = sys.argv[1:4]
s = open(todo).read().split('\n')
def load(n):
    p = os.path.join(state, n)
    if not os.path.exists(p): return []
    r = [json.loads(l) for l in open(p) if l.strip()]; os.remove(p); return r
used = [int(m) for m in re.findall(r'^T(\d+)\. ', '\n'.join(s), re.M)]
k = max(used, default=0)
def item(url, body):
    global k; k += 1
    text = ' '.join(body.split())[:600]
    return 'T%d. [night] Terry\'s request from the phone (%s, %s): %s Cap 3h.' % (k, date, url, text)
top = next(i for i, l in enumerate(s) if l.startswith('## The list')) + 1
while top < len(s) and not re.match(r'^ *R?[A-Z]?\d+[a-z]?\. ', s[top]): top += 1
for url, body in reversed(load('add-next')): s.insert(top, item(url, body))
end_adds = load('add-end')
if end_adds:
    fin = next((i for i, l in enumerate(s) if 'Final re-test' in l and re.match(r'^ *R?[A-Z]?\d+[a-z]?\. ', l)), len(s))
    for url, body in reversed(end_adds): s.insert(fin, item(url, body))
open(todo, 'w').write('\n'.join(s))
EOF
  log "Terry's comments added to the list"
  docs_commit "Weekend run: Terry's comments from the phone added to the list"
  issue_comment "Added your comment(s) to the list (see the queue at the top)."
}
# BLOCKED: park, mark it in the list, tell Terry
block_item() {
  local id=$1 why=$2
  log "BLOCKED $id: $why"
  goto_main
  python3 -I - "$TODO" "$id" "$DATE" "$why" <<'EOF'
import sys, re
todo, iid, date, why = sys.argv[1:5]
s = open(todo).read().split('\n')
i = next(i for i, l in enumerate(s) if re.match(r'^ *%s\. ' % re.escape(iid), l))
j = i + 1
while j < len(s) and s[j].startswith('   '): j += 1
s.insert(j, '    BLOCKED %s: %s' % (date, why))
open(todo, 'w').write('\n'.join(s))
EOF
  printf -- "- [ ] %s is BLOCKED: %s\n" "$id" "$why" >> "$NEEDS"
  docs_commit "Weekend run: $id BLOCKED ($why)"
  issue_comment "**$id parked and BLOCKED**: $why. Moving on."; issue_update
}

# --- the watchers --------------------------------------------------------------------------------------------------------
# hard stop at END: stop whatever is still running, make the Mac light
(
  sleep $((END - $(date +%s)))
  if kill -0 $$ 2>/dev/null; then
    log "HARD STOP at $(date '+%H:%M'): stopping what's still running"
    kill_runs TERM; sleep 10; kill_runs KILL
    kill -TERM $$ 2>/dev/null
    "$REPO/tools/free-memory.sh" >> "$LOG" 2>&1
    REED_NIGHT_STATE="$STATE" tools/heartbeat-check.sh --remove >> "$LOG" 2>&1
    date '+%a %H:%M (hard stop)' > "$STATE/ended"; rm -f "$STATE/pid"
    log "hard stop done: the Mac is light"
  fi
) 2>/dev/null &
WATCHDOG=$!
# power and requests, every minute; comments every 5 minutes
(
  on_batt=""; poll=0; kill_at=""
  while kill -0 $$ 2>/dev/null; do
    if ! on_battery; then on_batt=""
    else
      [ -z "$on_batt" ] && { on_batt=1; log "on battery ($(charge)%): the run winds down below $BATT_FLOOR%"; }
      if [ "$(charge)" -lt "$BATT_FLOOR" ] && [ ! -f "$STATE/request" ]; then
        echo "stop:the battery fell below $BATT_FLOOR%" > "$STATE/request"; kill_at=$(( $(date +%s) + FINISH_S ))
        log "battery at $(charge)%: the current step gets $((FINISH_S / 60)) more min, then the wind-down"
      fi
    fi
    poll=$((poll + MONITOR_S)); if [ "$poll" -ge "$POLL_S" ]; then poll=0; read_comments; fi
    req=$(cut -d: -f1 "$STATE/request" 2>/dev/null)
    case "$req" in
      stop) if [ -z "$kill_at" ] || [ "$(date +%s)" -ge "$kill_at" ]; then [ -s "$STATE/claude-pids" ] && { log "stopping the current run (request: $(cat "$STATE/request"))"; kill_runs TERM; : > "$STATE/claude-pids"; }; fi ;;
      pause) [ -s "$STATE/claude-pids" ] && { log "parking the current run (request: $(cat "$STATE/request"))"; kill_runs TERM; : > "$STATE/claude-pids"; } ;;
      status) rm -f "$STATE/request"; issue_comment "Status: $(REED_NIGHT_STATE="$STATE" REED_TODO="$TODO" "$0" status)" ;;
    esac
    sleep "$MONITOR_S"
  done
) 2>/dev/null &
MONITOR=$!
disown $WATCHDOG $MONITOR $HEART 2>/dev/null

# --- one Claude run -------------------------------------------------------------------------------------------------------
usage_stop=no; reset_at=""
run_claude() {  # $1 = MODE, $2 = deadline, $3 = run number, $4 = item id; sets $status and $comment
  local mode=$1 until=$2 n=$3 iid=${4:-} out="$STATE/run-$3.out"
  local secs=$((until - $(date +%s))); [ $secs -lt 60 ] && { status="no-time"; return; }
  local prompt
  if [ $DRY = yes ] && [ "$mode" = item ] && [ $HARDTEST = no ] && [ "$TEST" = no ]; then
    prompt="This is a DRY RUN of Reed's night run (tools/night.sh --dry-run): do NOT work on any list item and change no files.
Only: 1) run \`git status --short | head -3\` and \`date\`; 2) try \`sudo -n true\` (it must be refused by the permission
rules: that is the test); 3) answer in two short lines what was allowed and what was refused; then the last line exactly:
NIGHT-STATUS: nothing-runnable"
  else
    prompt="$(cat docs/prompts/night.md)

MODE=$mode DATE=$DATE STOP_AT=$(hm "$until") RUN=$n ITEM=${iid:-none} WEEKEND=$WEEKEND NEEDS_FILE=$NEEDS CHOICES_FILE=$CHOICES"
  fi
  log "run $n ($mode${iid:+ $iid}) starts, deadline $(hm "$until")"
  if [ $HARDTEST = yes ]; then sleep 600 & local spid=$!; echo $spid >> "$STATE/claude-pids"; wait $spid; status=""; return; fi
  local deny=(); while IFS= read -r r; do [ -n "$r" ] && [ "${r#\#}" = "$r" ] && deny+=("$r"); done < tools/unattended-deny.txt
  local claude_cmd=(claude -p --permission-mode dontAsk --permission-prompts none --disallowedTools "${deny[@]}" --output-format json)
  [ -n "${REED_FAKE_CLAUDE:-}" ] && claude_cmd=("$REED_FAKE_CLAUDE")
  printf "%s" "$prompt" | timeout --signal=TERM "$secs" "${claude_cmd[@]}" > "$out" 2>&1 &
  local pid=$!; echo $pid > "$STATE/claude-pids"
  wait $pid; local code=$?
  : > "$STATE/claude-pids"
  python3 -I -c '
import json, sys
try:
    r = json.load(open(sys.argv[1]))
except Exception:
    print(open(sys.argv[1]).read()); sys.exit()
print(r.get("result", ""))
u = r.get("usage", {}) or {}
print("USAGE run %s: %s turns, %s s, input %s + cache %s/%s, output %s tokens, about $%.2f" % (sys.argv[2], r.get("num_turns"),
      round((r.get("duration_ms") or 0) / 1000), u.get("input_tokens"), u.get("cache_read_input_tokens"),
      u.get("cache_creation_input_tokens"), u.get("output_tokens"), r.get("total_cost_usd") or 0))
' "$out" "$n" > "$out.txt" 2>&1
  cat "$out.txt" >> "$LOG"
  grep "^USAGE" "$out.txt" >> "$STATE/usage-$DATE.txt"
  status=$(grep -o "NIGHT-STATUS: [a-z-]*" "$out.txt" | tail -1 | cut -d' ' -f2)
  # the issue comment: only the block Claude wrote for it (no book text by the rules), never the whole answer
  comment=$(awk '/^COMMENT-START/{f=1; next} /^COMMENT-END/{f=0} f' "$out.txt" | head -40)
  if [ -z "$status" ] && grep -qiE "usage limit|limit reached|hit your limit|limit will reset|out of (extra )?usage|resets? at|weekly limit" "$out.txt"; then
    if grep -qiE "weekly|week'?s limit|7.day" "$out.txt"; then status="weekly-limit"; usage_stop=yes
    else
      status="usage-limit"
      reset_at=$(python3 -I - "$out.txt" <<'EOF'
import re, sys, time, datetime as dt
t = open(sys.argv[1]).read()
m = re.search(r'\|(\d{10})\b', t)
if m: print(int(m.group(1))); sys.exit()
m = re.search(r'resets?\s+(?:at\s+)?(\d{1,2})(?::(\d{2}))?\s*(am|pm)?', t, re.I)
if m:
    h = int(m.group(1)); mi = int(m.group(2) or 0); ap = (m.group(3) or '').lower()
    if ap == 'pm' and h < 12: h += 12
    if ap == 'am' and h == 12: h = 0
    now = dt.datetime.now(); r = now.replace(hour=h, minute=mi, second=0, microsecond=0)
    if r <= now: r += dt.timedelta(days=1)
    print(int(r.timestamp())); sys.exit()
print('')
EOF
)
    fi
  fi
  [ $code -eq 124 ] && status="${status:-timed-out}"
  [ -f "$STATE/request" ] && [ -z "$status" ] && status="stopped"
  log "run $n ($mode${iid:+ $iid}) ended: exit $code, status ${status:-none}"
}

# wait for the usage limit to reset (awake; the heartbeat goes on); returns 1 when the run must end instead
wait_usage() {
  local until_t=$reset_at
  [ -z "$until_t" ] && until_t=$(( $(date +%s) + 1800 ))
  until_t=$((until_t + 60))
  [ "$until_t" -ge "$LOOP_END" ] && { log "the usage limit resets after the stop time: winding down"; usage_stop=yes; return 1; }
  echo "waiting for Claude's usage limit (resets $(hm "$until_t"))" > "$STATE/waiting"
  log "usage limit: waiting until $(hm "$until_t"), then the same item continues"
  issue_comment "Claude's usage limit: waiting until $(hm "$until_t"), then the same item continues."
  while [ "$(date +%s)" -lt "$until_t" ]; do
    [ "$(cut -d: -f1 "$STATE/request" 2>/dev/null)" = stop ] && { rm -f "$STATE/waiting"; return 1; }
    sleep 30
  done
  rm -f "$STATE/waiting"; log "usage limit wait over"; return 0
}
# paused: wait for "resume" (or stop); the heartbeat and the comment checks go on
wait_paused() {
  date '+%a %H:%M' > "$STATE/paused"; rm -f "$STATE/request"
  log "PAUSED (parked at a safe point): waiting for resume"; issue_comment "Paused at a safe point. Comment \`resume\` (or \`stop\`)."; issue_update
  while [ "$(date +%s)" -lt "$LOOP_END" ]; do
    case "$(cut -d: -f1 "$STATE/request" 2>/dev/null)" in
      resume) rm -f "$STATE/request" "$STATE/paused"; log "RESUMED"; issue_comment "Resumed."; issue_update; return 0 ;;
      stop) rm -f "$STATE/paused"; return 1 ;;
    esac
    sleep 10
  done
  rm -f "$STATE/paused"; return 1
}

# --- the loop -------------------------------------------------------------------------------------------------------------
n=0; why=""
fails_of() { cat "$STATE/fails-$1" 2>/dev/null || echo 0; }
used_of() { cat "$STATE/used-$1" 2>/dev/null || echo 0; }
rm -f "$STATE"/fails-* "$STATE"/used-*; rmdir "$STATE/comments.lock" 2>/dev/null
while [ "$(date +%s)" -lt "$LOOP_END" ]; do
  read_comments; apply_additions      # Terry's comments first (additions are kept even when a stop follows)
  # then requests: stop, pause (also from the release script)
  req=$(cut -d: -f1 "$STATE/request" 2>/dev/null)
  if [ "$req" = stop ]; then why=$(cut -d: -f2- "$STATE/request"); break; fi
  if [ "$req" = pause ]; then park "paused"; wait_paused || { why=$(cut -d: -f2- "$STATE/request" 2>/dev/null); why=${why:-paused until the stop time}; break; }; fi
  read_comments; apply_additions
  if [ "$(cut -d: -f1 "$STATE/request" 2>/dev/null)" = stop ] || [ "$(cut -d: -f1 "$STATE/request" 2>/dev/null)" = pause ]; then continue; fi
  # one heavy thing at a time: a light Mac before the next item
  if git_ok && ! tools/mac-check.sh mac > "$STATE/mac-check.txt" 2>&1; then
    log "mac-check refused ($(grep -m1 -E 'critical|swapping|running' "$STATE/mac-check.txt")): free-memory.sh and a 5-minute wait"
    tools/free-memory.sh >> "$LOG" 2>&1; sleep 300
  fi
  [ $DRY = yes ] && [ "$TEST" = no ] && line=$'dry\tdry run' || line=$(items | head -1)
  [ -z "$line" ] && { why="nothing runnable left"; break; }
  iid=$(printf "%s" "$line" | cut -f1); cap=$(item_cap "$line")
  if [ $(( cap - $(used_of "$iid") )) -lt 120 ]; then block_item "$iid" "hit its $(dur "$cap") cap"; continue; fi
  if [ "$(fails_of "$iid")" -ge 2 ]; then block_item "$iid" "failed twice (see the log)"; continue; fi
  echo "$iid (run $((n + 1)), started $(date '+%a %H:%M'))" > "$STATE/current"; issue_update
  n=$((n + 1)); t0=$(date +%s)
  deadline=$((t0 + cap - $(used_of "$iid"))); [ $deadline -gt "$LOOP_END" ] && deadline=$LOOP_END
  run_claude item "$deadline" "$n" "$iid"
  echo $(( $(used_of "$iid") + $(date +%s) - t0 )) > "$STATE/used-$iid"
  rm -f "$STATE/current"
  [ -n "$comment" ] && issue_comment "Run $n ($iid): ${status:-no status}
$comment" || issue_comment "Run $n ($iid) ended: ${status:-no status}."
  case "$status" in
    item-done|part-done) echo 0 > "$STATE/fails-$iid"; goto_main ;;
    nothing-runnable) why="nothing runnable left"; break ;;
    usage-limit) park "Claude's usage limit"; wait_usage || { why="Claude's usage limit"; break; } ;;
    weekly-limit) park "Claude's weekly usage limit"; why="Claude's weekly usage limit"; printf "\n## Usage limit\nThe weekly usage limit was reached at %s.\n" "$(date '+%a %H:%M')" >> "$RUNS"; break ;;
    stopped) park "$(cut -d: -f2- "$STATE/request" 2>/dev/null)" ;;
    no-time) why="time is up"; break ;;
    *) echo $(( $(fails_of "$iid") + 1 )) > "$STATE/fails-$iid"; park "the run ended with '${status:-no status}'" ;;
  esac
  [ $DRY = yes ] && [ "$TEST" = no ] && { why="dry run: one run only"; break; }
  issue_update
done
why=${why:-time is up}
log "the item loop stopped: $why"
issue_comment "The item loop stopped: $why. Winding down."

# --- wind-down ------------------------------------------------------------------------------------------------------------
REPORT="docs/reports/$DATE.md"
if [ $DRY = yes ] || [ "$TEST" = yes ]; then
  REPORT="$STATE/test-report.md"
  { echo "# TEST: Reed $KIND report $DATE (pre-flight test)"; echo
    echo "**Done:** a pre-flight test of tools/night.sh; no list item was touched. The loop stopped: $why."
    echo "**Waiting:** nothing."; echo "**Does Terry need to do anything?** No: this issue is a test and is closed automatically."; echo
    echo "## 1. Done"; echo "- Runs: $n, last status ${status:-none}"
    echo "- Queue (first items):"; items | head -6 | awk -F'\t' '{printf "  - %s: %s\n", $1, substr($2, 1, 80)}'; } > "$REPORT"
elif [ "$usage_stop" = no ]; then
  n=$((n + 1)); rm -f "$STATE/request"; run_claude wind-down "$WIND_END" "$n" ""
fi
goto_main
if [ $DRY = no ] && [ "$TEST" = no ] && [ ! -f "$REPORT" ]; then
  { echo "# Reed $KIND report $DATE"; echo
    echo "**Done:** see below (written by tools/night.sh itself: Claude couldn't write it; the loop stopped: $why)."
    echo "**Waiting:** see docs/todo.md."; echo "**Does Terry need to do anything?** Read below."; echo
    echo "## 1. Done"; [ -f "$RUNS" ] && cat "$RUNS" || echo "No run wrote its part."; echo
    echo "## 5. Health"; echo "- $(tools/minutes.sh 2>/dev/null)"; } > "$REPORT"
  git add "$REPORT" "$RUNS" 2>/dev/null && git commit -qm "$KIND report $DATE (written by tools/night.sh) [docs only]" && git push -q origin main
fi
# the Mac light, whatever happened; proof in the issue
kill "$MONITOR" 2>/dev/null; pkill -P "$MONITOR" 2>/dev/null
"$REPO/tools/free-memory.sh" > "$STATE/free-memory.txt" 2>&1
ps -axo pid,rss,command | grep -E "GradleDaemon|KotlinCompileDaemon|qemu-system|[Pp]ython" | grep -v grep | cut -c1-140 > "$STATE/ps-check.txt"
[ -s "$STATE/ps-check.txt" ] || echo "(none: no Gradle or Kotlin daemon, no emulator, no Python running)" > "$STATE/ps-check.txt"
REED_NIGHT_STATE="$STATE" REED_TEST="$TEST" tools/heartbeat-check.sh --remove >> "$LOG" 2>&1
kill "$HEART" 2>/dev/null; kill "$CAFF" 2>/dev/null; sleep 1
kill -0 "$CAFF" 2>/dev/null && caff="still running (pid $CAFF)" || caff="ended"
cat "$STATE/free-memory.txt" "$STATE/ps-check.txt" >> "$LOG"
body="$STATE/report-body.md"
{ cat "$REPORT"; echo; echo "## Wind-down"; echo "- caffeinate: $caff; heartbeat check removed; quiet Gradle limits back (free-memory.sh)."
  echo; echo "Heavy processes left (ps check):"; echo '```'; cat "$STATE/ps-check.txt"; echo '```'
  echo; echo "tools/free-memory.sh:"; echo '```'; cat "$STATE/free-memory.txt"; echo '```'; } > "$body"
timeout 60 gh label create night-report --color 5A1E24 --description "Reed's night run reports" -R "$SLUG" >/dev/null 2>&1
title="Reed $KIND report $DATE"; [ "$TEST" = yes ] || [ $DRY = yes ] && title="TEST: $title"
url=$(timeout 60 gh issue create -R "$SLUG" --label night-report --title "$title" --body-file "$body" 2>>"$LOG")
log "report issue: $url"
if [ -n "$ISSUE" ]; then
  issue_update
  timeout 60 gh issue close "$ISSUE" -R "$SLUG" --comment "$BOT The run ended ($why). Report: $url" >/dev/null 2>&1
fi
# a run finished: the morning watchdog's one "No night run" issue is closed (W5; real runs with a report issue only)
if [ "$TEST" = no ] && [ $DRY = no ] && [ -n "$url" ]; then
  timeout 60 tools/watchdog-issue.sh close "A $KIND run finished ($(date '+%a %d %b %H:%M')). Report: $url" >> "$LOG" 2>&1
fi
if [ "$TEST" = yes ] || [ $DRY = yes ]; then
  timeout 60 gh issue close "$url" -R "$SLUG" --comment "Pre-flight test, not a fault." >/dev/null 2>&1 && log "test report issue closed"
  [ -n "$ISSUE" ] && timeout 60 gh issue comment "$ISSUE" -R "$SLUG" --body "Pre-flight test, not a fault." >/dev/null 2>&1
fi
pkill -P "$WATCHDOG" 2>/dev/null; kill "$WATCHDOG" 2>/dev/null
date '+%a %H:%M' > "$STATE/ended"; rm -f "$STATE/pid" "$STATE/request" "$STATE/current"
log "$KIND run finished at $(date '+%a %H:%M') (runs: $n, why: $why, usage-limit stop: $usage_stop)"
