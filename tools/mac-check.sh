#!/bin/bash
# One heavy job at a time on the Mac (16 GB). Run this before every long test or timing run:
#
#   tools/mac-check.sh emulator   before an emulator run (tests, timings, the ear check's clips)
#   tools/mac-check.sh mac        before a heavy Mac-side job (Whisper / the ear check, the five-book Gradle tests)
#   tools/mac-check.sh strict     before a stage's timing session (Step 47): the emulator checks, and also a freshly
#                                 restarted Mac (up < 60 min), swap < 512 MB, on the charger, caffeinate running
#
# It prints free memory and swap, lists leftover emulators, Gradle and Kotlin daemons and Python (Whisper) processes,
# and the biggest programs. It refuses (exit 1) and says what to close when:
#   - swap is over 3 GB (the Mac is already short of memory: timings swing and decoders fail, Steps 41h and 45);
#   - the Mac is swapping right now (anything written out to swap during a 10-second sample), or macOS itself reports
#     its memory pressure as "warning" or "critical" (Terry, 21 Nov 2026: swap left over from earlier work, with
#     nothing swapping now, is no reason to refuse);
#   - Whisper / the ear check or another speech job is running (never at the same time as the emulator);
#   - emulator mode: Gradle or Kotlin daemons are still running (run ./gradlew --stop), or more than one emulator;
#   - mac mode: an emulator is running.
# tools/device-test.sh runs `./gradlew --stop` and this check (emulator mode) by itself before every emulator run.
set -u
MODE=${1:-}
if [ "$MODE" != emulator ] && [ "$MODE" != mac ] && [ "$MODE" != strict ]; then
  echo "Usage: tools/mac-check.sh emulator|mac|strict" >&2
  exit 2
fi
STRICT=0
if [ "$MODE" = strict ]; then STRICT=1; MODE=emulator; fi
STRICT_SWAP_MB=512
STRICT_UP_MIN=60
SWAP_LIMIT_MB=3072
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
echo "Mac: ${total_gb} GB memory, ${free_pct:-?} free, pressure ${pressure}, swap used ${swap_mb} MB (limit ${SWAP_LIMIT_MB} MB), swapped out ${swapped_mb} MB in the last ${SAMPLE_S} s ($((s1 - s0)) pages)"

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
if [ "$level" != 1 ]; then
  problems+=("macOS reports memory pressure as ${pressure}. Close big programs from the list above (browsers first) and wait a minute.")
fi
if [ "$((s1 - s0))" -gt 0 ]; then
  problems+=("The Mac is swapping right now ($((s1 - s0)) pages written to swap in ${SAMPLE_S} s). Close big programs from the list above, wait a minute, then try again.")
fi
if [ "${swap_mb:-0}" -gt "$SWAP_LIMIT_MB" ]; then
  problems+=("Swap is ${swap_mb} MB (over ${SWAP_LIMIT_MB} MB). Close big programs from the list above (browsers first). Swap only shrinks slowly; if it stays high with nothing open, restart the Mac.")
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
echo "OK to start the $LABEL run."
