#!/bin/bash
# Tests of tools/watchdog-issue.sh with a fake gh (tools/test/fake-gh.sh): nothing touches GitHub. ~1 s.
#   tools/test/test-watchdog-issue.sh
set -u
cd "$(dirname "$0")/../.." || exit 1
export FAKE_GH_DIR; FAKE_GH_DIR=$(mktemp -d)
export REED_FAKE_GH="$PWD/tools/test/fake-gh.sh"
PASS=0; FAIL=0
check() { local what=$1; shift; if "$@"; then PASS=$((PASS + 1)); echo "PASS  $what"; else FAIL=$((FAIL + 1)); echo "FAIL  $what"; fi; }
w() { tools/watchdog-issue.sh "$@"; }

check "close with no issue does nothing" bash -c "tools/watchdog-issue.sh close x | grep -q 'nothing to close'"
check "first miss creates the issue" bash -c "tools/watchdog-issue.sh missed 2026-12-06 | grep -q 'created #1'"
check "  and comments the day" grep -qF "**2026-12-06:**" "$FAKE_GH_DIR/comments"
check "  with its own label" grep -q "issue create .*--label night-watchdog" "$FAKE_GH_DIR/calls"
check "same day again: nothing new" bash -c "tools/watchdog-issue.sh missed 2026-12-06 | grep -q 'nothing to do'"
check "  (still one comment for that day)" test "$(grep -cF '**2026-12-06:**' "$FAKE_GH_DIR/comments")" = 1
check "next missed night: a comment, no new issue" bash -c "tools/watchdog-issue.sh missed 2026-12-07 | grep -q 'commented on #1: 2026-12-07'"
check "  only one issue was ever created" test "$(grep -c 'issue create' "$FAKE_GH_DIR/calls")" = 1
check "a finished run closes it" bash -c "tools/watchdog-issue.sh close 'A night run finished.' | grep -q 'closed #1'"
check "  closing comment carries the run prefix" grep -qF "🤖 Reed run: A night run finished." "$FAKE_GH_DIR/comments"
check "closing again does nothing" bash -c "tools/watchdog-issue.sh close x | grep -q 'nothing to close'"
check "a later miss reopens the same issue" bash -c "tools/watchdog-issue.sh missed 2026-12-09 | grep -q 'reopened #1'"
check "  and comments" grep -qF "**2026-12-09:**" "$FAKE_GH_DIR/comments"
check "  still only one issue created" test "$(grep -c 'issue create' "$FAKE_GH_DIR/calls")" = 1
check "another title is a different issue" bash -c "REED_WATCHDOG_TITLE='TEST: No night run' tools/watchdog-issue.sh close x | grep -q 'nothing to close'"
check "the list's lag was waited out (fake gh lags 2 calls)" test "$(cat "$FAKE_GH_DIR/lag")" = 0
check "no arguments: usage, exit 2" bash -c "tools/watchdog-issue.sh >/dev/null; [ \$? = 2 ]"
check "night.sh parses" bash -n tools/night.sh
check "night.sh calls close only for real runs" grep -qE 'TEST" = no \] && \[ \$DRY = no \] && \[ -n "\$url" \]; then' tools/night.sh

rm -rf "$FAKE_GH_DIR"
echo "watchdog-issue tests: $PASS passed, $FAIL failed"
[ "$FAIL" = 0 ]
