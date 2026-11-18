"""Experiment 2 (Step 44): CTC forced alignment of known text, as Reed would do it on the phone.

A CTC model gives, for every 40 ms of audio, a score for each word-piece (and for "blank" = nothing new). Forced
alignment finds the best path through those scores that spells exactly the known words in order (Viterbi). The text
given is a little longer than what is heard (Reed's sync map is only ~1 s exact), so the path may start at any word and
stop after any word; text outside the path gets no time.
"""
import time

import numpy as np

_cache = {}


def load(model_dir, threads):
    if model_dir in _cache:
        return _cache[model_dir]
    import onnxruntime as ort
    t0 = time.perf_counter()
    opts = ort.SessionOptions()
    opts.intra_op_num_threads = threads
    sess = ort.InferenceSession(f"{model_dir}/model.int8.onnx", opts, providers=["CPUExecutionProvider"])
    pieces = {}
    blank = None
    for line in open(f"{model_dir}/tokens.txt", encoding="utf-8"):
        sym, idx = line.rstrip("\n").rsplit(" ", 1)
        if sym == "<blk>":
            blank = int(idx)
        else:
            pieces[sym] = int(idx)
    _cache[model_dir] = (sess, pieces, blank, time.perf_counter() - t0)
    return _cache[model_dir]


def features(x):
    import kaldi_native_fbank as knf
    opts = knf.FbankOptions()
    opts.frame_opts.dither = 0
    opts.frame_opts.snip_edges = False
    opts.frame_opts.samp_freq = 16000
    opts.mel_opts.num_bins = 80
    fb = knf.OnlineFbank(opts)
    fb.accept_waveform(16000, (x * 32768).tolist())
    fb.input_finished()
    f = np.stack([fb.get_frame(i) for i in range(fb.num_frames_ready)])
    return ((f - f.mean(axis=0, keepdims=True)) / (f.std(axis=0, keepdims=True) + 1e-5)).astype(np.float32)


def logprobs(sess, x):
    f = features(x)[None].transpose(0, 2, 1)
    return sess.run(None, {"audio_signal": f, "length": np.array([f.shape[2]], dtype=np.int64)})[0][0]  # (T, V)


def tokenize(word, pieces):
    """Longest-match word-pieces for one word ('▁' marks a word start); None if it can't be spelled."""
    s, out, i = "▁" + word, [], 0
    while i < len(s):
        for j in range(len(s), i, -1):
            if s[i:j] in pieces:
                out.append(pieces[s[i:j]])
                i = j
                break
        else:
            return None
    return out


def viterbi(lp, tokens, word_of, word_first, blank):
    """CTC Viterbi over the extended sequence (blank, t1, blank, t2, …, blank), free start at any word and free end.
    Returns {word index: first frame of its first token}."""
    T = lp.shape[0]
    L = len(tokens)
    S = 2 * L + 1
    lab = np.full(S, blank)
    lab[1::2] = tokens
    NEG = -1e30
    can_skip = np.zeros(S, dtype=bool)  # s-2 -> s allowed (token after a blank, not the same token)
    for s in range(3, S, 2):
        can_skip[s] = lab[s] != lab[s - 2]
    # free start: any blank before a word's first token, or that first token itself
    start_ok = np.zeros(S, dtype=bool)
    for k in range(L):
        if word_first[k]:
            start_ok[2 * k] = start_ok[2 * k + 1] = True
    start_ok[S - 1] = True
    delta = np.where(start_ok, lp[0, lab], NEG)
    back = np.zeros((T, S), dtype=np.int8)  # 0 stay, 1 from s-1, 2 from s-2 (a fresh start only at t = 0)
    for t in range(1, T):
        stay = delta
        one = np.concatenate(([NEG], delta[:-1]))
        two = np.where(can_skip, np.concatenate(([NEG, NEG], delta[:-2])), NEG)
        stack = np.stack([stay, one, two])
        arg = np.argmax(stack, axis=0)
        delta = stack[arg, np.arange(S)] + lp[t, lab]
        back[t] = arg
    # free end: after any word's last token (or the blank after it)
    end_ok = np.zeros(S, dtype=bool)
    for k in range(L):
        if k == L - 1 or word_first[k + 1]:
            end_ok[2 * k + 1] = end_ok[2 * k + 2] = True
    s = int(np.argmax(np.where(end_ok, delta, NEG)))
    first = {}
    for t in range(T - 1, -1, -1):
        if s % 2 == 1:
            k = (s - 1) // 2
            if word_first[k]:
                first[word_of[k]] = t  # keeps overwriting back to the earliest frame of that token
        a = int(back[t, s])
        s = s - a if a in (1, 2) else s
    return first


def align(model_dir, x, known, threads):
    """known: [(sentence, char, word)] -> ({"sentence|char": ms in the clip}, seconds of work)."""
    sess, pieces, blank, _ = load(model_dir, threads)
    t0 = time.perf_counter()
    lp = logprobs(sess, x)
    tokens, word_of, word_first = [], [], []
    for wi, (_, _, w) in enumerate(known):
        tk = tokenize(w, pieces)
        if not tk:
            continue
        for i, t in enumerate(tk):
            tokens.append(t)
            word_of.append(wi)
            word_first.append(i == 0)
    first = viterbi(lp, tokens, word_of, word_first, blank)
    secs = time.perf_counter() - t0
    frame_ms = 40.0  # 10 ms features, subsampled 4x
    return {f"{known[wi][0]}|{known[wi][1]}": round(fr * frame_ms) for wi, fr in first.items()}, secs
