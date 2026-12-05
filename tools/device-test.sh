#!/bin/bash
# Runs Gradle tasks that use the emulator (on-phone tests, the ear check) WITHOUT ever wiping Reed's data.
# Always on the emulator only, even when a real phone is plugged in too.
#
#   tools/device-test.sh :app:connectedDebugAndroidTest :data:connectedDebugAndroidTest
#   tools/device-test.sh :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.earcheck=true ...
#
# Before: refuses to run unless Gradle is set to leave the app installed; stops Gradle's daemons and runs
#         tools/mac-check.sh emulator --wait (stops only at "critical" pressure or heavy swapping, after retrying for up
#         to 20 min; "warning" is noted at the end); notes when Reed was first installed;
#         backs up Reed's database (to ~/.reed-backups, outside the project; the newest three are kept).
# During: if installing would need an uninstall (signature mismatch, version downgrade), it stops and asks you.
#         This script never uninstalls Reed or clears its data.
# After:  failed emulator tests get one rerun (a pass then counts); checks Reed is still the same install with its
#         database and books; if not, says so and how to restore.
set -u
cd "$(dirname "$0")/.."
export JAVA_HOME="${JAVA_HOME:-/Applications/Android Studio.app/Contents/jbr/Contents/Home}"
export PATH="$PATH:$HOME/Library/Android/sdk/platform-tools"
APP=com.trnzdeus.reed

# Only ever the emulator: with a real phone plugged in too (Terry's Redmi, from 27 Nov 2026), adb and Gradle would
# otherwise use (or fail on) both. Both adb and Gradle's install/tests use the device named in ANDROID_SERIAL, and it must
# be a real emulator (tools/emulator-serial.sh: an "emulator-" serial that reports ro.kernel.qemu / ro.boot.qemu = 1).
if [ -z "${ANDROID_SERIAL:-}" ]; then
  ANDROID_SERIAL=$(tools/emulator-serial.sh) || { echo "STOP: no emulator (this script only tests on the emulator, never on a phone)." >&2; exit 2; }
fi
if ! tools/emulator-serial.sh --check "$ANDROID_SERIAL"; then
  echo "STOP: $ANDROID_SERIAL is not an emulator (this script only tests on the emulator, never on a phone)." >&2
  exit 2
fi
export ANDROID_SERIAL
echo "Using the emulator $ANDROID_SERIAL only."
KEEP=android.injected.androidTest.leaveApksInstalledAfterRun=true

if ! grep -qx "$KEEP" gradle.properties; then
  echo "STOP: gradle.properties must contain '$KEEP' (otherwise the test run uninstalls Reed and its data)." >&2
  exit 2
fi

# One heavy job at a time on the Mac (16 GB): a fresh Gradle (no daemons left over), then the memory check, which
# refuses at "critical" pressure, heavy swapping, while Whisper is running or with more than one emulator (tools/mac-check.sh)
./gradlew --stop -q
# The Kotlin compiler's daemon outlives Gradle's (it quits by itself later): stop it too. Safe: it only keeps compiled
# code cached, so the next build is a little slower.
pkill -f KotlinCompileDaemon 2>/dev/null && sleep 2
# Normal steps (Terry, 26 Nov 2026): only "critical" pressure or heavy swapping stops the run, after trying again for up
# to 20 minutes; under "warning" the run goes ahead and its speed numbers count as indicative only
CHECK=$(tools/mac-check.sh emulator --wait); CHECK_STATUS=$?
printf "%s\n" "$CHECK"
if [ "$CHECK_STATUS" -ne 0 ]; then
  echo "STOP: the Mac isn't ready for an emulator run (see above). Nothing was installed or run." >&2
  exit 3
fi
PRESSURE=$(printf "%s" "$CHECK" | grep -q "UNDER MEMORY PRESSURE" && echo yes)

installed() { adb shell pm list packages "$APP" | tr -d '\r' | grep -qx "package:$APP"; }
first_install() { adb shell dumpsys package "$APP" | tr -d '\r' | grep -m1 firstInstallTime | sed 's/.*=//'; }
db_size() { adb shell run-as "$APP" stat -c %s databases/reed.db 2>/dev/null | tr -d '\r'; }
books_kb() { adb shell run-as "$APP" du -sk files/books 2>/dev/null | tr -d '\r' | cut -f1; }

