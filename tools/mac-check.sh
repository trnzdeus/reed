#!/bin/bash
# One heavy job at a time on the Mac (16 GB). Run this before every long test or timing run:
#
#   tools/mac-check.sh emulator   before an emulator run (tests, timings, the ear check's clips)
#   tools/mac-check.sh mac        before a heavy Mac-side job (Whisper / the ear check, the five-book Gradle tests)
#   tools/mac-check.sh strict     before a stage's timing session (Step 47): the emulator checks, and also a freshly
#                                 restarted Mac (up < 60 min), swap < 512 MB, on the charger, caffeinate running
#
#   tools/mac-check.sh --room   the day session (tools/day.sh): "yes" (exit 0) only when memory pressure is normal and at
#                                 least 4 GB is available; then a quick compile of one module is allowed, else none
#
#   tools/mac-check.sh emulator --wait   (or mac --wait) on a refusal, tries again every minute for up to 20 minutes
#
# It prints free memory and swap, lists leftover emulators, Gradle and Kotlin daemons and Python (Whisper) processes,
# and the biggest programs. Normal steps (emulator / mac; Terry, 26 Nov 2026: he needs his browser open while Reed is
# built) refuse (exit 1) and say what to close only when:
#   - macOS reports its memory pressure as "critical", or the Mac is swapping heavily right now (over 64 MB written out
#     to swap in a 10-second sample). Pressure "warning", a little swapping, old swap or an open browser are fine: the
#     check says "UNDER MEMORY PRESSURE" and any speed numbers from that run are marked "under memory pressure,
#     indicative only";
#   - Whisper / the ear check or another speech job is running (never at the same time as the emulator);
#   - emulator mode: Gradle or Kotlin daemons are still running (run ./gradlew --stop), or more than one emulator;
#   - mac mode: an emulator is running.
# Strict mode (timing sessions only) also refuses at pressure "warning", any swapping now, swap >= 512 MB, an open web
# browser, no charger, no caffeinate or a Mac up for an hour or more.
# tools/device-test.sh runs `./gradlew --stop` and this check (emulator mode, --wait) by itself before every emulator run.
#
# During a timing session (fix step after the comics timing session, 25 Nov 2026: the Mac began to swap 45 min in and
# every number after that was 3-5x too slow):
#   tools/mac-check.sh --watch LOG    run in the background for the whole session: every 30 s it writes memory pressure,
#                                     swap and what was swapped out to LOG; at the first bad check (pressure not normal,
#                                     swap >= 512 MB, or over 64 MB swapped out in 30 s) it writes "FAILED <time> <why>"
#                                     and ends. Every measurement taken after that time is invalid: the session stops.
#   tools/mac-check.sh --status LOG   before (and after) each measurement: prints "OK <time>" (exit 0) or the FAILED
#                                     line (exit 1); also exit 1 if the watch has stopped writing (it isn't running).
#   tools/mac-check.sh --settled      the emulator has been up 15 min since a cold boot (exit 0), else how long to wait
#                                     (exit 1): never time anything on a freshly booted emulator (it's 2-5x slower).
# Strict mode also shows the 5 programs using the most memory (helpers counted with their app) and refuses while a
# web browser is open.
set -u
# adb for the emulator checks, also when the shell's PATH doesn't have it (like tools/device-test.sh)
export PATH="$PATH:$HOME/Library/Android/sdk/platform-tools"
WATCH_S=30
WATCH_SWAP_MB=512
WATCH_SWAPPED_MB=64
SETTLE_MIN=15

pressure_now() {
  # tests only (tools/day.sh --test-pause): a file holding "normal" / "warning" / "critical" stands in for macOS's reading
  if [ -n "${REED_FAKE_PRESSURE_FILE:-}" ] && [ -s "$REED_FAKE_PRESSURE_FILE" ]; then cat "$REED_FAKE_PRESSURE_FILE"; return; fi
  local level
  level=$(sysctl -n kern.memorystatus_vm_pressure_level 2>/dev/null || echo 1)
  case "$level" in
    1) echo normal ;; 2) echo warning ;; 4) echo critical ;; *) echo "level-$level" ;;
  esac
}
swap_now() { sysctl -n vm.swapusage | sed -E 's/.*used = ([0-9.]+)M.*/\1/' | cut -d. -f1; }
swapouts_now() { vm_stat | awk '/Swapouts/ { gsub("\\.", "", $2); print $2 }'; }

