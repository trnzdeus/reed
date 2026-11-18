# Experiment 2: an on-device speech model (Step 44)

**Question:** can ONE engine + model, running on the phone, do both jobs Reed needs next?
- **Landmarks** (CLAUDE.md "Step 4"): listen to a ~15 s clip, find the words in the chapter's text, and get an exact
  "you are here" point. Landmarks are filtered by order and speaking speed.
- **Word timings** (CLAUDE.md "Step 5", item 2): fit the known sentences to the audio (forced alignment), word by word.

Like Experiment 1, this step only measures. Reed's app code and data are not changed. The harness is in
`tools/experiment-2/`. Clips, models and anything with book text stay in its git-ignored `work/` and `models/` folders.

## Written BEFORE measuring (18 Nov 2026)

### Pass bars (the owner's, unchanged)
| measure | bar |
|---|---|
| Landmarks: correct position (within 1 s of the key) | ≥ 80% of clips |
| Landmarks: wrong, after the order and speaking-speed filters | ≤ 1% |
| Word timings (forced alignment of the clip's known text): median word-start error | ≤ 100 ms (≤ 50 ms = great) |
| Word timings: share within 150 ms | ≥ 80% |
| Speed on the arm64 emulator: word alignment | ≥ 12× real time (playback up to 3×, the phone ~4× slower) |
| Speed on the arm64 emulator: landmarks | ≥ 4× real time |
| Size added to the app (model + arm64 native libraries) | ≤ 100 MB |
| Peak memory | ≤ 300 MB |
| Model load on the emulator | ≤ 2 s |
| 16 KB pages | the native libraries load on a 16 KB-page emulator image (or pass Android's alignment check) |
| Licence | code AND weights allow shipping in a free app; any credit Reed must show is noted |

The Mac's numbers are noted too, but the speed bars are judged on the emulator. Speed = seconds of audio ÷ seconds of
work, measured after the model has loaded. The Mac's memory pressure and swap are written down with every timing.

### Exactly how each measure is counted
**Landmarks**
1. **Recognising:** the engine hears the 15 s clip on its own (16 kHz mono). It knows nothing about the book.
2. **Words:** the recognised words and the chapter's text are compared as plain words:
   - lower case;
   - no accents or punctuation;
   - numbers spelled out;
   - hyphenated words split.
3. **Matching:** a fuzzy local alignment (Smith-Waterman) of the recognised words against the WHOLE chapter's words.
   - Scoring: an exact word +2; a close spelling +1 (words of 4+ letters, ≥ 75% similar); a wrong word −1; a skipped word −1.
   - It is accepted only if:
     - its score is ≥ 8;
     - its score is ≥ 1.5 × the best match that starts more than 50 words away;
     - it contains a run of at least 3 exactly matched words.
4. **The landmark:** the middle word of the longest exact run. It is reported as (sentence ID, character, time). The
   time is the engine's start time for that word, minus the engine's constant delay (below).
   - An engine without word times (Moonshine) spreads its words over the clip's voiced stretch (first voice onset to
     last voice end, found from loudness), in proportion to their letters.
5. **The truth for that text position:**
   - the measured word start, if that word is in the key;
   - otherwise a straight-line estimate between the nearest measured word or sentence starts before and after it, if
     both are within 10 s;
   - otherwise "can't score", which counts as NOT correct and is listed.
6. **The result:**
   - **correct:** within 1,000 ms;
   - **wrong:** an accepted landmark more than 1,000 ms off;
   - **none:** no landmark (the clip isn't correct, but it isn't wrong either).
7. **Filters** (as Step 45 would use them). Each landmark is checked against:
   - its chapter's start (audio start, first word);
   - its chapter's end;
   - any other landmark in the same chapter.

   With w words and d seconds between them, both directions must give:
   - the right order;
   - w / 320 min ≤ d ≤ w / 75 min + 60 s, i.e. Reed's 75–320 words-per-minute "sync unsure" range, with 60 s allowed
     for a LibriVox notice or credits.

   A landmark that fails is dropped.
8. **Decoys:** each clip is also matched against a chapter it is NOT from (the next measured chapter of the same book,
   or the previous one for the last). Any decoy landmark that survives the filters is wrong. So the "≤ 1% wrong" bar is
   counted over 80 tries (40 real + 40 decoys), and only 0 wrong passes.
   - 40 or 80 tries can only show this roughly: 0 of 80 still allows a true rate of a few percent. Step 45 must
     re-check it over whole books.

**Word timings**
1. **The known text:** the clip's sentences, from the last measured sentence that starts before the clip to the first
   measured one after it. That's a little more text than is heard, as Reed's own sync map would give.
2. **The engine's answer:** a start time for each text word it places in the clip.
   - CTC models: true forced alignment (Viterbi).
   - Vosk and whisper.cpp: recognising with the clip's words given as a grammar or prompt, then their word times
     matched to the text.
   - Moonshine has no word times: "can't".
3. **Scored against** every measured word start inside the clip (0.3–14.7 s).
   - **error** = engine − key;
   - **median:** the median of the absolute errors of the words it timed;
   - **within 150 ms:** the share of ALL measured words, so a word left untimed counts as outside;
   - **coverage:** the share of measured words it timed.
4. **The fuzzy truth:**
   - The word key is Whisper base.en's word times − 110 ms, which is itself fuzzy by ~20–50 ms, and it favours
     whisper.cpp (the same model family). So each engine is also scored on a second key: each measured sentence's
     start, snapped to the voice onset by loudness (judged by sound, not by Whisper), against the engine's time for
     that sentence's first word.
   - The key's own spread is estimated by comparing the two keys where they measure the same instant (a sentence's
     first word), and reported next to the results.
   - Pass or fail is judged on the raw numbers against the word key, never softened by that spread.
