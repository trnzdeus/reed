"""Experiment 2 (Step 44): choose and cut the test clips, BEFORE any speech engine has run.

    tools/experiment-2/.venv/bin/python -I tools/experiment-2/clips.py

The rule (fixed seed 44, written down in docs/experiment-2-speech.md):
- 8 clips of 15 s per book. Dawnshard: 4 from Michael Kramer's chapters, 4 from Kate Reading's, each group's chapters
  taken evenly. Other books: clip i sits at (i + 0.5) / 8 of the book's audio; a book with fewer than 8 chapters gets
  more than one clip in some chapters.
- Clip 0 of each book starts 3 s before its chapter's first measured sentence (a chapter start: quiet start, heading,
  LibriVox's notice ending).
- Other clips start 1.5 s before a measured sentence start within 3 minutes of their place; among the valid starts
  (shuffled with the seed), the first that adds a tag the book doesn't have yet wins, else the first.
- Valid: inside the chapter's audio, at least 2 measured sentence starts and 15 measured word starts inside the clip
  (Dawnshard's key is sparse, about one measured sentence a minute: 1 and 5).
- Only chapters with at least 10 measured sentences (credits and acknowledgments left out).
- 5 calibration clips (one per book, at least 2 minutes from every test clip), used ONLY to measure each engine's
  constant word-time delay.
Output: work/clips.json and work/clips/<id>.wav (16 kHz mono). Both stay local (book audio and text).
"""
import json
import os
import random
import re
import subprocess
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))  # -I leaves the script's own folder out
from books import KRAMER, TD, all_books, norm

HERE = os.path.dirname(os.path.abspath(__file__))
WORK = os.path.join(HERE, "work")
CLIP_MS = 15000
SEED = 44

CMU = set()
with open(os.path.join(TD, "..", "tools", "dictionary-src", "cmudict.dict")) as f:
    for line in f:
        CMU.add(norm(re.sub(r"\(\d+\)$", "", line.split(" ", 1)[0])))


def keyed(book, ch, a, b):
    sents = [(s, t) for (c, s), t in book.truth.items() if c == ch and a + 500 <= t <= b - 500]
    words = [(s, k, t) for (c, s, k), t in book.words.items() if c == ch and a <= t <= b]
    return sents, words


def clip_sentences(book, ch, a, b):
    """The sentences heard in [a, b]: from the last measured sentence starting before a to the first after b."""
    order = [s for s, _, _ in book.sentences(ch)]
    idx = {s: i for i, s in enumerate(order)}
    times = sorted((t, idx[s]) for (c, s), t in book.truth.items() if c == ch and s in idx)
    times += sorted((t, idx[s]) for (c, s, k), t in book.words.items() if c == ch and s in idx)
    times.sort()
    before = [i for t, i in times if t <= a]
    after = [i for t, i in times if t >= b]
    lo = before[-1] if before else 0
    hi = after[0] if after else len(order) - 1
    return order[lo:hi + 1]


def tags(book, ch, sids):
    text = {s: t for s, t, _ in book.sentences(ch)}
    out = set()
    if book.noisy:
        out.add("room-noise")
    for s in sids:
        t = text[s]
        if re.search("[“”\"‘]", t):
            out.add("dialogue")
        words = t.split()
        for w in words[1:]:
            w2 = w.strip("“”\"'‘’,.;:!?()")
            if w2[:1].isupper() and w2 not in ("I",) and not w2.isupper():
                out.add("names")
            if book.key == "dawnshard" and len(norm(w2)) > 3 and norm(w2) not in CMU and not norm(w2).isdigit():
                out.add("made-up words")
    return out


def valid(book, ch, a):
    s, e = book.chapters[ch]
    if a < s or a + CLIP_MS > e:
        return False
    sents, words = keyed(book, ch, a, a + CLIP_MS)
    need_s, need_w = (1, 5) if book.key == "dawnshard" else (2, 15)
    return len(sents) >= need_s and len(words) >= need_w


