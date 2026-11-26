"""Experiment 3: scores one engine's lines for one picture against the TEST 51 answer key (rules in
docs/experiment-3-ocr.md, written before measuring)."""
import re

from rapidfuzz.distance import Levenshtein

DOUBLE = {"p02a", "p02b", "p02c", "p03"}  # handwriting and the clipping count double in the decision score


def tidy(s):
    s = s.lower().replace("’", "'").replace("‘", "'").replace("“", '"').replace("”", '"')
    s = re.sub(r"[—–‒−]", "-", s)
    return re.sub(r"\s+", " ", s).strip()


def iou(a, b):
    ix = max(0.0, min(a[2], b[2]) - max(a[0], b[0]))
    iy = max(0.0, min(a[3], b[3]) - max(a[1], b[1]))
    inter = ix * iy
    union = (a[2] - a[0]) * (a[3] - a[1]) + (b[2] - b[0]) * (b[3] - b[1]) - inter
    return inter / union if union > 0 else 0.0


def covered(key_box, b):
    """Share of the key line's box that b covers."""
    ix = max(0.0, min(key_box[2], b[2]) - max(key_box[0], b[0]))
    iy = max(0.0, min(key_box[3], b[3]) - max(key_box[1], b[1]))
    area = (key_box[2] - key_box[0]) * (key_box[3] - key_box[1])
    return ix * iy / area if area > 0 else 0.0


def score(pic, lines):
    ref = tidy(" ".join(l["text"] for l in pic["lines"]))
    hyp = tidy(" ".join(l["text"] for l in lines))
    out = {"id": pic["id"], "kind": pic["kind"], "hyp": hyp}
    if not ref:
        out.update(cer=None, false_chars=len(hyp))
        return out
    out["cer"] = min(1.0, Levenshtein.distance(hyp, ref) / len(ref))
    rw, hw = ref.split(), hyp.split()
    out["word_acc"] = max(0.0, 1 - Levenshtein.distance(hw, rw) / len(rw))
    out["found"] = sum(any(iou(k["box"], l["box"]) >= 0.5 for l in lines) for k in pic["lines"]) / len(pic["lines"])
    match = []
    for k in pic["lines"]:
        best = max(range(len(lines)), key=lambda i: covered(k["box"], lines[i]["box"]), default=None)
        match.append(best if best is not None and covered(k["box"], lines[best]["box"]) >= 0.5 else None)
    pairs = [(a, b) for a, b in zip(match, match[1:]) if a is not None and b is not None]
    out["order"] = (sum(a <= b for a, b in pairs) / len(pairs)) if pairs else None
    return out


def decision_score(results):
    """100 − mean CER (%) over the text pictures, handwriting and the clipping counting double."""
    num = den = 0.0
    for r in results:
        if r["cer"] is None:
            continue
        w = 2 if r["id"] in DOUBLE else 1
        num += w * r["cer"] * 100
        den += w
    return 100 - num / den
