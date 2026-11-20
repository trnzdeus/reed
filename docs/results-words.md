# Word timings (Step 46)

The eye-flow sweep follows real word times found by the speech model (forced alignment: Reed knows the words, the model
finds when each one is spoken), instead of estimates spread by phoneme length. The look of the sweep doesn't change.
Sentence starts stay where the sync map puts them.

## 1. The engine switch (spike, 20 Nov 2026)
sherpa-onnx 2.0.1's Android library returns only the words it heard. Forced alignment needs the model's score for every
40 ms, and the library doesn't expose it. The official onnxruntime Java library (1.28.0) can't sit next to sherpa
either: sherpa's bundled `libonnxruntime.so` exports `OrtGetApiBase@VERS_1.28.2`, the Java bridge needs `VERS_1.28.0`,
and an app holds one file of that name. Terry chose to switch engines (docs/decisions.md).

**What was built:** the model's input in Kotlin (`Fbank`):
- **Settings:** taken from sherpa-onnx 2.0.1's source for NeMo models: a periodic Hann window, no DC removal,
  pre-emphasis 0.97, librosa mel filters 0–8 kHz, log(x + 2⁻²⁴), and NeMo's per-feature normalisation.
- **Readings:** the greedy reading (`CtcGreedy`, what sherpa does) and Experiment 2's Viterbi (`CtcAligner`).

**Checked on Experiment 2's 40 clips** (`SpeechReferenceTest`; references from `tools/words/reference.py`):

| check | result |
|---|---|
| features vs kaldi-native-fbank (Python, sherpa's settings) | largest difference 0.00024 |
| best piece per 40 ms frame vs Python (onnxruntime 1.32) | 99.3% of 15,000 frames the same |
| forced-alignment word starts vs Python | 98.6% on the same frame |
| words read vs sherpa-onnx's own result | 99.0% (1,622 of 1,639) the same; 98.5% of those at the same time |
| **emulator vs Mac (both onnxruntime 1.28.0)** | **15,000 of 15,000 frames, 1,637 of 1,637 words identical** |
| emulator speed (features + model, 10 min of sound) | 96× real time; model load 0.53 s |

- **The bar planned before the spike was "scores within 0.05 of Python".** It assumed the same onnxruntime version.
  Python's is 1.32, and the int8 model is computed slightly differently between versions, so a word-piece's peak
  sometimes lands one 40 ms frame later or earlier. The bars were set on the results instead (same piece ≥ 99% of
  frames, same word starts ≥ 98%, same words as sherpa ≥ 98%). Against those bars the check that matters most is the
  last row of the table: the app on the emulator gives exactly what the Mac tests compute.
- **Step 45's landmark numbers with the new engine:** all five books' clips were heard again by the Kotlin path
  (`HearClipsWithKotlin`) and fed to `RealBookLandmarksTest`. The before → after sentence-start percentages are
  identical on every book, known misses included. A book keeps 1–2 landmarks more or fewer. Clips shifted ±20 s on
  purpose: 1 more of 84–318 slips through on Dawnshard, The Call of the Wild and Pride and Prejudice (the open weakness
  part F works on).

## 2. Written BEFORE measuring word timings (20 Nov 2026)

### What is measured
- **The sweep word-start error:** how far the sweep's start of each word is from when the narrator says it.
  - The truth is the Whisper word starts in `testdata/<book>-aligner/words*.tsv` (Whisper − 110 ms, as since Step 40).
  - Every word except each sentence's first (that one is the sentence start, which this step doesn't move): the
    "following" figure of `RealChapters.wordErrors`.
  - Reported per book as the **median** and the **% of words within 100 ms** (new; also reported for "before").
- **Before:** today's sweep (phoneme lengths, clause anchors) on the same sentence starts.
- **After:** the sweep with the word times, on the same sentence starts. Words without a time keep today's estimate.
- **The books:**
  - Dawnshard: judged on its held-out set (`truth-heldout.tsv` + `words-heldout.tsv`); every setting is chosen on its
    tuning set only (`truth.tsv` + `words.tsv`).
  - Jekyll, The Call of the Wild, A Christmas Carol, Pride and Prejudice (`pp-aligner-41h`).
- **The Mac runs the app's own Kotlin path** (pieces → `Fbank` → onnxruntime 1.28 → `CtcAligner` → snap → sweep) on
  the books' audio, decoded to 16 kHz once per file.
- **Also reported:** the share of words timed, how often a sentence's first word starts more than 0.3 s from its
  sentence start, and the speed.

### The keep rule
- **Keep word timings only if EVERY book improves on BOTH figures:** a lower median AND a higher % within 100 ms.
- **Sentence starts unchanged:** the sync map isn't touched, so `RealBookAlignmentTest` and the landmark numbers must be
  identical.
- **If kept:** word-timing floors = the new numbers with a margin of 10 ms on the median and 3 points on the %.
- **If not kept:** the code stays, word timings are switched off, and this doc says why.

### Settings chosen on Dawnshard's tuning set only
- Snapping a word that follows a pause to the voice onset (on/off; the onset window, from Step 45's `onsetNear`).
- The overlap of the 15 s pieces and the sentence margin of the text window.
