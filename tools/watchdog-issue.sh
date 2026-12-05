#!/bin/bash
# The ONE reused "No night run" issue (W5, 5 Dec 2026). Replaces one new issue per missed night.
#
#   tools/watchdog-issue.sh missed DAY   (the morning watchdog, .github/workflows/morning-watchdog.yml) the night before DAY
#                                        had no report: comment on the issue (reopen it if closed, create it if there is none);
#                                        a second call for the same DAY changes nothing
#   tools/watchdog-issue.sh close TEXT   (tools/night.sh, after a real run finished) close the issue if it is open, with TEXT
#                                        as the closing comment
#
# The issue is found by its label (night-watchdog) and exact title, never by search (search lags behind by minutes).
# Its own label, not night-report: the night runs close open night-report issues as soon as they have read them, but this
# one must stay open until a run has FINISHED. The heartbeat check (tools/heartbeat-check.sh) stays separate.
# Tests: tools/test/test-watchdog-issue.sh. REED_FAKE_GH replaces gh; REED_WATCHDOG_TITLE replaces the title (the
# workflow's test uses "TEST: No night run").
set -u
GH="${REED_FAKE_GH:-gh}"
SLUG="${REED_SLUG:-trnzdeus/reed}"
LABEL=night-watchdog
TITLE="${REED_WATCHDOG_TITLE:-No night run}"
BOT="🤖 Reed run:"

find_issue() {  # prints "NUMBER STATE" of the newest issue with the label and the exact title, or nothing
  "$GH" issue list -R "$SLUG" --label "$LABEL" --state all --limit 50 --json number,title,state \
    --jq "map(select(.title == \"$TITLE\")) | sort_by(-.number) | .[0] // empty | \"\(.number) \(.state)\""
}

settle() {  # $1 = "NUMBER STATE": GitHub's issue list shows a new issue, a reopen or a close only after a few seconds (the
            # first real test, 5 Dec, made a second issue): wait until it does, so the next call sees this change
  for _ in $(seq "${REED_LIST_WAIT_S:-60}"); do [ "$(find_issue)" = "$1" ] && return 0; sleep 1; done
  echo "(the issue list still doesn't show #$1)"
}

issue_text() {  # the issue's body (kept in a function: macOS's bash 3.2 misreads quotes in a heredoc inside "$(…)")
  cat <<'B'
A night run was missed: no night report (docs/reports/<date>.md) reached main overnight. This one issue is reused: each
missed night adds a comment below (it reopens if it was closed), and tools/night.sh closes it after the next run that
finishes.

Likely causes, most likely first:
- **No run was started** (tools/night.sh wasn't run, or the automatic start isn't set up).
- **The Mac was asleep, the lid was closed, or it was off the charger** (night.sh refuses to start on battery and says so
  in an issue of its own).
- **Claude's usage limit** was reached before the report was written (the log says "usage limit").
- **An error**: read the night's log on the Mac, `~/Library/Logs/reed-night-<date>.log` (the last lines), and what
  `tools/night.sh` printed when it would finish.

What to check: the Mac is plugged in and awake; `ls ~/Library/Logs/reed-night-*`; start tonight's run with
`tools/night.sh 5`.
B
}

case "${1:-}" in
  missed)
    day=${2:?Usage: tools/watchdog-issue.sh missed YYYY-MM-DD}
    note="**$day:** no night report reached main between 20:00 the evening before and 08:00 (India time)."
    found=$(find_issue); num=${found%% *}; state=${found#* }
    if [ -z "$found" ]; then
      "$GH" label create "$LABEL" -R "$SLUG" --color 5A1E24 --description "The morning watchdog's one reused issue" >/dev/null 2>&1 || true
      body=$(issue_text)
      url=$("$GH" issue create -R "$SLUG" --label "$LABEL" --title "$TITLE" --body "$body") \
        || { echo "couldn't create the issue"; exit 1; }
      num=${url##*/}
      echo "created #$num"; settle "$num OPEN"
    else
      if "$GH" issue view "$num" -R "$SLUG" --json comments --jq '.comments[].body' | grep -qF "**$day:**"; then
        echo "#$num already has $day: nothing to do"; exit 0
      fi
      if [ "$state" != OPEN ]; then "$GH" issue reopen "$num" -R "$SLUG" >/dev/null && echo "reopened #$num" && settle "$num OPEN"; fi
    fi
    "$GH" issue comment "$num" -R "$SLUG" --body "$note" >/dev/null && echo "commented on #$num: $day"
    ;;
  close)
    text=${2:?Usage: tools/watchdog-issue.sh close TEXT}
    found=$(find_issue); num=${found%% *}; state=${found#* }
    if [ -n "$found" ] && [ "$state" = OPEN ]; then
      "$GH" issue close "$num" -R "$SLUG" --comment "$BOT $text" >/dev/null && echo "closed #$num" && settle "$num CLOSED"
    else
      echo "no open \"$TITLE\" issue: nothing to close"
    fi
    ;;
  *) echo "Usage: tools/watchdog-issue.sh missed YYYY-MM-DD | close TEXT"; exit 2 ;;
esac
