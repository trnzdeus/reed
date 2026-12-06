#!/bin/bash
# W10: copies Reed's sync problem reports from the phone to the Mac, read-only, and prints a plain summary for Claude Code.
# Run it ONLY yourself (Terry), with the phone plugged in, after "Export reports" in Reed (Settings → Sync reports):
#   tools/fetch-reports.sh
# - Finds the ONE plugged-in real phone: refuses when there is none, more than one, or only an emulator.
# - Pulls only /sdcard/Download/reed-sync-reports-*.zip (never deletes or changes anything on the phone) into
#   local/reports/ (git-ignored; the commit check refuses it), unzips each there and prints a summary per report.
# - Besides tools/release.sh --to-phone, the only tool allowed to touch the phone. Night and day runs never run it (it
#   refuses inside them, and tools/unattended-deny.txt refuses it too).
# Tests: tools/test/test-fetch-reports.sh (a fake adb, REED_FAKE_ADB).
set -u
cd "$(dirname "$0")/.." || exit 1

ADB="${REED_FAKE_ADB:-adb}"
OUT="${REED_REPORTS_DIR:-local/reports}"
PATTERN='^reed-sync-reports-[0-9]{4}-[0-9]{2}-[0-9]{2}( ?\([0-9]+\))?\.zip$'

if [ -z "${REED_FAKE_ADB:-}" ] && { [ -n "${REED_NIGHT_CHILD:-}" ] || [ -n "${REED_DAY_CHILD:-}" ]; }; then
  echo "Refused: tools/fetch-reports.sh is only for Terry to run with his phone plugged in (not in night or day runs)."
  exit 3
fi

# The one real phone: "device" state, not an emulator (serial "emulator-…" or ro.kernel.qemu = 1)
phones=()
while read -r serial state _; do
  [ "$state" = device ] || continue
  case "$serial" in emulator-*) continue ;; esac
  qemu=$("$ADB" -s "$serial" shell getprop ro.kernel.qemu 2>/dev/null | tr -d '\r[:space:]')
  [ "$qemu" = 1 ] && continue
  phones+=("$serial")
done < <("$ADB" devices 2>/dev/null | tail -n +2)

if [ ${#phones[@]} -eq 0 ]; then
  echo "No phone found. Plug in the phone (USB debugging on, the computer allowed) and try again. (An emulator doesn't count.)"
  exit 2
fi
if [ ${#phones[@]} -gt 1 ]; then
  echo "More than one phone is plugged in (${phones[*]}). Unplug all but one and try again."
  exit 2
fi
phone=${phones[0]}

# Only the export files, by their exact name pattern
files=()
while IFS= read -r name; do
  name=${name%$'\r'}
  [[ "$name" =~ $PATTERN ]] && files+=("$name")
done < <("$ADB" -s "$phone" shell ls /sdcard/Download/ 2>/dev/null)

if [ ${#files[@]} -eq 0 ]; then
  echo "No reports on the phone yet. In Reed: Settings (the Reed circle) → Sync reports → Export reports, then run this again."
  exit 1
fi

mkdir -p "$OUT"
for f in "${files[@]}"; do
  dest="$OUT/$f"
  if [ -f "$dest" ]; then echo "Already copied: $f"; else
    if ! "$ADB" -s "$phone" pull "/sdcard/Download/$f" "$dest" >/dev/null 2>&1; then echo "Couldn't copy $f"; continue; fi
    echo "Copied: $f → $dest"
  fi
  dir="${dest%.zip}"
  rm -rf "$dir"; mkdir -p "$dir"
  if ! unzip -q -o "$dest" -d "$dir"; then echo "  $f isn't a readable zip"; continue; fi
  python3 -I tools/sync-reports-summary.py "$dir"
done
