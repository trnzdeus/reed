#!/usr/bin/env python3
"""Step 52: dumps fixtures for PictureLineRuleTest (Kotlin) from Experiment 3's FROZEN Python code (nothing there is
edited: decide.decide is wrapped at run time to record its inputs and output).

    tools/experiment-2/.venv/bin/python -I <this script> test51      # TEST 51 clean + messy (proof.py's windows)
    tools/experiment-2/.venv/bin/python -I <this script> real        # jekyll / carol / cotw / pp (real_decide.py)
    tools/experiment-2/.venv/bin/python -I <this script> exam        # Just So Stories (exam52.py's real_decide setup)

Writes testdata/ocr-51/fixtures-52/<name>.lp (raw little-endian float32, frames x vocab) and <name>.txt per window,
plus tokens.txt (the model's). Real-book runs read real_decide's work files from copies in a scratch folder, so the
frozen results in tools/experiment-3/work/ are never overwritten.
"""
import json
import os
import shutil
import sys
import tempfile

ROOT = "/Users/terence-9431/Documents/Reed"
EXP3 = os.path.join(ROOT, "tools/experiment-3")
sys.path.insert(0, EXP3)
import numpy as np  # noqa: E402
import optalign  # noqa: E402
import decide  # noqa: E402

OUT = os.path.join(ROOT, "testdata/ocr-51/fixtures-52")
calls = []
_orig = decide.decide


def recording(m, lp, items, match_bar=decide.MATCH, text_optional=False):
    res = _orig(m, lp, items, match_bar=match_bar, text_optional=text_optional)
    calls.append((np.asarray(lp, np.float32).copy(), items, text_optional, res))
    return res


decide.decide = recording


def hx(s):
    return (s or "").encode("utf-8").hex() or "-"


def write(name, lp, items, text_optional, res, key_lines=None):
    """key_lines: {item index: [(key id, read, [covering OCR line indices])], ...} and captions (TEST 51 only)."""
    os.makedirs(OUT, exist_ok=True)
    lp.astype("<f4").tofile(os.path.join(OUT, name + ".lp"))
    with open(os.path.join(OUT, name + ".txt"), "w") as f:
        f.write(f"frames\t{lp.shape[0]}\nvocab\t{lp.shape[1]}\ntext_optional\t{int(text_optional)}\n")
        for ii, it in enumerate(items):
            if it[0] == "text":
                f.write("text\t" + hx(" ".join(it[1])) + "\n")
            else:
                f.write(f"picture\t{ii}\t{len(it[2])}\n")
                for t in it[2]:
                    f.write("line\t" + hx(t) + "\n")
        for ii, words in res["text"].items():
            f.write(f"expect_text\t{ii}\t" + (",".join(f"{w}:{fr}" for w, fr in sorted(words.items())) or "-") + "\n")
        for ii, it in enumerate(items):
            if it[0] != "picture":
                continue
            for ci, o in enumerate(res["pictures"][it[1]]):
                sim = "-" if o["sim"] is None else repr(float(o["sim"]))
                ws = ",".join(f"{w}:{fr}" for w, fr in sorted(o["words"].items())) or "-"
                f.write(f"expect_line\t{ii}\t{ci}\t{int(o['used'])}\t{int(o['read'])}\t{sim}\t{hx(o['heard'])}\t{ws}\n")
        for ii, rows in (key_lines or {}).items():
            for kid, read, cover in rows:
                f.write(f"key\t{ii}\t{kid}\t{int(read)}\t" + (",".join(map(str, cover)) or "-") + "\n")


def tokens_file():
    os.makedirs(OUT, exist_ok=True)
    shutil.copyfile(os.path.join(optalign.MODEL, "tokens.txt"), os.path.join(OUT, "tokens.txt"))


def test51():
    import proof
    book = os.path.join(ROOT, "testdata/ocr-51")
    key = {p["id"]: p for p in json.load(open(os.path.join(book, "key.json")))["pictures"]}
    m = optalign.Model()
    for copy in ("clean", "messy"):
        calls.clear()
        res = proof.run(copy, "paddle", m)
        proof.report(res, f"paddle, {copy} (Python, for reference)")
        for n, (lp, items, topt, out) in enumerate(calls):
            kl = {}
            for ii, it in enumerate(items):
                if it[0] != "picture":
                    continue
                pid = it[1]
                ocr = json.load(open(os.path.join(EXP3, "work/mac/paddle", pid + ".json")))["lines"]
                rows = []
                for k in key[pid]["lines"]:
                    cover = [li for li in range(len(ocr)) if proof.overlap(k["box"], ocr[li]["box"]) >= 0.5]
                    rows.append((k["id"], k["read"], cover))
                if len(it[2]) > len(ocr):  # the caption is the last candidate
                    rows.append((pid + ".caption", key[pid]["captions"][0]["read"], [len(ocr)]))
                kl[ii] = rows
            write(f"t51-{copy}-{n:02d}", lp, items, topt, out, kl)
        print(copy, len(calls), "windows")


def real(exam):
    import real_decide
    scratch = tempfile.mkdtemp(prefix="reed-real-")
    os.makedirs(os.path.join(scratch, "work/real"))
    src = os.path.join(EXP3, "work/exam52/work/real" if exam else "work/real")
    for fn in os.listdir(src):
        if fn == "found.json" or fn.startswith("places-"):
            shutil.copyfile(os.path.join(src, fn), os.path.join(scratch, "work/real", fn))
    real_decide.HERE = scratch
    if exam:
        real_decide.BOOKS = {"jss": ("just-so-stories", "just_so_stories_{:02d}_kipling_reynard_64kb.mp3")}
    sys.argv = [sys.argv[0]]
    calls.clear()
    real_decide.main()
    tag = "exam" if exam else "real"
    for n, (lp, items, topt, out) in enumerate(calls):
        write(f"{tag}-{n:03d}", lp, items, topt, out)
    print(tag, len(calls), "windows")
    shutil.rmtree(scratch)


if __name__ == "__main__":
    tokens_file()
    what = sys.argv[1]
    if what == "test51":
        test51()
    elif what == "real":
        real(False)
    elif what == "exam":
        real(True)
