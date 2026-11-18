"""Experiment 2 (Step 44): run one speech engine on every clip (test + calibration), in two modes.

    tools/experiment-2/.venv/bin/python -I tools/experiment-2/run_engines.py <engine>

Engines: whisper-tiny.en-q8_0, whisper-base.en-q8_0 (… -q5_1), vosk-small, moonshine-tiny, moonshine-base, ctc-<name>.
Mode 1, recognise: the clip alone, nothing known -> words with start times (ms in the clip) -> work/out/<engine>/<id>.json
Mode 2, align: the clip + its known sentences -> a start time per text word -> work/out/<engine>/align/<id>.json
Times are the engines' own; score.py takes off each engine's constant delay (calibration clips only).
Everything written holds book text: it stays in work/ (git-ignored).
"""
import json
import os
import re
import resource
import subprocess
import sys
import time
import wave

import numpy as np

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))  # -I leaves the script's own folder out
from books import all_books, hyp_words, text_words  # noqa: E402
from score import local_align  # noqa: E402

HERE = os.path.dirname(os.path.abspath(__file__))
WORK = os.path.join(HERE, "work")
MODELS = os.path.join(HERE, "models")
BOOKS = {b.key: b for b in all_books()}
CLIPS = json.load(open(os.path.join(WORK, "clips.json")))
THREADS = 4


def wav(cid):
    with wave.open(os.path.join(WORK, "clips", cid + ".wav")) as w:
        return np.frombuffer(w.readframes(w.getnframes()), dtype="<i2").astype(np.float32) / 32768.0


def known_text(c):
    """[(sentence, char, word)] of the clip's known sentences (see clips.clip_sentences)."""
    book = BOOKS[c["book"]]
    text = {s: t for s, t, _ in book.sentences(c["chapter"])}
    return [(s, off, w) for s in c["sentences"] for off, w in text_words(text[s])]


def split_words(pieces):
    """[(raw text, start ms or None)] -> [{"w", "start"}] normalised; a piece giving several words shares its time."""
    out = []
    for raw, start in pieces:
        for w in hyp_words(raw):
            out.append({"w": w, "start": start})
    return out


def times_from_match(words, known):
    """Recognised words (with times) matched to the known text: the time of each matched text word."""
    hyp = [w["w"] for w in words]
    _, pairs, _ = local_align(hyp, [w for _, _, w in known])
    times = {}
    for i, j, _ in pairs:
        if words[i]["start"] is not None:
            s, off, _ = known[j]
            times.setdefault(f"{s}|{off}", words[i]["start"])
    return times


# ---- whisper.cpp (CPU only, -ng, so its Mac speed compares with the other engines) ------------------------------------------------------------------------------------------------
def whisper_run(model, cid, prompt=None):
    out = os.path.join(WORK, "tmp", f"w-{cid}")
    dtw = model.split("-")[0]  # tiny.en / base.en
    cmd = ["/usr/bin/time", "-l", "whisper-cli", "-m", os.path.join(MODELS, "whisper", f"ggml-{model}.bin"),
           "-f", os.path.join(WORK, "clips", cid + ".wav"), "-t", str(THREADS), "-ojf", "-of", out, "-nfa", "-ng", "--dtw", dtw]  # -ng: CPU only, like the phone
    if prompt:
        cmd += ["--prompt", prompt]
    for attempt in range(4):  # retries: on the GPU a run sometimes ended without its timings (now CPU only)
        p = subprocess.run(cmd, capture_output=True, text=True)
        err = p.stderr
        if "total time" in err:
            break
    if "total time" not in err:
        raise RuntimeError(f"whisper-cli failed 4 times on {cid}: exit {p.returncode}\n{err[-800:]}")
    load = float(re.search(r"load time =\s+([\d.]+) ms", err).group(1))
    total = float(re.search(r"total time =\s+([\d.]+) ms", err).group(1))
    rss = int(re.search(r"(\d+)\s+maximum resident set size", err).group(1))
    d = json.load(open(out + ".json"))
    pieces, cur = [], None
    for seg in d["transcription"]:
        for t in seg["tokens"]:
            txt = t["text"]
            if txt.startswith("[_") or txt.startswith("<|"):
                continue
            ms = t.get("t_dtw", -1) * 10 if t.get("t_dtw", -1) >= 0 else t["offsets"]["from"]
            if txt.startswith(" ") or cur is None:
                if cur:
                    pieces.append(tuple(cur))
                cur = [txt.strip(), ms]
            else:
                cur[0] += txt
    if cur:
        pieces.append(tuple(cur))
    return split_words(pieces), (total - load) / 1000, load / 1000, rss / 1e6


