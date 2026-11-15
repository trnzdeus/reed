"""Word starts heard by Whisper, matched to the book's text (Step 40: how well the sweep follows the voice).

    python3 -I tools/earcheck/wordtimes.py <aligner folder> <whisper folder>

Whole-file mode (one Whisper DTW transcript per audio chapter, `01.json` = audio chapter 0, as for Jekyll & Hyde, where
each chapter is its own file): writes `<aligner folder>/words.tsv`. The ear check uses `match()` for its clips
(`earcheck.py --word-truth`).

words.tsv: audio_chapter, sentence, char (where the word starts in the sentence's text, as the app counts characters),
true_ms (whole-book audio time). Numbers only.

A word counts only when it's matched exactly AND so are the words either side of it (inside a run of 3+ matching
words), so a misheard or repeated word can't give a wrong time. Whisper's word times run ~110 ms behind the voice;
that's taken off. They are less exact than the sentence starts (no loudness refinement: inside a sentence there's
usually no quiet to snap to), so they're good for comparing two estimates, not as an absolute figure.
"""
import csv, difflib, json, re, sys
from pathlib import Path

WHISPER_DELAY_MS = 110
NUM = {"0": "zero", "1": "one", "2": "two", "3": "three", "4": "four", "5": "five", "6": "six", "7": "seven",
       "8": "eight", "9": "nine", "10": "ten"}


def word_spans(text):
    """[(word, char)]: each word normalised (lower case, no edge apostrophes) with where it starts in [text]."""
    out = []
    for m in re.finditer(r"[A-Za-z0-9'’]+", text):
        w = m.group().lower().replace("’", "'")
        lead = len(w) - len(w.lstrip("'"))
        w = w.strip("'")
        if w:
            out.append((NUM.get(w, w), m.start() + lead))
    return out


def heard_words(json_file):
    """[(word, ms)] from a Whisper DTW transcript (pieces of one word joined), normalised like word_spans."""
    heard = []
    fresh = True  # the next piece starts a new word
    for seg in json.load(open(json_file, encoding="utf-8", errors="replace"))["transcription"]:
        for t in seg["tokens"]:
            if t["text"].startswith("[") or t.get("t_dtw", -1) < 0:
                continue
            piece = re.sub(r"[^a-z0-9']", "", t["text"].lower().replace("’", "'"))
            if t["text"].startswith(" ") or not heard:
                fresh = True
            if not piece.strip("'"):
                continue  # punctuation only (an opening quote is often its own piece): the word after it is new
            if fresh:
                heard.append([piece, t["t_dtw"] * 10])
            else:
                heard[-1][0] += piece
            fresh = False
    return [(NUM.get(w.strip("'"), w.strip("'")), ms) for w, ms in heard if w.strip("'")]


def match(want, heard):
    """[(index into want, ms)] for words matched with matched neighbours (runs of 3+ exact matches, edges left out)."""
    sm = difflib.SequenceMatcher(None, [w for w, _ in want], [w for w, _ in heard], autojunk=False)
    out = []
    for a, b, n in sm.get_matching_blocks():
        if n < 3:
            continue
        for k in range(1, n - 1):
            out.append((a + k, heard[b + k][1] - WHISPER_DELAY_MS))
    return out


def whole_files(aligner, whisper):
    chapters = list(csv.DictReader(open(aligner / "chapters.tsv"), delimiter="\t"))
    rows = 0
    with open(aligner / "words.tsv", "w") as out:
        out.write("audio_chapter\tsentence\tchar\ttrue_ms\n")
        for c in chapters:
            i, start = int(c["audio_chapter"]), int(c["start_ms"])
            transcript = whisper / f"{i + 1:02d}.json"
            if not transcript.exists():
                continue
            want, owner = [], []
            for s in csv.DictReader(open(aligner / f"c{i}.tsv"), delimiter="\t"):
                for w, ch in word_spans(s["text"]):
                    want.append((w, ch)); owner.append((s["sentence"], ch))
            for k, ms in match(want, heard_words(transcript)):
                sentence, ch = owner[k]
                out.write(f"{i}\t{sentence}\t{ch}\t{start + ms}\n"); rows += 1
    print(f"{rows} word starts written to {aligner / 'words.tsv'}")


if __name__ == "__main__":
    whole_files(Path(sys.argv[1]), Path(sys.argv[2]))