if [ "${1:-}" = --watch ]; then
  LOG=${2:?Usage: tools/mac-check.sh --watch LOG}
  page_kb=$(( $(sysctl -n hw.pagesize) / 1024 ))
  echo "# mac-check watch started $(date '+%F %T'): every ${WATCH_S} s; fails at pressure != normal, swap >= ${WATCH_SWAP_MB} MB, > ${WATCH_SWAPPED_MB} MB swapped out in ${WATCH_S} s" >> "$LOG"
  prev=$(swapouts_now)
  while true; do
    p=$(pressure_now); sw=$(swap_now); cur=$(swapouts_now)
    swapped=$(( (cur - prev) * page_kb / 1024 )); prev=$cur
    emu=$(adb -e shell cat /proc/uptime 2>/dev/null | tr -d '\r' | cut -d. -f1)
    [ -n "$emu" ] && emu="${emu}s" || emu=none
    line="$(date '+%F %T') pressure=$p swap=${sw}MB swapped=${swapped}MB emulator_up=$emu"
    why=""
    [ "$p" != normal ] && why="memory pressure $p"
    [ "${sw:-0}" -ge "$WATCH_SWAP_MB" ] && why="${why:+$why; }swap ${sw} MB"
    [ "$swapped" -gt "$WATCH_SWAPPED_MB" ] && why="${why:+$why; }${swapped} MB swapped out in ${WATCH_S} s"
    if [ -n "$why" ]; then
      echo "FAILED $(date '+%F %T') $why   ($line)" >> "$LOG"
      echo "mac-check watch: FAILED: $why. Measurements from now on are invalid; stop the session." >&2
      exit 1
    fi
    echo "OK $line" >> "$LOG"
    sleep "$WATCH_S"
  done
fi
if [ "${1:-}" = --status ]; then
  LOG=${2:?Usage: tools/mac-check.sh --status LOG}
  [ -f "$LOG" ] || { echo "NO WATCH LOG $LOG (start tools/mac-check.sh --watch $LOG first)"; exit 1; }
  if grep -q '^FAILED' "$LOG"; then grep -m1 '^FAILED' "$LOG"; exit 1; fi
  last=$(grep '^OK' "$LOG" | tail -1)
  age=$(( $(date +%s) - $(stat -f %m "$LOG") ))
  if [ "$age" -gt $((WATCH_S * 3)) ]; then echo "STALE: the watch hasn't written for ${age} s (is it running?). Last: $last"; exit 1; fi
  echo "$last"
  exit 0
