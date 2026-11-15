#!/usr/bin/env python3
"""
Builds Reed's built-in dictionary (Step 34): one compact SQLite file that ships inside the app, so looking a word up
never needs the internet. Run on the Mac:

    python3 tools/build-dictionary.py            # downloads (once) into tools/dictionary-src/, then builds
    python3 tools/build-dictionary.py --offline  # builds from the downloads already there
    python3 tools/build-dictionary.py --fetch-only  # only downloads (the Mac tests read cmudict.dict; Step 40)

Sources (the raw downloads stay out of git, see .gitignore):
  * Open English WordNet, latest release (CC BY 4.0): headwords, their irregular forms, part of speech, definitions.
  * The CMU Pronouncing Dictionary (BSD-style licence): ARPAbet phonemes, also kept for Milestone 8.

Output: data/src/main/assets/dictionary/dictionary.db with the tables
  lemma(id, word)                      single-word headwords, lowercase
  sense(lemma_id, rank, pos, definition_id)   at most 3 per headword
  definition(id, text)                 short definitions, each stored once
  exception(form, lemma_id)            irregular forms: mice -> mouse, went -> go
  phonemes(word, arpabet)              CMUdict's first pronunciation of each word
  meta(key, value)                     where it all came from
"""
import gzip
import json
import os
import re
import sqlite3
import subprocess
import sys
import urllib.error
import urllib.request
import xml.etree.ElementTree as ET
import zipfile
from datetime import date

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = os.path.join(ROOT, "tools", "dictionary-src")
OUT = os.path.join(ROOT, "data", "src", "main", "assets", "dictionary", "dictionary.db")
CMUDICT = "https://raw.githubusercontent.com/cmusphinx/cmudict/master/cmudict.dict"
CMUDICT_LICENSE = "https://raw.githubusercontent.com/cmusphinx/cmudict/master/LICENSE"
OEWN_RELEASES = "https://api.github.com/repos/globalwordnet/english-wordnet/releases/latest"

MAX_SENSES = 3
MAX_DEFINITION = 160  # characters; longer definitions are cut at a clause boundary
POS_ORDER = {"n": 0, "v": 1, "a": 2, "s": 2, "r": 3}
WORD = re.compile(r"^[a-z][a-z'\-]*$")  # single words only (no spaces, digits or symbols)


def fetch(url, path):
    if os.path.exists(path):
        return
    print("Downloading", url)
    req = urllib.request.Request(url, headers={"User-Agent": "reed-dictionary-build"})
    with urllib.request.urlopen(req) as r, open(path + ".part", "wb") as f:
        f.write(r.read())
    os.rename(path + ".part", path)


def download(offline):
    os.makedirs(SRC, exist_ok=True)
    version_file = os.path.join(SRC, "oewn-version.json")
    if not offline:
        try:
            req = urllib.request.Request(OEWN_RELEASES, headers={"User-Agent": "reed-dictionary-build"})
            with urllib.request.urlopen(req) as r:
                release = json.load(r)
        except urllib.error.HTTPError:
            # GitHub limits anonymous questions; the signed-in GitHub command line tool (gh) isn't limited the same way
            out = subprocess.run(["gh", "api", "repos/globalwordnet/english-wordnet/releases/latest"], capture_output=True, check=True)
            release = json.loads(out.stdout)
        asset = next(a for a in release["assets"] if re.fullmatch(r"english-wordnet-\d{4}\.xml\.gz", a["name"]))
        with open(version_file, "w") as f:
            json.dump({"tag": release["tag_name"], "name": asset["name"], "url": asset["browser_download_url"]}, f)
        fetch(asset["browser_download_url"], os.path.join(SRC, asset["name"]))
        fetch(CMUDICT, os.path.join(SRC, "cmudict.dict"))
        fetch(CMUDICT_LICENSE, os.path.join(SRC, "cmudict-LICENSE"))
    with open(version_file) as f:
        return json.load(f)


def short(text):
    """A definition short enough for the card: cut long ones at '; ' (WordNet joins alternatives that way)."""
    text = re.sub(r"\s+", " ", text).strip()
    while len(text) > MAX_DEFINITION and "; " in text:
        text = text.rsplit("; ", 1)[0]
    return text


def read_wordnet(path):
    """headword -> list of (pos, synset id) in WordNet's own order; irregular form -> headwords; synset -> definition."""
    entries = {}
    forms = {}
    definitions = {}
    with gzip.open(path) as f:
        for _, el in ET.iterparse(f, events=("end",)):
            if el.tag == "LexicalEntry":
                lemma = el.find("Lemma")
                written = lemma.get("writtenForm")
                word = written.lower()
                pos = lemma.get("partOfSpeech")
                if WORD.match(word):
                    senses = [s.get("synset") for s in el.findall("Sense")]
                    # A name or a capitalised use ("Light" for the Quakers) comes after the word's ordinary meanings
                    capital = written != word
                    entries.setdefault(word, []).extend((pos, s, capital) for s in senses)
                    for form in el.findall("Form"):
                        w = form.get("writtenForm").lower()
                        if WORD.match(w) and w != word:
                            forms.setdefault(w, set()).add(word)
                el.clear()
            elif el.tag == "Synset":
                d = el.find("Definition")
                if d is not None and d.text:
                    definitions[el.get("id")] = short(d.text)
                el.clear()
    return entries, forms, definitions


