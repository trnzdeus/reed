#!/bin/bash
# Heavy time on the Mac for N hours (27 Nov 2026): starts the safety net in the background and prints the one line to type
# into Claude Code.
#   tools/heavy.sh 5        (N may be a decimal: 1.5)
# The safety net keeps the Mac awake (caffeinate) for N hours minus 5 minutes, then runs tools/free-memory.sh by itself
# (log: ~/Library/Logs/reed-heavy.log). It keeps running when this Terminal window is closed (nohup), so the Mac is light
# when Terry's day starts even if the Claude session stopped early (a usage limit, an error).
set -u
cd "$(dirname "$0")/.." || exit 1
N=${1:?Usage: tools/heavy.sh HOURS}
secs=$(python3 -c "print(max(60, int(float('$N') * 3600 - 300)))")
LOG="$HOME/Library/Logs/reed-heavy.log"
start=$(date '+%H:%M')
end=$(date -v+"${secs}"S '+%H:%M')
nohup bash -c "caffeinate -dims -t $secs; echo \"\$(date '+%F %T') safety net: winding down\" >> '$LOG'; '$PWD/tools/free-memory.sh' >> '$LOG' 2>&1" > /dev/null 2>&1 &
disown
echo "$(date '+%F %T') safety net started for $N h (free-memory.sh at $end)" >> "$LOG"
echo "Safety net on: the Mac stays awake until $end, then tools/free-memory.sh runs by itself (log: $LOG)."
echo
echo "Type this into Claude Code (in the Reed folder):"
echo
echo "  Heavy time, $N hours, starting $start: follow docs/prompts/heavy.md."
