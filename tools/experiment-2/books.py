"""Experiment 2 (Step 44): the five test books as the harness sees them.

Everything is read from testdata/ (git-ignored): each chapter's sentences and text (c<N>.tsv, from Reed's own export,
so sentence IDs are Reed's), the measured answer keys (sentence starts and Whisper word starts, in whole-book time),
and where each chapter's audio is (file + offset). Nothing here is written anywhere.
"""
import csv
import os
import re
import unicodedata

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
TD = os.path.join(ROOT, "testdata")

# Dawnshard's MP3 copy runs 23 ms ahead of the key's (M4B) timeline: measured in Step 44 by matching the app's exported
# loudness (c<N>.f32) against the MP3 decoded at 1 ms shifts (chapters 5 and 21: -23 / -24 ms).
DAWNSHARD_MP3_SHIFT_MS = -23

KRAMER = {3, 6, 10, 14, 16, 18}  # Dawnshard audio chapters read by Michael Kramer (Prologue, ch. 3, 7, 11, 13, 15)


def _rows(path):
    with open(path, newline="") as f:
        return list(csv.DictReader(f, delimiter="\t"))


class Book:
    def __init__(self, key, title, aligner, truths, words, audio, noisy):
        self.key, self.title, self.noisy = key, title, noisy
        self.dir = os.path.join(TD, aligner)
        self.chapters = {int(r["audio_chapter"]): (int(r["start_ms"]), int(r["end_ms"]))
                         for r in _rows(os.path.join(self.dir, "chapters.tsv"))}
        self._audio = audio
        self.truth = {}   # (chapter, sentence) -> true_ms (whole-book)
        for t in truths:
            for r in _rows(os.path.join(self.dir, t)):
                self.truth[(int(r["audio_chapter"]), r["sentence"])] = int(r["true_ms"])
        self.words = {}   # (chapter, sentence, char) -> true_ms
        for w in words:
            for r in _rows(os.path.join(self.dir, w)):
                self.words[(int(r["audio_chapter"]), r["sentence"], int(r["char"]))] = int(r["true_ms"])
        # Found while measuring (Step 44): in 4 sentences of all the keys (94 of ~194,000 rows) every word carries the
        # same time (Whisper's whole-file transcript collapsed there: every
        # word stamped at one instant), so they aren't word measurements. Left out for every engine alike.
        same = {}
        for (c, s, _), t in self.words.items():
            same.setdefault((c, s), []).append(t)
        bad = {k for k, v in same.items() if len(v) >= 3 and len(set(v)) == 1}
        self.words = {k: t for k, t in self.words.items() if (k[0], k[1]) not in bad}
        # their sentence starts came from the same collapsed stretch of the Whisper transcript: left out too
        self.truth = {k: t for k, t in self.truth.items() if k not in bad}
        self.bad_key_sentences = sorted(bad)
        self._text = {}

    def sentences(self, chapter):
        """[(sentence_id, text, is_heading)] in reading order."""
        if chapter not in self._text:
            rows = _rows(os.path.join(self.dir, f"c{chapter}.tsv"))
            self._text[chapter] = [(r["sentence"], r["text"], r.get("is_heading") == "true") for r in rows]
        return self._text[chapter]

    def audio(self, chapter):
        """(file, ms to ADD to whole-book time to get the file's own time)."""
        return self._audio(self, chapter)


def _one_file(path, shift):
    return lambda book, c: (path, shift)


def _per_chapter(folder, pattern):
    def f(book, c):
        files = sorted(x for x in os.listdir(os.path.join(TD, folder)) if re.fullmatch(pattern, x))
        return os.path.join(TD, folder, files[c]), -book.chapters[c][0]
    return f


def all_books():
    return [
        Book("dawnshard", "Dawnshard", "dawnshard-aligner",
             ["truth.tsv", "truth-heldout.tsv"], ["words.tsv", "words-heldout.tsv"],
             _one_file(os.path.join(TD, "dawnshard-mp3-test.mp3"), DAWNSHARD_MP3_SHIFT_MS), noisy=False),
        Book("jekyll", "Jekyll and Hyde", "jekyll-aligner", ["truth.tsv"], ["words.tsv"],
             _per_chapter("jekyll", r"jekyll_\d+_stevenson_64kb\.mp3"), noisy=False),
        Book("cotw", "The Call of the Wild", "cotw-aligner", ["truth.tsv"], ["words.tsv"],
             _per_chapter("call-of-the-wild", r"callofthewild_\d+_london_64kb\.mp3"), noisy=True),
        Book("carol", "A Christmas Carol", "carol-aligner", ["truth.tsv"], ["words.tsv"],
             _per_chapter("christmas-carol", r"christmascarol_\d+_dickens_64kb\.mp3"), noisy=True),
        Book("pp", "Pride and Prejudice", "pp-aligner", ["truth.tsv"], ["words.tsv"],
             _per_chapter("pride-and-prejudice", r"pride_and_prejudice_\d+_austen_64kb\.mp3"), noisy=True),
    ]


# ---- words -----------------------------------------------------------------------------------------------------
_ONES = "zero one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen " \
        "seventeen eighteen nineteen".split()
_TENS = "_ _ twenty thirty forty fifty sixty seventy eighty ninety".split()


def number_words(n):
    if n < 20:
        return [_ONES[n]]
    if n < 100:
        return [_TENS[n // 10]] + ([_ONES[n % 10]] if n % 10 else [])
    if n < 1000:
        return [_ONES[n // 100], "hundred"] + (number_words(n % 100) if n % 100 else [])
    if n < 10000:
        return number_words(n // 1000) + ["thousand"] + (number_words(n % 1000) if n % 1000 else [])
    return [str(n)]


_ROMAN = {"ii": 2, "iii": 3, "iv": 4, "vi": 6, "vii": 7, "viii": 8, "ix": 9, "xi": 11, "xii": 12, "xiii": 13,
          "xiv": 14, "xv": 15, "xvi": 16, "xvii": 17, "xviii": 18, "xix": 19, "xx": 20}


def norm(word):
    """A word as the matcher compares it: lower case, no accents or punctuation (apostrophes dropped)."""
    w = unicodedata.normalize("NFKD", word)
    w = "".join(ch for ch in w if not unicodedata.combining(ch)).lower()
    w = w.replace("’", "'").replace("'", "")
    return re.sub(r"[^a-z0-9]", "", w)


_TOKEN = re.compile(r"[A-Za-z0-9À-ɏ'’]+(?:[-‐‑][A-Za-z0-9À-ɏ'’]+)*")


def text_words(text):
    """[(char_offset, spoken_word)]; a hyphenated word is split into its parts (each at its own offset), numbers and
    chapter numerals spelled out (all parts at the number's offset)."""
    out = []
    for m in _TOKEN.finditer(text):
        tok, start = m.group(0), m.start()
        for part in re.finditer(r"[^-‐‑]+", tok):
            p, off = part.group(0), start + part.start()
            n = norm(p)
            if not n:
                continue
            if n.isdigit():
                for w in number_words(int(n)):
                    out.append((off, w))
            else:
                out.append((off, n))
    return out


def chapter_words(book, chapter):
    """The chapter's spoken words in order: [(sentence_id, char, word, starts_sentence)]."""
    out = []
    for sid, text, _ in book.sentences(chapter):
        for i, (off, w) in enumerate(text_words(text)):
            out.append((sid, off, w, i == 0))
    return out


def hyp_words(text):
    """Recognised text -> normalised words (numbers spelled out)."""
    out = []
    for off, w in text_words(text):
        out.append(w)
    return out