BACKUP=""
if installed; then
  BEFORE_INSTALL=$(first_install); BEFORE_DB=$(db_size); BEFORE_BOOKS=$(books_kb)
  # Kept in a fixed place (the newest three are kept, also after a run that went well): on 11 Nov the emulator crashed
  # and Android deleted Reed's damaged app file on restart; a recent copy of the database is the safety net
  BACKUPS="$HOME/.reed-backups"
  mkdir -p "$BACKUPS"
  BACKUP="$BACKUPS/$(date +%Y%m%d-%H%M%S)"
  mkdir -p "$BACKUP"
  adb exec-out run-as "$APP" tar c databases > "$BACKUP/reed-data.tar"
  # which database version this backup holds (read from a copy on the Mac), so rotation never loses the last backup of an
  # older version (27 Nov 2026: a run after a version change rotated out the only copy from before it)
  vtmp=$(mktemp -d); tar xf "$BACKUP/reed-data.tar" -C "$vtmp" 2>/dev/null
  sqlite3 -readonly "$vtmp/databases/reed.db" "PRAGMA user_version" > "$BACKUP/db-version.txt" 2>/dev/null; rm -rf "$vtmp"
  # one PINNED backup per database version, never rotated (the first backup taken of each version; 27 Nov 2026), in its
  # own folder so the rotation below never sees it: the way back to any older build always exists
  v=$(cat "$BACKUP/db-version.txt" 2>/dev/null)
  PINNED="$HOME/.reed-backups-pinned"
  if [ -n "$v" ] && [ ! -d "$PINNED/v$v" ]; then mkdir -p "$PINNED/v$v" && cp "$BACKUP"/* "$PINNED/v$v/" && echo "Pinned the first backup of database version $v: $PINNED/v$v"; fi
  echo "Reed: installed $BEFORE_INSTALL, database ${BEFORE_DB:-?} bytes, books ${BEFORE_BOOKS:-?} KB; backup in $BACKUP"
else
  echo "Reed is not installed on the emulator: nothing to protect."
fi

# Screen tests need the screen on: an emulator left alone falls asleep, and then every Compose test fails with
# "No compose hierarchies found". Wake it and lift the swipe lock (a no-op if it's already awake).
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard 2>/dev/null || true
# Leave Reed's screen before installing (a precaution): twice, an update installed while Reed was on screen left
# Android's splash window covering it afterwards, a blank cream screen (docs/decisions.md, Step 32)
adb shell input keyevent KEYCODE_HOME

LOG=$(mktemp "${TMPDIR:-/tmp}/reed-gradle.XXXXXX")
MARK=$(mktemp "${TMPDIR:-/tmp}/reed-mark.XXXXXX")
trap 'rm -f "$LOG" "$MARK"' EXIT
# W11b (6 Dec 2026): the start of this run, for `tools/check-test-minimums.py phone --since build/device-test-start`
# (counts only result files this run wrote)
mkdir -p build && touch build/device-test-start
./gradlew "$@" "-P$KEEP" 2>&1 | tee "$LOG"
STATUS=${PIPESTATUS[0]}
# W9c (5 Dec 2026): when the test app can't be installed, AGP 9.5 runs no tests and still says BUILD SUCCESSFUL (seen on
# Android 8.0: INSTALL_FAILED_ALREADY_EXISTS). That is never a pass.
if grep -qE "AndroidTestRunner failed on|Failed to install APK" "$LOG"; then
  echo "" >&2
  echo "FAILED: the tests never ran (the test app couldn't be installed; see above). On Reed_API26: restart it with" >&2
  echo "  export REED_AVD=Reed_API26 && tools/emulator.sh stop && tools/emulator.sh light   (it starts empty)" >&2
  STATUS=1   # no rerun follows: no result file lists a failed test
fi
# W9d (5 Dec 2026): when the test app itself crashes at start (seen with the R8 build: a class the test runner needs had
# been shrunk away), AGP 9.5 writes one made-up test "testRunFailed" ("Instrumentation run failed due to Process
# crashed"), runs nothing and still says BUILD SUCCESSFUL. That is never a pass, and a rerun can't help.
CRASHED=$(find . -path '*/build/outputs/androidTest-results/connected/*' -name '*.xml' -newer "$MARK" -print 2>/dev/null | while read -r f; do grep -l 'testRunFailed\|Instrumentation run failed' "$f"; done)
if [ -n "$CRASHED" ]; then
  echo "" >&2
  echo "FAILED: the test run crashed before finishing (no or only some tests ran): $CRASHED" >&2
  echo "  See the crash: adb -e logcat -d -b crash | tail -40" >&2
  STATUS=1; NO_RERUN=1
fi

# A test that fails on timing (e.g. BookGesturesTest.scrollingUpALittleShowsTheBar under load) gets ONE rerun before it
# counts as a failure (Terry, 26 Nov 2026): the failed tests of each connected-test task, from this run's result files
RERUN_NOTE=""
if [ "$STATUS" -ne 0 ] && [ -z "${NO_RERUN:-}" ]; then
  RERUN_OK=1; RERAN=0
  # W10b (5 Dec 2026): the rerun keeps the first run's options (an on-request test's runner argument, e.g.
  # -Pandroid.testInstrumentationRunnerArguments.w7=true): without it the test skipped itself and counted as a pass
  RERUN_ARGS=()
  while IFS= read -r a; do [ -n "$a" ] && RERUN_ARGS+=("$a"); done < <(python3 -I tools/rerun-check.py keep-args "$@")
  RMARK=$(mktemp "${TMPDIR:-/tmp}/reed-rmark.XXXXXX")
  for task in "$@"; do
    [[ "$task" =~ ^:([A-Za-z0-9_-]+):(connected[A-Za-z]*AndroidTest)$ ]] || continue
    module=${BASH_REMATCH[1]}
    RESULTS="$module/build/outputs/androidTest-results/connected"
    failed=$(python3 -I tools/rerun-check.py failed "$MARK" "$RESULTS" 2>/dev/null)
    if [ -z "$failed" ]; then RERUN_OK=0; continue; fi   # failed for another reason (build, install): no rerun
    echo ""; echo "== Rerunning the failed tests of $task once: $failed"
    RERAN=1
    RLOG=$(mktemp "${TMPDIR:-/tmp}/reed-rerun.XXXXXX")
    touch "$RMARK"; sleep 1   # the rerun's result files are the ones written after this
    ./gradlew "$task" ${RERUN_ARGS[@]+"${RERUN_ARGS[@]}"} "-P$KEEP" "-Pandroid.testInstrumentationRunnerArguments.class=$failed" > "$RLOG" 2>&1
    rs=$?; tail -5 "$RLOG" | tee -a "$LOG"
    # a rerun that couldn't install its test app ran nothing: never a pass (W9c)
    if grep -qE "AndroidTestRunner failed on|Failed to install APK" "$RLOG"; then echo "(the rerun's test app couldn't be installed: no tests ran)"; rs=1; fi
    # a rerun where every test skipped itself (or no result was written) ran nothing: never a pass (W10b)
    python3 -I tools/rerun-check.py verdict "$RMARK" "$RESULTS" | tee -a "$LOG"
    [ "${PIPESTATUS[0]}" -eq 0 ] || rs=1
    rm -f "$RLOG"
    if [ "$rs" -eq 0 ]; then RERUN_NOTE="${RERUN_NOTE}passed on their rerun: $failed. "; else RERUN_OK=0; RERUN_NOTE="${RERUN_NOTE}failed again on their rerun: $failed. "; fi
  done
  rm -f "$RMARK"
  [ "$RERAN" = 1 ] && [ "$RERUN_OK" = 1 ] && STATUS=0
fi

if grep -qE "INSTALL_FAILED_UPDATE_INCOMPATIBLE|INSTALL_FAILED_VERSION_DOWNGRADE|INSTALL_FAILED_SHARED_USER_INCOMPATIBLE|signatures do not match" "$LOG"; then
  echo "" >&2
  echo "WARNING FOR TERRY: the new Reed can't be installed over the old one without uninstalling it first," >&2
  echo "which would delete your imported books and places. Nothing was uninstalled. Decide before going on." >&2
  exit 3
fi

if [ -n "$BACKUP" ]; then
  PROBLEM=""
  if ! installed; then PROBLEM="Reed is no longer installed"
  elif [ "$(first_install)" != "$BEFORE_INSTALL" ]; then PROBLEM="Reed was reinstalled from scratch"
  # A little smaller is normal (the database gives back free pages when rows are rewritten, e.g. a re-sync);
  # missing, or less than half its size, means data was lost
  elif [ -z "$(db_size)" ] || [ "$(( $(db_size) * 2 ))" -lt "${BEFORE_DB:-0}" ]; then PROBLEM="Reed's database is missing or lost over half its size"
  elif [ "$(books_kb)" != "$BEFORE_BOOKS" ]; then PROBLEM="Reed's imported books changed"
  fi
  if [ -n "$PROBLEM" ]; then
    echo "" >&2
    echo "DATA PROBLEM: $PROBLEM. The database backup is kept in $BACKUP/reed-data.tar." >&2
    echo "To put it back (Reed installed, not running): adb exec-in run-as $APP tar x < $BACKUP/reed-data.tar" >&2
    exit 4
  fi
  # keep the newest three, and the newest backup of every older database version (to go back to an older build)
  kept=0; seen=" "
  for d in $(ls -dt "$BACKUPS"/*/ 2>/dev/null); do
    v=$(cat "$d/db-version.txt" 2>/dev/null || echo "?")
    if [ $kept -lt 3 ] || { [ "$v" != "?" ] && [[ "$seen" != *" $v "* ]]; }; then kept=$((kept + 1)); seen="$seen$v "; else rm -rf "$d"; fi
  done
  echo "Reed's data is safe: same install ($BEFORE_INSTALL), database and books intact. Backup: $BACKUP"
fi
[ -n "$RERUN_NOTE" ] && echo "Flaky-test rule: $RERUN_NOTE"
# every test that needed its rerun goes into docs/flaky-tests.md (three times in a week = a to-do item to fix it)
if printf "%s" "${RERUN_NOTE:-}" | grep -q "passed on their rerun"; then
  for t in $(printf "%s" "$RERUN_NOTE" | sed -n 's/.*passed on their rerun: \([^ ]*\)\..*/\1/p' | tr ',' ' '); do
    echo "- $(date +%F) mac-emulator $t" >> docs/flaky-tests.md
  done
fi
[ "$PRESSURE" = yes ] && echo "NOTE: this run started under memory pressure: any speed numbers from it are \"under memory pressure, indicative only\"."
exit "$STATUS"
