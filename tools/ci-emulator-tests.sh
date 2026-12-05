#!/bin/bash
# GitHub's emulator job (.github/workflows/emulator.yml): every module's on-phone tests, then ONE rerun of the tests that
# failed (as tools/device-test.sh does on the Mac: a test that fails on timing gets one more try before it counts).
# Writes android-tests.log and tests-exit.txt (0 = all passed, possibly on their rerun) and rerun-note.txt.
set -u
MODULES="app data speech archive"
# GitHub's emulator is a throwaway copy whose cached disk may still hold a Reed signed with another run's debug key, and
# then every install is refused (INSTALL_FAILED_UPDATE_INCOMPATIBLE; from 27 Nov 2026 this left the job green with NO
# tests run). Uninstalling here is fine: this is never Terry's emulator (on the Mac, Reed is never uninstalled).
export ANDROID_SERIAL=$(adb -e get-serialno | tr -d '\r')   # GitHub's emulator only (as on the Mac: never a phone)
for p in $(adb shell pm list packages com.trnzdeus.reed | tr -d '\r' | sed 's/^package://'); do  # the app and every module's tests
  adb uninstall "$p" > /dev/null 2>&1 && echo "uninstalled $p (left on the cached disk)"
done
touch .ci-mark; sleep 1
./gradlew --no-daemon --continue -Preed.allAbis=true connectedDebugAndroidTest > android-tests.log 2>&1
status=$?
note=""
if [ "$status" -ne 0 ]; then
  ok=1; reran=0
  for m in $MODULES; do
    d="$m/build/outputs/androidTest-results/connected"
    [ -d "$d" ] || continue
    failed=$(find "$d" -name '*.xml' -newer .ci-mark -print0 | xargs -0 python3 -c '
import sys, xml.etree.ElementTree as E
out = set()
for f in sys.argv[1:]:
    for tc in E.parse(f).getroot().iter("testcase"):
        if tc.find("failure") is not None or tc.find("error") is not None: out.add(tc.get("classname") + "#" + tc.get("name"))
print(",".join(sorted(out)))' 2>/dev/null)
    [ -z "$failed" ] && continue
    reran=1
    mkdir -p "rerun/$m"; cp -r "$d" "rerun/$m/first-run"   # keep the first run's results
    echo "== Rerunning the failed tests of :$m once: $failed" | tee -a android-tests.log
    touch .ci-rerun-mark; sleep 1
    # a rerun counts only if a test really ran and none failed: every test skipped = failed again (W10b)
    if ./gradlew --no-daemon -Preed.allAbis=true ":$m:connectedDebugAndroidTest" \
        "-Pandroid.testInstrumentationRunnerArguments.class=$failed" >> android-tests.log 2>&1 \
        && python3 -I tools/rerun-check.py verdict .ci-rerun-mark "$d" >> android-tests.log 2>&1; then
      note="${note}passed on their rerun: $failed. "
    else
      ok=0; note="${note}failed again on their rerun: $failed. "
    fi
  done
  # a failure that left no failed test behind (build, install) is not rerun and stays a failure
  [ "$reran" = 1 ] && [ "$ok" = 1 ] && status=0
fi
# never green without tests: an install or runner failure, or a module with no fresh results, is a failure
if grep -qE "AndroidTestRunner failed|Failed to install|INSTALL_FAILED" android-tests.log; then
  status=1; note="${note}an APK couldn't be installed or the test runner failed (see android-tests.log). "
fi
for m in app data; do
  n=$(find "$m/build/outputs/androidTest-results/connected" -name '*.xml' -newer .ci-mark -print0 2>/dev/null | xargs -0 python3 -c '
import sys, xml.etree.ElementTree as E
print(sum(int(E.parse(f).getroot().get("tests", 0)) for f in sys.argv[1:]))' 2>/dev/null)
  if [ "${n:-0}" -eq 0 ]; then status=1; note="${note}no :$m test results from this run. "; fi
done
echo "$status" > tests-exit.txt
echo "$note" > rerun-note.txt
echo "on-phone tests exit $status. $note"