5. **The constant delay:** each engine's median signed error on the 5 calibration clips (never among the 40), for its
   landmark times and alignment times separately. It is taken off before scoring. This is the same as the ear check's
   fixed −110 ms for Whisper; nothing else is tuned.

**Recognition quality** (for information): the share of recognised words that land in the accepted match as exact
words.

### The test clips (chosen by `tools/experiment-2/clips.py`, seed 44, before any engine ran)
**The rule:**
- **8 clips of 15 s per book:**
  - **Dawnshard:** 4 from Michael Kramer's chapters and 4 from Kate Reading's (audio chapters 3, 6, 10, 14, 16, 18 are
    Kramer's), each group's chapters taken evenly.
  - **Other books:** clip i sits at (i + 0.5) / 8 of the book's measured audio.
- **Only chapters with ≥ 10 measured sentences** (credits and acknowledgments are left out).
- **Clip 1 of each book is a chapter start:** it begins 3 s before the chapter's first measured sentence, or at the
  first valid sentence near it.
- **The other clips** start 1.5 s before a measured sentence within 3 min of their place. Among the valid starts, in
  seeded order, the first that adds a tag the book doesn't have yet wins.
- **A valid clip:**
  - at least 2 measured sentence starts and 15 measured word starts;
  - for Dawnshard, 1 and 5. Its key is one sentence a minute, so it shows landmarks well but word timings only thinly.
- **5 calibration clips,** one per book, at least 2 minutes from every test clip.
- **Keys:**
  - Dawnshard: its tuning and held-out ear-check keys together. This experiment tunes nothing on them except each
    engine's constant delay, which comes from the calibration clips.
  - The other books: their full transcript keys (the `*-aligner/truth.tsv`, `words.tsv`).
- **Dawnshard's MP3 copy runs 23 ms ahead of the key's (M4B) timeline.** This was measured by matching the app's
  exported loudness against the MP3 at 1 ms shifts (chapters 5 and 21), and it is corrected for.
- **Each clip was cut** by decoding its file from the start, which is exact even in the variable-bitrate MP3.

The tags are rough, found from each clip's text:
- **dialogue:** quote marks;
- **names:** capitalised words inside a sentence;
- **made-up words:** Dawnshard words of 4+ letters that aren't in CMUdict;
- **room noise:** the three un-muted LibriVox recordings;
- **chapter start.**

Dawnshard-1 is a chapter start 24 s in, because the chapter heading itself has no measured words.

| clip | book | audio chapter | starts at (book time) | measured sentences / words | tags |
|---|---|---|---|---|---|
| dawnshard-1 | Dawnshard | 4 | 0:14:28.5 | 2 / 15 | Kate Reading, chapter start, made-up words, names |
| dawnshard-2 | Dawnshard | 3 | 0:08:35.3 | 2 / 14 | Michael Kramer, dialogue, made-up words, names |
| dawnshard-3 | Dawnshard | 10 | 2:37:49.0 | 1 / 6 | Michael Kramer, dialogue, names |
| dawnshard-4 | Dawnshard | 14 | 4:20:24.2 | 1 / 14 | Michael Kramer, dialogue, made-up words, names |
| dawnshard-5 | Dawnshard | 18 | 5:14:09.1 | 2 / 6 | Michael Kramer, dialogue, made-up words, names |
| dawnshard-6 | Dawnshard | 11 | 2:56:37.5 | 2 / 10 | Kate Reading, dialogue, made-up words, names |
| dawnshard-7 | Dawnshard | 17 | 4:54:29.5 | 3 / 13 | Kate Reading, dialogue, made-up words, names |
| dawnshard-8 | Dawnshard | 23 | 6:56:29.8 | 1 / 6 | Kate Reading, made-up words, names |
| dawnshard-c1 (calibration) | Dawnshard | 12 | 3:36:17.3 | 2 / 10 | dialogue, made-up words, names |
| jekyll-1 | Jekyll and Hyde | 0 | 0:00:58.4 | 2 / 39 | chapter start |
| jekyll-2 | Jekyll and Hyde | 1 | 0:29:24.8 | 3 / 29 | dialogue, names |
| jekyll-3 | Jekyll and Hyde | 4 | 0:53:03.5 | 2 / 48 | dialogue, names |
| jekyll-4 | Jekyll and Hyde | 6 | 1:12:37.8 | 4 / 35 | dialogue, names |
| jekyll-5 | Jekyll and Hyde | 7 | 1:37:22.3 | 2 / 35 |  |
| jekyll-6 | Jekyll and Hyde | 8 | 1:54:16.8 | 2 / 37 |  |
| jekyll-7 | Jekyll and Hyde | 9 | 2:18:25.8 | 3 / 35 | names |
| jekyll-8 | Jekyll and Hyde | 9 | 2:41:21.6 | 2 / 44 | names |
| jekyll-c1 (calibration) | Jekyll and Hyde | 7 | 1:25:45.9 | 3 / 48 | dialogue, names |
| cotw-1 | The Call of the Wild | 0 | 0:01:02.6 | 2 / 31 | chapter start, names, room-noise |
| cotw-2 | The Call of the Wild | 1 | 0:37:33.4 | 2 / 38 | names, room-noise |
| cotw-3 | The Call of the Wild | 2 | 1:05:18.1 | 2 / 28 | names, room-noise |
| cotw-4 | The Call of the Wild | 3 | 1:36:13.7 | 2 / 37 | dialogue, names, room-noise |
| cotw-5 | The Call of the Wild | 4 | 1:57:35.3 | 2 / 40 | names, room-noise |
| cotw-6 | The Call of the Wild | 5 | 2:25:54.4 | 2 / 29 | names, room-noise |
| cotw-7 | The Call of the Wild | 6 | 2:53:19.1 | 2 / 35 | names, room-noise |
| cotw-8 | The Call of the Wild | 6 | 3:21:44.6 | 2 / 28 | names, room-noise |
| cotw-c1 (calibration) | The Call of the Wild | 4 | 1:46:11.6 | 2 / 24 | names, room-noise |
| carol-1 | A Christmas Carol | 0 | 0:00:40.3 | 5 / 28 | chapter start, room-noise |
| carol-2 | A Christmas Carol | 0 | 0:29:56.3 | 4 / 40 | dialogue, names, room-noise |
| carol-3 | A Christmas Carol | 1 | 0:50:38.3 | 3 / 47 | dialogue, names, room-noise |
| carol-4 | A Christmas Carol | 1 | 1:08:01.8 | 3 / 43 | names, room-noise |
| carol-5 | A Christmas Carol | 2 | 1:27:34.8 | 2 / 49 | dialogue, names, room-noise |
| carol-6 | A Christmas Carol | 2 | 1:46:40.6 | 2 / 46 | names, room-noise |
| carol-7 | A Christmas Carol | 3 | 2:06:32.6 | 5 / 34 | dialogue, names, room-noise |
| carol-8 | A Christmas Carol | 4 | 2:26:53.0 | 4 / 45 | dialogue, names, room-noise |
| carol-c1 (calibration) | A Christmas Carol | 2 | 1:19:46.8 | 2 / 35 | names, room-noise |
| pp-1 | Pride and Prejudice | 5 | 0:29:10.1 | 2 / 45 | chapter start, names, room-noise |
| pp-2 | Pride and Prejudice | 15 | 2:02:59.0 | 2 / 31 | dialogue, names, room-noise |
| pp-3 | Pride and Prejudice | 20 | 3:21:01.8 | 3 / 38 | dialogue, names, room-noise |
| pp-4 | Pride and Prejudice | 29 | 4:45:20.0 | 2 / 55 | dialogue, names, room-noise |
| pp-5 | Pride and Prejudice | 37 | 6:02:25.7 | 3 / 41 | names, room-noise |
| pp-6 | Pride and Prejudice | 44 | 7:23:09.2 | 2 / 52 | names, room-noise |
| pp-7 | Pride and Prejudice | 50 | 8:46:50.5 | 2 / 57 | dialogue, names, room-noise |
| pp-8 | Pride and Prejudice | 56 | 10:05:40.5 | 3 / 52 | names, room-noise |
| pp-c1 (calibration) | Pride and Prejudice | 33 | 5:20:27.0 | 2 / 43 | dialogue, names, room-noise |

## Results (measured 18 Nov 2026, after everything above was written down)

### Changes made while measuring
The part above "Results" is byte for byte what was written before any engine ran: SHA-256 `87cf3c08…720d44`, taken at
18:00, and `clips.py` is unchanged (`c445c800…`). Since then `books.py` has had one change, item 1 below.

Each of these applies to every engine alike:
1. **A fault in the existing keys:**
   - In 4 sentences out of all five books' keys (94 of ~194,000 word rows; one in Pride and Prejudice clip pp-1), Whisper's
     whole-file transcript had collapsed: every word stamped at the same instant.
   - Those words and their sentence starts are left out (`books.py`). pp-1 is then scored by the straight-line rule.
2. **"Within 10 s"** in the truth rule is coded as "the measured points before and after are at most 20 s apart".
3. **whisper.cpp runs on the CPU (`-ng`), like the other engines.** On the Mac's GPU, runs sometimes ended without
   output.
   - Even on the CPU, tiny.en q8_0 **aborted (exit −6) on clip cotw-8 every time**, 4 tries out of 4. Only its first 23
     clips are scored.
4. **Speed on the emulator** is the median of 3 runs per clip. The forced alignment's time = sherpa-onnx's own pass of
   the model over 30 s of audio (features + model, as the alignment needs) + the Kotlin Viterbi on that clip's scores.
   - The Kotlin Viterbi picked **exactly the same frames as the Mac's Python on all 40 clips**, in ≤ 10 ms.

### The table
**Landmarks** are out of 40 clips; "wrong" is out of 80 tries (40 real + 40 decoys).
- **Word timings:** the word key is Whisper's word starts, the onset key is sentence starts judged by sound.
- **Emulator:** the Pixel_8 AVD (16 KB pages, 4 cores, 4 GB), cold-booted, 4 threads.
- **Mac:** M-series, 4 threads, CPU.

| measure | bar | **Conformer-CTC small** (sherpa-onnx) | **Vosk small** | Moonshine tiny (sherpa-onnx) | whisper.cpp base.en q5_1 | whisper.cpp tiny.en q5_1 | base.en q8_0 | tiny.en q8_0 |
|---|---|---|---|---|---|---|---|---|
| Landmarks correct | ≥ 80% | **95.0%** (38/40) | **92.5%** (37) | 77.5% (31) ✗ | 95.0% (38) | 92.5% (37) | 95.0% (38) | 87.0% (20 of 23 run) |
| Wrong before the filters | | 0/80 | 0/80 | 6/80 | 0/80 | 0/80 | 0/80 | 0/46 |
| Wrong after the filters | ≤ 1% | **0** | **0** | 6 ✗ | 0 | 0 | 0 | 0 |
| Recognised words in the match, exact | | 94% | 87% | 93% | 95% | 92% | 94% | 93% |
| Word timings: words timed | | 99.7% | 99.8% | can't (no times) | 74.6% | 73.2% | 67.5% | 79.2% |
| Median word-start error (word key) | ≤ 100 ms | **37 ms** | **46 ms** | – | 14 ms* | 48 ms | 14 ms* | 54 ms |
| Within 150 ms (word key) | ≥ 80% | **96.6%** | **94.9%** | – | 71.7% ✗ | 63.3% ✗ | 62.8% ✗ | 68.2% ✗ |
| Within 50 ms (word key) | (great) | 67.0% | 55.0% | – | 68.7% | 38.2% | 60.7% | 37.3% |
| Sentence starts: median (onset key) | | 70 ms (68 early) | 30 ms | – | 58 ms | 120 ms | 53 ms | 117 ms |
| Sentence starts within 150 ms (onset key) | | 95.9% | 95.9% | – | 52.6% | – | – | – |
| Constant delay (calibration), landmarks / alignment | | +31 / +16 ms | +11 / −10 ms | −54 / – | +111 / +101 ms | +281 / +300 ms | +99 / +101 ms | +276 / +301 ms |
| Mac speed: landmarks / alignment (15 s) | | 117× / 218× | 15.5× / 190× | 113× / – | 11.5× / 13.2× | 15.9× / 20.9× | 9.9× / 10.6× | – (crashed) |
| **Emulator: alignment of 30 s** | ≥ 12× | **91×** (12.7× while the Mac swapped 9 GB) | **114×** (grammar, 15 s) | not run | not run | | | |
| **Emulator: landmarks (15 s)** | ≥ 4× | **112–116×** (14.5× while swapping) | **14.8×** (13.4× while swapping) | | | | | |
| Model load (emulator) | ≤ 2 s | **0.43–0.53 s** (3.5 s on 1 thread while swapping) | **0.31–0.34 s** | 0.23 s (Mac) | 0.04 s (Mac) | | | |
| Peak memory: whole bench process | ≤ 300 MB | 362 MB landmarks only; **462 MB** with the 30 s pass ✗ | 348 MB ✗ | 378 MB (Mac, Python) | 508 MB (Mac) | | | |
| … of which the engine (peak − empty app, 112–116 MB) | | 247 MB; 348 MB with 30 s | 232 MB | | | | | |
| Size added (arm64 libraries + model) | ≤ 100 MB | **73 MB** (`libonnxruntime.so` 22.2 + `libsherpa-onnx-jni.so` 4.6 + model 46.4) | **78 MB** (`libvosk.so` 10.0 + JNA 0.2 + model 68 on disk, 40 zipped) | 42 MB model + 27 MB libraries | 57 MB model + own NDK build | 31 MB + build | 78 MB + build | 42 MB + build |
| 16 KB pages | load + check | **✓** ran on the 16 KB image; every `.so` LOAD aligned 16384; `zipalign -c -P 16` passes | **✓** same | ✓ (same libraries as CTC) | needs our own NDK r28+ build (no official Android library) | | | |
| Licence: code / weights | free app OK | Apache-2.0 / **CC-BY-4.0** (NVIDIA, `stt_en_conformer_ctc_small`; credit needed, and say it is quantised) | Apache-2.0 / Apache-2.0 | Apache-2.0 / MIT (English models MIT since Aug 2026) | MIT / MIT (OpenAI) | | | |

\* whisper.cpp base.en is the same model family that made the word key, so its 14 ms is partly the key agreeing with
itself (see "the fuzzy truth"). On the onset key it is 53–58 ms, and it leaves a quarter to a third of the words untimed.

**Mac memory and swap** at the timings (Mac: 16 GB): free 31–45%, swap used 6.2–9.2 GB. The emulator runs (bench-mem
notes):
- **first Vosk and CTC runs:** 32–43% free, 8.9–9.1 GB swap;
- **the repeats:** 32–40% free, 7.1–7.2 GB swap.

**The key's own spread** (Whisper's word start vs the onset-snapped sentence start for the same 74 first words): median
45 ms apart (Whisper 26 ms earlier). So medians under ~45 ms are at the limit of what these keys can tell.

