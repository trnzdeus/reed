#!/usr/bin/env python3
"""Experiment 3: scores the bench app's results from the emulator (work/emulator/results-<engine>.json) with the same
rules as the Mac (score.py): accuracy from round 1, speed = the median of the 3 rounds per picture, the model load,
and the bench process's peak memory (PSS).

    tools/experiment-3/.venv/bin/python -I tools/experiment-3/score_emulator.py mlkit paddle
"""
import json
import os
import statistics
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import score  # noqa: E402

ROOT = os.path.dirname(os.path.dirname(HERE))
key = json.load(open(os.path.join(ROOT, "testdata/ocr-51/key.json")))
for eng in sys.argv[1:] or ["mlkit", "paddle"]:
    r = json.load(open(os.path.join(HERE, f"work/emulator/results-{eng}.json")))
    by = {}
    for p in r["pictures"]:
        by.setdefault(p["file"], []).append(p)
    results, times = [], []
    for pic in key["pictures"]:
        runs = sorted(by[pic["file"]], key=lambda p: p["round"])
        lines = [{"text": l["text"], "box": l["box"], "conf": l["conf"], "words": l["words"]} for l in runs[0]["lines"]]
        res = score.score(pic, lines)
        res["ms"] = statistics.median(p["ms"] for p in runs)
        times.append(res["ms"])
        results.append(res)
        # the same lines kept for the alignment proof (work/mac/<engine>-emulator/<pid>.json, the shape run_mac writes)
        d = os.path.join(HERE, "work/mac", f"{eng}-emulator")
        os.makedirs(d, exist_ok=True)
        json.dump({"lines": lines, "seconds": res["ms"] / 1000}, open(os.path.join(d, pic["id"] + ".json"), "w"), indent=1)
    print(f"\n== {eng} on the emulator: decision score {score.decision_score(results):.1f}; load {r['load_ms']:.0f} ms; "
          f"per picture median {statistics.median(times):.0f} ms, slowest {max(times):.0f} ms; peak PSS {r['peak_pss_kb'] / 1024:.0f} MB "
          f"(before loading {r['pss_before_load_kb'] / 1024:.0f} MB)")
    print(f"{'pic':5} {'kind':32} {'CER%':>6} {'words%':>7} {'found%':>7} {'order%':>7} {'ms':>6}")
    for x in results:
        if x["cer"] is None:
            print(f"{x['id']:5} {x['kind']:32} {'–':>6}  false text: {x['false_chars']} chars {x['hyp'][:30]!r} {x['ms']:6.0f}")
        else:
            o = "–" if x["order"] is None else f"{x['order'] * 100:.0f}"
            print(f"{x['id']:5} {x['kind']:32} {x['cer'] * 100:6.1f} {x['word_acc'] * 100:7.1f} {x['found'] * 100:7.0f} {o:>7} {x['ms']:6.0f}")
    json.dump(results, open(os.path.join(HERE, f"work/emulator/scores-{eng}.json"), "w"), indent=1)
