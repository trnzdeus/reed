#!/bin/bash
# Starts and stops the Pixel_8 emulator (the same AVD and the same Reed data in every mode).
#
#   tools/emulator.sh light     normal steps (Terry, 26 Nov 2026): no window, no audio, quick boot from the saved snapshot
#                               (~5 s). macOS counts ~5.8 GB against it instead of ~7.2 GB with a window (measured 26 Nov
#                               with Reed open). 4 GB of RAM: the emulator raises anything less to 4096 MB by itself.
#   tools/emulator.sh timing    timing sessions only: a cold boot (-no-snapshot-load) with its window, as in every timing
#                               session so far, so their numbers stay comparable; then wait 15 min (mac-check --settled).
#   tools/emulator.sh stop      stops it (saves the quick-boot snapshot for the next light start)
#   tools/emulator.sh shot F    a screenshot to F (PNG), also without a window
#
# The snapshot only holds what was in memory; Reed's data lives on the emulator's disk and is never touched by this
# script (tools/device-test.sh still checks it around every test run).
set -u
export PATH="$PATH:$HOME/Library/Android/sdk/platform-tools"
EMU="$HOME/Library/Android/sdk/emulator/emulator"
AVD=Pixel_8
LOG="${TMPDIR:-/tmp}/reed-emulator.log"

running() { pgrep -f "qemu-system.*-avd $AVD" >/dev/null; }
# every adb command here goes to the emulator only (-e, then its checked serial), never to a phone that's plugged in
wait_boot() {
  adb -e wait-for-device
  ANDROID_SERIAL=$("$(dirname "$0")/emulator-serial.sh") || return 1; export ANDROID_SERIAL
  for _ in $(seq 150); do
    [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && return 0
    sleep 2
  done
  echo "The emulator didn't finish booting in 5 minutes (log: $LOG)." >&2
  return 1
}

case "${1:-}" in
  light|timing)
    if running; then echo "The emulator is already running (tools/emulator.sh stop first to change mode)."; exit 0; fi
    started=$(date +%s)
    if [ "$1" = light ]; then
      nohup "$EMU" -avd "$AVD" -no-window -no-audio > "$LOG" 2>&1 &
    else
      nohup "$EMU" -avd "$AVD" -no-snapshot-load -no-boot-anim > "$LOG" 2>&1 &
    fi
    wait_boot || exit 1
    echo "Emulator up ($1 mode) in $(( $(date +%s) - started )) s."
    [ "$1" = timing ] && echo "Timing session: wait until tools/mac-check.sh --settled says so (15 min) before timing anything."
    ;;
  stop)
    if running; then adb -e emu kill >/dev/null; while running; do sleep 1; done; echo "Emulator stopped."; else echo "No emulator running."; fi
    ;;
  shot)
    out=${2:?Usage: tools/emulator.sh shot FILE.png}
    s=$("$(dirname "$0")/emulator-serial.sh") || exit 1
    adb -s "$s" exec-out screencap -p > "$out" && echo "$out"
    ;;
  *)
    echo "Usage: tools/emulator.sh light|timing|stop|shot FILE.png" >&2
    exit 2
    ;;
esac
