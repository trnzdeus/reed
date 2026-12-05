#!/usr/bin/env python3
"""No hollow greens: fails when a suite ran fewer tests than its minimum in tools/test-minimums.txt.

    python3 -I tools/check-test-minimums.py unit            # after the computer tests (*/build/test-results)
    python3 -I tools/check-test-minimums.py phone           # after the on-phone tests (*/build/outputs/androidTest-results)
    python3 -I tools/check-test-minimums.py unit --floors 4 # also: at least 4 floor books actually ran ("FLOOR RAN")
    python3 -I tools/check-test-minimums.py phone --since build/device-test-start
                                                            # only result files written after that file (the newest
                                                            # tools/device-test.sh run touches it when it starts)
Prints a table (Markdown, for a run's summary and the session reports) and exits 1 on any shortfall.

Phone results sit in <module>/build/outputs/androidTest-results/connected/<build type>/ and a folder stays until it is
overwritten by the same build type: W11b (6 Dec 2026) found W9d's old "benchmark" results added to a "debug" run
(phone:app 164 instead of 82). So per module only the build type written last counts (by its newest result file).
"""
import glob, os, re, sys, xml.etree.ElementTree as ET

root = os.environ.get("REED_MINIMUMS_ROOT") or os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
kind = sys.argv[1]
floors_needed = int(sys.argv[sys.argv.index("--floors") + 1]) if "--floors" in sys.argv else 0
since = None
if "--since" in sys.argv:
    mark = sys.argv[sys.argv.index("--since") + 1]
    mark = mark if os.path.isabs(mark) else os.path.join(root, mark)
    if not os.path.exists(mark):
        print(f"HOLLOW GREEN STOPPED: --since {mark} doesn't exist (no run to count)")
        sys.exit(1)
    since = os.path.getmtime(mark)


def newest_build_type(paths):
    """Phone results only: keep the files of the build type folder (connected/<type>/) written last; the others are
    left over from an earlier run with another build type."""
    groups = {}
    for f in paths:
        parts = f.split(os.sep)
        at = [i for i, x in enumerate(parts[:-2]) if x in ("connected", "first-run")]
        t = parts[at[-1] + 1] if at else ""
        groups.setdefault(t, []).append(f)
    if len(groups) <= 1:
        return paths
    newest = max(groups, key=lambda t: max(os.path.getmtime(f) for f in groups[t]))
    return groups[newest]
mins = {}
for line in open(os.path.join(root, "tools/test-minimums.txt")):
    line = line.split("#")[0].split()
    if len(line) == 2:
        mins[line[0]] = int(line[1])
pattern = "*/build/test-results/**/*.xml" if kind == "unit" else "*/build/outputs/androidTest-results/**/*.xml"
ran, skipped, failed, floors = {}, {}, {}, set()
files = glob.glob(os.path.join(root, pattern), recursive=True)
if kind == "phone":
    by_module = {}
    for f in files:
        by_module.setdefault(os.path.relpath(f, root).split(os.sep)[0], []).append(f)
    # after a rerun of failed tests (GitHub's job), a module's full first run is kept in rerun/<module>/first-run
    for first in glob.glob(os.path.join(root, "rerun", "*", "first-run")):
        by_module[first.split(os.sep)[-2]] = glob.glob(os.path.join(first, "**", "*.xml"), recursive=True)
    files = []
    for m, paths in by_module.items():
        if since is not None:
            paths = [f for f in paths if os.path.getmtime(f) >= since]
        files += [(m, f) for f in newest_build_type(paths)]
elif since is not None:
    files = [f for f in files if os.path.getmtime(f) >= since]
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
