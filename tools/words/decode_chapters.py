"""Step 46: each audio chapter of the five books as 16 kHz mono, for the Mac's word-timing measurement.

    tools/experiment-2/.venv/bin/python -I tools/words/decode_chapters.py [folder ...]

Writes testdata/<folder>/audio16k/c<N>.s16 (int16, little-endian): the chapter from its start to its end in whole-book
time (chapters.tsv), so sample 0 is the chapter's start, the same time base as the key and the app. Uses recognise.py's
mapping of whole-book time to the audio files and its ffmpeg decoding (exact even for VBR MP3s). Book audio: it stays in
testdata/ (git-ignored); the whole-file decodes in tools/landmarks/work/ are deleted at the end.
"""
import os
import re
import sys

import numpy as np

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(os.path.dirname(HERE), "landmarks"))  # -I leaves the script folders out
import recognise as r  # noqa: E402

FOLDERS = ["dawnshard-aligner", "jekyll-aligner", "cotw-aligner", "carol-aligner", "pp-aligner-41h"]


def main(folder):
    src, pattern, shift = r.BOOKS[folder]
    chapters = [(int(x[0]), int(x[1]), int(x[2])) for x in r.rows(os.path.join(r.TD, folder, "chapters.tsv"))]
    out_dir = os.path.join(r.TD, folder, "audio16k")
    os.makedirs(out_dir, exist_ok=True)
    if pattern:
        files = sorted(f for f in os.listdir(os.path.join(r.TD, src)) if re.fullmatch(pattern, f))
    total = 0.0
    for ch, start, end in chapters:
        if pattern:
            path, add = os.path.join(r.TD, src, files[ch]), -start
        else:
            path, add = os.path.join(r.TD, src), shift
        x = r.decoded(path)
        a = max(0, (start + add) * r.RATE // 1000)
        b = min(len(x), (end + add) * r.RATE // 1000)
        np.asarray(x[a:b], dtype="<i2").tofile(os.path.join(out_dir, f"c{ch}.s16"))
        total += (b - a) / r.RATE
    print(f"{folder}: {len(chapters)} chapters, {total / 3600:.1f} h of sound")


if __name__ == "__main__":
    for f in sys.argv[1:] or FOLDERS:
        main(f)
    for f in os.listdir(r.WORK) if os.path.isdir(r.WORK) else []:
        os.remove(os.path.join(r.WORK, f))