# ---- Vosk -------------------------------------------------------------------------------------------------------
_vosk = {}


def vosk_run(cid, grammar=None):
    import vosk
    vosk.SetLogLevel(-1)
    if "model" not in _vosk:
        t0 = time.perf_counter()
        _vosk["model"] = vosk.Model(os.path.join(MODELS, "vosk-model-small-en-us-0.15"))
        _vosk["load"] = time.perf_counter() - t0
    model = _vosk["model"]
    t0 = time.perf_counter()
    rec = vosk.KaldiRecognizer(model, 16000, json.dumps(grammar + ["[unk]"])) if grammar else vosk.KaldiRecognizer(model, 16000)
    rec.SetWords(True)
    audio = (wav(cid) * 32767).astype("<i2").tobytes()
    results = []
    for i in range(0, len(audio), 8000):
        if rec.AcceptWaveform(audio[i:i + 8000]):
            results.append(json.loads(rec.Result()))
    results.append(json.loads(rec.FinalResult()))
    secs = time.perf_counter() - t0
    pieces = [(w["word"], round(w["start"] * 1000)) for r in results for w in r.get("result", []) if w["word"] != "[unk]"]
    return split_words(pieces), secs, _vosk["load"], resource.getrusage(resource.RUSAGE_SELF).ru_maxrss / 1e6


# ---- sherpa-onnx (Moonshine, CTC) ------------------------------------------------------------------------------
_sherpa = {}
DIRS = {"moonshine-tiny": "sherpa-onnx-moonshine-tiny-en-quantized-2026-02-27",
        "moonshine-base": "sherpa-onnx-moonshine-base-en-quantized-2026-02-27",
        "ctc-conformer-small": "sherpa-onnx-nemo-ctc-en-conformer-small"}


def sherpa_recognizer(engine):
    import sherpa_onnx
    if engine in _sherpa:
        return _sherpa[engine]
    t0 = time.perf_counter()
    d = os.path.join(MODELS, DIRS[engine])
    if engine.startswith("moonshine-"):  # the 2026 packages are Moonshine v2: one encoder, one merged decoder
        rec = sherpa_onnx.OfflineRecognizer.from_moonshine_v2(
            encoder=os.path.join(d, "encoder_model.ort"), decoder=os.path.join(d, "decoder_model_merged.ort"),
            tokens=os.path.join(d, "tokens.txt"), num_threads=THREADS)
    else:
        rec = sherpa_onnx.OfflineRecognizer.from_nemo_ctc(model=os.path.join(d, "model.int8.onnx"),
                                                           tokens=os.path.join(d, "tokens.txt"), num_threads=THREADS)
    _sherpa[engine] = (rec, time.perf_counter() - t0)
    return _sherpa[engine]


def sherpa_run(engine, cid):
    rec, load = sherpa_recognizer(engine)
    t0 = time.perf_counter()
    s = rec.create_stream()
    s.accept_waveform(16000, wav(cid))
    rec.decode_stream(s)
    secs = time.perf_counter() - t0
    r = s.result
    if getattr(r, "timestamps", None) and len(r.timestamps) == len(r.tokens):
        pieces, cur = [], None
        for tok, ts in zip(r.tokens, r.timestamps):
            if tok.startswith("▁") or tok.startswith(" ") or cur is None:
                if cur:
                    pieces.append(tuple(cur))
                cur = [tok.lstrip("▁ "), round(ts * 1000)]
            else:
                cur[0] += tok
        if cur:
            pieces.append(tuple(cur))
        words = split_words(pieces)
    else:  # no word times (Moonshine): spread over the voiced stretch by letters (docs/experiment-2-speech.md)
        words = spread(split_words([(r.text, None)]), wav(cid))
    return words, secs, load, resource.getrusage(resource.RUSAGE_SELF).ru_maxrss / 1e6


