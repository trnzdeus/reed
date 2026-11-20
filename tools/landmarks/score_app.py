"""Step 45: score the app's own saved sentence starts (a copy of Reed's database) against a measured answer key.

    python3 -I tools/landmarks/score_app.py <reed.db> <truth.tsv> [book id]

The same rule as RealBookAlignmentTest: a sentence is right when its saved start is within 0.5 s of the measured one.
Prints the share right, the median gap, and per audio chapter. Read-only.
"""
import csv
import sqlite3
import statistics
import sys

db, truth_path = sys.argv[1], sys.argv[2]
book = sys.argv[3] if len(sys.argv) > 3 else None
con = sqlite3.connect(f"file:{db}?mode=ro", uri=True)
q = "SELECT book_id, chapter, sentence, start_ms FROM sync_map"
starts = {}
for b, c, s, ms in con.execute(q):
    if book is None or b == book:
        starts[f"{c}:{s}"] = ms
ok, gaps, per = 0, [], {}
with open(truth_path) as f:
    for r in csv.DictReader(f, delimiter="\t"):
        got = starts.get(r["sentence"])
        if got is None:
            continue
        err = abs(got - int(r["true_ms"]))
        gaps.append(err)
        good = err <= 500
        ok += good
        a, n = per.get(r["audio_chapter"], (0, 0))
        per[r["audio_chapter"]] = (a + good, n + 1)
n = len(gaps)
print(f"{ok}/{n} ({100 * ok / n:.1f}%) within 0.5 s, median gap {statistics.median(gaps):.0f} ms")
print("per chapter: " + " ".join(f"{k}:{a}/{m}" for k, (a, m) in sorted(per.items(), key=lambda x: int(x[0]))))
