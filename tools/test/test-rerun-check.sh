#!/bin/bash
# Tests for tools/rerun-check.py, the one-rerun rule's helper (W10b, 5 Dec 2026). No emulator, no Gradle.
#   tools/test/test-rerun-check.sh
# Includes a fake on-request failure: a made-up test that skips itself unless its runner argument (w7=true) is given,
# rerun the way tools/device-test.sh reruns it, once with the first run's arguments kept (it really runs) and once
# without them (the old bug: it only skips, which must count as "failed again", never as a pass).
set -u
cd "$(dirname "$0")/../.."
H="python3 -I tools/rerun-check.py"
T=$(mktemp -d "${TMPDIR:-/tmp}/reed-rerun-test.XXXXXX"); trap 'rm -rf "$T"' EXIT
pass=0; fail=0
check() { if [ "$2" = "$3" ]; then pass=$((pass + 1)); else fail=$((fail + 1)); echo "FAIL: $1 (got '$2', expected '$3')"; fi; }

# one result file, the way AGP writes it: <testsuite><testcase classname= name=>[<failure/>|<skipped/>]</testcase>
result() {  # result <dir> <outcome: pass|fail|skip>...
  local d=$1; shift; mkdir -p "$d"; local body="" i=0
  for o in "$@"; do
    i=$((i + 1)); local inner=""
    [ "$o" = fail ] && inner="<failure>boom</failure>"; [ "$o" = skip ] && inner="<skipped/>"
    body="$body<testcase classname=\"com.example.Run$i\" name=\"it\">$inner</testcase>"
  done
  echo "<?xml version=\"1.0\"?><testsuite tests=\"$#\">$body</testsuite>" > "$d/TEST-emulator-5554-_app-.xml"
}
mark() { touch "$1"; sleep 1; }

# verdict
mark "$T/m1"; result "$T/r1" pass skip;  $H verdict "$T/m1" "$T/r1" > /dev/null; check "one passed + one skipped is a pass" $? 0
mark "$T/m2"; result "$T/r2" skip skip;  $H verdict "$T/m2" "$T/r2" > /dev/null; check "all skipped is failed again" $? 1
mark "$T/m3"; result "$T/r3" pass fail;  $H verdict "$T/m3" "$T/r3" > /dev/null; check "a failure is failed again" $? 1
mark "$T/m4"; mkdir -p "$T/r4";          $H verdict "$T/m4" "$T/r4" > /dev/null; check "no result files is failed again" $? 1
result "$T/r5" pass; mark "$T/m5";       $H verdict "$T/m5" "$T/r5" > /dev/null; check "result files older than the mark don't count" $? 1

# failed
mark "$T/m6"; result "$T/r6" pass fail skip fail
check "failed lists the failed tests" "$($H failed "$T/m6" "$T/r6")" "com.example.Run2#it,com.example.Run4#it"

# keep-args
got=$($H keep-args :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.w7=true \
  -Pandroid.testInstrumentationRunnerArguments.class=com.x.TitleBreakRun -Pandroid.testInstrumentationRunnerArguments.package=com.x \
  -Preed.testBuildType=benchmark :data:connectedDebugAndroidTest | tr '\n' ' ')
check "keep-args keeps options, drops tasks and old filters" "$got" \
  "-Pandroid.testInstrumentationRunnerArguments.w7=true -Preed.testBuildType=benchmark "

# the fake on-request failure, end to end
cat > "$T/gradlew" <<'EOF'
#!/bin/bash
# fake ./gradlew: the on-request test runs (and passes) only with w7=true; without it, it skips itself
out="$RESULTS_DIR"; mkdir -p "$out"
case " $* " in
  *" -Pandroid.testInstrumentationRunnerArguments.w7=true "*) inner="" ;;
  *) inner="<skipped/>" ;;
esac
echo "<testsuite tests=\"1\"><testcase classname=\"com.example.TitleBreakRun\" name=\"it\">$inner</testcase></testsuite>" > "$out/TEST-emulator-5554-_app-.xml"
exit 0
EOF
chmod +x "$T/gradlew"
rerun() {  # rerun <keep the first run's arguments: yes|no> -> the rerun's verdict exit code
  local args=(:app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.w7=true) keep=()
  if [ "$1" = yes ]; then while IFS= read -r a; do [ -n "$a" ] && keep+=("$a"); done < <($H keep-args "${args[@]}"); fi
  export RESULTS_DIR="$T/e2e-$1"; mark "$T/rm-$1"
  "$T/gradlew" :app:connectedDebugAndroidTest ${keep[@]+"${keep[@]}"} "-Pandroid.testInstrumentationRunnerArguments.class=com.example.TitleBreakRun#it"
  $H verdict "$T/rm-$1" "$RESULTS_DIR" > /dev/null
}
rerun yes; check "on-request test rerun WITH its argument really runs and passes" $? 0
rerun no;  check "on-request test rerun WITHOUT its argument (the old bug) is failed again, not a pass" $? 1

# device-test.sh really uses the helper for both (a guard against the fix being lost in an edit)
grep -q 'rerun-check.py keep-args' tools/device-test.sh; check "device-test.sh keeps the first run's arguments" $? 0
grep -q 'rerun-check.py verdict' tools/device-test.sh; check "device-test.sh judges the rerun by its results" $? 0
grep -q 'rerun-check.py verdict' tools/ci-emulator-tests.sh; check "ci-emulator-tests.sh judges the rerun by its results" $? 0
bash -n tools/device-test.sh; check "device-test.sh parses" $? 0
bash -n tools/ci-emulator-tests.sh; check "ci-emulator-tests.sh parses" $? 0

echo "test-rerun-check: $pass passed, $fail failed"
[ "$fail" -eq 0 ]
