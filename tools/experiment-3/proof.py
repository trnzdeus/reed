#!/usr/bin/env python3
"""Experiment 3: the alignment proof on TEST 51. For each chapter, the chapter's text (required) and, at each picture,
the engine's OCR lines in its reading order and the caption (optional) are forced-aligned to the narration; a line the
path uses AND whose pieces the model is sure of (mean log-prob ≥ --conf) counts as read and gets word times.

    tools/experiment-2/.venv/bin/python -I tools/experiment-3/proof.py --copy clean --engine paddle [--conf -1.0]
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


def run(copy, engine, conf_bar, penalty, with_pictures=True, model=None):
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
    res = {"lines": [], "words": [], "starts": [], "extra_placed": []}
    for ch in chapters:
        n = ch["chapter"]
        pidx = [i for i, p in enumerate(narration) if p["chapter"] == n]
        a_ms = int(pieces[pidx[0]]["start_ms"]) - 1000
        b_ms = int(pieces[pidx[-1]]["end_ms"]) + 1000
        clip = x[max(0, a_ms) * 16: b_ms * 16]
        lp = m.logprobs(clip)
        text_pieces = [i for i in pidx if narration[i]["kind"] == "text"]
        segs, meta, ti = [], [], 0
        for it in ch["items"]:
            if it["kind"] == "text":
                segs.append((("text", ti), False, optalign.spoken_words(it["text"])))
                meta.append({"kind": "text", "piece": text_pieces[ti]})
                ti += 1
            elif with_pictures:
                pid = it["picture"]
                ocr = json.load(open(os.path.join(HERE, "work/mac", engine, pid + ".json")))["lines"]
                for li, l in enumerate(ocr):
                    segs.append((("line", pid, li), True, optalign.spoken_words(l["text"])))
                    meta.append({"kind": "line", "picture": pid, "ocr": l})
                if it["caption"]:
                    segs.append((("caption", pid), True, optalign.spoken_words(it["caption"])))
                    meta.append({"kind": "caption", "picture": pid, "text": it["caption"]})
        out = optalign.align(lp, segs, m.pieces, m.blank, line_penalty=penalty)
        t0 = max(0, a_ms)

        def ms(frame):
            return t0 + frame * optalign.FRAME_MS

        # sentence starts: the text pieces just before and after each picture
        for si, mt in enumerate(meta):
            if mt["kind"] != "text":
                continue
            # the text items right before / after a picture in the chapter (the same sentences in both runs)
            it_idx = [k for k, it in enumerate(ch["items"]) if it["kind"] == "text"][sum(1 for q in meta[:si] if q["kind"] == "text")]
            near = any(ch["items"][k]["kind"] == "picture" for k in (it_idx - 1, it_idx + 1) if 0 <= k < len(ch["items"]))
            if near and 0 in out[si]["words"]:
                true0 = int(by_piece[mt["piece"]][0]["start_ms"])
                res["starts"].append({"chapter": n, "piece": mt["piece"], "err": ms(out[si]["words"][0]) - true0})
        # lines: decisions per key line, and word times for the kept ones
        kept_by_pic = {}
        for si, mt in enumerate(meta):
            if mt["kind"] == "text":
                continue
            r = out[si]
            kept = r["used"] and r["conf"] is not None and r["conf"] >= conf_bar
            if mt["kind"] == "caption":
                cap = key[mt["picture"]]["captions"][0]
                res["lines"].append({"id": mt["picture"] + ".caption", "read": cap["read"], "placed": kept,
                                     "conf": r["conf"], "used": r["used"]})
                truth_piece = next((i for i in pidx if narration[i]["kind"] == "caption" and narration[i]["picture"] == mt["picture"]), None)
                found = optalign.spoken_words(mt["text"])
                if kept and truth_piece is not None:
                    tw = by_piece[truth_piece]
                    for fi, tj in pair_words(found, [w["text"] for w in tw]):
                        if fi in r["words"]:
                            res["words"].append({"line": mt["picture"] + ".caption", "err": ms(r["words"][fi]) - int(tw[tj]["start_ms"])})
                continue
            pid = mt["picture"]
            kl = [k for k in key[pid]["lines"] if overlap(k["box"], mt["ocr"]["box"]) >= 0.5]
            kept_by_pic.setdefault(pid, []).append((mt, r, kept, kl))
            if kept and not kl:
                res["extra_placed"].append({"picture": pid, "text": mt["ocr"]["text"], "conf": r["conf"]})
            if kept:
                for k in kl:
                    if not k["read"]:
                        continue
                    truth_piece = next(i for i in pidx if narration[i].get("line") == k["id"])
                    tw = by_piece[truth_piece]
                    found = optalign.spoken_words(mt["ocr"]["text"])
                    for fi, tj in pair_words(found, [w["text"] for w in tw]):
                        if fi in r["words"]:
                            res["words"].append({"line": k["id"], "err": ms(r["words"][fi]) - int(tw[tj]["start_ms"])})
        if with_pictures:
            for it in ch["items"]:
                if it["kind"] != "picture":
                    continue
                pid = it["picture"]
                for k in key[pid]["lines"]:
                    mine = [(r, kept) for mt, r, kept, kl in kept_by_pic.get(pid, []) if k in kl]
                    placed = any(kept for _, kept in mine)
                    res["lines"].append({"id": k["id"], "read": k["read"], "placed": placed,
                                         "conf": max((r["conf"] for r, _ in mine if r["conf"] is not None), default=None),
                                         "used": any(r["used"] for r, _ in mine), "ocr": bool(mine)})
    return res


def report(res, label):
    L = res["lines"]
    right = sum(l["read"] == l["placed"] for l in L)
    unread_placed = [l["id"] for l in L if l["placed"] and not l["read"]]
    e = np.array([w["err"] for w in res["words"]], float)
    s = np.array([w["err"] for w in res["starts"]], float)
    print(f"\n== {label}")
    if L:
        print(f"lines decided right: {right}/{len(L)} = {right / len(L) * 100:.1f}%   (bar ≥ 90%)")
        print(f"unread lines placed: {len(unread_placed)} {unread_placed}  + OCR lines matching no key line placed: "
              f"{len(res['extra_placed'])} {[x['text'] for x in res['extra_placed']]}   (bar 0)")
        missed = [l["id"] for l in L if l["read"] and not l["placed"]]
        print(f"read lines not placed: {len(missed)} {missed}")
    if len(e):
        print(f"picture word starts: {len(e)} words, median |err| {np.median(abs(e)):.0f} ms (bar ≤ 100), "
              f"within 150 ms {np.mean(abs(e) <= 150) * 100:.1f}% (bar ≥ 80%), signed median {np.median(e):+.0f} ms")
    if len(s):
        print(f"sentence starts next to pictures: {len(s)}, median |err| {np.median(abs(s)):.0f} ms, mean |err| "
              f"{np.mean(abs(s)):.0f} ms, within 100 ms {np.mean(abs(s) <= 100) * 100:.0f}%, worst {np.max(abs(s)):.0f} ms")


if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("--copy", default="clean")
    ap.add_argument("--engine", default="paddle")
    ap.add_argument("--conf", type=float, default=-1.0)
    ap.add_argument("--penalty", type=float, default=0.0)
    ap.add_argument("--dump", action="store_true")
    a = ap.parse_args()
    m = optalign.Model()
    with_p = run(a.copy, a.engine, a.conf, a.penalty, True, m)
    without = run(a.copy, a.engine, a.conf, a.penalty, False, m)
    report(with_p, f"{a.engine}, {a.copy} copy, conf ≥ {a.conf}, penalty {a.penalty}: WITH picture lines")
    report(without, "the same chapters WITHOUT picture words (text only)")
    if a.dump:
        for l in with_p["lines"]:
            print(l)
    os.makedirs(os.path.join(HERE, "work/proof"), exist_ok=True)
    json.dump({"with": with_p, "without": without}, open(os.path.join(HERE, f"work/proof/{a.engine}-{a.copy}.json"), "w"), indent=1)
