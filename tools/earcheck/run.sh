#!/bin/bash
# The whole ear check: cut clips on the emulator (safely), listen with Whisper on the Mac, report, delete the clips.
#   tools/earcheck/run.sh [sentences per chapter, default 80]
#   OFFSET=0.5 …  a fresh sample (the sentences halfway between the usual ones)
#   RESYNC=false … check the saved times as they are (don't first redo chapters synced by an older engine)
set -u
cd "$(dirname "$0")/../.."
export PATH="$PATH:$HOME/Library/Android/sdk/platform-tools"
TMP=$(mktemp -d "${TMPDIR:-/tmp}/reed-earcheck.XXXXXX")
cleanup() { [ -n "${KEEP_CLIPS:-}" ] && echo "clips kept in $TMP (delete them!)" || rm -rf "$TMP"; adb shell rm -rf /sdcard/Android/data/com.trnzdeus.reed/files/earcheck; }
trap cleanup EXIT
tools/device-test.sh :app:connectedDebugAndroidTest -q \
  -Pandroid.testInstrumentationRunnerArguments.earcheck=true \
  -Pandroid.testInstrumentationRunnerArguments.perChapter="${1:-80}" \
  -Pandroid.testInstrumentationRunnerArguments.offset="${OFFSET:-0}" \
  -Pandroid.testInstrumentationRunnerArguments.resync="${RESYNC:-true}" \
  -Pandroid.testInstrumentationRunnerArguments.class=com.trnzdeus.reed.audio.EarCheckClips > "$TMP/gradle.log" 2>&1 \
  || { tail -30 "$TMP/gradle.log"; exit 1; }
grep -E "Reed's data|Reed:" "$TMP/gradle.log"
adb pull /sdcard/Android/data/com.trnzdeus.reed/files/earcheck "$TMP/clips" > /dev/null
python3 -I tools/earcheck/earcheck.py "$TMP/clips"
