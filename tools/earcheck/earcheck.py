"""Ear check: does the narrator start each sentence at Reed's saved time?

    python3 -I tools/earcheck/earcheck.py <clips folder> [--extra-names "Rysn, Lopen, ..."]

The clips folder comes from the on-phone helper EarCheckClips: every clip starts 2.0 s before a sentence's saved start.
1. Whisper (offline) transcribes each clip with word times, prompted with the book's character names.
2. Where are the sentence's first words heard? Whisper's word times run ~110 ms behind the real voice onset, so the
   time is refined with the loudness: the nearest point (to 1 ms) where quiet turns into voice.
3. Results that look more than 0.5 s off are re-checked by listening to part of the clip only (Whisper's first word
   of a clip is often stamped near 0 s, which looks "late" but isn't):
   - looks late: transcribe only the 2 s BEFORE Reed's time. Late only if the sentence's first words are heard there.
   - looks early: transcribe only FROM Reed's time. Early only if something else is heard first.
4. Prints the results per chapter and a short diagnosis of every miss. Writes nothing else (the folder is deleted
   afterwards by the caller).
"""
import argparse, csv, difflib, json, math, re, statistics, struct, subprocess, sys, wave
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))  # -I leaves the script's folder out
import wordtimes

MODEL = Path.home() / ".cache/whisper/ggml-base.en.bin"
WHISPER_DELAY_MS = 110
OFF_MS = 500
TAGS = ("said|asked|replied|whispered|shouted|called|muttered|answered|added|noted|exclaimed|cried|snapped|yelled|"
        "began|agreed|demanded|admitted|explained|continued|offered|murmured|growled|told|says|asks|repeated|insisted")
NUM = {"0": "zero", "1": "one", "2": "two", "3": "three", "4": "four", "5": "five", "6": "six", "7": "seven",
       "8": "eight", "9": "nine", "10": "ten", "11": "eleven", "12": "twelve", "13": "thirteen", "14": "fourteen",
       "15": "fifteen", "16": "sixteen", "17": "seventeen", "18": "eighteen", "19": "nineteen", "20": "twenty"}


def words(text):
    out = []
    for w in re.findall(r"[a-z0-9']+", text.lower().replace("’", "'").replace("-", " ")):
        w = w.strip("'")
        if w:
            out.append(NUM.get(w, w))
    return out


def same(a, b):
    return a == b or difflib.SequenceMatcher(None, a, b).ratio() >= (0.6 if min(len(a), len(b)) >= 3 else 0.75)


def whisper(files, prompt, dtw):
    files = [str(f) for f in files]
    for i in range(0, len(files), 60):
        cmd = ["whisper-cli", "-m", str(MODEL), "-np", "-t", "8", "--prompt", prompt]
        cmd += ["-ojf", "-nfa", "--dtw", "base.en"] if dtw else ["-oj"]
        for f in files[i:i + 60]:
            cmd += ["-f", f]
        subprocess.run(cmd, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)


def heard_words(json_file):
    """[(word, ms)] from a DTW transcript (pieces of one word joined)."""
    heard = []
    fresh = True  # the next piece starts a new word
    for seg in json.load(open(json_file, encoding="utf-8", errors="replace"))["transcription"]:
        for t in seg["tokens"]:
            if t["text"].startswith("[") or t.get("t_dtw", -1) < 0:
                continue
            if t["text"].startswith(" ") or not heard:
                fresh = True
            ws = words(t["text"])
            if not ws:
                continue  # punctuation only (an opening quote is often its own piece): the word after it is new
            if fresh:
                heard.append([ws[0], t["t_dtw"] * 10])
            else:
                heard[-1][0] += ws[0]
            fresh = False
    return [tuple(h) for h in heard]


def plain_words(json_file):
    return words(" ".join(s["text"] for s in json.load(open(json_file, encoding="utf-8", errors="replace"))["transcription"]))


def find_start(want, heard):
    """When the sentence's first words are heard (ms), the match nearest 2.0 s; None if not heard."""
    need = min(2, len(want))
    best = None
    for i in range(len(heard)):
        k, h = 0, i
        while k < len(want) and h < len(heard):
            if same(want[k], heard[h][0]):
                k += 1; h += 1
            elif h + 1 < len(heard) and k > 0 and same(want[k], heard[h + 1][0]):
                h += 1
            else:
                break
        start = i
        if k < need and len(want) >= 3 and i > 0:  # first word (often a name) misheard: match from the 2nd
            k, h = 1, i
            while k < len(want) and h < len(heard) and same(want[k], heard[h][0]):
                k += 1; h += 1
            k = k if k >= 3 else 0
            start = i - 1
        if k >= need:
            ms = heard[start][1]
            if best is None or abs(ms - 2000) < abs(best - 2000):
                best = ms
    return best


