#!/bin/bash
# Keeps Terry's Reed folder in step with GitHub (27 Nov 2026), every 15 minutes through a launchd agent:
#   tools/sync-laptop.sh             one round now
#   tools/sync-laptop.sh --install   install the launchd agent (com.trnzdeus.reed.sync; runs every 15 min, also after login)
#   tools/sync-laptop.sh --uninstall remove it
# One round:
#   1. fetches every branch (never changes any of them locally);
#   2. new files in docs/inbox/ (Claude in the Reed chat writes there): added, committed and pushed to main from a separate
#      temporary checkout (that folder only, additions only; on a conflict: pull --rebase and try again, 3 times);
#   3. fast-forwards main, only if main is checked out and clean (untracked files in docs/inbox/ don't count); never
#      touches other branches or uncommitted work.
# Logs to ~/Library/Logs/reed-sync.log; the last problem (or "ok") to ~/Library/Logs/reed-sync.status (daily-report.sh
# reads it).
set -u
REPO="$(cd "$(dirname "$0")/.." && pwd)"
LOG="$HOME/Library/Logs/reed-sync.log"
STATUS="$HOME/Library/Logs/reed-sync.status"
LABEL=com.trnzdeus.reed.sync
PLIST="$HOME/Library/LaunchAgents/$LABEL.plist"
export PATH="/opt/homebrew/bin:/usr/local/bin:/usr/bin:/bin:$PATH"

case "${1:-}" in
  --install)
    mkdir -p "$(dirname "$PLIST")" "$(dirname "$LOG")"
    cat > "$PLIST" <<EOF
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0"><dict>
  <key>Label</key><string>$LABEL</string>
  <key>ProgramArguments</key><array><string>/bin/bash</string><string>$REPO/tools/sync-laptop.sh</string></array>
  <key>StartInterval</key><integer>900</integer>
  <key>RunAtLoad</key><true/>
  <key>StandardOutPath</key><string>$LOG</string>
  <key>StandardErrorPath</key><string>$LOG</string>
</dict></plist>
EOF
    launchctl bootout "gui/$(id -u)/$LABEL" 2>/dev/null
    launchctl bootstrap "gui/$(id -u)" "$PLIST" && echo "Installed $LABEL (every 15 min; log $LOG)."
    exit $?;;
  --uninstall)
    launchctl bootout "gui/$(id -u)/$LABEL" 2>/dev/null; rm -f "$PLIST"; echo "Removed $LABEL."; exit 0;;
esac

log() { echo "$(date '+%F %T') $*" >> "$LOG"; }
problem=""
cd "$REPO" || exit 1
if ! timeout 120 git fetch --all --prune -q 2>>"$LOG"; then log "fetch failed (offline?)"; echo "fetch failed $(date '+%F %T')" > "$STATUS"; exit 0; fi

# 2. new inbox files → main (from a temporary checkout, so the working folder is never switched)
new=$(git ls-files --others --exclude-standard -- docs/inbox | grep -v '^docs/inbox/done/' || true)
if [ -n "$new" ]; then
  wt=$(mktemp -d)/main
  if git worktree add -q --detach "$wt" origin/main 2>>"$LOG"; then
    pushed=no
    for try in 1 2 3; do
      ( cd "$wt" && git fetch -q origin main && git reset -q --hard origin/main ) 2>>"$LOG"
      while IFS= read -r f; do mkdir -p "$wt/$(dirname "$f")"; [ -e "$wt/$f" ] || cp "$f" "$wt/$f"; done <<< "$new"
      ( cd "$wt" && git add -- docs/inbox && git diff --cached --quiet ) && { pushed=already; break; }
      ( cd "$wt" && git commit -qm "Inbox: $(echo "$new" | wc -l | tr -d ' ') new file(s) from the Reed chat (tools/sync-laptop.sh)" \
          && git push -q origin HEAD:main ) 2>>"$LOG" && { pushed=yes; break; }
      log "inbox push failed (try $try): rebasing and trying again"; sleep 5
    done
    git worktree remove --force "$wt" 2>>"$LOG"
    if [ "$pushed" = yes ] || [ "$pushed" = already ]; then
      log "inbox: pushed to main: $(echo $new)"
      git fetch -q origin main 2>>"$LOG"
      # the local copies are now on main: drop them (only if identical) so the fast-forward can bring them in
      while IFS= read -r f; do git show "origin/main:$f" 2>/dev/null | cmp -s - "$f" && rm -f "$f"; done <<< "$new"
    else problem="inbox files couldn't be pushed (see the log)"; fi
  else problem="couldn't make a temporary checkout for the inbox"; fi
fi

# 3. fast-forward main, only when it's checked out and clean
branch=$(git symbolic-ref --short -q HEAD)
dirty=$(git status --porcelain --untracked-files=all | grep -v '^?? docs/inbox/' || true)
if [ "$branch" != main ]; then
  log "main not fast-forwarded: the folder is on '$branch' (left alone)"; [ -z "$problem" ] && problem="on branch $branch, main not fast-forwarded"
elif [ -n "$dirty" ]; then
  log "main not fast-forwarded: uncommitted work (left alone): $(echo "$dirty" | head -3 | tr '\n' ' ')"; [ -z "$problem" ] && problem="uncommitted work, main not fast-forwarded"
elif [ "$(git rev-parse HEAD)" != "$(git rev-parse origin/main)" ]; then
  if git merge --ff-only -q origin/main 2>>"$LOG"; then log "main fast-forwarded to $(git rev-parse --short HEAD)"
  else log "main can't be fast-forwarded (it has local commits not on GitHub)"; problem="main can't be fast-forwarded (local commits)"; fi
else
  log "up to date ($(git rev-parse --short HEAD))"
fi
echo "${problem:-ok} $(date '+%F %T')" > "$STATUS"
