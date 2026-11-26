#!/usr/bin/env python3
"""Experiment 3: runs the open-source engines (B, C) on the TEST 51 pictures on the Mac and scores them.

    tools/experiment-3/.venv/bin/python -I tools/experiment-3/run_mac.py [ENGINE ...]
ENGINE: paddle (B, as Reed would run it), paddle-latin, paddle-1280 (detector at 1280 px), tess-fast, tess-best
(C, its own reading order), tess-fast-xy / tess-best-xy (C's lines in B's reading order). Default: all.
Writes tools/experiment-3/work/mac/<engine>/<picture>.json and prints a table per engine.
"""
import json
import os
import sys
import time

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import engines  # noqa: E402
import score  # noqa: E402

ROOT = os.path.dirname(os.path.dirname(HERE))
BOOK = os.path.join(ROOT, "testdata/ocr-51")

CONFIGS = {
    "paddle": lambda: engines.Paddle(),
    "paddle-latin": lambda: engines.Paddle(rec="latin_PP-OCRv5_mobile_rec_onnx"),
    "paddle-1280": lambda: engines.Paddle(limit=1280),
    "tess-fast": lambda: engines.Tesseract("tessdata_fast"),
    "tess-best": lambda: engines.Tesseract("tessdata_best"),
    "tess-fast-xy": lambda: engines.Tesseract("tessdata_fast"),
    "tess-best-xy": lambda: engines.Tesseract("tessdata_best"),
}


def run(name, key):
    eng = CONFIGS[name]()
    out_dir = os.path.join(HERE, "work/mac", name)
    os.makedirs(out_dir, exist_ok=True)
    results, secs = [], []
    for pic in key["pictures"]:
        t0 = time.perf_counter()
        lines = eng.run(os.path.join(BOOK, "pictures", pic["file"]))
        secs.append(time.perf_counter() - t0)
        if name.endswith("-xy"):
            lines = engines.reading_order(lines)
        json.dump({"lines": lines, "seconds": secs[-1]}, open(os.path.join(out_dir, pic["id"] + ".json"), "w"), indent=1)
        results.append(score.score(pic, lines))
    print(f"\n== {name}: decision score {score.decision_score(results):.1f}  (load {eng.load_s or 0:.2f} s, "
          f"median {sorted(secs)[len(secs) // 2]:.2f} s a picture on the Mac)")
    print(f"{'pic':5} {'kind':32} {'CER%':>6} {'words%':>7} {'found%':>7} {'order%':>7}")
    for r in results:
        if r["cer"] is None:
            print(f"{r['id']:5} {r['kind']:32} {'–':>6}  false text: {r['false_chars']} chars {r['hyp'][:40]!r}")
        else:
            o = "–" if r["order"] is None else f"{r['order'] * 100:.0f}"
            print(f"{r['id']:5} {r['kind']:32} {r['cer'] * 100:6.1f} {r['word_acc'] * 100:7.1f} {r['found'] * 100:7.0f} {o:>7}")
    json.dump(results, open(os.path.join(out_dir, "scores.json"), "w"), indent=1)
    return results


if __name__ == "__main__":
    key = json.load(open(os.path.join(BOOK, "key.json")))
    for n in sys.argv[1:] or list(CONFIGS):
        run(n, key)
