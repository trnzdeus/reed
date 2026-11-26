#!/usr/bin/env python3
"""Experiment 3: the alignment proof on TEST 51. For each chapter, the text and, at each picture, the engine's OCR lines
(in its reading order) and the caption go to decide.decide ("listen, then match"); the read lines get word times.

    tools/experiment-2/.venv/bin/python -I tools/experiment-3/proof.py --copy clean --engine paddle
Prints the bars of docs/experiment-3-ocr.md ("Alignment proof") and writes work/proof/<engine>-<copy>.json.
"""
import argparse
import csv
import difflib
import json
import os
import sys

import numpy as np
import soundfile as sf

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import optalign  # noqa: E402
import decide  # noqa: E402

ROOT = os.path.dirname(os.path.dirname(HERE))
BOOK = os.path.join(ROOT, "testdata/ocr-51")


def overlap(a, b):
    ix = max(0.0, min(a[2], b[2]) - max(a[0], b[0]))
    iy = max(0.0, min(a[3], b[3]) - max(a[1], b[1]))
    small = min((a[2] - a[0]) * (a[3] - a[1]), (b[2] - b[0]) * (b[3] - b[1]))
    return ix * iy / small if small > 0 else 0.0


def pair_words(found, truth):
    """Matches the aligned words to the true words by spelling (OCR mistakes and all): [(found i, truth i)]."""
    a = [w.lower() for w in found]
    b = [w.lower().replace("’", "'") for w in truth]
    out = []
    for blk in difflib.SequenceMatcher(None, a, b, autojunk=False).get_matching_blocks():
        out += [(blk.a + k, blk.b + k) for k in range(blk.size)]
    # words that differ (an OCR mistake) but sit between matched ones in the same place still count, one for one
    sm = difflib.SequenceMatcher(None, a, b, autojunk=False)
    for tag, i1, i2, j1, j2 in sm.get_opcodes():
        if tag == "replace" and i2 - i1 == j2 - j1:
            out += [(i1 + k, j1 + k) for k in range(i2 - i1)]
    return sorted(out)


def run(copy, engine, model=None, match_bar=decide.MATCH):
    """Returns the per-line decisions, picture word errors, and sentence starts next to pictures in two runs:
    "with" (text + the pictures' candidate lines), "today" (text only, Step 46 as now)."""
    chapters = json.load(open(os.path.join(BOOK, "chapters.json")))
    key = {p["id"]: p for p in json.load(open(os.path.join(BOOK, "key.json")))["pictures"]}
    narration = json.load(open(os.path.join(BOOK, "narration.json")))
    d = os.path.join(BOOK, copy)
    x, _ = sf.read(os.path.join(d, "audio.wav"), dtype="float32")
    words = list(csv.DictReader(open(os.path.join(d, "words.tsv")), delimiter="\t"))
    pieces = list(csv.DictReader(open(os.path.join(d, "pieces.tsv")), delimiter="\t"))
    by_piece = {}
    for w in words:
        by_piece.setdefault(int(w["piece"]), []).append(w)
    m = model or optalign.Model()
    res = {"lines": [], "words": [], "starts": {"with": [], "today": []}, "extra_placed": []}
    for ch in chapters:
        n = ch["chapter"]
        pidx = [i for i, p in enumerate(narration) if p["chapter"] == n]
        a_ms = max(0, int(pieces[pidx[0]]["start_ms"]) - 1000)
        b_ms = int(pieces[pidx[-1]]["end_ms"]) + 1000
        lp = m.logprobs(x[a_ms * 16: b_ms * 16])
        text_pieces = iter(i for i in pidx if narration[i]["kind"] == "text")
        items, piece_of, ocr_of = [], {}, {}
        for it in ch["items"]:
            if it["kind"] == "text":
                piece_of[len(items)] = next(text_pieces)
                items.append(("text", optalign.spoken_words(it["text"])))
            else:
                pid = it["picture"]
                ocr = json.load(open(os.path.join(HERE, "work/mac", engine, pid + ".json")))["lines"]
                ocr_of[pid] = ocr
                items.append(("picture", pid, [l["text"] for l in ocr] + ([it["caption"]] if it["caption"] else [])))
        r = decide.decide(m, lp, items, match_bar=match_bar)
        today = optalign.align(lp, [(("t", i), False, it[1]) for i, it in enumerate(items) if it[0] == "text"], m.pieces, m.blank)
        today = {i: today[k]["words"] for k, i in enumerate(i for i, it in enumerate(items) if it[0] == "text")}

        def ms(frame):
            return a_ms + frame * optalign.FRAME_MS

        # sentence starts next to pictures (the same sentences in every run)
        for ii, it in enumerate(items):
            if it[0] != "text" or not any(0 <= k < len(items) and items[k][0] == "picture" for k in (ii - 1, ii + 1)):
                continue
            true0 = int(by_piece[piece_of[ii]][0]["start_ms"])
            for run_name, frames in (("with", r["text"]), ("today", today)):
                if 0 in frames.get(ii, {}):
                    res["starts"][run_name].append({"chapter": n, "piece": piece_of[ii], "err": ms(frames[ii][0]) - true0})
        # lines
        for it in items:
            if it[0] != "picture":
                continue
            pid = it[1]
            out = r["pictures"][pid]
            ocr = ocr_of[pid]
            for li, o in enumerate(out):
                if li >= len(ocr):  # the caption
                    cap = key[pid]["captions"][0]
                    res["lines"].append({"id": pid + ".caption", "read": cap["read"], "placed": o["read"], "sim": o["sim"]})
                    tp = next((i for i in pidx if narration[i]["kind"] == "caption" and narration[i]["picture"] == pid), None)
                    if o["read"] and tp is not None:
                        tw = by_piece[tp]
                        for fi, tj in pair_words(optalign.spoken_words(o["text"]), [w["text"] for w in tw]):
                            if fi in o["words"]:
                                res["words"].append({"line": pid + ".caption", "err": ms(o["words"][fi]) - int(tw[tj]["start_ms"])})
                    continue
                kl = [k for k in key[pid]["lines"] if overlap(k["box"], ocr[li]["box"]) >= 0.5]
                o["key"] = [k["id"] for k in kl]
                if o["read"] and not kl:
                    res["extra_placed"].append({"picture": pid, "text": o["text"], "sim": o["sim"]})
                if o["read"]:
                    for k in kl:
                        if not k["read"]:
                            continue
                        tp = next(i for i in pidx if narration[i].get("line") == k["id"])
                        tw = by_piece[tp]
                        for fi, tj in pair_words(optalign.spoken_words(o["text"]), [w["text"] for w in tw]):
                            if fi in o["words"]:
                                res["words"].append({"line": k["id"], "err": ms(o["words"][fi]) - int(tw[tj]["start_ms"])})
            for k in key[pid]["lines"]:
                mine = [o for o in out[:len(ocr)] if k["id"] in o.get("key", [])]
                res["lines"].append({"id": k["id"], "read": k["read"], "placed": any(o["read"] for o in mine),
                                     "sim": max((o["sim"] for o in mine if o["sim"] is not None), default=None)})
    return res


