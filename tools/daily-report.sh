#!/bin/bash
# Builds docs/reports/<date>.md (India time) from the day's session reports (docs/sessions/, yesterday's and today's),
# docs/todo.md and tools/minutes.sh, under the same 8 headings as a session report, newest session first.
#   tools/daily-report.sh            (GitHub Actions: daily-report.yml at 07:00 IST; or by hand on the Mac / in the cloud)
# Also collects flaky tests from GitHub's emulator runs of the last day into docs/flaky-tests.md, and adds a to-do item
# for any test that needed its rerun 3 times in 7 days. Writes only under docs/ (a docs-only commit starts nothing else).
set -uo pipefail
cd "$(dirname "$0")/.."
export TZ=Asia/Kolkata
today=$(date +%F)
yesterday=$(date -v-1d +%F 2>/dev/null || date -d yesterday +%F)
out="docs/reports/$today.md"
mkdir -p docs/reports

# flaky tests from GitHub's emulator runs (their Result step prints "FLAKY <date>: passed on their rerun: <tests>")
if command -v gh >/dev/null; then
  for id in $(timeout 60 gh run list --workflow emulator.yml --limit 10 --json databaseId,createdAt \
      --jq ".[] | select(.createdAt >= \"$(date -u -v-1d +%FT%TZ 2>/dev/null || date -u -d yesterday +%FT%TZ)\") | .databaseId" 2>/dev/null); do
    timeout 90 gh run view "$id" --log 2>/dev/null | grep -o "FLAKY [0-9-]*: passed on their rerun: [^ ]*" | while read -r _ d _ _ _ _ tests; do
      for t in $(echo "$tests" | tr ',' ' '); do
        line="- ${d%:} github-emulator $t (run $id)"
        grep -qF "$t (run $id)" docs/flaky-tests.md || echo "$line" >> docs/flaky-tests.md
      done
    done
  done
fi

python3 -I - "$today" "$yesterday" "$out" <<'PY'
import datetime as dt, glob, os, re, subprocess, sys
today, yesterday, out = sys.argv[1:4]
HEADS = ["What's happening now", "Done", "Needs your input", "Problems found and how they were solved",
         "Process corrections", "Waiting for the Mac", "Health", "Next"]
def run(cmd):
    try: return subprocess.run(cmd, shell=True, capture_output=True, text=True, timeout=180).stdout.strip()
    except Exception as e: return f"(couldn't run: {e})"
files = sorted([f for f in glob.glob("docs/sessions/*.md") if os.path.basename(f)[:10] in (today, yesterday)], reverse=True)
def sections(text):
    parts, cur = {}, None
    for line in text.splitlines():
        m = re.match(r"^#+\s*\d+\.\s*(.+?)\s*$", line)
        if m and any(m.group(1).lower().startswith(h.lower()[:12]) for h in HEADS):
            cur = next(h for h in HEADS if m.group(1).lower().startswith(h.lower()[:12])); parts[cur] = []
        elif cur: parts[cur].append(line)
    return {k: "\n".join(v).strip() for k, v in parts.items()}
def summary(text):  # the summary: everything between the title and the first heading
    body = text.split("\n## ", 1)[0].splitlines()[1:]
    return [l for l in body if l.strip()]
todo = open("docs/todo.md").read() if os.path.exists("docs/todo.md") else ""
def todo_section(name):
    m = re.search(rf"^## {re.escape(name)}\n(.*?)(?=^## |\Z)", todo, re.S | re.M)
    return m.group(1).strip() if m else "(none)"
# flaky: 3 reruns of one test in 7 days → a to-do item (once)
week = (dt.date.fromisoformat(today) - dt.timedelta(days=7)).isoformat()
flaky = {}
if os.path.exists("docs/flaky-tests.md"):
    for line in open("docs/flaky-tests.md"):
        m = re.match(r"- (\d{4}-\d\d-\d\d) \S+ (\S+)", line)
        if m and m.group(1) >= week: flaky[m.group(2)] = flaky.get(m.group(2), 0) + 1
for t, n in flaky.items():
    if n >= 3 and t not in todo:
        todo = todo.rstrip() + f"\n- [ ] [cloud] Fix the flaky test {t} (needed its rerun {n} times in 7 days; added by daily-report {today})\n"
        open("docs/todo.md", "w").write(todo)
sync = open(os.path.expanduser("~/Library/Logs/reed-sync.status")).read().strip() if os.path.exists(os.path.expanduser("~/Library/Logs/reed-sync.status")) else None
health = [
    "- " + run("tools/minutes.sh"),
    "- Test minimums (tools/test-minimums.txt): " + ", ".join(l.split()[0] + " ≥ " + l.split()[1] for l in open("tools/test-minimums.txt") if l.strip() and not l.startswith("#")),
    "- Flaky tests in the last 7 days: " + (", ".join(f"{t} ×{n}" for t, n in sorted(flaky.items())) or "none"),
    "- Open branches on GitHub (not merged into main): " + (run("git fetch -q origin 2>/dev/null; git branch -r --no-merged origin/main | grep -v HEAD | sed 's#origin/##' | tr -s ' \\n' ' '") or "none"),
]
if sync: health.append(f"- The Mac's folder sync (tools/sync-laptop.sh): {sync}")
parsed = [(f, open(f).read()) for f in files]
lines = [f"# Reed daily report, {today}", ""]
if parsed:
    first = summary(parsed[0][1])
    lines += first + [""]
else:
    lines += ["No sessions since yesterday.", ""]
for i, h in enumerate(HEADS, 1):
    lines.append(f"## {i}. {h}")
    if h == "Needs your input":
        lines.append("From docs/todo.md \"Questions for Terry\":\n\n" + todo_section("Questions for Terry"))
    if h == "Waiting for the Mac":
        lines.append("From docs/todo.md:\n\n" + todo_section("Waiting for the Mac"))
    if h == "Health":
        lines += health
    for f, text in parsed:
        body = sections(text).get(h)
        if body and body.lower() not in ("none", "none.", "-"):
            lines.append(f"\n*{os.path.basename(f)[:-3]}*:\n\n{body}")
    lines.append("")
lines.append("Sessions in this report: " + (", ".join(os.path.basename(f) for f, _ in parsed) or "none"))
open(out, "w").write("\n".join(lines) + "\n")
print(out)
PY