**Per book** (landmarks correct; word timings median / within 150 ms):

| book | Conformer-CTC | Vosk |
|---|---|---|
| Dawnshard (two narrators, made-up words) | 6/8; 46 ms / 94.9% | 5/8; 57 ms / 88.6% |
| Jekyll | 8/8; 40 / 96.2% | 8/8; 51 / 93.8% |
| The Call of the Wild (room noise) | 8/8; 37 / 93.8% | 8/8; 45 / 91.4% |
| A Christmas Carol (room noise) | 8/8; 36 / 99.4% | 8/8; 39 / 98.8% |
| Pride and Prejudice (room noise) | 8/8; 37 / 96.9% | 8/8; 45 / 96.2% |

Every landmark either engine missed is a Dawnshard clip its sparse key can't score (no measured word within the rule's
reach), never a wrong one.

### What each pass bar showed
- **Landmarks ≥ 80%:** passed by Conformer-CTC, Vosk and every whisper.cpp model.
  - Moonshine tiny fails (77.5%). It has no word times, so spreading its words over the clip puts six landmarks
    1.1–1.4 s off, and the filters can't catch an error that small.
- **Wrong ≤ 1%:** 0 of 80 for every engine with word times.
  - Not one decoy (a clip matched against the wrong chapter) was even accepted, because the uniqueness rule refused
    them all before the filters.
  - So the filters were never tested by a real wrong match here (see Surprises).