fi
if [ "${1:-}" = --room ]; then
  # the day session's check before a quick local compile: yes (exit 0) only at pressure "normal" with >= 4 GB available
  # (free + inactive + speculative + purgeable pages: what macOS can hand out without swapping)
  p=$(pressure_now)
  page=$(sysctl -n hw.pagesize)
  avail=$(vm_stat | awk -v p="$page" '/Pages free/ {f=$3} /Pages inactive/ {i=$3} /Pages speculative/ {s=$3} /Pages purgeable/ {g=$3}
    END { gsub("\\.","",f); gsub("\\.","",i); gsub("\\.","",s); gsub("\\.","",g); printf "%d", (f+i+s+g)*p/1048576 }')
  if [ "$p" = normal ] && [ "$avail" -ge 4096 ]; then echo "ROOM yes: pressure normal, ${avail} MB available"; exit 0; fi
  echo "ROOM no: pressure $p, ${avail} MB available (needs normal and >= 4096 MB)"; exit 1
fi
if [ "${1:-}" = --settled ]; then
  up=$(adb -e shell cat /proc/uptime 2>/dev/null | tr -d '\r' | cut -d. -f1)
  [ -n "$up" ] || { echo "No emulator running."; exit 1; }
  if [ "$up" -lt $((SETTLE_MIN * 60)) ]; then
    echo "The emulator booted $((up / 60)) min ago: wait $(( SETTLE_MIN - up / 60 )) more min before timing anything."; exit 1
  fi
  echo "The emulator has been up $((up / 60)) min: settled."
  exit 0
fi

if [ "${2:-}" = --wait ] && [ "${1:-}" != strict ]; then
  for try in $(seq 20); do
    out=$("$0" "$1" 2>&1); code=$?
    if [ "$code" -eq 0 ] || [ "$try" -eq 20 ] || ! printf "%s" "$out" | grep -qE "memory pressure as critical|swapping heavily"; then
      printf "%s\n" "$out"; exit "$code"
    fi
    echo "mac-check: $(printf "%s" "$out" | grep -m1 -E "critical|swapping heavily" | sed 's/^ *- //') Trying again in 1 min ($try of 20)."
    sleep 60
  done
fi
MODE=${1:-}
if [ "$MODE" != emulator ] && [ "$MODE" != mac ] && [ "$MODE" != strict ]; then
  echo "Usage: tools/mac-check.sh emulator|mac|strict" >&2
  exit 2
fi
STRICT=0
if [ "$MODE" = strict ]; then STRICT=1; MODE=emulator; fi
STRICT_SWAP_MB=512
STRICT_UP_MIN=60
HEAVY_SWAP_MB=64   # normal steps: more than this written out to swap in the sample = swapping heavily
SAMPLE_S=10

mb() { awk '{ printf "%d", $1 / 1024 }'; }  # kB -> MB
# processes whose command line (list) or program name (list_named) matches a pattern: "pid  MB  command"
list() { show_pids "$(pgrep -f "$1" 2>/dev/null)"; }
list_named() { show_pids "$(pgrep -i "$1" 2>/dev/null)"; }
show_pids() {
  printf "%s\n" "$1" | grep . | while read -r pid; do
    [ "$pid" = "$$" ] && continue
    rss=$(ps -o rss= -p "$pid" 2>/dev/null | tr -d ' ') || continue
    [ -z "$rss" ] && continue
    cmd=$(ps -o command= -p "$pid" 2>/dev/null | cut -c1-110)
    printf "    %-7s %5s MB  %s\n" "$pid" "$(echo "$rss" | mb)" "$cmd"
  done
}

total_gb=$(( $(sysctl -n hw.memsize) / 1073741824 ))
free_pct=$(memory_pressure 2>/dev/null | awk -F': ' '/free percentage/ { print $2 }')
swap_mb=$(sysctl -n vm.swapusage | sed -E 's/.*used = ([0-9.]+)M.*/\1/' | cut -d. -f1)
# macOS's own pressure level: 1 normal, 2 warning, 4 critical
level=$(sysctl -n kern.memorystatus_vm_pressure_level 2>/dev/null || echo 1)
case "$level" in 1) pressure=normal ;; 2) pressure=warning ;; 4) pressure=critical ;; *) pressure="level $level" ;; esac
# swapping right now: pages written out to swap during a short sample
swapouts() { vm_stat | awk '/Swapouts/ { gsub("\\.", "", $2); print $2 }'; }
s0=$(swapouts); sleep "$SAMPLE_S"; s1=$(swapouts)
page_kb=$(( $(sysctl -n hw.pagesize) / 1024 ))
swapped_mb=$(( (s1 - s0) * page_kb / 1024 ))
echo "Mac: ${total_gb} GB memory, ${free_pct:-?} free, pressure ${pressure}, swap used ${swap_mb} MB, swapped out ${swapped_mb} MB in the last ${SAMPLE_S} s ($((s1 - s0)) pages)"

emulators=$(list 'qemu-system')
gradle=$(list 'GradleDaemon|GradleWrapperMain|gradle-wrapper.jar')
kotlin=$(list 'KotlinCompileDaemon|kotlin-daemon')
python=$(list_named 'python')
# the heavy ones: Whisper / the ear check, the landmark and Experiment 2 speech scripts, whisper.cpp
heavy_python=$(pgrep -i python 2>/dev/null | while read -r pid; do
  ps -o command= -p "$pid" 2>/dev/null | grep -qE 'whisper|earcheck|transcript_truth|recognise\.py|experiment-2' && echo "$pid"
done)
speech=$( { show_pids "$heavy_python"; list_named 'whisper'; } | grep . )

show() { echo "  $1:"; if [ -n "$2" ]; then echo "$2"; else echo "    none"; fi; }
show "Emulators" "$emulators"
show "Gradle daemons" "$gradle"
show "Kotlin daemons" "$kotlin"
show "Python processes (Whisper and other speech jobs are the heavy ones)" "$python"
echo "  Biggest programs:"
ps -Ao rss=,comm= | sort -rn | head -6 | while read -r rss comm; do
  printf "    %5s MB  %s\n" "$(echo "$rss" | mb)" "$(basename "$comm" | cut -c1-80)"
done

problems=()
notes=()
if [ "$level" = 4 ]; then
  problems+=("macOS reports memory pressure as critical. Close big programs from the list above (browsers first) and wait a minute.")
elif [ "$level" != 1 ]; then
  if [ "$STRICT" = 1 ]; then problems+=("macOS reports memory pressure as ${pressure}: a timing session needs normal. Close big programs (browsers first).")
  else notes+=("memory pressure ${pressure}"); fi
