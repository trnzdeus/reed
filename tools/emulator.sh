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
# Another AVD (W9c, 5 Dec 2026: the older-Android check): `export REED_AVD=Reed_API26 && tools/emulator.sh light`.
# Reed_API26 = Android 8.0 (API 26, Reed's minSdk), google_apis arm64-v8a, a Pixel 2 screen; it has its own data and never
# touches Pixel_8's. Without REED_AVD it's always Pixel_8. `stop` stops whichever emulator is running.
#
# The snapshot only holds what was in memory; Reed's data lives on the emulator's disk and is never touched by this
# script (tools/device-test.sh still checks it around every test run).
set -u
export PATH="$PATH:$HOME/Library/Android/sdk/platform-tools"
EMU="$HOME/Library/Android/sdk/emulator/emulator"
AVD=${REED_AVD:-Pixel_8}
case "$AVD" in Pixel_8|Reed_API26) ;; *) echo "Unknown AVD '$AVD' (Pixel_8 or Reed_API26)." >&2; exit 2 ;; esac
LOG="${TMPDIR:-/tmp}/reed-emulator.log"

# any Reed emulator counts as running (only one at a time: tools/mac-check.sh refuses a second one)
running() { pgrep -f "qemu-system.*-avd " >/dev/null; }
# every adb command here goes to the emulator only (-e, then its checked serial), never to a phone that's plugged in
# one adb call that gives up after 10 s (W9c: a system that never boots keeps `adb shell` waiting forever, so the
# 5-minute limit below never came)
adb10() { adb "$@" & local p=$!; ( sleep 10; kill "$p" ) >/dev/null 2>&1 & local w=$!; wait "$p"; local s=$?; kill "$w" 2>/dev/null; return $s; }
wait_boot() {
  local t0; t0=$(date +%s)
  until [ "$(adb10 -e get-state 2>/dev/null)" = device ]; do
    [ $(( $(date +%s) - t0 )) -gt 300 ] && { echo "The emulator never showed up in adb in 5 minutes (log: $LOG)." >&2; return 1; }
    sleep 2
  done
  # -e = the emulator only (never a plugged-in phone); its serial is checked once it has booted
  while [ $(( $(date +%s) - t0 )) -le 300 ]; do
    if [ "$(adb10 -e shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; then
      ANDROID_SERIAL=$("$(dirname "$0")/emulator-serial.sh") || return 1; export ANDROID_SERIAL
      return 0
    fi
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
      # Reed_API26 hung at its first boot with the default graphics (adb connected, `adb shell` never answered); with
      # software graphics and no snapshot it boots cold in ~17 s (W9c).
      # It also starts EMPTY every time (-wipe-data): on Android 8.0 the test runner can't replace a test app that's
      # already installed (INSTALL_FAILED_ALREADY_EXISTS), so each module's tests run once per fresh start. Reed_API26
      # is a throwaway test phone (no library on it, like GitHub's fresh emulator); Pixel_8 is never wiped.
      extra=(); [ "$AVD" = Reed_API26 ] && extra=(-gpu swiftshader_indirect -no-snapshot -wipe-data)
      nohup "$EMU" -avd "$AVD" -no-window -no-audio ${extra[@]+"${extra[@]}"} > "$LOG" 2>&1 &
    else
      nohup "$EMU" -avd "$AVD" -no-snapshot-load -no-boot-anim > "$LOG" 2>&1 &
    fi
    wait_boot || exit 1
    echo "Emulator $AVD up ($1 mode) in $(( $(date +%s) - started )) s."
    if [ "$1" = timing ]; then echo "Timing session: wait until tools/mac-check.sh --settled says so (15 min) before timing anything."; fi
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
