#!/bin/bash
# A fake gh for tools/test/test-watchdog-issue.sh: one issue at most, kept in $FAKE_GH_DIR (state, title, comments).
# Understands only what tools/watchdog-issue.sh calls; every call is logged to $FAKE_GH_DIR/calls.
# Like GitHub (seen 5 Dec), the issue list lags: after a create, reopen or close, the next $FAKE_GH_LAG (default 2) list
# calls still show the old answer.
D=${FAKE_GH_DIR:?}
echo "$*" >> "$D/calls"
listing() { [ -f "$D/state" ] && [ "$(cat "$D/title")" = "${REED_WATCHDOG_TITLE:-No night run}" ] && echo "1 $(cat "$D/state")"; }
changed() { listing > "$D/old" 2>/dev/null; echo "${FAKE_GH_LAG:-2}" > "$D/lag"; }   # call BEFORE the change
case "$1 $2" in
  "label create") exit 0 ;;
  "issue list")
    lag=$(cat "$D/lag" 2>/dev/null || echo 0)
    if [ "$lag" -gt 0 ]; then echo $((lag - 1)) > "$D/lag"; cat "$D/old"; else listing; fi
    exit 0 ;;
  "issue create")
    changed; shift 2; while [ $# -gt 0 ]; do [ "$1" = --title ] && echo "$2" > "$D/title"; shift; done
    echo OPEN > "$D/state"; : > "$D/comments"; echo "https://github.com/x/y/issues/1" ;;
  "issue view") cat "$D/comments" 2>/dev/null ;;
  "issue reopen") changed; echo OPEN > "$D/state" ;;
  "issue comment")
    shift 2; while [ $# -gt 0 ]; do [ "$1" = --body ] && echo "$2" >> "$D/comments"; shift; done ;;
  "issue close")
    changed; shift 2; while [ $# -gt 0 ]; do [ "$1" = --comment ] && echo "$2" >> "$D/comments"; shift; done
    echo CLOSED > "$D/state" ;;
  *) echo "fake gh: unknown call $*" >&2; exit 1 ;;
esac