def report(res, label):
    L = res["lines"]
    right = sum(l["read"] == l["placed"] for l in L)
    unread_placed = [l["id"] for l in L if l["placed"] and not l["read"]]
    e = np.array([w["err"] for w in res["words"]], float)
    print(f"\n== {label}")
    print(f"lines decided right: {right}/{len(L)} = {right / len(L) * 100:.1f}%   (bar ≥ 90%)")
    print(f"unread lines placed: {len(unread_placed)} {unread_placed}  + OCR lines matching no key line placed: "
          f"{len(res['extra_placed'])} {[x['text'] for x in res['extra_placed']]}   (bar 0)")
    missed = [(l["id"], None if l["sim"] is None else round(l["sim"], 2)) for l in L if l["read"] and not l["placed"]]
    print(f"read lines not placed: {len(missed)} {missed}")
    if len(e):
        print(f"picture word starts: {len(e)} words, median |err| {np.median(abs(e)):.0f} ms (bar ≤ 100), "
              f"within 150 ms {np.mean(abs(e) <= 150) * 100:.1f}% (bar ≥ 80%), signed median {np.median(e):+.0f} ms")
    for run_name, title in (("with", "with the pictures' lines"), ("today", "text only, Step 46 as today")):
        s = np.array([w["err"] for w in res["starts"][run_name]], float)
        if len(s):
            print(f"sentence starts next to pictures, {title}: {len(s)}, median |err| {np.median(abs(s)):.0f} ms, "
                  f"mean |err| {np.mean(abs(s)):.0f} ms, within 100 ms {np.mean(abs(s) <= 100) * 100:.0f}%, worst {np.max(abs(s)):.0f} ms")


if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("--copy", default="clean")
    ap.add_argument("--engine", default="paddle")
    ap.add_argument("--match", type=float, default=decide.MATCH)
    a = ap.parse_args()
    res = run(a.copy, a.engine, None, a.match)
    report(res, f"{a.engine}, {a.copy} copy (match {a.match})")
    os.makedirs(os.path.join(HERE, "work/proof"), exist_ok=True)
    json.dump(res, open(os.path.join(HERE, f"work/proof/{a.engine}-{a.copy}.json"), "w"), indent=1)
