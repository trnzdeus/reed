import csv, sys, wave, struct, math, statistics
from pathlib import Path
clips = Path(sys.argv[1])
rows = list(csv.DictReader(open(clips / "report.tsv"), delimiter="\t"))
diffs = []
for r in rows:
    if not r["error_ms"]:
        continue
    heard_ms = 2000 + int(r["error_ms"])
    w = wave.open(str(clips / r["clip"]))
    n = w.getnframes(); data = struct.unpack(f"<{n}h", w.readframes(n))
    db = []
    for i in range(0, n - 160, 160):  # 10 ms frames
        e = sum(x * x for x in data[i:i + 160]) / 160
        db.append(10 * math.log10(e + 1e-9) - 90.3)
    quiet = sorted(db)[len(db) // 5] + 10  # 10 dB above the quietest fifth = "quiet"
    # voice onsets: a run of >=8 quiet frames followed by a loud frame
    onsets = [i * 10 for i in range(8, len(db)) if db[i] > quiet and all(d <= quiet for d in db[i - 8:i])]
    near = [o for o in onsets if abs(o - heard_ms) <= 600]
    if near:
        o = min(near, key=lambda o: abs(o - heard_ms))
        diffs.append((heard_ms - o, o - 2000, int(r["error_ms"])))
d = [x[0] for x in diffs]
print(f"{len(diffs)} clips with a clear voice onset near Whisper's first word")
print(f"Whisper time minus voice onset: median {statistics.median(d):+.0f} ms, middle half {sorted(d)[len(d)//4]:+} … {sorted(d)[3*len(d)//4]:+} ms")
e = [abs(x[1]) for x in diffs]
print(f"Reed's start vs that voice onset: within 0.1 s {sum(x<=100 for x in e)}, 0.3 s {sum(x<=300 for x in e)}, 0.5 s {sum(x<=500 for x in e)}, 1 s {sum(x<=1000 for x in e)} of {len(e)}; median {statistics.median(e):.0f} ms, mean signed {statistics.mean(x[1] for x in diffs):+.0f} ms")