fi
if [ "$swapped_mb" -gt "$HEAVY_SWAP_MB" ]; then
  problems+=("The Mac is swapping heavily right now (${swapped_mb} MB written to swap in ${SAMPLE_S} s). Close big programs from the list above, wait a minute, then try again.")
elif [ "$((s1 - s0))" -gt 0 ]; then
  if [ "$STRICT" = 1 ]; then problems+=("The Mac is swapping right now ($((s1 - s0)) pages in ${SAMPLE_S} s): a timing session needs none.")
  else notes+=("a little swapping (${swapped_mb} MB in ${SAMPLE_S} s)"); fi
fi
if [ -n "$speech" ]; then
  problems+=("Whisper / a speech job is running (above). Let it finish or stop it first: never at the same time as the emulator or another heavy job.")
fi
n_emu=$(printf "%s" "$emulators" | grep -c . || true)
if [ "$MODE" = emulator ]; then
  if [ -n "$gradle$kotlin" ]; then
    problems+=("Gradle/Kotlin daemons are still running. Run: ./gradlew --stop; pkill -f KotlinCompileDaemon   (tools/device-test.sh does both itself)")
  fi
  if [ "$n_emu" -gt 1 ]; then
    problems+=("$n_emu emulators are running. Keep one: adb -s <serial> emu kill for the others (adb devices lists them).")
  fi
else
  if [ "$n_emu" -gt 0 ]; then
    problems+=("An emulator is running. Stop it first: adb emu kill   (never a heavy Mac job and the emulator at once)")
  fi
fi

if [ "$STRICT" = 1 ]; then
  # the 5 biggest memory users, each app with all its helpers (a browser is many processes)
  echo "  Top 5 memory users (an app with its helpers):"
  ps -Ao rss=,command= | awk '{
      rss = $1; $1 = ""; cmd = $0
      if (match(cmd, /\/[^\/]+\.app\//)) { name = substr(cmd, RSTART + 1, RLENGTH - 6) } else { n = split($2, a, "/"); name = a[n] }
      sum[name] += rss
    } END { for (n in sum) printf "%d\t%s\n", sum[n] / 1024, n }' | sort -rn | head -5 | while IFS="$(printf '\t')" read -r m n; do
    printf "    %5s MB  %s\n" "$m" "$n"
  done
  browsers=""
  for b in Safari "Google Chrome" Firefox Arc Dia "Brave Browser" "Microsoft Edge" Opera Vivaldi Chromium Orion; do
    pgrep -xq "$b" && browsers="${browsers:+$browsers, }$b"
  done
  [ -n "$browsers" ] && problems+=("A web browser is open ($browsers): quit it for the whole session (browsers grow by GBs; on 25 Nov one pushed the Mac into swap halfway).")
  boot=$(sysctl -n kern.boottime | sed -E 's/^[{] sec = ([0-9]+),.*/\1/')
  up_min=$(( ($(date +%s) - boot) / 60 ))
  power=$(pmset -g batt | head -1 | sed -E "s/.*'(.*)'.*/\1/")
  caff=$(pgrep -x caffeinate >/dev/null && echo running || echo "not running")
  echo "Strict (a stage's timing session): Mac up ${up_min} min (limit ${STRICT_UP_MIN}), power: ${power}, caffeinate: ${caff}"
  [ "$up_min" -ge "$STRICT_UP_MIN" ] && problems+=("The Mac has been up ${up_min} min: a timing session starts from a fresh restart (< ${STRICT_UP_MIN} min).")
  [ "${swap_mb:-0}" -ge "$STRICT_SWAP_MB" ] && problems+=("Swap is ${swap_mb} MB: a timing session needs < ${STRICT_SWAP_MB} MB (restart the Mac).")
  [ "$power" != "AC Power" ] && problems+=("Not on the charger (${power}). Plug it in.")
  [ "$caff" = running ] || problems+=("caffeinate isn't running: run 'caffeinate -dims &' so the Mac stays awake.")
fi
LABEL=$MODE; [ "$STRICT" = 1 ] && LABEL="strict (timing session)"
if [ ${#problems[@]} -gt 0 ]; then
  echo "NOT STARTING ($LABEL run):"
  for p in "${problems[@]}"; do echo "  - $p"; done
  exit 1
fi
if [ ${#notes[@]} -gt 0 ]; then
  echo "UNDER MEMORY PRESSURE ($(IFS=';'; echo "${notes[*]}" | sed 's/;/; /g')): OK to start the $LABEL run, but mark any speed numbers from it \"under memory pressure, indicative only\"."
  exit 0
fi
echo "OK to start the $LABEL run."
