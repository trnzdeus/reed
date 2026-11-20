"""Step 45: hear the landmark clips of a book on the Mac, with the same speech model as the app.

    tools/experiment-2/.venv/bin/python -I tools/landmarks/recognise.py <aligner folder name> [...]

Reads testdata/<folder>/landmark-clips.tsv (written by RealBookLandmarksTest.writeClipPlans: audio chapter, start, end in
whole-book ms) and writes testdata/<folder>/landmark-words.tsv (audio chapter, clip start, clip end, word, word start in
whole-book ms). The model: sherpa-onnx's NeMo Conformer-CTC small int8, 2 threads (as in the app), from
tools/experiment-2/models/. Each audio file is decoded once to 16 kHz mono (ffmpeg) into tools/landmarks/work/
(git-ignored) and deleted at the end. Everything written holds book text or audio: it stays in testdata/ or work/.

Step 46: with RECOGNISE_DUMP=1 it also writes each clip's 16 kHz sound, for the Kotlin speech path to hear the same
clips (RealBookLandmarksTest.hearWithKotlin): testdata/<folder>/landmark-audio.s16 (int16, the clips one after the
other) and landmark-audio.tsv (audio chapter, clip start, clip end, samples, clip start in file ms, ms added).
"""
import os
import re
import subprocess
import sys
import time

import numpy as np
import sherpa_onnx

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
TD = os.path.join(ROOT, "testdata")
WORK = os.path.join(ROOT, "tools", "landmarks", "work")
MODEL = os.path.join(ROOT, "tools", "experiment-2", "models", "sherpa-onnx-nemo-ctc-en-conformer-small")
RATE = 16000

# folder -> (audio folder or file, file name pattern, ms to ADD to whole-book time to get the file's own time)
# Dawnshard's MP3 copy runs 23 ms ahead of the key's (M4B) timeline (measured in Step 44).
BOOKS = {
    "dawnshard-aligner": ("dawnshard-mp3-test.mp3", None, -23),
    "jekyll-aligner": ("jekyll", r"jekyll_\d+_stevenson_64kb\.mp3", None),
    "cotw-aligner": ("call-of-the-wild", r"callofthewild_\d+_london_64kb\.mp3", None),
    "carol-aligner": ("christmas-carol", r"christmascarol_\d+_dickens_64kb\.mp3", None),
    "pp-aligner": ("pride-and-prejudice", r"pride_and_prejudice_\d+_austen_64kb\.mp3", None),
    "pp-aligner-41h": ("pride-and-prejudice", r"pride_and_prejudice_\d+_austen_64kb\.mp3", None),
}


def rows(path):
    with open(path) as f:
        return [line.rstrip("\n").split("\t") for line in f.readlines()[1:]]


def decoded(path):
    """The whole file at 16 kHz mono int16, decoded once (exact even for a VBR MP3), kept as a memory-mapped file."""
    os.makedirs(WORK, exist_ok=True)
    raw = os.path.join(WORK, os.path.basename(path) + ".s16")
    if not os.path.exists(raw):
        subprocess.run(["ffmpeg", "-v", "error", "-y", "-i", path, "-ac", "1", "-ar", str(RATE), "-f", "s16le", raw], check=True)
    return np.memmap(raw, dtype="<i2", mode="r")


def main(folder):
    src, pattern, shift = BOOKS[folder]
    chapters = {int(r[0]): int(r[1]) for r in rows(os.path.join(TD, folder, "chapters.tsv"))}
    if pattern:
        files = sorted(f for f in os.listdir(os.path.join(TD, src)) if re.fullmatch(pattern, f))
        audio = lambda ch: (os.path.join(TD, src, files[ch]), -chapters[ch])
    else:
        audio = lambda ch: (os.path.join(TD, src), shift)
    rec = sherpa_onnx.OfflineRecognizer.from_nemo_ctc(model=os.path.join(MODEL, "model.int8.onnx"),
                                                       tokens=os.path.join(MODEL, "tokens.txt"), num_threads=2)
    out = ["audio_chapter\tclip_start_ms\tclip_end_ms\tword\tword_ms"]
    dump = os.environ.get("RECOGNISE_DUMP") == "1"
    if dump:
        audio_out = open(os.path.join(TD, folder, "landmark-audio.s16"), "wb")
        audio_index = ["audio_chapter\tclip_start_ms\tclip_end_ms\tsamples\tclip_file_ms\tadd_ms"]
    t0 = time.perf_counter()
    heard_s = 0.0
    clips = rows(os.path.join(TD, folder, "landmark-clips.tsv"))
    for ch, start, end, _why in clips:
        ch, start, end = int(ch), int(start), int(end)
        path, add = audio(ch)
        x = decoded(path)
        a = max(0, (start + add) * RATE // 1000)
        b = min(len(x), (end + add) * RATE // 1000)
        samples = np.asarray(x[a:b], dtype=np.float32) / 32768.0
        if dump:
            audio_out.write(np.asarray(x[a:b], dtype="<i2").tobytes())
            audio_index.append(f"{ch}\t{start}\t{end}\t{b - a}\t{a * 1000 // RATE}\t{add}")
        s = rec.create_stream()
        s.accept_waveform(RATE, samples)
        rec.decode_stream(s)
        r = s.result
        word, word_ms = None, None
        clip_file_ms = a * 1000 // RATE
        for tok, ts in zip(r.tokens, r.timestamps):
            if tok.startswith("▁") or tok.startswith(" ") or word is None:  # a new word (this model marks it with a space)
                if word:
                    out.append(f"{ch}\t{start}\t{end}\t{word}\t{word_ms}")
                word = tok.lstrip("▁ ")
                word_ms = clip_file_ms + round(ts * 1000) - add  # back to whole-book time
            else:
                word += tok
        if word:
            out.append(f"{ch}\t{start}\t{end}\t{word}\t{word_ms}")
        if not r.tokens:
            out.append(f"{ch}\t{start}\t{end}\t\t")
        heard_s += (end - start) / 1000
    secs = time.perf_counter() - t0
    with open(os.path.join(TD, folder, "landmark-words.tsv"), "w") as f:
        f.write("\n".join(out) + "\n")
    if dump:
        audio_out.close()
        with open(os.path.join(TD, folder, "landmark-audio.tsv"), "w") as f:
            f.write("\n".join(audio_index) + "\n")
    print(f"{folder}: {len(clips)} clips, {heard_s / 60:.1f} min heard in {secs:.0f} s ({heard_s / secs:.0f}x incl. decoding)")


if __name__ == "__main__":
    for folder in sys.argv[1:]:
        main(folder)
    for f in os.listdir(WORK) if os.path.isdir(WORK) else []:
        os.remove(os.path.join(WORK, f))
