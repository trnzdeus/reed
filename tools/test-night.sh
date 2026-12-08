#!/bin/bash
# Pre-flight tests of tools/night.sh (weekend mode) with a FAKE Claude (tools/test/fake-claude.sh): no real list item,
# no git writes, no phone, no build. Each scenario has its own state folder, list and log, short timings, and checks the
# log for what must happen. Test issues are titled TEST and closed with "Pre-flight test, not a fault."; test comments
# are deleted again. The power reading is faked inside the scenarios (charger or battery both work).
#
#   tools/test-night.sh            all scenarios (~12 min)
#   tools/test-night.sh battery    one (start-stop, done, pause, usage, weekly, battery, caps, heartbeat, release)
set -u
cd "$(dirname "$0")/.." || exit 1
SLUG=trnzdeus/reed
BASE="${TMPDIR:-/tmp}/reed-night-tests"
PASS=0; FAIL=0; RESULTS=()
export REED_TEST=yes REED_FAKE_CLAUDE="$PWD/tools/test/fake-claude.sh"
export REED_MONITOR_S=2 REED_POLL_S=4 REED_HEARTBEAT_S=5 REED_WIND_S=5 REED_HARD_S=60 REED_FINISH_S=4

setup() {  # $1 = scenario name
  S="$BASE/$1"; rm -rf "$S"; mkdir -p "$S"
  export REED_NIGHT_STATE="$S" REED_NIGHT_LOG="$S/run.log" REED_TODO="$S/todo.md" REED_FAKE_POWER_FILE="$S/power"
  echo "Now drawing from 'AC Power'" > "$S/power"
  cat > "$S/todo.md" <<'EOF'
## The list
X1. [night] Test item one (pre-flight). Cap 1h.
X2. [night] Test item two (pre-flight). Cap 1h.
X3. [night] Final re-test (pre-flight).
EOF
}
waitlog() {  # $1 = text, $2 = seconds: wait until the log has it
  for _ in $(seq "$2"); do grep -qF "$1" "$REED_NIGHT_LOG" 2>/dev/null && return 0; sleep 1; done; return 1
}
waitend() { for _ in $(seq "${1:-150}"); do [ -f "$S/pid" ] && kill -0 "$(cat "$S/pid")" 2>/dev/null || return 0; sleep 1; done; return 1; }
check() {  # $1 = scenario, $2 = what, then the test command
  local sc=$1 what=$2; shift 2
  if "$@"; then PASS=$((PASS + 1)); RESULTS+=("PASS  $sc: $what"); else FAIL=$((FAIL + 1)); RESULTS+=("FAIL  $sc: $what"); fi
}
start() { tools/night.sh --until "+${1}s" > "$S/start.out" 2>&1; cat "$S/start.out"; }
issue_of() { for _ in $(seq 30); do [ -s "$S/issue" ] && { cat "$S/issue"; return; }; sleep 1; done; }
comment() { gh api "repos/$SLUG/issues/$1/comments" -f body="$2" --jq .id; }
delete_comment() { gh api -X DELETE "repos/$SLUG/issues/comments/$1" >/dev/null 2>&1; }

