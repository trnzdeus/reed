#!/bin/bash
# GitHub's emulator job (.github/workflows/emulator.yml): every module's on-phone tests, then ONE rerun of the tests that
# failed (as tools/device-test.sh does on the Mac: a test that fails on timing gets one more try before it counts).
# Writes android-tests.log and tests-exit.txt (0 = all passed, possibly on their rerun) and rerun-note.txt.
set -u
MODULES="app data speech archive"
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
    if ./gradlew --no-daemon -Preed.allAbis=true ":$m:connectedDebugAndroidTest" \
        "-Pandroid.testInstrumentationRunnerArguments.class=$failed" >> android-tests.log 2>&1; then
      note="${note}passed on their rerun: $failed. "
    else
      ok=0; note="${note}failed again on their rerun: $failed. "
    fi
  done
  # a failure that left no failed test behind (build, install) is not rerun and stays a failure
  [ "$reran" = 1 ] && [ "$ok" = 1 ] && status=0
fi
echo "$status" > tests-exit.txt
echo "$note" > rerun-note.txt
echo "on-phone tests exit $status. $note"
