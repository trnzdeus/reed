"""Scores Whisper's transcripts of the ear-check clips.

Each clip starts 2.0 s before a sentence's saved start, so the sentence's first words should be heard at 2.0 s.
error = (when Whisper heard the first word) - 2.0 s. Negative = Reed's time is late (the narrator started earlier).
"""
import csv, json, re, sys, difflib, statistics
from pathlib import Path

clips = Path(sys.argv[1])
NUM = {"0": "zero", "1": "one", "2": "two", "3": "three", "4": "four", "5": "five", "6": "six", "7": "seven",
       "8": "eight", "9": "nine", "10": "ten", "11": "eleven", "12": "twelve", "13": "thirteen", "14": "fourteen",
       "15": "fifteen", "16": "sixteen", "17": "seventeen", "18": "eighteen", "19": "nineteen", "20": "twenty"}

def words(text):
    out = []
    for w in re.findall(r"[A-Za-z0-9']+", text.lower().replace("’", "'")):
        w = w.strip("'")
        if w:
            out.append(NUM.get(w, w))
    return out

def same(a, b):
    return a == b or difflib.SequenceMatcher(None, a, b).ratio() >= (0.6 if min(len(a), len(b)) >= 3 else 0.75)

rows = list(csv.DictReader(open(clips / "sentences.tsv"), delimiter="\t"))
results = []
for row in rows:
    j = clips / (row["clip"] + ".json")
    heard = []
    if not j.exists():
        continue
    for seg in json.load(open(j))["transcription"]:
        for t in seg["tokens"]:
            if t["text"].startswith("[") or t.get("t_dtw", -1) < 0:
                continue
            ws = words(t["text"])
            if not ws:
                continue
            if t["text"].startswith(" ") or not heard:
                heard.append([ws[0], t["t_dtw"] * 10])   # a new word: when it is heard (ms)
            else:
                heard[-1][0] += ws[0]                   # a piece of the same word
    heard = [tuple(h) for h in heard]
    want = words(row["text"])[:4]
    need = min(2, len(want))
    best = None
    for i in range(len(heard)):
        # how many of the sentence's first words follow from here (one heard word may be skipped/merged)
        k, h = 0, i
        while k < len(want) and h < len(heard):
            if same(want[k], heard[h][0]):
                k += 1; h += 1
            elif h + 1 < len(heard) and same(want[k], heard[h + 1][0]) and k > 0:
                h += 1
            else:
                break
        start = i
        if k < need and len(want) >= 3 and i > 0:
            k, h = 1, i
            while k < len(want) and h < len(heard) and same(want[k], heard[h][0]):
                k += 1; h += 1
            k = k if k >= 3 else 0
            start = i - 1
        if k >= need:
            err = heard[start][1] - 2000
            if best is None or abs(err) < abs(best):
                best = err
    results.append((row, best, " ".join(w for w, _ in heard)))

found = [r for r in results if r[1] is not None]
errs = [abs(r[1]) for r in found]
print(f"{len(rows)} sentences checked; first words recognised for {len(found)}")
if errs:
    for lim in (300, 500, 1000, 2000):
        print(f"  within {lim/1000:.1f} s: {sum(e <= lim for e in errs)} ({100*sum(e <= lim for e in errs)/len(errs):.0f}%)")
    print(f"  median error {statistics.median(errs):.0f} ms; mean signed {statistics.mean(r[1] for r in found):+.0f} ms")
by = {}
for row, err, _ in results:
    by.setdefault(row["audio_chapter"], []).append(err)
for ch, es in by.items():
    ok = [abs(e) for e in es if e is not None]
    print(f"  audio chapter {ch}: {len(es)} checked, {len(ok)} recognised, "
          f"{sum(e <= 1000 for e in ok)} within 1 s, median {statistics.median(ok) if ok else float('nan'):.0f} ms")
out = open(clips / "report.tsv", "w")
out.write("clip\tsentence\tstart_ms\terror_ms\tsentence_start\theard\n")
for row, err, heard in results:
    out.write(f"{row['clip']}\t{row['sentence']}\t{row['start_ms']}\t{'' if err is None else err}\t"
              f"{' '.join(words(row['text'])[:4])}\t{heard}\n")
