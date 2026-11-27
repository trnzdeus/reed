#!/bin/bash
# GitHub Actions minutes this month: used and left of GitHub Free's 2,000 (private repos, Linux).
#   tools/minutes.sh            one Markdown line for the reports
# First GitHub's own billing numbers (needs the gh login's "user" scope); without that scope, an ESTIMATE from this
# month's runs of trnzdeus/reed (each run's length rounded up to whole minutes, skipped runs free) and says so.
set -uo pipefail
REPO=trnzdeus/reed
FREE=2000
user=$(timeout 30 gh api user --jq .login 2>/dev/null)
month=$(date -u +%Y-%m)
used=$(timeout 30 gh api "users/$user/settings/billing/usage?year=${month%-*}&month=${month#*-}" \
  --jq '[.usageItems[] | select(.product == "actions" and .unitType == "Minutes") | .quantity] | add // empty' 2>/dev/null) || used=""
if [[ "$used" =~ ^[0-9]+(\.[0-9]+)?$ ]]; then
  printf "GitHub Actions minutes in %s: %.0f used, %.0f left of %d (GitHub's billing).\n" "$month" "$used" "$(python3 -c "print($FREE - $used)")" "$FREE"
  exit 0
fi
est=$(timeout 120 gh api --paginate "repos/$REPO/actions/runs?created=>=${month}-01&per_page=100" \
  --jq '.workflow_runs[] | select(.conclusion != "skipped" and .run_started_at != null) | [.run_started_at, .updated_at] | @tsv' 2>/dev/null |
  python3 -I -c '
import sys, math, datetime as d
t = 0
for line in sys.stdin:
    a, b = line.split()
    p = lambda s: d.datetime.strptime(s, "%Y-%m-%dT%H:%M:%SZ")
    t += math.ceil(max(0, (p(b) - p(a)).total_seconds()) / 60)
print(t)')
echo "GitHub Actions minutes in $month: about ${est:-?} used, about $((FREE - ${est:-0})) left of $FREE (ESTIMATE from this month's runs: the gh login can't read billing; fix: gh auth refresh -h github.com -s user)."