- **Word timings ≤ 100 ms and ≥ 80% within 150 ms:**
  - **Conformer-CTC (37 ms, 96.6%) and Vosk (46 ms, 94.9%) pass.**
  - whisper.cpp fails: when it is given the text as a prompt, it still drops or rewrites a quarter or more of the words.
  - Moonshine can't time words at all.
- **Speed:**
  - **Conformer-CTC** passes widely on the emulator when the Mac isn't swapping hard: 91× for alignment (bar 12×) and
    112× for landmarks (bar 4×). With 9 GB swapped it only just passes alignment (12.7×).
  - **Vosk** passes both: 14.8× for landmarks (it doesn't use more than one core), 114× for grammar alignment.
- **Size ≤ 100 MB:** both pass (73 and 78 MB).
- **Peak memory ≤ 300 MB: NOT passed as written.**
  - The bench process peaked at 348 MB (Vosk), 362 MB (CTC landmarks only) and 462 MB (CTC with a 30 s pass).
  - An empty Android app is already ~115 MB of that, so the engine itself added 232 / 247 / 348 MB.
  - Aligning 15 s windows instead of 30 s keeps CTC near its landmarks-only peak.
- **Model load ≤ 2 s:** both pass (0.3–0.5 s). The one 3.5 s load was a single-thread run while the Mac swapped.
- **16 KB pages:** both pass, on the 16 KB-page emulator image itself and by Android's alignment check.
- **Licence:** all allow a free app.
  - **Conformer-CTC's weights are CC-BY-4.0:** Reed must credit NVIDIA's `stt_en_conformer_ctc_small` and its licence,
    and say it was quantised (int8).
  - Vosk and its model are Apache-2.0 (keep the notice). Moonshine (English) and Whisper are MIT.

### Failures and surprises
- **The emulator's speed follows the Mac's swap, not the engine's settings.** The same CTC run went from 14.5× (9 GB swap)
  to 112× (7.2 GB). One-thread and two-thread runs swung the same way within a run. Vosk barely moved (13.4× → 14.8×)
  because it uses one core. The phone round must time it for real (checklist).
- **Moonshine's sentences are excellent, but it has no clock.** Its words are 93% exact, as good as the others, but
  without word times it can't place a landmark to within 1 s or time words.
- **whisper.cpp aborts on one clip with tiny.en q8_0, every time.** With a text prompt it still rewrites words, so it can't
  serve as a forced aligner. And there is no official Android library: Reed would have to build and maintain its own
  native build.
- **CTC puts sentence starts ~68 ms early** right after a pause (the onset key), while its other words sit within ~37 ms.
  It's consistent, so it can be corrected: snap to the voice onset, as Reed's aligner already does. Vosk's sentence starts
  are tighter (30 ms, 80% within 50 ms).
- **Vosk's grammar mode drops words it doesn't know** ("Ignoring word missing in vocabulary": Dawnshard's names, "Darcys",
  "gentlemanlike"). So for a fantasy book its "alignment" can't time exactly the words Reed most needs anchors for.
  Conformer-CTC spells any word from word-pieces, so it timed 99.7% of the words, including Dawnshard's.
- **The existing keys have a rare fault:** Whisper's transcript sometimes collapses to one time stamp (4 sentences). It's
  harmless for Reed's floors so far, but worth knowing for future keys: `transcript_truth.py` could refuse such stretches.
- **Not one decoy was accepted,** so 40 + 40 tries can't show that the order and speed filters work. Step 45 must test them
  on purpose (e.g. clips from a repeated passage, or a different book).
- **sherpa-onnx gained a forced aligner on 16 Nov 2026** (Montreal Forced Aligner models, English 49.5 MB, CC-BY-4.0). It
  is not in the released Android library (v2.0.1) yet, so it couldn't be tested. It's worth a look once released, but it
  aligns only and can't do landmarks.
- **Android's built-in recognizer is still out.** `EXTRA_AUDIO_SOURCE` (feeding it a file) exists only from Android 13
  (the Redmi is on 12), and the docs say the recognizer may ignore it and open the microphone instead. Offline use and
  word timings depend on the phone maker's recognizer service.

### Recommendation
**sherpa-onnx with NVIDIA's Conformer-CTC small (int8): one engine and one model for both jobs.**
- **The best landmarks:** 95%, 0 wrong.
- **The best word timings:** 37 ms median and 96.6% within 150 ms on the word key. It is true forced alignment, so
  every known word gets a time, including made-up names.
- **The fastest** on the emulator, and the smallest add (73 MB).
- **16 KB-aligned** in the official release.
- **Licences:** Apache-2.0 and CC-BY-4.0.

Vosk is a sound second choice: it passes everything Conformer-CTC passes, and it is steadier when the CPU is busy. But
it can't time words outside its vocabulary, and its sentence starts are its only clear advantage.

**Not passed and still open: peak memory.** It must be brought under 300 MB in Reed's own process, or the bar
reconsidered with the owner.

### What Step 45 (landmarks in Reed) would need
1. **The engine:** sherpa-onnx v2.0.1, the release AAR (not on Maven Central; JitPack or a local copy).
   - Ship only `libsherpa-onnx-jni.so` + `libonnxruntime.so` (leave out the c-api and cxx-api libraries).
   - Don't add a second onnxruntime (it would clash).
2. **The model** (46 MB): bundled, or a one-time copy from the app's assets. Nothing is downloaded, as CLAUDE.md requires.
   - The credit text goes in Settings → About: NVIDIA, the model's name, CC-BY-4.0, "quantised to int8".
3. **Matching:** the harness's rules, moved into `:sync-engine` (pure Kotlin) with unit tests:
   - the Smith-Waterman match;
   - the uniqueness rule (≥ 8 and ≥ 1.5 × the next best match);
   - landmark = the middle of the longest exact run.
4. **Landmarks:**
   - Saved in the existing `landmarks` table with source "auto".
   - Filtered by order and speaking speed against the chapter's limits, the user's own "Narrator is here" landmarks and
     each other. Test the filters on purpose with wrong matches (repeated passages).
   - Used as anchors exactly like "Narrator is here" (Step 38).
5. **Word timings (Milestone 8):**
   - The Viterbi (`speechbench/Viterbi.kt`, checked equal to the Mac's) on 15 s windows to keep memory down.
   - Sentence starts snapped to the voice onset (the 68 ms lean).
   - Each engine's constant delay measured once, as here.
6. **Memory first:** measure Reed's own process with the model loaded on the emulator before building on it.
   - Try sherpa's options (one recognizer kept alive; onnxruntime's memory arena off).
   - Load the model only while listening; release it when the book closes.
7. **Threads:** 2 on the phones (the CPU also plays audio and draws the page); time 2 vs 4 in the phone round.
8. **Logs:** the per-clip timings, so the phone round can compare with the numbers here.

### How to run it again
```
tools/experiment-2/.venv/bin/python -I tools/experiment-2/clips.py          # the clips (fixed seed; local only)
tools/experiment-2/.venv/bin/python -I tools/experiment-2/run_engines.py ctc-conformer-small   # or vosk-small, …
tools/experiment-2/.venv/bin/python -I tools/experiment-2/score.py          # the table's numbers
tools/experiment-2/.venv/bin/python -I tools/experiment-2/bench_files.py    # files for the emulator bench
./gradlew -p tools/experiment-2/speechbench :app:assembleRelease            # the bench app (ANDROID_HOME set)
```

**Models**, into `tools/experiment-2/models/` (git-ignored):
- `vosk-model-small-en-us-0.15` from alphacephei.com/vosk/models;
- `sherpa-onnx-nemo-ctc-en-conformer-small` and `sherpa-onnx-moonshine-tiny-en-quantized-2026-02-27` from the
  sherpa-onnx `asr-models` release;
- `ggml-{tiny,base}.en-{q5_1,q8_0}.bin` from huggingface.co/ggerganov/whisper.cpp;
- the sherpa-onnx v2.0.1 AAR into `speechbench/libs/`.

**On the emulator:**
1. Install the bench (`adb install`, package `com.trnzdeus.reed.speechbench`).
2. Start it once, so it creates its own folder; files pushed into a folder adb made itself are invisible to the app.
3. Push `work/bench/*` and the models into `/sdcard/Android/data/com.trnzdeus.reed.speechbench/files/`.
4. Run `am start -n com.trnzdeus.reed.speechbench/.BenchActivity -e engine ctc|vosk [-e tag T --ei threads N --ez pass30 false]`.
5. Pull `results-<tag>.json`.
6. Uninstall only that package, after checking its name.
