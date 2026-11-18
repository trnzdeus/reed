"""Experiment 2 (Step 44): the files the emulator bench reads (all local; book audio and text never go into git).

    tools/experiment-2/.venv/bin/python -I tools/experiment-2/bench_files.py
work/bench/clips.txt, clips/<id>.wav + <id>.words.txt (the known text, for Vosk's grammar mode), and ctc/<id>.lp/.tok/.mac:
the Mac's CTC scores, the tokens and the Mac's Viterbi answer, so the bench can check its Kotlin Viterbi gives the same.
"""
import os
import shutil
import struct
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))  # -I leaves the script's own folder out
import ctc  # noqa: E402
import run_engines as r  # noqa: E402

OUT = os.path.join(r.WORK, "bench")
model = os.path.join(r.MODELS, r.DIRS["ctc-conformer-small"])
for sub in ("clips", "ctc"):
    os.makedirs(os.path.join(OUT, sub), exist_ok=True)
tests = [c for c in r.CLIPS if c["kind"] == "test"]
open(os.path.join(OUT, "clips.txt"), "w").write("\n".join(c["id"] for c in tests) + "\n")
sess, pieces, blank, _ = ctc.load(model, r.THREADS)
for c in tests:
    shutil.copy(os.path.join(r.WORK, "clips", c["id"] + ".wav"), os.path.join(OUT, "clips", c["id"] + ".wav"))
    known = r.known_text(c)
    open(os.path.join(OUT, "clips", c["id"] + ".words.txt"), "w").write(" ".join(w for _, _, w in known))
    lp = ctc.logprobs(sess, r.wav(c["id"])).astype("<f4")
    tokens, word_of, first = [], [], []
    for wi, (_, _, w) in enumerate(known):
        tk = ctc.tokenize(w, pieces)
        for i, t in enumerate(tk or []):
            tokens.append(t), word_of.append(wi), first.append(i == 0)
    frames = ctc.viterbi(lp, tokens, word_of, first, blank)
    with open(os.path.join(OUT, "ctc", c["id"] + ".lp"), "wb") as f:
        f.write(struct.pack("<ii", *lp.shape) + lp.tobytes())
    open(os.path.join(OUT, "ctc", c["id"] + ".tok"), "w").write(
        f"{blank}\n" + "".join(f"{t} {w} {int(fi)}\n" for t, w, fi in zip(tokens, word_of, first)))
    open(os.path.join(OUT, "ctc", c["id"] + ".mac"), "w").write("".join(f"{k} {v}\n" for k, v in sorted(frames.items())))
print("ok", len(tests))
