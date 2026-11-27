#!/bin/bash
# Prints the serial of the ONE running Android emulator, and nothing else (27 Nov 2026: Terry's Redmi may be plugged in).
#   ANDROID_SERIAL=$(tools/emulator-serial.sh) || exit 1
# A device counts as the emulator only when its serial starts with "emulator-" AND it says so itself (ro.kernel.qemu or
# ro.boot.qemu = 1). Exit 1 (with a message on stderr) when there is none, more than one, or a serial is passed that isn't
# an emulator:  tools/emulator-serial.sh --check SERIAL
# Every Reed tool that talks to a device (device-test.sh, emulator.sh, dump-book-tables.sh, mac-check.sh) uses this, so a
# real phone is never installed on, cleared, pushed to or tested by them. Only an interactive session with Terry uses the
# phone, by its exact serial (tools/release.sh --to-phone).
export PATH="$PATH:$HOME/Library/Android/sdk/platform-tools"
is_emulator() {
  [[ "$1" == emulator-* ]] || return 1
  local q b
  q=$(adb -s "$1" shell getprop ro.kernel.qemu 2>/dev/null | tr -d '\r')
  b=$(adb -s "$1" shell getprop ro.boot.qemu 2>/dev/null | tr -d '\r')
  [ "$q" = 1 ] || [ "$b" = 1 ]
}
if [ "${1:-}" = --check ]; then
  is_emulator "${2:-}" && exit 0
  echo "REFUSED: '${2:-}' is not an emulator (Reed's tools never touch a real phone)." >&2; exit 1
fi
found=()
for s in $(adb devices 2>/dev/null | tr -d '\r' | awk 'NR > 1 && $2 == "device" { print $1 }'); do
  is_emulator "$s" && found+=("$s")
done
if [ ${#found[@]} -eq 1 ]; then echo "${found[0]}"; exit 0; fi
if [ ${#found[@]} -eq 0 ]; then echo "No emulator is running (tools/emulator.sh light starts it)." >&2
else echo "More than one emulator is running (${found[*]}): keep one." >&2; fi
exit 1
