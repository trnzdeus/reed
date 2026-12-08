#!/bin/bash
# The night run's current step, for tools/night-watch.sh (P1). Each Claude run calls it at every step of its item:
#   tools/night-step.sh "4/7 emulator gesture tests"
# One line in the run's state folder; nothing else is touched. No text from a book, ever (numbers and plain words).
set -u
STATE="${REED_NIGHT_STATE:-$HOME/Library/Logs/reed-night-state}"
[ $# -ge 1 ] && [ -n "$1" ] || { echo "Usage: tools/night-step.sh \"4/7 what this step does\""; exit 2; }
mkdir -p "$STATE" && printf "%s\n" "$(printf "%s" "$*" | tr '\n' ' ' | cut -c1-120)" > "$STATE/step"
