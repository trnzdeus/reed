#!/bin/bash
# One heavy job at a time on the Mac (16 GB). Run this before every long test or timing run:
#
#   tools/mac-check.sh emulator   before an emulator run (tests, timings, the ear check's clips)
#   tools/mac-check.sh mac        before a heavy Mac-side job (Whisper / the ear check, the five-book Gradle tests)
#
# It prints free memory and swap, lists leftover emulators, Gradle and Kotlin daemons and Python (Whisper) processes,
# and the biggest programs. It refuses (exit 1) and says what to close when:
#   - swap is over 2 GB (the Mac is already short of memory: timings swing and decoders fail, Steps 41h and 45);
#   - Whisper / the ear check or another speech job is running (never at the same time as the emulator);
#   - emulator mode: Gradle or Kotlin daemons are still running (run ./gradlew --stop), or more than one emulator;
#   - mac mode: an emulator is running.
# tools/device-test.sh runs `./gradlew --stop` and this check (emulator mode) by itself before every emulator run.
set -u
MODE=${1:-}
if [ "$MODE" != emulator ] && [ "$MODE" != mac ]; then
  echo "Usage: tools/mac-check.sh emulator|mac" >&2
  exit 2
fi
SWAP_LIMIT_MB=2048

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
echo "Mac: ${total_gb} GB memory, ${free_pct:-?} free, swap used ${swap_mb} MB (limit ${SWAP_LIMIT_MB} MB)"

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

if [ ${#problems[@]} -gt 0 ]; then
  echo "NOT STARTING ($MODE run):"
  for p in "${problems[@]}"; do echo "  - $p"; done
  exit 1
fi
echo "OK to start the $MODE run."
