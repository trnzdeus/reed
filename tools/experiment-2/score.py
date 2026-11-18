"""Experiment 2 (Step 44): score every engine's output against the keys, exactly as docs/experiment-2-speech.md says.

    tools/experiment-2/.venv/bin/python -I tools/experiment-2/score.py [engine ...]

Reads work/clips.json and work/out/<engine>/<clip>.json, written by run_engines.py:
  {"words": [{"w": "text", "start": ms-in-clip or null}], "secs": seconds of work, "mode": "recognise"}
and work/out/<engine>/align/<clip>.json:
  {"times": {"<sentence>|<char>": ms-in-clip}, "secs": ...}
Prints one table and writes work/scores.json (numbers only, no book text).
"""
import difflib
import json
import os
import statistics
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))  # -I leaves the script's own folder out
from books import all_books, chapter_words, text_words  # noqa: E402

HERE = os.path.dirname(os.path.abspath(__file__))
WORK = os.path.join(HERE, "work")
BOOKS = {b.key: b for b in all_books()}
CLIPS = json.load(open(os.path.join(WORK, "clips.json")))

MIN_SCORE, RATIO, MIN_RUN, AWAY = 8, 1.5, 3, 50
CORRECT_MS = 1000


# ---- matching --------------------------------------------------------------------------------------------------
def similar(a, b):
    return len(a) >= 4 and len(b) >= 4 and difflib.SequenceMatcher(None, a, b).ratio() >= 0.75


def local_align(hyp, text):
    """Smith-Waterman: returns (score, [(hyp_i, text_j, exact)], best score ending at each text position)."""
    n, m = len(hyp), len(text)
    prev = [0] * (m + 1)
    back = []
    col_best = [0] * (m + 1)
    best = (0, 0, 0)
    for i in range(1, n + 1):
        cur = [0] * (m + 1)
        ptr = bytearray(m + 1)  # 0 stop, 1 diag, 2 up (skip hyp word), 3 left (skip text word)
        h = hyp[i - 1]
        for j in range(1, m + 1):
            t = text[j - 1]
            s = 2 if h == t else (1 if similar(h, t) else -1)
            d, u, l = prev[j - 1] + s, prev[j] - 1, cur[j - 1] - 1
            v, p = 0, 0
            if d > v:
                v, p = d, 1
            if u > v:
                v, p = u, 2
            if l > v:
                v, p = l, 3
            cur[j], ptr[j] = v, p
            if v > col_best[j]:
                col_best[j] = v
            if v > best[0]:
                best = (v, i, j)
        back.append(ptr)
        prev = cur
    score, i, j = best
    pairs = []
    while i > 0 and j > 0:
        p = back[i - 1][j]
        if p == 0:
            break
        if p == 1:
            pairs.append((i - 1, j - 1, hyp[i - 1] == text[j - 1]))
            i, j = i - 1, j - 1
        elif p == 2:
            i -= 1
        else:
            j -= 1
    pairs.reverse()
    return score, pairs, col_best


