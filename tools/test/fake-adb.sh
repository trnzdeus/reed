#!/bin/bash
# A fake adb for tools/test/test-fetch-reports.sh: nothing touches a phone or an emulator.
# FAKE_ADB_DIR/devices = what "adb devices" lists (one "serial<TAB>state" per line); FAKE_ADB_DIR/qemu-<serial> = "1" for
# an emulator; FAKE_ADB_DIR/download/ = the phone's Download folder. Every call is appended to FAKE_ADB_DIR/calls.
set -u
D="${FAKE_ADB_DIR:?}"
echo "$*" >> "$D/calls"
if [ "${1:-}" = devices ]; then
  echo "List of devices attached"
  cat "$D/devices" 2>/dev/null
  exit 0
fi
[ "${1:-}" = -s ] || { echo "fake adb: expected -s <serial>" >&2; exit 1; }
serial=$2; shift 2
case "$1" in
  shell)
    shift
    case "$*" in
      "getprop ro.kernel.qemu") cat "$D/qemu-$serial" 2>/dev/null || echo "" ;;
      "ls /sdcard/Download/") ls -1 "$D/download" 2>/dev/null ;;
      *) echo "fake adb: shell '$*' not allowed" >&2; exit 1 ;;
    esac ;;
  pull) cp "$D/download/$(basename "$2")" "$3" ;;
  *) echo "fake adb: '$1' not allowed" >&2; exit 1 ;;
esac