def spread(words, x):
    frame = 160
    n = len(x) // frame
    db = 10 * np.log10(np.maximum(np.mean(x[:n * frame].reshape(n, frame) ** 2, axis=1), 1e-10))
    lo, hi = np.percentile(db, 10), np.percentile(db, 90)
    voiced = np.where(db > lo + 0.25 * (hi - lo))[0]
    if not len(voiced) or not words:
        return words
    a, b = voiced[0] * 10, voiced[-1] * 10
    total = sum(len(w["w"]) for w in words)
    acc = 0
    for w in words:
        w["start"] = round(a + (b - a) * acc / total)
        acc += len(w["w"])
    return words


# ---- CTC forced alignment (onnxruntime) -------------------------------------------------------------------------
def ctc_align(engine, c):
    import ctc
    return ctc.align(os.path.join(MODELS, DIRS[engine]), wav(c["id"]), known_text(c), THREADS)


def run(engine):
    out = os.path.join(WORK, "out", engine)
    os.makedirs(os.path.join(out, "align"), exist_ok=True)
    os.makedirs(os.path.join(WORK, "tmp"), exist_ok=True)
    stats = []
    for c in CLIPS:
        known = known_text(c)
        if engine.startswith("whisper-"):
            model = engine[len("whisper-"):]
            words, secs, load, rss = whisper_run(model, c["id"])
            # align: prompted with the known text (Whisper's prompt is the text BEFORE; it biases the words), then matched
            prompt = " ".join(t for s, t, _ in BOOKS[c["book"]].sentences(c["chapter"]) if s in c["sentences"])
            pw, psecs, _, _ = whisper_run(model, c["id"], prompt=prompt[:800])  # the prompt holds ~224 tokens
            align = dict(times=times_from_match(pw, known), secs=psecs)
        elif engine == "vosk-small":
            words, secs, load, rss = vosk_run(c["id"])
            gw, gsecs, _, _ = vosk_run(c["id"], grammar=[" ".join(w for _, _, w in known)])
            align = dict(times=times_from_match(gw, known), secs=gsecs)
        elif engine.startswith("moonshine-"):
            words, secs, load, rss = sherpa_run(engine, c["id"])
            align = None  # no word times: "can't"
        elif engine.startswith("ctc-"):
            words, secs, load, rss = sherpa_run(engine, c["id"])
            times, asecs = ctc_align(engine, c)
            align = dict(times=times, secs=asecs)
        else:
            raise SystemExit("unknown engine " + engine)
        json.dump(dict(words=words, secs=secs, load_s=load, rss_mb=rss), open(os.path.join(out, c["id"] + ".json"), "w"))
        if align is not None:
            json.dump(align, open(os.path.join(out, "align", c["id"] + ".json"), "w"))
        stats.append((secs, load, rss, align["secs"] if align else None))
        print(f"{c['id']:14} {len(words):3} words  {15 / secs:6.1f}x" + (f"  align {15 / align['secs']:6.1f}x" if align else ""),
              flush=True)
    speeds = sorted(15 / s for s, _, _, _ in stats)
    al = sorted(15 / a for _, _, _, a in stats if a)
    pressure = subprocess.run(["memory_pressure"], capture_output=True, text=True).stdout.strip().splitlines()[-1]
    swap = subprocess.run(["sysctl", "-n", "vm.swapusage"], capture_output=True, text=True).stdout.strip()
    summary = dict(engine=engine, median_recognise_speed=speeds[len(speeds) // 2],
                   median_align_speed=al[len(al) // 2] if al else None, load_s=max(l for _, l, _, _ in stats),
                   peak_rss_mb=max(r for _, _, r, _ in stats), threads=THREADS, mac_memory=pressure, mac_swap=swap)
    json.dump(summary, open(os.path.join(out, "summary.json"), "w"), indent=1)
    print(json.dumps(summary, indent=1))


if __name__ == "__main__":
    run(sys.argv[1])
