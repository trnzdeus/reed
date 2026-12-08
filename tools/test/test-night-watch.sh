#!/bin/bash
# Tests of tools/night-watch.sh and tools/night-step.sh with a fake state folder, list, log, power and memory
# (running, paused, usage-limit wait, finished, no run). Nothing real is read or touched. ~2 s; runs on CI.
#   tools/test/test-night-watch.sh
set -u
cd "$(dirname "$0")/../.." || exit 1
export LC_ALL=en_US.UTF-8 TZ=UTC
D=$(mktemp -d)
export REED_NIGHT_STATE="$D/state" REED_TODO="$D/todo.md" REED_TODO_AT_START="$D/todo-start.md" REED_NIGHT_LOG="$D/night.log"
export REED_FAKE_POWER_FILE="$D/power" REED_FAKE_PRESSURE=1
mkdir -p "$REED_NIGHT_STATE"
PASS=0; FAIL=0
check() { local what=$1; shift; if "$@"; then PASS=$((PASS + 1)); echo "PASS  $what"; else FAIL=$((FAIL + 1)); echo "FAIL  $what"; fi; }
OUT="$D/out"
show() { tools/night-watch.sh --once > "$OUT" 2>&1; }
has() { grep -qF -- "$1" "$OUT"; }
hasnt() { ! grep -qF -- "$1" "$OUT"; }
fits80() { local l; while IFS= read -r l; do [ ${#l} -le 80 ] || return 1; done < "$OUT"; }   # characters, not bytes

# --- no run has ever started ---
show
check "no run ever: says so" has "none has been started on this Mac yet"

# --- a running weekend run ---
NOW=$(date +%s); ST=$((NOW - 5520)); S="$REED_NIGHT_STATE"
export REED_WATCH_NOW=$NOW    # a fixed "now", so the minutes never tick over during the test
echo "$ST" > "$S/started"; echo $((ST + 28320)) > "$S/until"; echo $$ > "$S/pid"; echo $((NOW - 60)) > "$S/heartbeat"
cat > "$D/todo-start.md" <<'EOF'
## The list
A1. [night] First thing. Cap 1h.
    - details
A2. [night] Comic momentum. Cap 3h. Branch step-a2.
    - details (with a "quote")
A3. [night] Third thing (a note). Cap 2h.
A4. [night] Fourth thing. Cap 2h.
9. [terry] Not a night item.
EOF
cat > "$D/todo.md" <<'EOF'
## The list
A1. [night] First thing. Cap 1h.
    - details
    DONE 2026-12-08, abc1234: done
A2. [night] Comic momentum. Cap 3h. Branch step-a2.
    - details (with a "quote")
    IN PROGRESS: night 2026-12-08 RUN 3, step-a2
A3. [night] Third thing (a note). Cap 2h.
    BLOCKED 2026-12-08: needs X
A4. [night] Fourth thing. Cap 2h.
A5. [night] Added later. Cap 2h.
9. [terry] Not a night item.
EOF
printf "2026-12-08 22:40:00 weekend run: start Tue 22:40\n2026-12-08 22:51:07 run 1 (item A1) ended: exit 0, status item-done\n2026-12-08 22:52:00 run 2 (item A2) starts\n" > "$D/night.log"
echo "Now drawing AC Power" > "$D/power"; echo " -InternalBattery-0	92%; charged;" >> "$D/power"
echo 1500 > "$S/used-A2"
tools/night-step.sh "4/7 emulator gesture tests"; touch -t 202001010000 "$S/step"     # an old step (a previous item)
echo "A2 (run 3, started Tue 23:10)" > "$S/current"
show
check "running: header says weekend and the stop time" grep -qE '^Reed weekend run · started [A-Z][a-z]{2} [0-9]{2}:[0-9]{2} · stops ' "$OUT"
check "  time bar: used and left in words, 'about'" has "about 1 h 32 min used · 6 h 20 min left"
check "  jobs exact: 1 done, 1 blocked of 5 (incl. one added later)" has "1 of 5 done · 1 blocked"
check "  the jobs bar has 4 of 20 cells" has "Jobs   [████░░░░░░░░░░░░░░░░]"
check "  now: the item and its short title" has "Now    A2 Comic momentum"
check "  cap bar: earlier runs + this one, of 3 h" has "about 25 min of its 3 h cap"
check "  an old step is not shown" has "(no step written yet)"
tools/night-step.sh "4/7 emulator gesture tests"; show
check "  a fresh step is shown" has "step 4 of 7: emulator gesture tests"
check "  next: the first runnable item after it" has "Next   A4"
check "  last: the time and what ended" has "Last   22:51 A1 done"
check "  health: heartbeat, charger, memory" has "Health heartbeat 1 min ago · on charger 92% · memory OK"
check "  no warnings on the charger" hasnt "! "
check "  every line fits 80 columns" fits80
check "  plain characters only (full block, light shade; no colour codes)" bash -c "! grep -q $'\033' '$OUT'"

# light: one refresh every 5 s must cost well under 1% CPU, i.e. under 50 ms of CPU per refresh
# (--bench: the refresh loop itself, its own CPU + what it starts, without the git calls the fake list skips)
PER=$(tools/night-watch.sh --bench 50); echo "      (one refresh: $PER ms of CPU = $(awk -v p="$PER" 'BEGIN{printf "%.2f", p / 50}')% at one per 5 s)"
check "light: one refresh under 50 ms of CPU (1% at one per 5 s)" awk -v p="$PER" 'BEGIN{exit !(p != "" && p < 50)}'

# the live view: refreshes every 5 s, stops quietly when its window closes
tools/night-watch.sh > "$D/live" 2>&1 & LP=$!; sleep 6; kill -TERM $LP; wait $LP; LCODE=$?
check "live view: refreshed twice in 6 s" test "$(grep -c 'refreshes every 5 s' "$D/live")" = 2
check "  clears the screen between refreshes" grep -q $'\033\[H\033\[2J' "$D/live"
check "  stops quietly (exit 0, no error)" bash -c "[ $LCODE = 0 ] && ! grep -q Traceback '$D/live'"

# --- warnings ---
printf "Now drawing from 'Battery Power'\n -InternalBattery-0	41%%; discharging;\n" > "$D/power"; show
check "battery: health says it" has "on battery 41%"
check "  and a plain warning" has "! On battery (41%): below 25% the run winds down by itself."
date '+%a %H:%M' > "$S/paused"; show
check "paused from the phone: a warning" has "! PAUSED since"
rm "$S/paused"
echo "waiting for Claude's usage limit (resets Wed 01:10)" > "$S/waiting"; show
check "usage-limit wait: with the reset time" has "! Waiting: waiting for Claude's usage limit (resets Wed 01:10)"
rm "$S/waiting"
echo $((NOW - 1200)) > "$S/heartbeat"; show
check "old heartbeat (20 min): a warning" has "! The heartbeat is 20 min old"
echo $((NOW - 60)) > "$S/heartbeat"
REED_FAKE_PRESSURE=4 tools/night-watch.sh --once > "$OUT"
check "critical memory pressure is shown" has "memory pressure: CRITICAL"
rm "$S/current"; show
check "between items" has "Now    between items"
echo "A5 (run 4, started Wed 01:00)" > "$S/current"
printf "A9. [night] A very long title that goes on and on and on and on and on and on and on and on forever. Cap 1h.\n" >> "$D/todo.md"
echo "A9 (run 5, started Wed 01:00)" > "$S/current"; show
check "a long title is cut to 80 columns" fits80
check "  with an ellipsis" grep -q '…$' "$OUT"

# --- finished ---
rm -f "$S/pid" "$S/current"; echo "Wed 06:41" > "$S/ended"
printf "2026-12-09 06:30:01 the item loop stopped: time is up\n2026-12-09 06:41:00 report issue: https://github.com/example/reed/issues/70\n" >> "$D/night.log"
show
check "finished: no run is going" has "Reed weekend run · no run is going"
check "  when it ended" has "· ended Wed 06:41"
check "  why" has "Why    time is up"
check "  the report issue's link" has "Report https://github.com/example/reed/issues/70"
check "  fits 80 columns" fits80
# a new run on the same day only reads its own part of the log
printf "2026-12-09 21:00:00 night run: start Wed 21:00\n" >> "$D/night.log"; echo $$ > "$S/pid"; echo "$NOW" > "$S/started"; show
check "a later run on the same log: nothing finished yet" has "Last   nothing finished yet in this run"
check "  and it's a night run" has "Reed night run · started"

# --- the rules and the helper ---
check "night-step.sh without words: usage, exit 2" bash -c "tools/night-step.sh >/dev/null; [ \$? = 2 ]"
# night-watch.sh holds the rule inside a single-quoted Python program, where each ' is written '"'"'
rule() { sed "s/'\"'\"'/'/g" "$1" | grep -oE "awk '/\^ \*R[^']*'" | head -1; }
same_rule() { [ -n "$(rule tools/night.sh)" ] && [ "$(rule tools/night.sh)" = "$(rule tools/night-watch.sh)" ] \
  && grep -qF 'DONE|BLOCKED) [0-9]' tools/night.sh && grep -qF 'DONE|BLOCKED) [0-9]' tools/night-watch.sh; }
check "the list rule is identical to night.sh's items()" same_rule
check "no network calls (no gh, curl, wget, git fetch)" bash -c "! grep -vE '^ *#' tools/night-watch.sh | grep -qE '(^|[ (|;])(gh|curl|wget) |git (fetch|pull|push)'"
check "night-watch.sh parses" bash -n tools/night-watch.sh

rm -rf "$D"
echo "night-watch tests: $PASS passed, $FAIL failed"
[ "$FAIL" = 0 ]
