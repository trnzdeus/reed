#!/bin/bash
# Tests of tools/check-test-minimums.py's phone counting (W11b) on made-up result folders: no emulator, ~1 s.
#   tools/test/test-check-test-minimums.sh
set -u
cd "$(dirname "$0")/../.." || exit 1
REPO=$PWD
export REED_MINIMUMS_ROOT; REED_MINIMUMS_ROOT=$(mktemp -d)
trap 'rm -rf "$REED_MINIMUMS_ROOT"' EXIT
R=$REED_MINIMUMS_ROOT
PASS=0; FAIL=0
check() { local what=$1; shift; if "$@"; then PASS=$((PASS + 1)); echo "PASS  $what"; else FAIL=$((FAIL + 1)); echo "FAIL  $what"; fi; }
mins() { python3 -I "$REPO/tools/check-test-minimums.py" "$@"; }
export REPO; export -f mins
# result <module> <build type> <tests> <touch -t stamp>
result() {
  local d="$R/$1/build/outputs/androidTest-results/connected/$2"; mkdir -p "$d"
  echo "<testsuite tests=\"$3\" skipped=\"0\" failures=\"0\" errors=\"0\"/>" > "$d/TEST-x.xml"
  touch -t "$4" "$d/TEST-x.xml"
}
mkdir -p "$R/tools"
printf 'phone:app 82\nphone:data 147\n' > "$R/tools/test-minimums.txt"

result app benchmark 82 202612050100   # W9d's old R8 run
result app debug 82 202612060100       # tonight's debug run
result data debug 147 202612060100
check "old benchmark folder not added to tonight's debug run" bash -c "mins phone | grep -q '| phone:app | 82 |'"
check "  and that passes" bash -c "mins phone >/dev/null"

result app benchmark 82 202612060200   # a later benchmark run counts instead
check "the build type written last counts" bash -c "mins phone | grep -q '| phone:app | 82 |'"

touch -t 202612060130 "$R/mark"
result app debug 40 202612060100       # an older debug run with too few tests: ignored, the newer benchmark counts
check "--since keeps only files written after the mark" bash -c "mins phone --since mark | grep -q '| phone:app | 82 |'"
check "--since: a module not run since then counts 0 and fails" bash -c "! mins phone --since mark >/dev/null"
check "--since with a missing mark fails" bash -c "! mins phone --since nothing-here >/dev/null"

rm -rf "$R/app/build/outputs/androidTest-results/connected/benchmark"
check "a short run is still caught" bash -c "mins phone | grep -q 'HOLLOW GREEN STOPPED: phone:app ran 40'"

# GitHub's rerun keeps the first run in rerun/<module>/first-run/<build type>/
mkdir -p "$R/rerun/app/first-run/debug"
echo '<testsuite tests="82" skipped="1" failures="1" errors="0"/>' > "$R/rerun/app/first-run/debug/TEST-x.xml"
check "a rerun's first run replaces the module's results" bash -c "mins phone | grep -q '| phone:app | 81 | 1 | 1 |'"

echo ""; echo "$PASS passed, $FAIL failed"
[ "$FAIL" = 0 ]
