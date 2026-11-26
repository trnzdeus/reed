#!/usr/bin/env python3
"""Experiment 3: a synthetic narrator for "Reed Test Pictures TEST 51" (test files only, never shipped).

    HF_HOME=tools/experiment-3/models/hf tools/experiment-3/.venv-tts/bin/python -I tools/experiment-3/narrate.py [DIR]

Reads DIR/narration.json (from tools/make-test-ocr-book.py; DIR defaults to testdata/ocr-51) and writes, for two copies:
  clean/  every piece at speed 1.0, fixed pauses (after a heading 0.9 s, a paragraph 0.6 s, a picture line 0.4 s)
  messy/  the same words, each piece at a speed between 0.85 and 1.15, each pause × 0.6–1.8, and room noise at
          about −60 dBFS (pink-ish, like the LibriVox home recordings), fixed seed
Each copy: audio.wav (16 kHz mono, for the speech model), words.tsv (piece, word index, word, start_ms, end_ms: the TRUE
times), pieces.tsv (piece, kind, picture, line, start_ms, end_ms, text).

True times: Kokoro plans every sound's length before it makes the audio and reports each word's start and end from that
plan (12.5 ms steps). Pace changes go through Kokoro's own speed setting, so its plan still holds; pauses and noise are
added afterwards at known places. Kokoro + misaki are Apache 2.0; espeak-ng (GPL) may sound out unknown words, which is
fine for test files (Terry, 26 Nov 2026): nothing from here ships in Reed.
"""
import json
import os
import random
import re
import sys

import numpy as np
import soundfile as sf
from scipy.signal import resample_poly

VOICE = "bm_george"  # a British male voice: the book is British in spelling and setting
SR = 24000


def words_of(text):
    """The piece's words as the key counts them (split on spaces, punctuation stripped, kept if any letter or digit)."""
    out = []
    for w in text.split():
        core = re.sub(r"^[^\w]+|[^\w]+$", "", w)
        if core:
            out.append(core)
    return out


def synth(pipe, text, speed):
    """(audio at 24 kHz, [(token text, start s, end s)]) for one piece; Kokoro may split a long piece into chunks."""
    audio, toks, offset = [], [], 0.0
    for r in pipe(text, voice=VOICE, speed=speed):
        a = r.audio.numpy()
        for t in r.tokens:
            if t.start_ts is not None:
                toks.append((t.text, offset + t.start_ts, offset + t.end_ts))
        audio.append(a)
        offset += len(a) / SR
    return np.concatenate(audio), toks


def match(words, toks):
    """Gives each key word its time: Kokoro's tokens in order, punctuation tokens skipped. A key word that Kokoro split
    (or joined) is matched by its letters."""
    letters = lambda s: re.sub(r"[^a-z0-9]", "", s.lower())
    toks = [(letters(t), s, e) for t, s, e in toks if letters(t)]
    out, ti = [], 0
    for w in words:
        target, got, start, end = letters(w), "", None, None
        while ti < len(toks) and len(got) < len(target):
            got += toks[ti][0]
            start = toks[ti][1] if start is None else start
            end = toks[ti][2]
            ti += 1
        if got != target:
            raise SystemExit(f"Kokoro's words don't match the text at {w!r} (got {got!r})")
        out.append((w, start, end))
    if ti != len(toks):
        raise SystemExit(f"Kokoro said more words than the text has: {toks[ti:]}")
    return out


def pause_after(piece, nxt):
    if piece["kind"] == "text" and piece["text"].startswith("Chapter "):
        return 0.9
    if nxt is None:
        return 1.0
    if piece["kind"] in ("line", "caption") and nxt["kind"] in ("line", "caption"):
        return 0.4
    return 0.6


def room_noise(n, rng, dbfs):
    white = rng.normal(0, 1, n)
    # pink-ish: a little low-pass on white noise, then a slow hum of the room
    k = np.exp(-np.arange(64) / 12.0)
    pink = np.convolve(white, k / k.sum(), mode="same")
    pink += 0.3 * np.sin(2 * np.pi * 50 * np.arange(n) / SR) * rng.uniform(0.5, 1)
    pink /= np.sqrt(np.mean(pink ** 2))
    return pink * 10 ** (dbfs / 20)


