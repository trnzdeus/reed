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

## 3. Results (measured 20–21 Nov 2026, after everything above was written down)
The part above (sections 1 and 2) is unchanged since it was written: its first bytes still match the checksum in
`~/.reed-keep/step46-preregistered.sha256`, whose length is in `step46-preregistered.bytes`.

### Settings, chosen on Dawnshard's tuning set only (`RealBookWordsTest.tuneOnDawnshardsTuningSet`)
| setting | median | within 100 ms |
|---|---|---|
| before (the estimate) | 232 ms | 21.9% |
| snap after a pause, margin 1 sentence | 47 ms | 90.0% |
| snap after a pause, margin 2 | 47 ms | 90.0% |
| **no snap, margin 1** (chosen) | **40 ms** | **90.4%** |
| no snap, margin 2 | 40 ms | 90.4% |

Pieces of 15 s overlapping by 2 s. Snapping to the voice onset made it worse here. The Whisper truth is itself Whisper's
own time minus 110 ms, not snapped, so the raw CTC time agrees with it better. Margin 2 changed nothing.

### Before → after, the five books (Mac, the app's Kotlin path on each chapter's 16 kHz sound)
| book | before: median / within 100 ms | after: median / within 100 ms | words timed |
|---|---|---|---|
| **Dawnshard held-out** (judged) | 246 ms / 19.9% | **40 ms / 89.1%** | 99.8% |
| Dawnshard tuning set | 232 ms / 21.9% | 40 ms / 90.4% | 99.8% |
| Jekyll | 367 ms / 14.7% | **50 ms / 88.6%** | 99.8% |
| The Call of the Wild | 279 ms / 18.3% | **30 ms / 89.4%** | 99.7% |
| A Christmas Carol | 259 ms / 19.5% | **50 ms / 93.4%** | 100.0% |
| Pride and Prejudice | 233 ms / 23.3% | **50 ms / 90.3%** | 99.2% |

- **The keep rule passes:** every book has a lower median AND a higher share within 100 ms. Word timings are kept
  (`ReedApplication.WORDS_ON`).
- **Sentence starts unchanged:** the sync map isn't touched by the word pass. `RealBookAlignmentTest` and the landmark
  numbers are identical (all Mac tests pass with the same figures).
- **Floors** (in `RealBookWordsTest`, run with `REED_WORDS=1`): each book's median + 10 ms and its % within 100 ms − 3
  points.
- **Words not timed** (0.2–0.8%): words the model's word-pieces can't spell (24 in all, e.g. odd spellings), and words
  where a piece's best path started late or ended early. Those keep the estimate between their timed neighbours.
- **Mac speed:** 87–88× real time (features + onnxruntime + alignment, 2 threads).

### C. How often a sentence's first word starts more than 0.3 s from its sentence start (logged only, for Step 47)
| book | sentences with a timed first word | first word > 0.3 s away |
|---|---|---|
| Dawnshard | 5,657 | 446 (7.9%) |
| Jekyll | 1,117 | 81 (7.3%) |
| The Call of the Wild | 1,680 | 168 (10.0%) |
| A Christmas Carol | 1,776 | 55 (3.1%) |
| Pride and Prejudice | 5,865 | 437 (7.5%) |

These are places where the word pass and the sync map disagree about a sentence's start. Some of them are the
pause-rhythm misses (the sync map is right for ~94–97% of sentences within 0.5 s); others are a word the model put
late. Step 47 can test using the first word's time as a sentence start, judged on the sentence-start keys.

### F. The ±20 s weakness: a 4th landmark filter, tried and NOT kept
Every heard word of a landmark clip was checked against the sound: its start shouldn't be inside a pause, and a gap of
600 ms+ between heard words should hold a pause. A clip is rejected when fewer than a set share of its checks agree.

| share required | Dawnshard tuning | shifted ±20 s clips still used (Dawnshard) | any book's landmark number lower? |
|---|---|---|---|
| off (today) | 95.9% | 24 / 24 of 190 | |
| 60% | 95.9% | 17 / 21 | no |
| 70% | 95.9% | 7 / 11 | A Christmas Carol 97.3 → 96.9 |
| **80%** (chosen on the tuning set) | **95.9%** | **2 / 4** | **A Christmas Carol 97.3 → 96.8** |
| 90% | 95.7% | 0 / 1 | Dawnshard tuning, The Call of the Wild, Carol, P&P |

- **Why 80% was chosen:** it is the strictest share that costs nothing on Dawnshard's tuning set. On all five books it
  removes most shifted clips: Jekyll 17 / 7 → 3 / 4, The Call of the Wild 19 / 14 → 7 / 6, Carol 11 / 10 → 1 / 3,
  P&P 54 / 27 → 26 / 15.
- **Why it isn't kept:** it lowers A Christmas Carol's landmark number by 0.5 points, and the rule was "kept only if no
  book's landmark number drops". So it stays in the code, switched off (`Landmarks.Settings.minWordAgreement = 0`).
