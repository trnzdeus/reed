#!/usr/bin/env python3
"""Experiment 3: checks the narrator's true word times against an independent clock: Experiment 2's CTC forced
alignment (the Conformer-CTC model Reed uses) on each spoken piece, with that piece's words.

    tools/experiment-2/.venv/bin/python -I tools/experiment-3/crosscheck_times.py testdata/ocr-51/clean
Prints the median and 90th-percentile gap (CTC − true), signed and absolute, over all words.
"""
import csv
import os
import sys

import numpy as np
import soundfile as sf

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
sys.path.insert(0, os.path.join(ROOT, "tools/experiment-2"))
import ctc  # noqa: E402

MODEL = os.path.join(ROOT, "tools/experiment-2/models/sherpa-onnx-nemo-ctc-en-conformer-small")
d = sys.argv[1]
x, sr = sf.read(os.path.join(d, "audio.wav"), dtype="float32")
words = list(csv.DictReader(open(os.path.join(d, "words.tsv")), delimiter="\t"))
pieces = list(csv.DictReader(open(os.path.join(d, "pieces.tsv")), delimiter="\t"))
gaps = []
for p in pieces:
    a, b = int(p["start_ms"]) - 300, int(p["end_ms"]) + 300
    ws = [w for w in words if w["piece"] == p["piece"]]
    clip = x[max(0, a) * 16: b * 16]
    got, _ = ctc.align(MODEL, clip, [(p["piece"], int(w["word"]), w["text"].lower()) for w in ws], 4)
    for w in ws:
        k = f"{p['piece']}|{int(w['word'])}"
        if k in got:
            gaps.append(max(0, a) + got[k] - int(w["start_ms"]))
g = np.array(gaps)
print(f"{d}: {len(g)} of {len(words)} words timed by CTC; CTC − true: median {np.median(g):+.0f} ms, "
      f"median |gap| {np.median(abs(g)):.0f} ms, 90% within {np.percentile(abs(g), 90):.0f} ms, "
      f"within 50 ms {np.mean(abs(g) <= 50) * 100:.1f}%")
