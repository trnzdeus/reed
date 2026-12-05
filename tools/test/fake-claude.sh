#!/bin/bash
# A stand-in for `claude -p` in tools/test-night.sh (never touches the repo): reads the prompt, behaves as FAKE_MODE says.
#   done        (default) works FAKE_SLEEP s (default 3), then "item-done" with a comment block
#   long        works 600 s (to be stopped or parked)
#   usage-once  the first call hits a usage limit that resets in FAKE_RESET_S s (default 50); later calls: done
#   weekly      a weekly usage limit
#   fail        ends without a status
prompt=$(cat)
item=$(printf "%s" "$prompt" | grep -oE 'ITEM=[A-Za-z0-9]+' | tail -1 | cut -d= -f2)
done_item() {  # like a real run: mark the item DONE in the (test) list
  [ -n "${REED_TODO:-}" ] && [ -n "$item" ] && sed -i '' -E "s/^($item\. \[night\].*)$/\1 DONE $(date +%F) (test)/" "$REED_TODO"
}
mark="${REED_NIGHT_STATE:-/tmp}/fake-usage-seen"
json() { python3 -I -c 'import json,sys; print(json.dumps({"result": sys.argv[1], "num_turns": 1, "duration_ms": 1000, "usage": {}, "total_cost_usd": 0}))' "$1"; }
case "${FAKE_MODE:-done}" in
  long) sleep 600; json "worked" ;;
  usage-once)
    if [ ! -f "$mark" ]; then touch "$mark"; json "Claude AI usage limit reached|$(( $(date +%s) + ${FAKE_RESET_S:-50} ))"; exit 1; fi
    sleep "${FAKE_SLEEP:-3}"; done_item; json $'did the test item\nCOMMENT-START\nTest item finished after the usage wait.\nCOMMENT-END\nNIGHT-STATUS: item-done' ;;
  weekly) json "You've reached your weekly usage limit. It resets Monday."; exit 1 ;;
  fail) sleep 2; json "something went wrong" ;;
  *) sleep "${FAKE_SLEEP:-3}"; done_item; json $'did the test item\nCOMMENT-START\nTest item finished (fake Claude).\nCOMMENT-END\nNIGHT-STATUS: item-done' ;;
esac