def pick_senses(senses):
    """
    At most 3: the first sense of each part of speech first (so "warp" shows the noun and the verb), the part of speech
    with far the most senses (5×) leading (WordNet has no word frequencies; many more senses usually means the commoner
    use: "see" starts with the verb, not the bishop's seat), else nouns first ("storm" starts with the weather), then the
    rest in WordNet's order.
    """
    ordinary = [(pos, synset) for pos, synset, capital in senses if not capital]
    senses = ordinary or [(pos, synset) for pos, synset, _ in senses]  # capitalised meanings only if there's nothing else
    count = {}
    for pos, _ in senses:
        p = "a" if pos == "s" else pos
        count[p] = count.get(p, 0) + 1
    firsts, rest, seen_pos = [], [], set()
    for pos, synset in senses:
        p = "a" if pos == "s" else pos
        (rest if p in seen_pos else firsts).append((p, synset))
        seen_pos.add(p)
    def weight(p):  # a part of speech needs five times the senses of the usual order's ones to go ahead of them
        return count[p] / 5 ** POS_ORDER.get(p, 9)

    firsts.sort(key=lambda s: (-weight(s[0]), POS_ORDER.get(s[0], 9)))
    rest.sort(key=lambda s: (-weight(s[0]), POS_ORDER.get(s[0], 9)))  # stable: WordNet's order within each
    return (firsts + rest)[:MAX_SENSES]


def read_cmudict(path):
    phonemes = {}
    with open(path, encoding="utf-8") as f:
        for line in f:
            line = line.split("#", 1)[0].strip()
            if not line:
                continue
            word, *ph = line.split()
            if "(" in word:
                continue  # alternative pronunciations ("word(2)"): keep the first only
            if WORD.match(word):
                phonemes[word] = " ".join(ph)
    return phonemes


def build(version):
    oewn = os.path.join(SRC, version["name"])
    entries, forms, definitions = read_wordnet(oewn)
    phonemes = read_cmudict(os.path.join(SRC, "cmudict.dict"))
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    if os.path.exists(OUT):
        os.remove(OUT)
    db = sqlite3.connect(OUT)
    db.executescript(
        """
        PRAGMA page_size = 4096;
        CREATE TABLE lemma (id INTEGER PRIMARY KEY, word TEXT NOT NULL UNIQUE);
        CREATE TABLE definition (id INTEGER PRIMARY KEY, text TEXT NOT NULL);
        CREATE TABLE sense (lemma_id INTEGER NOT NULL, rank INTEGER NOT NULL, pos TEXT NOT NULL, definition_id INTEGER NOT NULL,
                            PRIMARY KEY (lemma_id, rank)) WITHOUT ROWID;
        CREATE TABLE exception (form TEXT NOT NULL, lemma_id INTEGER NOT NULL, PRIMARY KEY (form, lemma_id)) WITHOUT ROWID;
        CREATE TABLE phonemes (word TEXT PRIMARY KEY, arpabet TEXT NOT NULL) WITHOUT ROWID;
        CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT NOT NULL) WITHOUT ROWID;
        """
    )
    lemma_ids = {}
    definition_ids = {}
    for word in sorted(entries):
        chosen = [(p, definitions[s]) for p, s in pick_senses(entries[word]) if s in definitions]
        if not chosen:
            continue
        lemma_id = len(lemma_ids) + 1
        lemma_ids[word] = lemma_id
        db.execute("INSERT INTO lemma VALUES (?, ?)", (lemma_id, word))
        for rank, (pos, text) in enumerate(chosen):
            if text not in definition_ids:
                definition_ids[text] = len(definition_ids) + 1
                db.execute("INSERT INTO definition VALUES (?, ?)", (definition_ids[text], text))
            db.execute("INSERT INTO sense VALUES (?, ?, ?, ?)", (lemma_id, rank, pos, definition_ids[text]))
    exceptions = 0
    for form, lemmas in forms.items():
        for lemma in lemmas:
            if lemma in lemma_ids:
                db.execute("INSERT OR IGNORE INTO exception VALUES (?, ?)", (form, lemma_ids[lemma]))
                exceptions += 1
    db.executemany("INSERT INTO phonemes VALUES (?, ?)", sorted(phonemes.items()))
    meta = {
        "version": "1",
        "built": date.today().isoformat(),
        "oewn": f"Open English WordNet {version['tag']} ({version['name']})",
        "oewn_licence": "CC BY 4.0, https://creativecommons.org/licenses/by/4.0/",
        "cmudict": "CMU Pronouncing Dictionary (cmusphinx/cmudict, master)",
        "cmudict_licence": "BSD-style (see assets/licenses/cmudict-LICENSE.txt)",
    }
    db.executemany("INSERT INTO meta VALUES (?, ?)", meta.items())
    db.commit()
    db.execute("VACUUM")
    db.close()
    # The app copies the database out of the APK once per version; this short fingerprint is that version
    import hashlib
    with open(OUT, "rb") as f:
        fingerprint = hashlib.sha256(f.read()).hexdigest()[:12]
    with open(os.path.join(os.path.dirname(OUT), "version.txt"), "w") as f:
        f.write(fingerprint + "\n")
    size = os.path.getsize(OUT)
    zipped = os.path.join(SRC, "dictionary.db.zip")
    with zipfile.ZipFile(zipped, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as z:
        z.write(OUT, "dictionary.db")
    print(f"headwords {len(lemma_ids)}, definitions {len(definition_ids)}, irregular forms {exceptions}, pronunciations {len(phonemes)}")
    print(f"database {size / 1e6:.1f} MB, zipped (what it adds to the app download) {os.path.getsize(zipped) / 1e6:.1f} MB")


if __name__ == "__main__":
    version = download(offline="--offline" in sys.argv)
    if "--fetch-only" not in sys.argv:
        build(version)
