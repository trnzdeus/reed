"""Experiment 3: deciding which of a picture's lines the narrator reads, and timing them. Both must agree:
  1. PATH: the text (required) and each picture's candidate lines (OCR lines in reading order, then the caption;
     optional) are forced-aligned together (optalign: Step 46's path, a run of optional lines may be skipped);
  2. EARS: for each line the path used, the words the model HEARS on exactly the frames the line was placed on
     (greedy decoding, as CtcGreedy) must match the line's words: similarity ≥ MATCH (difflib ratio of the letters);
     lines with fewer than MIN_LETTERS letters are never read (a stray mark can't be heard).
A line that passes both is read; its words get the path's times. The alignment itself is kept as it is (a line the
ears reject still covered that sound; it just gets no times), so the text's times are the path's.
Third version, 3.1 (26 Nov 2026: whole words heard; earlier ones and why they were dropped: docs/experiment-3-ocr.md). Settings fixed before
the real chapters and the messy copy were run: MATCH 0.75, MIN_LETTERS 3.
"""
import difflib

import optalign

MATCH = 0.75
MIN_LETTERS = 3


def heard_words(lp, m, f0, f1, tail=25):
    """Greedy CTC decoding: the WHOLE words the model hears starting in frames f0..f1 (a word that starts inside is
    decoded to its end, up to `tail` frames = 1 s further, so half a word, "chap" of "chapter", never counts)."""
    inv = {v: k for k, v in m.pieces.items()}
    ids = lp[f0:min(lp.shape[0], f1 + 1 + tail)].argmax(1)
    words, last = [], m.blank
    for t, i in enumerate(ids):
        if i != last and i != m.blank:
            p = inv.get(int(i), "")
            if p.startswith("▁") or not words:
                if t > f1 - f0:
                    break  # a new word starting after the span: not this line's
                words.append(p.lstrip("▁"))
            else:
                words[-1] += p
        last = i
    return [w.lower() for w in words if w]


def similarity(a_words, b_words):
    a = "".join(c for w in a_words for c in w if c.isalpha())
    b = "".join(c for w in b_words for c in w if c.isalpha())
    return difflib.SequenceMatcher(None, a, b, autojunk=False).ratio() if a and b else 0.0


def decide(m, lp, items, match_bar=MATCH, text_optional=False):
    """items: [("text", words) | ("picture", pid, [candidate texts])] in order.
    Returns {"pictures": {pid: [{"text", "used", "read", "sim", "heard", "words": {word index: frame}}]},
             "text": {item index: {word index: frame}}}."""
    segs, where = [], []
    for ii, it in enumerate(items):
        if it[0] == "text":
            segs.append((("t", ii), text_optional, it[1]))
            where.append((ii, None))
        else:
            for ci, text in enumerate(it[2]):
                segs.append((("l", ii, ci), True, optalign.spoken_words(text)))
                where.append((ii, ci))
    out = optalign.align(lp, segs, m.pieces, m.blank)
    res = {"pictures": {}, "text": {}}
    for si, (ii, ci) in enumerate(where):
        r = out[si]
        if ci is None:
            res["text"][ii] = r["words"]
            continue
        text = items[ii][2][ci]
        words = optalign.spoken_words(text)
        o = {"text": text, "used": r["used"], "read": False, "sim": None, "heard": None, "words": {}}
        if r["used"] and r["words"]:
            heard = heard_words(lp, m, min(r["words"].values()), r["last"])
            o["heard"] = " ".join(heard)
            o["sim"] = similarity(words, heard)
            if sum(len(w) for w in words) >= MIN_LETTERS and o["sim"] >= match_bar:
                o["read"] = True
                o["words"] = r["words"]
        res["pictures"].setdefault(items[ii][1], []).append(o)
    for it in items:
        if it[0] == "picture":
            res["pictures"].setdefault(it[1], [])
    return res
