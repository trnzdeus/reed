#!/usr/bin/env python3
"""Experiment 3 (Terry's change 3): the read / not-read decision on the REAL chapters whose pictures hold text.

    tools/experiment-2/.venv/bin/python -I tools/experiment-3/real_decide.py [--engine B|C]
For each picture with OCR text (work/real/found.json) in a narrated chapter: an audio window from the last measured
sentence before the picture to the second measured sentence after it (the books' truth-files.tsv), cut from the
LibriVox MP3 with ffmpeg; the window's sentences (from the books' sentences.tsv, all OPTIONAL: captions and credits
in Gutenberg's text may or may not be read) and the picture's OCR lines (optional, at the picture's place) are
forced-aligned (optalign). Lines with fewer than 3 letters are dropped first (a stray mark can't be heard).
Judge: Whisper's transcript of the same file (testdata/<book>/whisper/NN.json). A placed OCR line is RIGHT only if
Whisper heard its words there (fuzzy match ≥ 0.8 within ±2 s); otherwise it's an unread line placed (bar: 0).
"""
import argparse
import csv
import difflib
import json
import os
import subprocess
import sys

import numpy as np

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import optalign  # noqa: E402
import decide  # noqa: E402

ROOT = os.path.dirname(os.path.dirname(HERE))
T = os.path.join(ROOT, "testdata")
BOOKS = {
    "jekyll": ("jekyll", "jekyll_{:02d}_stevenson_64kb.mp3"),
    "carol": ("christmas-carol", "christmascarol_{:02d}_dickens_64kb.mp3"),
    "cotw": ("call-of-the-wild", "callofthewild_{}_london_64kb.mp3"),
    "pp": ("pride-and-prejudice", "pride_and_prejudice_{:02d}_austen_64kb.mp3"),
}
MIN_LETTERS = 3


def cut(mp3, a_ms, b_ms):
    out = subprocess.run(["ffmpeg", "-v", "error", "-i", mp3, "-ss", f"{a_ms / 1000:.3f}", "-t", f"{(b_ms - a_ms) / 1000:.3f}",
                          "-ac", "1", "-ar", "16000", "-f", "f32le", "-"], capture_output=True, timeout=300).stdout
    return np.frombuffer(out, np.float32)


def whisper_words(path):
    words = []
    for seg in json.load(open(path))["transcription"]:
        for tk in seg["tokens"]:
            t = tk["text"]
            if t.startswith("[_"):
                continue
            if t.startswith(" ") or not words:
                words.append([t.strip(), tk["offsets"]["from"]])
            else:
                words[-1][0] += t
    return [(optalign.spoken_words(w)[0], ms) for w, ms in words if optalign.spoken_words(w)]


