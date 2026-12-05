#!/bin/bash
# The weekend run's hourly heartbeat check (tools/night.sh --until …). Separate from the morning watchdog.
#
#   tools/heartbeat-check.sh --install    (night.sh does it) copies this script OUTSIDE Documents (macOS blocks background
#                                         jobs from reading Documents) to ~/Library/Application Support/reed-night/ and
#                                         loads a launchd agent that runs it every hour
#   tools/heartbeat-check.sh --remove     (the wind-down does it) unloads the agent and deletes its files
#   tools/heartbeat-check.sh --check STATE TEST   (what launchd runs) if the run's heartbeat file is older than 90 minutes
#                                         and the run hasn't reported an end, opens ONE issue "Weekend run stopped
#                                         unexpectedly" (TEST: titled TEST and closed again)
# It reads only the state folder (~/Library/Logs/reed-night-state, or REED_NIGHT_STATE) and writes only "alarm-sent" there.
export PATH="/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin"
SLUG=trnzdeus/reed
STATE="${REED_NIGHT_STATE:-$HOME/Library/Logs/reed-night-state}"
TEST="${REED_TEST:-no}"
MAX_S=${REED_HEARTBEAT_MAX_S:-5400}
DIR="$HOME/Library/Application Support/reed-night"
LABEL=com.reed.night.heartbeat; [ "$TEST" = yes ] && LABEL=com.reed.night.heartbeat.test
PLIST="$HOME/Library/LaunchAgents/$LABEL.plist"

case "${1:-}" in
  --install)
    mkdir -p "$DIR" "$HOME/Library/LaunchAgents"
    cp "$0" "$DIR/heartbeat-check.sh"; chmod 755 "$DIR/heartbeat-check.sh"
    cat > "$PLIST" <<EOF
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0"><dict>
  <key>Label</key><string>$LABEL</string>
  <key>ProgramArguments</key><array>
    <string>/bin/bash</string><string>$DIR/heartbeat-check.sh</string><string>--check</string>
    <string>$STATE</string><string>$TEST</string><string>$MAX_S</string>
  </array>
  <key>StartInterval</key><integer>3600</integer>
  <key>StandardOutPath</key><string>$STATE/heartbeat-check.log</string>
  <key>StandardErrorPath</key><string>$STATE/heartbeat-check.log</string>
</dict></plist>
EOF
    launchctl bootout "gui/$(id -u)/$LABEL" 2>/dev/null
    launchctl bootstrap "gui/$(id -u)" "$PLIST" && echo "$(date '+%F %T') heartbeat check installed ($LABEL, hourly)"
    ;;
  --remove)
    launchctl bootout "gui/$(id -u)/$LABEL" 2>/dev/null
    rm -f "$PLIST"; [ "$TEST" = yes ] || rm -rf "$DIR"
    launchctl print "gui/$(id -u)/$LABEL" >/dev/null 2>&1 && echo "heartbeat check STILL loaded" || echo "$(date '+%F %T') heartbeat check removed ($LABEL)"
    ;;
  --check)
    STATE=$2; TEST=$3; MAX_S=${4:-5400}
    [ -f "$STATE/ended" ] && exit 0
    [ -f "$STATE/alarm-sent" ] && exit 0
    hb=$(cat "$STATE/heartbeat" 2>/dev/null || echo 0); now=$(date +%s); age=$((now - hb))
    [ "$age" -lt "$MAX_S" ] && { echo "$(date '+%F %T') heartbeat ok ($((age / 60)) min old)"; exit 0; }
    title="Weekend run stopped unexpectedly ($(date '+%a %d %b'))"; [ "$TEST" = yes ] && title="TEST: $title"
    cur=$(cat "$STATE/current" 2>/dev/null || echo "between items")
    body="The weekend run's heartbeat is $((age / 60)) minutes old (last: $(date -r "$hb" '+%a %H:%M')) and the run hasn't reported an end. It was on: $cur.

Likely causes: the Mac restarted (e.g. a macOS update), slept, or lost power; or tools/night.sh crashed.
What to check on the Mac: \`tools/night.sh status\`; the last lines of \`~/Library/Logs/reed-night-$(date +%F).log\` (or the day the run started); then start again with \`tools/night.sh --until \"Mon 06:30\"\` (the list continues where it stopped)."
    url=$(gh issue create -R "$SLUG" --label night-report --title "$title" --body "$body" 2>>"$STATE/heartbeat-check.log" | grep -oE 'https://[^ ]+' | tail -1)
    [ -n "$url" ] && date '+%F %T' > "$STATE/alarm-sent"
    echo "$(date '+%F %T') ALARM: heartbeat $((age / 60)) min old: $url"
    [ "$TEST" = yes ] && [ -n "$url" ] && gh issue close "$url" -R "$SLUG" --comment "Pre-flight test, not a fault." >/dev/null 2>&1 && echo "$(date '+%F %T') test alarm closed: $url"
    ;;
  *) echo "Usage: tools/heartbeat-check.sh --install | --remove | --check STATE TEST" >&2; exit 2 ;;
esac