t_start_stop() {
  setup start-stop; export FAKE_MODE=long
  start 200
  check start-stop "prints the start line" grep -q "Weekend run started at" "$S/start.out"
  check start-stop "opens the weekend issue" test -n "$(issue_of)"
  waitlog "run 1 (item X1) starts" 30
  check start-stop "status prints one line with the item" bash -c "tools/night.sh status | grep -q 'X1 (run 1'"
  tools/night.sh stop >/dev/null
  check start-stop "stop parks the current run" waitlog "stopping the current run" 20
  check start-stop "the loop stops with the reason" waitlog "item loop stopped: Terry typed tools/night.sh stop" 30
  waitend 120
  check start-stop "the wind-down finishes" grep -q "weekend run finished" "$REED_NIGHT_LOG"
  check start-stop "report issue made and closed" grep -q "test report issue closed" "$REED_NIGHT_LOG"
  check start-stop "the ps check is in the report" grep -q "Heavy processes left" "$S/report-body.md"
  check start-stop "caffeinate ended" grep -q "caffeinate: ended" "$S/report-body.md"
}
t_done() {
  setup done; export FAKE_MODE=done
  start 150
  check done "both items run, then nothing runnable" waitlog "item loop stopped: nothing runnable left" 90
  waitend 120
  check done "runs posted a comment each" bash -c "gh api repos/$SLUG/issues/$(cat "$S/issue")/comments --jq '.[].body' | grep -c 'Test item finished' | grep -qx 3"
  check done "the weekend issue is closed with the report link" bash -c "gh issue view $(cat "$S/issue") -R $SLUG --json state,comments -q '.state' | grep -q CLOSED"
}
t_pause() {
  setup pause; export FAKE_MODE=long
  start 240; i=$(issue_of)
  waitlog "run 1 (item X1) starts" 30
  c1=$(comment "$i" "Test problem from the phone: chapter 3 jumps to the wrong place (pre-flight test)")
  c4=$(comment "$i" "Add to the END of the queue: a pre-flight test request")
  sleep 6
  c2=$(comment "$i" "pause")
  check pause "a 'pause' comment parks the run" waitlog "PAUSED (parked at a safe point)" 40
  check pause "status says PAUSED" bash -c "tools/night.sh status | grep -q PAUSED"
  c3=$(comment "$i" "resume")
  check pause "a 'resume' comment resumes it" waitlog "RESUMED" 40
  check pause "the problem comment became the next item (T1)" waitlog "run 2 (item T1) starts" 40
  check pause "T1 sits before X1 in the list" bash -c "grep -n '^T1\\.\\|^X1\\.' '$S/todo.md' | head -1 | grep -q T1"
  check pause "'Add to the END' goes before the final re-test" bash -c "for _ in \$(seq 30); do awk '/^T2\\./{t=NR} /^X3\\./{x=NR} END{exit !(t && t < x)}' '$S/todo.md' && exit 0; sleep 1; done; exit 1"
  c5=$(comment "$i" "stop")
  check pause "a 'stop' comment stops it" waitlog "item loop stopped: Terry commented" 40
  waitend 120
  for c in $c1 $c2 $c3 $c4 $c5; do delete_comment "$c"; done
  check pause "the test comments are deleted" bash -c "! gh api repos/$SLUG/issues/$i/comments --jq '.[].body' | grep -qx 'pause'"
}
t_usage() {
  setup usage; export FAKE_MODE=usage-once FAKE_RESET_S=20
  start 180
  check usage "a usage limit waits for the reset" waitlog "usage limit: waiting until" 40
  check usage "status shows the wait" bash -c "tools/night.sh status | grep -q 'waiting for Claude'"
  check usage "the wait ends" waitlog "usage limit wait over" 150
  check usage "the same item continues after the wait" waitlog "run 2 (item X1) starts" 30
  check usage "and finishes" waitlog "run 2 (item X1) ended: exit 0, status item-done" 30
  tools/night.sh stop >/dev/null; waitend 120
}
t_weekly() {
  setup weekly; export FAKE_MODE=weekly
  start 150
  check weekly "a weekly limit winds down" waitlog "item loop stopped: Claude's weekly usage limit" 40
  waitend 120
  check weekly "the wind-down finishes" grep -q "weekend run finished" "$REED_NIGHT_LOG"
}
batt() { printf "Now drawing from 'Battery Power'\n -InternalBattery-0 (id=1)\t%s%%; discharging; 3:00 remaining\n" "$1" > "$S/power"; }
t_battery() {
  setup battery; export FAKE_MODE=long
  batt 30; start 1 >/dev/null
  check battery "refuses to start on battery below 50%" grep -q "the run did NOT start" "$S/start.out"
  batt 80; start 200
  check battery "starts on battery with 80%" grep -q "Weekend run started at" "$S/start.out"
  waitlog "run 1 (item X1) starts" 30
  check battery "notices the battery" waitlog "on battery (80%)" 20
  sleep 6
  check battery "keeps going above 25%" bash -c "! grep -q 'battery at ' '$REED_NIGHT_LOG'"
  batt 20
  check battery "below 25%: the step gets its extra time" waitlog "battery at 20%: the current step gets" 30
  check battery "then the run is parked and winds down" waitlog "item loop stopped: the battery fell below 25%" 40
  waitend 120
  check battery "never restarts by itself" bash -c "! grep -q 'run 2 ' '$REED_NIGHT_LOG'"
}
t_caps() {
  setup caps
  printf '## The list\nX1. [night] Fails twice (pre-flight). Cap 1h.\nX2. [night] Hits its cap (pre-flight). Cap 0.006h.\n' > "$S/todo.md"
  export FAKE_MODE=fail
  start 200
  check caps "two failed runs → BLOCKED" waitlog "BLOCKED X1: failed twice" 60
  export FAKE_MODE=long   # (the next runs start with this mode only if night.sh re-reads it: it doesn't; X2 also fails)
  check caps "the list says BLOCKED with the reason" grep -q "BLOCKED .*failed twice" "$S/todo.md"
  check caps "Needs Terry lists it" grep -q "X1 is BLOCKED" "$S/test-needs.md"
  tools/night.sh stop >/dev/null; waitend 120
}
t_cap_time() {
  setup cap-time
  printf '## The list\nX1. [night] Hits its cap (pre-flight). Cap 0.04h.\n' > "$S/todo.md"
  export FAKE_MODE=long
  start 300
  check cap-time "the run is stopped at the item's cap (144 s)" waitlog "run 1 (item X1) ended: exit 124" 200
  check cap-time "then the item is parked and BLOCKED" waitlog "BLOCKED X1: hit its" 30
  check cap-time "and the loop goes on (nothing else runnable)" waitlog "item loop stopped: nothing runnable left" 30
  waitend 150
}
t_heartbeat() {
  setup heartbeat
  echo $(( $(date +%s) - 7200 )) > "$S/heartbeat"
  REED_TEST=yes tools/heartbeat-check.sh --install > "$S/hb-install.out" 2>&1
  check heartbeat "the launchd check installs" grep -q "heartbeat check installed" "$S/hb-install.out"
  launchctl kickstart -k "gui/$(id -u)/com.reed.night.heartbeat.test" 2>/dev/null
  for _ in $(seq 60); do [ -f "$S/alarm-sent" ] && break; sleep 1; done
  check heartbeat "a 2-hour-old heartbeat opens the alarm issue (from launchd)" test -f "$S/alarm-sent"
  for _ in $(seq 20); do grep -q "test alarm closed" "$S/heartbeat-check.log" 2>/dev/null && break; sleep 1; done
  check heartbeat "the alarm issue is closed again" bash -c "u=\$(grep -oE 'closed: https://[^ ]+' '$S/heartbeat-check.log' | cut -d' ' -f2); [ -n \"\$u\" ] && gh issue view \"\$u\" --json state -q .state | grep -q CLOSED"
  launchctl kickstart -k "gui/$(id -u)/com.reed.night.heartbeat.test" 2>/dev/null; sleep 5
  check heartbeat "only one alarm" bash -c "[ \$(grep -c ALARM '$S/heartbeat-check.log') -eq 1 ]"
  REED_TEST=yes tools/heartbeat-check.sh --remove > "$S/hb-remove.out" 2>&1
  check heartbeat "the wind-down removes it" grep -q "heartbeat check removed" "$S/hb-remove.out"
}
t_release() {
  setup release; export FAKE_MODE=long
  start 200
  waitlog "run 1 (item X1) starts" 30
  tools/release.sh --test-pause > "$S/release.out" 2>&1
  check release "release.sh pauses the run at a safe point" grep -q "Test: paused OK" "$S/release.out"
  check release "the run parked and paused" grep -q "PAUSED (parked at a safe point)" "$REED_NIGHT_LOG"
  check release "release.sh resumes it" waitlog "RESUMED" 30
  tools/night.sh stop >/dev/null; waitend 120
}

all="start_stop done pause usage weekly battery caps cap_time heartbeat release"
for t in ${1:-$all}; do t=${t//-/_}; echo "--- $t"; "t_$t"; done
echo; printf "%s\n" "${RESULTS[@]}"; echo; echo "$PASS passed, $FAIL failed."
[ "$FAIL" -eq 0 ]