def landmark(book, chapter, words):
    """words: [{"w", "start"}] (normalised already). Returns a dict or None (with why)."""
    cw = chapter_words(book, chapter)
    text = [w for _, _, w, _ in cw]
    hyp = [w["w"] for w in words]
    if not hyp:
        return None, "no words"
    score, pairs, col = local_align(hyp, text)
    if score < MIN_SCORE or not pairs:
        return None, f"score {score}"
    lo, hi = pairs[0][1], pairs[-1][1]
    second = max([col[j + 1] for j in range(len(text)) if j < lo - AWAY or j > hi + AWAY] or [0])
    if second and score < RATIO * second:
        return None, f"not unique ({score} vs {second})"
    runs, run = [], []
    for p in pairs:
        if p[2] and (not run or (p[0] == run[-1][0] + 1 and p[1] == run[-1][1] + 1)):
            run.append(p)
        else:
            if run:
                runs.append(run)
            run = [p] if p[2] else []
    if run:
        runs.append(run)
    runs = [r for r in runs if len(r) >= MIN_RUN]
    if not runs:
        return None, "no exact run of 3"
    longest = max(runs, key=len)
    hi_, tj, _ = longest[len(longest) // 2]
    sid, char, _, _ = cw[tj]
    exact = sum(1 for p in pairs if p[2])
    return dict(sentence=sid, char=char, index=tj, clip_ms=words[hi_]["start"], score=score, second=second,
                exact=exact, hyp_words=len(hyp)), "ok"


# ---- truth -----------------------------------------------------------------------------------------------------
def truth_at(book, chapter, index):
    cw = chapter_words(book, chapter)
    sid, char, _, first = cw[index]
    t = book.words.get((chapter, sid, char))
    if t is None and first:
        t = book.truth.get((chapter, sid))
    if t is not None:
        return t
    known = []
    for k, (s, c, _, f) in enumerate(cw):
        v = book.words.get((chapter, s, c))
        if v is None and f:
            v = book.truth.get((chapter, s))
        if v is not None:
            known.append((k, v))
    before = [x for x in known if x[0] < index]
    after = [x for x in known if x[0] > index]
    if not before or not after:
        return None
    (k0, t0), (k1, t1) = before[-1], after[0]
    if t1 - t0 > 20000 or t1 < t0:
        return None
    return t0 + (t1 - t0) * (index - k0) / (k1 - k0)


# ---- filters ---------------------------------------------------------------------------------------------------
def plausible(w, d_ms):
    if d_ms < 0:
        return False
    d_min = d_ms / 60000
    return w / 320 <= d_min <= w / 75 + 1.0  # + 60 s for a notice / credits


def filter_landmarks(book, chapter, lms):
    """lms: [dict(index, book_ms, score, ...)] -> the survivors."""
    start, end = book.chapters[chapter]
    n = len(chapter_words(book, chapter))
    keep = [x for x in lms if plausible(x["index"], x["book_ms"] - start) and plausible(n - x["index"], end - x["book_ms"])]
    keep.sort(key=lambda x: -x["score"])
    out = []
    for x in keep:
        ok = all(plausible(abs(x["index"] - y["index"]), (x["book_ms"] - y["book_ms"]) * (1 if x["index"] >= y["index"] else -1))
                 for y in out)
        if ok:
            out.append(x)
    return out


def decoy_chapter(book, chapter):
    counts = {}
    for c, _ in book.truth:
        counts[c] = counts.get(c, 0) + 1
    chs = sorted(c for c, k in counts.items() if k >= 10)
    i = chs.index(chapter)
    return chs[i + 1] if i + 1 < len(chs) else chs[i - 1]


# ---- scoring ---------------------------------------------------------------------------------------------------
def load(engine, sub, cid):
    p = os.path.join(WORK, "out", engine, sub, cid + ".json") if sub else os.path.join(WORK, "out", engine, cid + ".json")
    return json.load(open(p)) if os.path.exists(p) else None


def median_signed(xs):
    return statistics.median(xs) if xs else 0.0


def calibrate(engine):
    """The engine's constant delay (ms) for landmark times and alignment times, from the calibration clips only."""
    lm, al = [], []
    for c in CLIPS:
        if c["kind"] != "calibration":
            continue
        book = BOOKS[c["book"]]
        out = load(engine, "", c["id"])
        if out and all(w["start"] is not None for w in out["words"]):
            r, _ = landmark(book, c["chapter"], out["words"])
            if r:
                t = truth_at(book, c["chapter"], r["index"])
                if t is not None:
                    lm.append(c["start_ms"] + r["clip_ms"] - t)
        a = load(engine, "align", c["id"])
        if a:
            for key, ms in a["times"].items():
                sid, char = key.split("|")
                t = book.words.get((c["chapter"], sid, int(char)))
                if t is not None and c["start_ms"] + 300 <= t <= c["end_ms"] - 300:
                    al.append(c["start_ms"] + ms - t)
    return median_signed(lm), median_signed(al), len(lm), len(al)


def score(engine):
    lm_delay, al_delay, n_lm_cal, n_al_cal = calibrate(engine)
    tests = [c for c in CLIPS if c["kind"] == "test"]
    real, decoys, rows = {}, {}, []
    exact_share = []
    secs, audio = 0.0, 0.0
    for c in tests:
        book = BOOKS[c["book"]]
        out = load(engine, "", c["id"])
        if not out:
            continue
        secs += out["secs"]
        audio += 15.0
        for which, ch, store in (("real", c["chapter"], real), ("decoy", decoy_chapter(book, c["chapter"]), decoys)):
            r, why = landmark(book, ch, out["words"])
            row = dict(clip=c["id"], which=which, chapter=ch, result="none", why=why)
            if r:
                if r["clip_ms"] is None:
                    row.update(result="none", why="no word time")
                else:
                    r["book_ms"] = c["start_ms"] + r["clip_ms"] - lm_delay
                    if which == "real":
                        exact_share.append(r["exact"] / max(1, r["hyp_words"]))
                        t = truth_at(book, ch, r["index"])
                        r["error_ms"] = None if t is None else r["book_ms"] - t
                        row["result"] = "can't score" if t is None else (
                            "correct" if abs(r["error_ms"]) <= CORRECT_MS else "wrong")
                        row["error_ms"] = r["error_ms"]
                    else:
                        row["result"] = "wrong"  # any accepted decoy is in the wrong chapter
                    row["landmark"] = {k: r[k] for k in ("sentence", "char", "score", "second", "exact", "hyp_words")}
                    r["row"] = row
                    store.setdefault((c["book"], ch), []).append(r)
            rows.append(row)
    # filters: per chapter, real landmarks first; decoys are checked against the chapter's limits + its real survivors
    survivors = set()
    for key, lms in real.items():
        for x in filter_landmarks(BOOKS[key[0]], key[1], lms):
            survivors.add(id(x["row"]))
    for key, lms in decoys.items():
        book = BOOKS[key[0]]
        reals = [x for x in real.get(key, []) if id(x["row"]) in survivors]
        for d in lms:
            if any(x is d for x in filter_landmarks(book, key[1], reals + [d])):
                survivors.add(id(d["row"]))
    for row in rows:
        row["kept"] = id(row) in survivors
    reals = [r for r in rows if r["which"] == "real"]
    decs = [r for r in rows if r["which"] == "decoy"]
    n = len(reals)
    correct = sum(1 for r in reals if r["result"] == "correct")
    correct_kept = sum(1 for r in reals if r["result"] == "correct" and r["kept"])
    wrong_before = sum(1 for r in rows if r["result"] == "wrong")
    wrong_after = sum(1 for r in rows if r["result"] == "wrong" and r["kept"])

    # word timings
    errs, sent_errs, timed, measured = [], [], 0, 0
    align_secs, align_audio = 0.0, 0.0
    for c in tests:
        a = load(engine, "align", c["id"])
        book = BOOKS[c["book"]]
        if a is None:
            continue
        align_secs += a["secs"]
        align_audio += 15.0
        times = a["times"]
        for (ch, sid, char), t in book.words.items():
            if ch != c["chapter"] or not (c["start_ms"] + 300 <= t <= c["end_ms"] - 300):
                continue
            measured += 1
            ms = times.get(f"{sid}|{char}")
            if ms is not None:
                timed += 1
                errs.append(c["start_ms"] + ms - al_delay - t)
        text = {s: tx for s, tx, _ in book.sentences(c["chapter"])}
        for (ch, sid), t in book.truth.items():
            if ch != c["chapter"] or not (c["start_ms"] + 300 <= t <= c["end_ms"] - 300) or sid not in text:
                continue
            tw = text_words(text[sid])
            if not tw:
                continue
            ms = times.get(f"{sid}|{tw[0][0]}")
            if ms is not None:
                sent_errs.append(c["start_ms"] + ms - al_delay - t)
    abs_errs = sorted(abs(e) for e in errs)
    res = dict(
        engine=engine, clips=n, landmark_delay_ms=round(lm_delay), align_delay_ms=round(al_delay),
        calibration_points=(n_lm_cal, n_al_cal),
        landmarks_correct=correct, landmarks_correct_pct=round(100 * correct / n, 1) if n else None,
        landmarks_correct_after_filters=correct_kept,
        wrong_before_filters=wrong_before, wrong_after_filters=wrong_after, tries=len(rows),
        decoys_accepted_before=sum(1 for r in decs if r["result"] == "wrong"),
        exact_share=round(100 * statistics.mean(exact_share), 1) if exact_share else None,
        mac_speed_recognise=round(audio / secs, 1) if secs else None,
        words_measured=measured, words_timed=timed,
        coverage_pct=round(100 * timed / measured, 1) if measured else None,
        median_word_error_ms=round(statistics.median(abs_errs)) if abs_errs else None,
        within_150_pct=round(100 * sum(1 for e in abs_errs if e <= 150) / measured, 1) if measured and errs else None,
        within_50_pct=round(100 * sum(1 for e in abs_errs if e <= 50) / measured, 1) if measured and errs else None,
        median_sentence_start_error_ms=round(statistics.median(sorted(abs(e) for e in sent_errs))) if sent_errs else None,
        sentence_starts_timed=len(sent_errs),
        mac_speed_align=round(align_audio / align_secs, 1) if align_secs else None,
        rows=rows)
    return res


def key_spread():
    """How far the two keys disagree where they measure the same instant (a sentence's first word)."""
    diffs = []
    for c in CLIPS:
        if c["kind"] != "test":
            continue
        book = BOOKS[c["book"]]
        text = {s: tx for s, tx, _ in book.sentences(c["chapter"])}
        for (ch, sid), t in book.truth.items():
            if ch != c["chapter"] or not (c["start_ms"] <= t <= c["end_ms"]) or sid not in text:
                continue
            tw = text_words(text[sid])
            w = book.words.get((ch, sid, tw[0][0])) if tw else None
            if w is not None:
                diffs.append(w - t)
    return dict(n=len(diffs), median_abs_ms=round(statistics.median(sorted(abs(d) for d in diffs))) if diffs else None,
                median_signed_ms=round(statistics.median(diffs)) if diffs else None)


def main():
    engines = sys.argv[1:] or sorted(os.listdir(os.path.join(WORK, "out")))
    allres = {"key_spread": key_spread(), "engines": {}}
    for e in engines:
        r = score(e)
        allres["engines"][e] = r
        print(f"\n== {e}")
        for k, v in r.items():
            if k != "rows":
                print(f"  {k}: {v}")
        for row in r["rows"]:
            if row["which"] == "real" and row["result"] != "correct" or row["result"] == "wrong":
                print("   ", row["clip"], row["which"], row["result"], row.get("error_ms"), row["why"], "kept" if row["kept"] else "")
    print("\nkey spread:", allres["key_spread"])
    with open(os.path.join(WORK, "scores.json"), "w") as f:
        json.dump(allres, f, indent=1)


if __name__ == "__main__":
    main()
