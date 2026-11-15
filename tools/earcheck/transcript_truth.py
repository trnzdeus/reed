"""True sentence starts for a whole book from Whisper transcripts (Step 40c: a fair answer key for EVERY sentence).

    python3 -I tools/earcheck/transcript_truth.py <aligner folder> <whisper folder> <audio file 1> … <audio file N>

For books with one audio file per chapter (e.g. Jekyll & Hyde): audio file i = audio chapter i-1 = `<whisper>/<i:02d>.json`
(a Whisper DTW transcript, `-ojf -nfa --dtw base.en`). Writes `<aligner folder>/truth.tsv`.

The same method as the ear check (earcheck.py), so both books are measured alike:
1. Every sentence's first words are found in the transcript: the first word must sit in a run of 3+ words that match the
   text exactly (the whole chapter's text and transcript are lined up, so repeated phrases can't be confused).
2. Whisper's time for that word, minus its ~110 ms delay, is refined with the loudness of the file itself: the nearest
   point (to 1 ms) within 0.6 s where quiet turns into voice, judged on 6 s around it (2 s before, 4 s after), exactly as
   on an ear-check clip.
3. No extra calibration. Sentences whose first words can't be found are left out (and counted).
"""
import array, csv, difflib, subprocess, sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))  # -I leaves the script's folder out
import wordtimes
from earcheck import WHISPER_DELAY_MS, onset_near

RATE = 16000


def decode(path):
    raw = subprocess.run(["ffmpeg", "-loglevel", "error", "-i", str(path), "-ar", str(RATE), "-ac", "1", "-f", "s16le", "-"],
                         capture_output=True, check=True).stdout
    a = array.array("h"); a.frombytes(raw)
    return a


def fine_loudness(samples, from_ms, to_ms):
    """dB every 1 ms, each over the 5 ms around it (as earcheck.fine_loudness), for [from_ms, to_ms)."""
    import math
    out = []
    for ms in range(from_ms, to_ms):
        a = max(0, ms * 16 - 32)
        seg = samples[a:a + 80]
        e = sum(x * x for x in seg) / 80 if len(seg) == 80 else 0
        out.append(10 * math.log10(e + 1e-9) - 90.3)
    return out


def main():
    aligner, whisper, files = Path(sys.argv[1]), Path(sys.argv[2]), sys.argv[3:]
    chapters = list(csv.DictReader(open(aligner / "chapters.tsv"), delimiter="\t"))
    rows, missing, total = [], 0, 0
    for c in chapters:
        i, start = int(c["audio_chapter"]), int(c["start_ms"])
        sentences = list(csv.DictReader(open(aligner / f"c{i}.tsv"), delimiter="\t"))
        want, owner = [], []
        for s in sentences:
            for k, (w, _) in enumerate(wordtimes.word_spans(s["text"])):
                want.append(w); owner.append((s["sentence"], k))
        heard = wordtimes.heard_words(whisper / f"{i + 1:02d}.json")
        first = {}
        sm = difflib.SequenceMatcher(None, want, [w for w, _ in heard], autojunk=False)
        for a, b, n in sm.get_matching_blocks():
            if n < 3:
                continue
            for k in range(n):
                sentence, word = owner[a + k]
                if word == 0:
                    first[sentence] = heard[b + k][1]  # ms in the file (DTW)
        samples = decode(files[i])
        total += len(sentences)
        for s in sentences:
            ms = first.get(s["sentence"])
            if ms is None:
                missing += 1
                continue
            guess = ms - WHISPER_DELAY_MS
            w0 = max(0, guess - 2000)
            o = onset_near(fine_loudness(samples, w0, w0 + 6000), guess - w0)
            true = w0 + o if o is not None else guess
            rows.append((i, s["sentence"], start + guess, start + true, "transcript"))
        print(f"audio chapter {i}: {sum(1 for r in rows if r[0] == i)} of {len(sentences)} sentences measured", file=sys.stderr)
    with open(aligner / "truth.tsv", "w") as out:
        out.write("audio_chapter\tsentence\treed_ms\ttrue_ms\tkind\n")  # reed_ms here = Whisper's time (minus its delay)
        for r in rows:
            out.write("\t".join(map(str, r)) + "\n")
    print(f"{len(rows)} of {total} sentences measured ({missing} not found clearly in the transcript)")


if __name__ == "__main__":
    main()
