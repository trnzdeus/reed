#!/usr/bin/env python3
"""No hollow greens: fails when a suite ran fewer tests than its minimum in tools/test-minimums.txt.

    python3 -I tools/check-test-minimums.py unit            # after the computer tests (*/build/test-results)
    python3 -I tools/check-test-minimums.py phone           # after the on-phone tests (*/build/outputs/androidTest-results)
    python3 -I tools/check-test-minimums.py unit --floors 4 # also: at least 4 floor books actually ran ("FLOOR RAN")
Prints a table (Markdown, for a run's summary and the session reports) and exits 1 on any shortfall.
"""
import glob, os, re, sys, xml.etree.ElementTree as ET

root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
kind = sys.argv[1]
floors_needed = int(sys.argv[sys.argv.index("--floors") + 1]) if "--floors" in sys.argv else 0
mins = {}
for line in open(os.path.join(root, "tools/test-minimums.txt")):
    line = line.split("#")[0].split()
    if len(line) == 2:
        mins[line[0]] = int(line[1])
pattern = "*/build/test-results/**/*.xml" if kind == "unit" else "*/build/outputs/androidTest-results/**/*.xml"
ran, skipped, failed, floors = {}, {}, {}, set()
files = glob.glob(os.path.join(root, pattern), recursive=True)
if kind == "phone":  # after a rerun of failed tests, a module's full first run is kept in rerun/<module>/first-run
    for first in glob.glob(os.path.join(root, "rerun", "*", "first-run")):
        m = first.split(os.sep)[-2]
        files = [f for f in files if os.path.relpath(f, root).split(os.sep)[0] != m]
        files += [(m, f) for f in glob.glob(os.path.join(first, "**", "*.xml"), recursive=True)]
for f in files:
    m, f = f if isinstance(f, tuple) else (os.path.relpath(f, root).split(os.sep)[0], f)
    r = ET.parse(f).getroot()
    t, s = int(r.get("tests", 0)), int(r.get("skipped", 0))
    e = int(r.get("failures", 0)) + int(r.get("errors", 0))
    ran[m] = ran.get(m, 0) + t - s
    skipped[m] = skipped.get(m, 0) + s
    failed[m] = failed.get(m, 0) + e
    out = r.find("system-out")
    if out is not None and out.text:
        floors.update(re.findall(r"FLOOR RAN: ([\w-]+)/", out.text))
bad = []
print(f"| Suite | Ran | Skipped | Failed | Minimum |\n|---|---|---|---|---|")
for key, low in sorted(mins.items()):
    if not key.startswith(kind + ":"):
        continue
    m = key.split(":", 1)[1]
    n = ran.get(m, 0)
    print(f"| {key} | {n} | {skipped.get(m, 0)} | {failed.get(m, 0)} | {low} |")
    if n < low:
        bad.append(f"{key} ran {n} tests, minimum {low}")
if kind == "unit":
    print(f"\nFloor books that actually ran: {len(floors)} ({', '.join(sorted(floors)) or 'none'})")
    if len(floors) < floors_needed:
        bad.append(f"only {len(floors)} floor books ran, {floors_needed} required")
for b in bad:
    print(f"HOLLOW GREEN STOPPED: {b}")
sys.exit(1 if bad else 0)
