#!/bin/bash
# A fake gh for tools/test/test-watchdog-issue.sh: one issue at most, kept in $FAKE_GH_DIR (state, title, comments).
# Understands only what tools/watchdog-issue.sh calls; every call is logged to $FAKE_GH_DIR/calls.
D=${FAKE_GH_DIR:?}
echo "$*" >> "$D/calls"
case "$1 $2" in
  "label create") exit 0 ;;
  "issue list")
    if [ -f "$D/state" ]; then
      # mimic the --jq filter: same title → "1 STATE"
      [ "$(cat "$D/title")" = "${REED_WATCHDOG_TITLE:-No night run}" ] && echo "1 $(cat "$D/state")"
    fi ;;
  "issue create")
    shift 2; while [ $# -gt 0 ]; do [ "$1" = --title ] && echo "$2" > "$D/title"; shift; done
    echo OPEN > "$D/state"; : > "$D/comments"; echo "https://github.com/x/y/issues/1" ;;
  "issue view") cat "$D/comments" 2>/dev/null ;;
  "issue reopen") echo OPEN > "$D/state" ;;
  "issue comment")
    shift 2; while [ $# -gt 0 ]; do [ "$1" = --body ] && echo "$2" >> "$D/comments"; shift; done ;;
  "issue close")
    shift 2; while [ $# -gt 0 ]; do [ "$1" = --comment ] && echo "$2" >> "$D/comments"; shift; done
    echo CLOSED > "$D/state" ;;
  *) echo "fake gh: unknown call $*" >&2; exit 1 ;;
esac