def make(pipe, pieces, out, messy):
    rng = random.Random(51)
    nrng = np.random.default_rng(51)
    os.makedirs(out, exist_ok=True)
    chunks, t, wrows, prows = [], 0.35, [], []
    chunks.append(np.zeros(int(0.35 * SR)))
    for i, p in enumerate(pieces):
        speed = rng.uniform(0.85, 1.15) if messy else 1.0
        audio, toks = synth(pipe, p["text"], speed)
        # Kokoro starts and ends each piece with a little silence of its own; it's part of the piece's audio
        for j, (w, s, e) in enumerate(match(words_of(p["text"]), toks)):
            wrows.append((i, j, w, round((t + s) * 1000), round((t + e) * 1000)))
        prows.append((i, p["kind"], p.get("picture", ""), p.get("line", ""), round(t * 1000),
                      round((t + len(audio) / SR) * 1000), p["text"]))
        chunks.append(audio)
        t += len(audio) / SR
        gap = pause_after(p, pieces[i + 1] if i + 1 < len(pieces) else None) * (rng.uniform(0.6, 1.8) if messy else 1.0)
        chunks.append(np.zeros(int(gap * SR)))
        t += int(gap * SR) / SR
    x = np.concatenate(chunks).astype(np.float64)
    if messy:
        x += room_noise(len(x), nrng, -60.0)
    x16 = resample_poly(x, 2, 3)  # 24 kHz → 16 kHz, no time shift
    sf.write(os.path.join(out, "audio.wav"), np.clip(x16, -1, 1).astype(np.float32), 16000, subtype="PCM_16")
    with open(os.path.join(out, "words.tsv"), "w") as f:
        f.write("piece\tword\ttext\tstart_ms\tend_ms\n")
        f.writelines("\t".join(map(str, r)) + "\n" for r in wrows)
    with open(os.path.join(out, "pieces.tsv"), "w") as f:
        f.write("piece\tkind\tpicture\tline\tstart_ms\tend_ms\ttext\n")
        f.writelines("\t".join(map(str, r)) + "\n" for r in prows)
    print(f"{out}: {len(x) / SR / 60:.1f} min, {len(wrows)} words, {len(prows)} pieces")


def main():
    root = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
    d = sys.argv[1] if len(sys.argv) > 1 else os.path.join(root, "testdata/ocr-51")
    pieces = json.load(open(os.path.join(d, "narration.json")))
    from kokoro import KPipeline
    pipe = KPipeline(lang_code="b", repo_id="hexgrad/Kokoro-82M")
    make(pipe, pieces, os.path.join(d, "clean"), messy=False)
    make(pipe, pieces, os.path.join(d, "messy"), messy=True)
    onset = onset_offset(os.path.join(d, "clean"))
    for c in ("clean", "messy"):
        shift(os.path.join(d, c), onset)
    print(f"true start = Kokoro's start + {onset} ms (the median voice onset after silence, clean copy)")


def onset_offset(d):
    """Kokoro's plan starts a word a little before it can be heard. After every piece's lead-in of pure silence (clean
    copy) the first word's voice onset is measurable: the first 5 ms above −45 dBFS. Returns the median gap in ms."""
    x, _ = sf.read(os.path.join(d, "audio.wav"), dtype="float32")
    rows = [l.rstrip("\n").split("\t") for l in open(os.path.join(d, "words.tsv"))][1:]
    firsts = [r for r in rows if r[1] == "0"]
    gaps = []
    for r in firsts:
        a = int(r[3]) - 200
        env = np.convolve(np.abs(x[a * 16:(int(r[4]) + 100) * 16]), np.ones(80) / 80, "same")
        gaps.append(np.argmax(env > 10 ** (-45 / 20)) / 16 + a - int(r[3]))
    return int(round(float(np.median(gaps))))


def shift(d, onset):
    """words.tsv: start_ms becomes the voice onset (Kokoro + onset); Kokoro's own start is kept as kokoro_start_ms."""
    path = os.path.join(d, "words.tsv")
    rows = [l.rstrip("\n").split("\t") for l in open(path)]
    with open(path, "w") as f:
        f.write("piece\tword\ttext\tstart_ms\tend_ms\tkokoro_start_ms\n")
        for r in rows[1:]:
            f.write("\t".join([r[0], r[1], r[2], str(int(r[3]) + onset), r[4], r[3]]) + "\n")


if __name__ == "__main__":
    main()