def pick(book, rnd, places, start_clip, used):
    chosen = []
    have = set()
    for i, (ch, target) in enumerate(places):
        starts = sorted(t for (c, s), t in book.truth.items() if c == ch)
        if i == 0 and start_clip:
            a = starts[0] - 3000
            if not valid(book, ch, a):  # fall back to the first valid one at the chapter's start
                a = next(t - 1500 for t in starts if valid(book, ch, t - 1500))
            cands = [a]
        else:
            cands = [t - 1500 for t in starts if abs(t - target) <= 180000 and valid(book, ch, t - 1500)
                     and all(abs(t - 1500 - u) >= 120000 for c2, u in used if c2 == ch)]
            if not cands:  # widen: anywhere in the chapter
                cands = [t - 1500 for t in starts if valid(book, ch, t - 1500)
                         and all(abs(t - 1500 - u) >= 120000 for c2, u in used if c2 == ch)]
            rnd.shuffle(cands)
        best = None
        for a in cands:
            tg = tags(book, ch, clip_sentences(book, ch, a, a + CLIP_MS))
            if best is None:
                best = (a, tg)
            if tg - have:
                best = (a, tg)
                break
        a, tg = best
        if i == 0 and start_clip:
            tg = tg | {"chapter start"}
        have |= tg
        used.append((ch, a))
        chosen.append((ch, a, tg))
    return chosen


def places_even(book, chapters, n):
    total = sum(book.chapters[c][1] - book.chapters[c][0] for c in chapters)
    out = []
    for i in range(n):
        x = (i + 0.5) / n * total
        for c in chapters:
            length = book.chapters[c][1] - book.chapters[c][0]
            if x < length:
                out.append((c, book.chapters[c][0] + x))
                break
            x -= length
    return out


def main():
    rnd = random.Random(SEED)
    clips = []
    os.makedirs(os.path.join(WORK, "clips"), exist_ok=True)
    for book in all_books():
        counts = {}
        for c, _ in book.truth:
            counts[c] = counts.get(c, 0) + 1
        keyed_chapters = sorted(c for c, n in counts.items() if n >= 10)  # leaves out credits / acknowledgments
        used = []
        if book.key == "dawnshard":
            km = [c for c in keyed_chapters if c in KRAMER]
            kr = [c for c in keyed_chapters if c not in KRAMER]
            pick_k = [km[round(i * (len(km) - 1) / 3)] for i in range(4)]
            pick_r = [kr[round(i * (len(kr) - 1) / 3)] for i in range(4)]
            places = [(c, (book.chapters[c][0] + book.chapters[c][1]) / 2) for c in pick_r[:1]] + \
                     [(c, (book.chapters[c][0] + book.chapters[c][1]) / 2) for c in pick_k + pick_r[1:]]
            chosen = pick(book, rnd, places, True, used)
            for ch, a, tg in chosen:
                tg.add("Michael Kramer" if ch in KRAMER else "Kate Reading")
        else:
            chosen = pick(book, rnd, places_even(book, keyed_chapters, 8), True, used)
        cal = pick(book, rnd, places_even(book, keyed_chapters, 1), False, used)
        for kind, rows in (("test", chosen), ("calibration", cal)):
            for n, (ch, a, tg) in enumerate(rows):
                path, shift = book.audio(ch)
                cid = f"{book.key}-{'c' if kind == 'calibration' else ''}{n + 1}"
                sents, words = keyed(book, ch, a, a + CLIP_MS)
                clips.append(dict(id=cid, kind=kind, book=book.key, chapter=ch, start_ms=int(a), end_ms=int(a) + CLIP_MS,
                                  file=os.path.relpath(path, TD), file_start_ms=int(a + shift),
                                  sentences=clip_sentences(book, ch, a, a + CLIP_MS), tags=sorted(tg),
                                  key_sentences=len(sents), key_words=len(words)))
    for c in clips:  # decoded from the file's start, then cut: exact even for a VBR MP3 (a fast seek can land off)
        out = os.path.join(WORK, "clips", c["id"] + ".wav")
        subprocess.run(["ffmpeg", "-v", "error", "-y", "-i", os.path.join(TD, c["file"]),
                        "-ss", f"{c['file_start_ms'] / 1000:.3f}", "-t", "15", "-ac", "1", "-ar", "16000", "-c:a", "pcm_s16le", out],
                       check=True)
    with open(os.path.join(WORK, "clips.json"), "w") as f:
        json.dump(clips, f, indent=1)
    for c in clips:
        print(f"{c['id']:14} ch{c['chapter']:<3} {c['start_ms'] / 1000:9.1f}s  file {os.path.basename(c['file'])} "
              f"@{c['file_start_ms'] / 1000:.1f}s  keyS={c['key_sentences']:2} keyW={c['key_words']:3}  {', '.join(c['tags'])}")


if __name__ == "__main__":
    main()