- **Terry's decision (21 Nov):** leave it off. It's a candidate for a later redesign (for instance, judging a clip by
  how its pause pattern lines up as a whole), tuned on Dawnshard's tuning set only and judged at the final re-test.
  60% would pass the rule, but choosing it after seeing Carol's result would be tuning on a book that isn't the tuning set.

## 4. On the emulator (Pixel_8 AVD, debug build, 20–21 Nov 2026)
**Reed's data:** database v26 → v27 on the real install (first installed 4 Nov; the integrity and foreign-key checks
pass). Dawnshard's place (chapter 10, sentence 311, 4,837,100 ms), settings, Timing, bookmarks, highlights, notes and
"Narrator is here" correction are identical to the copy taken before v27 (`~/.reed-keep/pre-v27`), and so is its sync
map (the word pass never writes it). Its files are untouched (dated 4 Nov). Its 24 chapters got word times in the
background (55,965 words).

**Tests:** data 109 and app 79 emulator tests pass (9 on-request tools skipped), including the migration 26 → 27 and
"the app opening a v26 database".

### Speed (the Mac's memory checked before every run: pressure normal, no swapping)
| run | speed | bar (Terry, 20–21 Nov) |
|---|---|---|
| burst, Carol (MP3), emulator freshly booted | **33.8×** | target 12×, minimum 4× |
| burst, Dawnshard (M4B), freshly booted | **28.4×** | |
| the 6 bursts in the playback check (the real app, its own queue) | ~30× (180 s in ~6 s each) | |
| burst, after ~35 min of continuous heavy work | 5.9× | above the minimum, below the target |
| background pass in the real app (on screen, its own queue): Carol 4, 1, 3; Dawnshard 7–24 | **17–33×** | minimum 4× |
| background pass run by the timing tool (app not on screen): Carol 2 | 4.5× | |
| background pass run by the timing tool (app not on screen): Dawnshard 5 | **3.3×** | **below the 4× minimum** |

- **Bursts:** at first they decoded one piece at a time and ran at 2.3–3.3×. Now a batch's pieces are decoded with up to
  4 decoders at once (2 for background work, as the normal sync does), and a burst gives the model 4 threads.
- **Speed swings with the emulator's state.** The same work was 4–6× slower after 10–30 minutes of continuous load
  (the emulator then used ~1 GB of its own swap; the Mac showed no pressure and no heat warning).
- **The background pass was fast in the real app** (17–33×) **but slow when the timing tool ran it with Reed not on
  screen** (3.3–4.5×). Off screen is how most background preparing happens (charging, screen off), so this is a phone
  item. If the phones are slow too, the word pass could use normal thread priority while charging.

### How often a burst is needed (the playback check, the real app with its queue running normally)
- **Playing a new chapter from its start:** the chapter's sync (35×), its landmark pass, then **one** burst covering the
  first 3 min at the playhead (6 s). The background pass then timed the rest of the chapter in 23 s. No further burst in
  5 minutes of listening.
- **Starting in the middle of an untimed chapter:** one burst after its landmarks.
- **A seek forward into an untimed stretch:** the background pass paused at once, one burst at the new place (6 s), and
  the background pass carried on.
- **At 3× after a seek:** one burst; the background pass finished the chapter 71 s later.
- So a burst follows each jump (a new chapter, a seek) once. In these checks it never had to repeat during normal
  listening, because the background pass outruns playback.

### Playback checks (screenshots and logcat)
- **Seek, 3× speed, a 15-minute sleep timer (it paused playback when it ran out), playing on into the next chapter, and a
  chapter change during a burst** (the burst stopped: "you moved"; the background pass resumed). No audio underrun and
  no skipped frames logged.
- **The highlight** at 3×: the current sentence tinted, the sweep part way through it, and the page following into the
  next chapter. No jump when word times arrived: a sentence keeps the timing it started with.
- **Found and fixed:** asking for a burst before the chapter's landmark pass was done stopped that landmark pass every
  15 s (it restarted 14 times in 3 minutes). Now a burst waits until the chapter is ready for word times. A queue test
  (`theChapterPlayingGetsItsLandmarksThenABurstNotALoopOfStops`) fails without the fix and passes with it.

### Memory (Reed's process, PSS, every second; debug build)
| | target | measured |
|---|---|---|
| **just playing** (queue idle) | ≤ 250 MB | **217 MB** (median; at most 228) |
| **playing while background word passes run** | peaks ≤ 400 MB, a few seconds | median 213 MB, **at most 360 MB**; every stretch above 300 MB lasted ≤ 4 s |

"Just playing" is ~50 MB above Step 45's 166 MB: native memory is 72 MB (was 43). onnxruntime keeps part of its
memory after the model is closed, and its library is larger. That is still under the 250 MB target. A later trim could
switch off onnxruntime's memory arena or release its environment when idle.
