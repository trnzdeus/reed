"""Experiment 3: CTC forced alignment with OPTIONAL lines (a picture's OCR lines and its caption).

The same model, features and path search as Step 46 (Experiment 2's ctc.py, which CtcAligner was moved from), plus
one thing: a run of optional segments may be skipped, any of them, by jumping from the blank before a segment to the
blank before any later one in the same run (or after the run). The chapter's own text is never skipped. A line is
"used" when the best path passes through its pieces; the caller then checks how sure the model was of it.
"""
import os
import sys

import numpy as np

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
sys.path.insert(0, os.path.join(ROOT, "tools/experiment-2"))
import ctc  # noqa: E402

MODEL = os.path.join(ROOT, "tools/experiment-2/models/sherpa-onnx-nemo-ctc-en-conformer-small")
FRAME_MS = 40.0
NEG = -1e30


def spoken_words(text):
    """Words as the model can spell them: lower case, letters and apostrophes only (digits and symbols can't be heard
    as written: a word of only those is dropped)."""
    out = []
    for w in text.lower().replace("’", "'").split():
        w = "".join(c for c in w if c.isalpha() or c == "'").strip("'")
        if w:
            out.append(w)
    return out


class Model:
    def __init__(self, threads=4):
        self.sess, self.pieces, self.blank, self.load_s = ctc.load(MODEL, threads)

    def logprobs(self, x, part_s=30, context_s=2):
        """Scores for x. A long stretch goes through the model in 30 s parts, each with 2 s of extra sound on both sides
        for context; only the part's own frames are kept (40 ms each), so the frames line up with x from its start."""
        part, ctxs, fpp = part_s * 16000, context_s * 16000, int(FRAME_MS * 16)
        if len(x) <= part + 2 * ctxs:
            return ctc.logprobs(self.sess, x)
        out = []
        for a in range(0, len(x), part):
            lo = max(0, a - ctxs)
            lp = ctc.logprobs(self.sess, x[lo: min(len(x), a + part + ctxs)])
            first = (a - lo) // fpp
            n = (min(part, len(x) - a) + fpp - 1) // fpp
            out.append(lp[first: first + n])
        return np.concatenate(out)


def build(segments, pieces):
    """segments: [(seg_id, optional, [words])]. Returns token arrays and, per token, its segment and word."""
    tokens, seg_of, word_of, first = [], [], [], []
    for si, (_, _, words) in enumerate(segments):
        for wi, w in enumerate(words):
            tk = ctc.tokenize(w, pieces)
            if not tk:
                continue
            for j, t in enumerate(tk):
                tokens.append(t)
                seg_of.append(si)
                word_of.append(wi)
                first.append(j == 0)
    return np.array(tokens, int), np.array(seg_of, int), np.array(word_of, int), np.array(first, bool)


def align(lp, segments, pieces, blank, line_penalty=0.0, filler=None):
    """Best path through lp (T × V) for the segments in order; optional ones may be skipped.
    line_penalty: added (negative = against) whenever the path enters an optional segment.
    filler: cost per 40 ms frame of covering speech with no text (None: no filler, as in Step 46).
    Returns {seg index: {"used": bool, "words": {word index: frame}, "conf": mean log-prob of its pieces or None}}."""
    if filler is not None:
        # the filler: a blank state may also cover speech ("something was said here") at a fixed cost per frame, so an
        # optional line is used only when it explains the sound better than "something" does
        nb = np.delete(lp, blank, axis=1).max(axis=1) - filler
        lp = lp.copy()
        lp[:, blank] = np.maximum(lp[:, blank], nb)
    tokens, seg_of, word_of, first = build(segments, pieces)
    L = len(tokens)
    S = 2 * L + 1
    T = lp.shape[0]
    lab = np.full(S, blank)
    lab[1::2] = tokens
    can_skip = np.zeros(S, bool)
    for s in range(3, S, 2):
        can_skip[s] = lab[s] != lab[s - 2]
    opt = np.array([segments[seg_of[k]][1] for k in range(L)], bool)
    # the token range of each segment that has tokens
    seg_tok = {}
    for k in range(L):
        a, b = seg_tok.get(seg_of[k], (k, k))
        seg_tok[seg_of[k]] = (min(a, k), max(b, k))
    order = sorted(seg_tok)
    # runs of consecutive optional segments: from the blank before a segment, jump to the blank before any later one
    # in the run or to the blank after the run (state 2*first_token is the blank before that token)
    jumps = {}  # target state -> source states
    i = 0
    while i < len(order):
        if not segments[order[i]][1]:
            i += 1
            continue
        j = i
        while j + 1 < len(order) and segments[order[j + 1]][1]:
            j += 1
        starts = [2 * seg_tok[order[k]][0] for k in range(i, j + 1)]
        after = 2 * seg_tok[order[j]][1] + 2
        targets = starts[1:] + [after]
        for ti, tgt in enumerate(targets):
            srcs = starts[:ti + 1]
            # also straight from the last token before the run (no pause between) into the target blank
            if starts[0] - 1 >= 0:
                srcs = srcs + [starts[0] - 1]
            jumps.setdefault(tgt, []).extend(srcs)
        i = j + 1
    enter = np.zeros(S)  # penalty on entering an optional segment's first token from outside it
    for si in order:
        if segments[si][1]:
            enter[2 * seg_tok[si][0] + 1] = line_penalty
    start_ok = np.zeros(S, bool)
    start_ok[0] = start_ok[1] = True
    for tgt, srcs in jumps.items():  # the chapter may begin with optional lines: skippable from the very start
        if 0 in srcs:
            start_ok[tgt] = True
    delta = np.where(start_ok, lp[0, lab], NEG)
    back = np.zeros((T, S), np.int8)
    jsrc = {tgt: np.zeros(T, np.int32) for tgt in jumps}
    tg = np.array(sorted(jumps), int)
    for t in range(1, T):
        stay = delta
        one = np.concatenate(([NEG], delta[:-1])) + enter
        two = np.where(can_skip, np.concatenate(([NEG, NEG], delta[:-2])) + enter, NEG)
        stack = np.stack([stay, one, two])
        arg = np.argmax(stack, axis=0)
        best = stack[arg, np.arange(S)]
        for tgt in tg:
            srcs = jumps[tgt]
            vals = delta[srcs]
            m = int(np.argmax(vals))
            if vals[m] > best[tgt]:
                best[tgt] = vals[m]
                arg[tgt] = 3
                jsrc[tgt][t] = srcs[m]
        delta = best + lp[t, lab]
        back[t] = arg
    end_ok = np.zeros(S, bool)
    end_ok[S - 1] = end_ok[S - 2] = True
    s = int(np.argmax(np.where(end_ok, delta, NEG)))
    out = {si: {"used": False, "words": {}, "lp": [], "last": None} for si in range(len(segments))}
    for t in range(T - 1, -1, -1):
        if s % 2 == 1:
            k = (s - 1) // 2
            r = out[seg_of[k]]
            r["used"] = True
            r["lp"].append(float(lp[t, lab[s]]))
            if r["last"] is None:
                r["last"] = t  # walking back: the first token frame met is the segment's last
            if first[k]:
                r["words"][int(word_of[k])] = t
        a = int(back[t, s])
        if a == 3:
            s = int(jsrc[s][t])
        elif a in (1, 2):
            s -= a
    for r in out.values():
        r["conf"] = float(np.mean(r.pop("lp"))) if r["used"] else None
    return out