def contains(want, heard):
    want = want[:3]
    need = min(2, len(want))
    return any(sum(same(a, b) for a, b in zip(want, heard[i:i + len(want)])) >= need for i in range(len(heard)))


def loudness(wav_file, step=160):
    """dB per [step] samples (160 = 10 ms at 16 kHz)."""
    w = wave.open(str(wav_file))
    n = w.getnframes()
    data = struct.unpack(f"<{n}h", w.readframes(n))
    return [10 * math.log10(sum(x * x for x in data[i:i + step]) / step + 1e-9) - 90.3 for i in range(0, n - step, step)]


def fine_loudness(wav_file):
    """dB every 1 ms, each over the 5 ms around it (single milliseconds flicker with the voice's pitch)."""
    w = wave.open(str(wav_file))
    n = w.getnframes()
    data = struct.unpack(f"<{n}h", w.readframes(n))
    sq = [x * x for x in data]
    out = []
    for ms in range(0, n // 16 - 5):
        a = max(0, ms * 16 - 32)
        out.append(10 * math.log10(sum(sq[a:a + 80]) / 80 + 1e-9) - 90.3)
    return out


def onset_near(db, ms):
    """The nearest voice onset (quiet >= 80 ms, then voice) within 0.6 s of [ms], at 1 ms ([db] = fine_loudness), or None."""
    quiet = sorted(db)[len(db) // 5] + 10
    onsets, run = [], 0
    for i, d in enumerate(db):
        if d <= quiet:
            run += 1
        else:
            if run >= 80:
                onsets.append(i)
            run = 0
    near = [o for o in onsets if abs(o - ms) <= 600]
    return min(near, key=lambda o: abs(o - ms)) if near else None


def longest_quiet_near(db, ms, span=150):
    """The longest run of quiet frames (ms) within ±[span] ms of [ms]: is there a gap where the sentence really starts?"""
    quiet = sorted(db)[len(db) // 5] + 10
    lo, hi = max(0, (ms - span) // 10), min(len(db), (ms + span) // 10)
    best = run = 0
    for i in range(lo, hi):
        run = run + 1 if db[i] <= quiet else 0
        best = max(best, run)
    return best * 10


def diagnose(row):
    prev, text = row["previous"], row["text"]
    notes = []
    if re.search(rf"[,!?…—][”\"’']\s+(\S+\s+){{0,3}}({TAGS})\b[^”\"]*$", prev, re.I):
        notes.append("previous ends with a speech tag")
    if re.search(r"[!?][”\"’']\s*$", prev) and re.match(rf"\s*\S+(\s+\S+)?\s+({TAGS})\b", text, re.I):
        notes.append("starts with a tag after !\"/?\"")
    return ", ".join(notes) or "narration"


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("clips")
    ap.add_argument("--truth", help="also write the measured true starts (numbers only) to this file, for tuning")
    ap.add_argument("--word-truth", help="also write the word starts heard inside each clip's sentence (numbers only; Step 40)")
    ap.add_argument("--extra-names", default="Rysn, Lopen, Navani, Chiri-Chiri, Huio, Nikli, Cord, Rua")
    args = ap.parse_args()
    clips = Path(args.clips)
    rows = list(csv.DictReader(open(clips / "sentences.tsv"), delimiter="\t"))
    names = [n.strip() for n in args.extra_names.split(",") if n.strip()]
    if (clips / "names.txt").exists():
        names += [n.strip() for n in (clips / "names.txt").read_text().split(",") if n.strip() and n.strip() not in names]
    prompt = "Characters: " + ", ".join(names[:60]) + "."

    # 1. Full clips
    whisper([clips / r["clip"] for r in rows if not (clips / (r["clip"] + ".json")).exists()], prompt, dtw=True)

    # 2. Where the first words are heard, refined by the voice onset
    results = {}
    raw = {}  # Whisper's own first-word time - Reed's time (ms), no loudness involved
    for r in rows:
        j = clips / (r["clip"] + ".json")
        if not j.exists():
            results[r["clip"]] = ("unreadable", None); continue
        want = words(r["text"])[:4]
        ms = find_start(want, heard_words(j))
        if ms is None:
            results[r["clip"]] = ("not recognised", None); continue
        o = onset_near(fine_loudness(clips / r["clip"]), ms - WHISPER_DELAY_MS)
        raw[r["clip"]] = ms - 2000
        results[r["clip"]] = ("?", (o if o is not None else ms - WHISPER_DELAY_MS) - 2000)

    # 3. Re-check the ones that look off, by listening to part of the clip only
    parts = clips / "parts"; parts.mkdir(exist_ok=True)
    todo = []
    for r in rows:
        kind, err = results[r["clip"]]
        if err is None:
            continue
        if abs(err) <= OFF_MS:
            results[r["clip"]] = ("correct", err); continue
        w = wave.open(str(clips / r["clip"]))
        if err < 0:
            frames = w.readframes(int(16000 * 1.95)); name = "before_" + r["clip"]
        else:
            w.readframes(16000 * 2); frames = w.readframes(16000 * 4); name = "after_" + r["clip"]
        o = wave.open(str(parts / name), "wb"); o.setnchannels(1); o.setsampwidth(2); o.setframerate(16000)
        o.writeframes(frames); o.close()
        todo.append((r, err, parts / name))
    whisper([p for _, _, p in todo], prompt, dtw=False)
    for r, err, p in todo:
        heard = plain_words(str(p) + ".json") if Path(str(p) + ".json").exists() else []
        want = words(r["text"])
        if err < 0:
            results[r["clip"]] = ("late", err) if contains(want, heard) else ("correct", None)
        else:
            right = bool(heard) and same(want[0], heard[0])
            results[r["clip"]] = ("correct", None) if right else ("early", err)

    if args.truth:
        with open(args.truth, "w") as out:
            out.write("audio_chapter\tsentence\treed_ms\ttrue_ms\tkind\n")
            for r in rows:
                kind, err = results[r["clip"]]
                if err is not None and kind in ("correct", "early", "late"):
                    out.write(f"{r['audio_chapter']}\t{r['sentence']}\t{r['start_ms']}\t{int(r['start_ms']) + err}\t{kind}\n")

    if args.word_truth:
        n = 0
        with open(args.word_truth, "w") as out:
            out.write("audio_chapter\tsentence\tchar\ttrue_ms\n")
            for r in rows:
                j = clips / (r["clip"] + ".json")
                if not j.exists():
                    continue
                want = wordtimes.word_spans(r["text"])
                clip_start = int(r["start_ms"]) - 2000
                for k, ms in wordtimes.match(want, wordtimes.heard_words(j)):
                    out.write(f"{r['audio_chapter']}\t{r['sentence']}\t{want[k][1]}\t{clip_start + ms}\n"); n += 1
        print(f"{n} word starts written to {args.word_truth}")

    # 4. Report
    kinds = ["correct", "early", "late", "not recognised", "unreadable"]
    def line(label, rs):
        c = {k: sum(results[r["clip"]][0] == k for r in rs) for k in kinds}
        rec = c["correct"] + c["early"] + c["late"]
        pct = f"{100 * c['correct'] / rec:.0f}%" if rec else "-"
        print(f"{label:16} {len(rs):4} checked  {rec:4} recognised  correct {c['correct']:4} ({pct:>4})  "
              f"early {c['early']:3}  late {c['late']:3}  not recognised {c['not recognised'] + c['unreadable']:3}")
    by = {}
    for r in rows:
        by.setdefault(r["audio_chapter"], []).append(r)
    for ch, rs in by.items():
        line(f"audio chapter {ch}", rs)
    line("ALL", rows)
    exact = [abs(e) for k, e in results.values() if k == "correct" and e is not None]
    if exact:
        within = lambda lim: f"{100 * sum(e <= lim for e in exact) / len(exact):.0f}%"
        print(f"correct ones, measured precisely: {len(exact)}; gap to the voice onset: median {statistics.median(exact):.0f} ms; "
              f"within 10 ms {within(10)}, 25 ms {within(25)}, 50 ms {within(50)}, 100 ms {within(100)}")
        signed = [e for k, e in results.values() if k == "correct" and e is not None]
        print(f"  signed (+ = the voice starts after Reed's time): median {statistics.median(signed):+.0f} ms")
        whisper_only = [raw[c] for c, (k, e) in results.items() if k == "correct" and e is not None and c in raw]
        print(f"  independent check, Whisper's first-word time minus Reed's time (Whisper runs ~110 ms late): "
              f"median {statistics.median(whisper_only):+.0f} ms")
    print("\nMisses (diagnosis: what kind of boundary; longest quiet gap where the sentence really starts):")
    for r in rows:
        kind, err = results[r["clip"]]
        if kind in ("early", "late"):
            db = loudness(clips / r["clip"])
            gap = longest_quiet_near(db, 2000 + err)
            mine = longest_quiet_near(db, 2000, span=60)
            print(f"  {kind:5} {err:+6} ms  {r['sentence']:>7}  {diagnose(r):38}  gap at true start {gap:3} ms, "
                  f"at Reed's time {mine:3} ms")


if __name__ == "__main__":
    main()
