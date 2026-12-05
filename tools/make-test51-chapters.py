#!/usr/bin/env python3
"""Step 52c: TEST 51 (made-up book, Kokoro narration, no copyright) as one MP3 per chapter, for an import on the emulator.

    python3 -I tools/make-test51-chapters.py OUT_DIR [clean|messy]

Cuts testdata/ocr-51/<copy>/audio.wav in the middle of the silence before each "Chapter …" piece (pieces.tsv), encodes
each part as "TEST 51 chapter NN.mp3" (ffmpeg, 64 kb/s mono) and copies the EPUB next to them. Push OUT_DIR's files to
the emulator for ImportTestBookRun.
"""
import csv, os, shutil, subprocess, sys

root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
out = sys.argv[1]
copy = sys.argv[2] if len(sys.argv) > 2 else "clean"
src = os.path.join(root, "testdata/ocr-51", copy)
rows = list(csv.DictReader(open(os.path.join(src, "pieces.tsv")), delimiter="\t"))
cuts = [0.0]
for prev, row in zip(rows, rows[1:]):
    if row["kind"] == "text" and row["text"].startswith("Chapter "):
        cuts.append((int(prev["end_ms"]) + int(row["start_ms"])) / 2000.0)
os.makedirs(out, exist_ok=True)
for i, start in enumerate(cuts):
    args = ["ffmpeg", "-loglevel", "error", "-y", "-i", os.path.join(src, "audio.wav"), "-ss", f"{start:.3f}"]
    if i + 1 < len(cuts):
        args += ["-to", f"{cuts[i + 1]:.3f}"]
    args += ["-ac", "1", "-c:a", "libmp3lame", "-b:a", "64k", "-metadata", f"title=Chapter {i + 1}",
             os.path.join(out, f"TEST 51 chapter {i + 1:02d}.mp3")]
    subprocess.run(args, check=True)
shutil.copy(os.path.join(root, "testdata/ocr-51/Reed Test Pictures TEST 51.epub"), out)
print(f"{len(cuts)} chapters, cuts at " + ", ".join(f"{c:.2f}" for c in cuts))
