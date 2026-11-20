"""Step 46: reference numbers for the Kotlin speech code, from Experiment 2's 40 clips (all local, never in git).

    tools/experiment-2/.venv/bin/python -I tools/words/reference.py

For each clip in tools/experiment-2/work/bench/clips it writes, to testdata/words-ref/ (git-ignored):
  <id>.fb      the 80 log-mel features per 10 ms frame, exactly as sherpa-onnx 2.0.1 makes them for this NeMo model
               (settings read from its source: Hann window, no DC removal, pre-emphasis 0.97, librosa mel 0-8 kHz,
               log(x + 2^-24)), BEFORE the per-feature normalisation
  <id>.lp      the model's log-probabilities from those features (normalised per feature, NeMo style: mean, std with
               n-1, + 1e-5), (T, V) at 40 ms a frame
  <id>.vit     word index -> first frame, from Experiment 2's Viterbi on <id>.lp with Experiment 2's tokens (<id>.tok)
  <id>.sherpa  sherpa-onnx's own result for the clip: "token<TAB>seconds" per line
Binary files: int32 rows, int32 columns, then float32 values, little-endian.
"""
import glob
import os
import struct
import sys
import wave

import numpy as np

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
sys.path.insert(0, os.path.join(ROOT, "tools", "experiment-2"))  # -I leaves the script folders out
import ctc  # noqa: E402
import kaldi_native_fbank as knf  # noqa: E402
import sherpa_onnx  # noqa: E402

MODEL = os.path.join(ROOT, "tools", "experiment-2", "models", "sherpa-onnx-nemo-ctc-en-conformer-small")
BENCH = os.path.join(ROOT, "tools", "experiment-2", "work", "bench")
OUT = os.path.join(ROOT, "testdata", "words-ref")


def fbank(x):
    o = knf.FbankOptions()
    fo = o.frame_opts
    fo.dither = 0
    fo.snip_edges = False
    fo.samp_freq = 16000
    fo.window_type = "hann"
    fo.remove_dc_offset = False
    o.mel_opts.num_bins = 80
    o.mel_opts.low_freq = 0
    o.mel_opts.high_freq = 0
    o.mel_opts.is_librosa = True
    o.use_log_floor = False
    o.eps = float(np.finfo(np.float32).eps / 2)
    fb = knf.OnlineFbank(o)
    fb.accept_waveform(16000, x.tolist())
    fb.input_finished()
    return np.stack([fb.get_frame(i) for i in range(fb.num_frames_ready)]).astype(np.float32)


def normalise(f):
    return ((f - f.mean(0, keepdims=True)) / (f.std(0, ddof=1, keepdims=True) + 1e-5)).astype(np.float32)


def write(path, a):
    a = np.ascontiguousarray(a, dtype="<f4")
    with open(path, "wb") as fh:
        fh.write(struct.pack("<ii", *a.shape) + a.tobytes())


def main():
    os.makedirs(OUT, exist_ok=True)
    sess, pieces, blank, _ = ctc.load(MODEL, 2)
    rec = sherpa_onnx.OfflineRecognizer.from_nemo_ctc(
        model=f"{MODEL}/model.int8.onnx", tokens=f"{MODEL}/tokens.txt", num_threads=2)
    n = 0
    for wav_path in sorted(glob.glob(os.path.join(BENCH, "clips", "*.wav"))):
        cid = os.path.basename(wav_path)[:-4]
        w = wave.open(wav_path)
        x = np.frombuffer(w.readframes(w.getnframes()), dtype=np.int16).astype(np.float32) / 32768
        f = fbank(x)
        write(os.path.join(OUT, cid + ".fb"), f)
        g = normalise(f)
        lp = sess.run(None, {"audio_signal": g[None].transpose(0, 2, 1),
                             "length": np.array([g.shape[0]], dtype=np.int64)})[0][0]
        write(os.path.join(OUT, cid + ".lp"), lp)
        lines = open(os.path.join(BENCH, "ctc", cid + ".tok")).read().split("\n")
        tok_blank = int(lines[0])
        rows = [ln.split() for ln in lines[1:] if ln.strip()]
        tokens = [int(r[0]) for r in rows]
        word_of = [int(r[1]) for r in rows]
        first = [r[2] == "1" for r in rows]
        frames = ctc.viterbi(lp, tokens, word_of, first, tok_blank)
        open(os.path.join(OUT, cid + ".vit"), "w").write("".join(f"{k} {v}\n" for k, v in sorted(frames.items())))
        s = rec.create_stream()
        s.accept_waveform(16000, x)
        rec.decode_stream(s)
        r = s.result
        open(os.path.join(OUT, cid + ".sherpa"), "w").write(
            "".join(f"{t}\t{tm:.2f}\n" for t, tm in zip(r.tokens, r.timestamps)))
        n += 1
    print("ok", n, "clips ->", OUT)


if __name__ == "__main__":
    main()