def heard(line_words, wwords, a_ms, b_ms):
    """Did Whisper hear these words between a_ms and b_ms? (best fuzzy match of the line against any stretch there)"""
    cand = [w for w, ms in wwords if a_ms <= ms <= b_ms]
    target = " ".join(line_words)
    best = 0.0
    n = len(line_words)
    for i in range(len(cand)):
        for k in (n - 1, n, n + 1):
            if k > 0 and i + k <= len(cand):
                best = max(best, difflib.SequenceMatcher(None, target, " ".join(cand[i:i + k])).ratio())
    return best


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--engine", default="B")
    a = ap.parse_args()
    found = json.load(open(os.path.join(HERE, "work/real/found.json")))
    m = optalign.Model()
    rows, skipped = [], []
    for book, (folder, pattern) in BOOKS.items():
        places = {r["picture"]: r for r in csv.DictReader(open(os.path.join(HERE, f"work/real/places-{book}.tsv")), delimiter="\t")}
        if not os.path.isfile(os.path.join(T, folder, "sentences.tsv")):
            for p in found:
                if p["book"] == book and p[a.engine]:
                    skipped.append((book, p["picture"], "no measured sentence times for this book", [l["text"] for l in p[a.engine]]))
            continue
        sents = list(csv.DictReader(open(os.path.join(T, folder, "sentences.tsv")), delimiter="\t"))
        order = {s["sentence"]: i for i, s in enumerate(sents)}
        truth = {}
        for r in csv.DictReader(open(os.path.join(T, folder, "truth-files.tsv")), delimiter="\t"):
            truth[r["sentence"]] = (int(r["file"]), int(r["true_ms"]))
        for p in found:
            if p["book"] != book:
                continue
            lines = [l for l in p[a.engine] if sum(c.isalpha() for c in l["text"]) >= MIN_LETTERS]
            if not lines:
                continue
            pl = places.get(p["picture"])
            if not pl or not pl["before"] and not pl["after"]:
                skipped.append((book, p["picture"], "not in a narrated chapter (cover / title pages)", [l["text"] for l in lines]))
                continue
            bi = order.get(pl["before"]) if pl["before"] else None
            ai = order.get(pl["after"]) if pl["after"] else (bi + 1 if bi is not None and bi + 1 < len(sents) else None)
            if ai is None:
                skipped.append((book, p["picture"], "at the very end of the book", [l["text"] for l in lines]))
                continue
            known_after = [i for i in range(ai, min(len(sents), ai + 30)) if sents[i]["sentence"] in truth]
            if len(known_after) < 2:
                skipped.append((book, p["picture"], "no measured sentence times around it (front matter not narrated)",
                                [l["text"] for l in lines]))
                continue
            fa = truth[sents[known_after[0]]["sentence"]][0]
            s1 = known_after[1]
            f0, t1 = truth[sents[s1]["sentence"]]
            known_before = [i for i in range(bi, max(-1, bi - 30), -1)
                            if sents[i]["sentence"] in truth and truth[sents[i]["sentence"]][0] == fa] if bi is not None else []
            if known_before:
                s0 = known_before[0]
                a_ms = max(0, truth[sents[s0]["sentence"]][1] - 500)
            else:
                # the picture opens a chapter (its own audio file): from the file's start (the LibriVox notice too)
                s0, a_ms = ai, 0
            b_ms = t1 + 300
            first_text = s0 if known_before else ai
            bi_place = bi if known_before else None  # lines go right after this sentence, or before everything
            x = cut(os.path.join(T, folder, pattern.format(f0)), a_ms, b_ms)
            lp = m.logprobs(x)
            items = []
            if bi_place is None:
                items.append(("picture", p["picture"], [l["text"] for l in lines]))
            for i in range(first_text, s1):
                items.append(("text", optalign.spoken_words(sents[i]["text"])))
                if i == bi_place:
                    items.append(("picture", p["picture"], [l["text"] for l in lines]))
            out = decide.decide(m, lp, items, text_optional=True)
            ww = whisper_words(os.path.join(T, folder, "whisper", f"{f0:02d}.json"))
            for o in out["pictures"][p["picture"]]:
                words = optalign.spoken_words(o["text"])
                around = heard(words, ww, a_ms, b_ms)  # anywhere in the window
                at = a_ms + min(o["words"].values()) * optalign.FRAME_MS if o["read"] else None
                there = heard(words, ww, at - 2000, at + 2000 + 400 * len(words)) if o["read"] else None
                rows.append({"book": book, "picture": p["picture"], "ocr": o["text"], "placed": o["read"], "used": o["used"],
                             "sim": o["sim"], "heard": o["heard"], "at_ms": at, "file": f0, "whisper_there": there,
                             "whisper_in_window": around})
    json.dump({"rows": rows, "skipped": skipped}, open(os.path.join(HERE, f"work/real/decide-{a.engine}.json"), "w"), indent=1)
    placed = [r for r in rows if r["placed"]]
    wrong = [r for r in placed if r["whisper_there"] < 0.8]
    print(f"engine {a.engine}: {len(rows)} OCR lines in narrated windows, {len(placed)} placed, "
          f"{len(placed) - len(wrong)} heard there by Whisper, UNREAD PLACED: {len(wrong)}")
    for r in wrong:
        print("  unread placed:", r["book"], os.path.basename(r["picture"]), repr(r["ocr"]), f"whisper {r['whisper_there']:.2f}, heard {r['heard']!r} (sim {r['sim']:.2f})")
    for r in placed:
        if r["whisper_there"] >= 0.8:
            print("  read + placed:", r["book"], os.path.basename(r["picture"]), repr(r["ocr"]), f"at {r['at_ms'] / 1000:.1f} s of file {r['file']}, heard {r['heard']!r} (sim {r['sim']:.2f})")
    rej = [r for r in rows if r["used"] and not r["placed"]]
    print(f"used by the path but rejected by the ears: {len(rej)}")
    for r in rej:
        print("  ", r["book"], os.path.basename(r["picture"]), repr(r["ocr"]), f"heard {r['heard']!r} sim {r['sim'] or 0:.2f}")
    maybe = [r for r in rows if not r["placed"] and r["whisper_in_window"] >= 0.8]
    print(f"not placed but Whisper heard similar words in the window (often the same words in the book's own text): {len(maybe)}")
    for r in maybe[:20]:
        print("  ", r["book"], os.path.basename(r["picture"]), repr(r["ocr"]), f"{r['whisper_in_window']:.2f}")
    print(f"skipped pictures: {len(skipped)}")
    for s in skipped:
        print("  ", s[0], os.path.basename(s[1]), "-", s[2], s[3][:4])


if __name__ == "__main__":
    main()
