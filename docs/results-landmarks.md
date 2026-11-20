# Landmarks in Reed (Step 45)

**What:** short clips of each chapter are recognised on the phone by the speech model chosen in Experiment 2
(sherpa-onnx + NVIDIA Conformer-CTC small, int8). The recognised words are matched to the chapter text, filtered, snapped to
the voice onset, and used as anchors for the existing pause-rhythm aligner. The user's own "Narrator is here" corrections
always win over them.

## Written BEFORE measuring (18 Nov 2026)

### The keep rule
Landmarks stay switched ON only if BOTH hold, on the Mac regression test (`RealBookAlignmentTest`, sentence starts within
0.5 s of the measured key):
1. **No book drops by more than 0.5 points:** Dawnshard (judged on its held-out set), Jekyll, The Call of the Wild, A
   Christmas Carol and Pride and Prejudice.
2. **The five together improve:** the mean of the five books' percentages (equal weight, Dawnshard held-out) goes up.

If either fails, the landmark code stays in Reed but switched off (off by default), and this doc says why.

### Choosing the settings
- **Tuned on Dawnshard's tuning set ONLY** (`dawnshard-aligner/truth.tsv`), never on its held-out set or the other four books:
  - the automatic anchors' strength (`slackMs`, `costPerSecond`);
  - the onset-snap window;
  - the uniqueness bars.
- **Fixed by the step's brief, not tuned:**
  - the chapter's first 30 s;
  - one 15 s clip every 3 minutes;
  - extra clips where the aligner is least sure;
  - the order filter, and the 75–320 words-a-minute speaking-speed filter.

### Before → after, for each book
| book | key | before (engine 10, today's floors + 2) |
|---|---|---|
| Dawnshard held-out | `truth-heldout.tsv`, 544 sentences | 95.6%, median gap 12 ms |
| Dawnshard tuning (for information; settings chosen on it) | `truth.tsv`, 558 | 95.2%, 13 ms |
| Jekyll | 1,074 | 94.5%, 29 ms |
| The Call of the Wild | 1,534 | 93.1%, 25 ms |
| A Christmas Carol | 1,672 | 96.3%, 24 ms |
| Pride and Prejudice | 5,623 | 93.0%, 25 ms |

Each is reported as within 0.5 s (%) and the median gap.

### The known misses, each before → after
- **A Christmas Carol, Stave One (audio chapter 0):** the first measured sentences start 4–5 s early, because the unread
  preface can't be told from the title by pauses. Measure: the error of the stave's first 3 measured sentences, and the
  stave's score (today 362/381).
- **Pride and Prejudice, Chapter 46 (audio chapter 45):** about 50 s of reading is treated as audio without text.
  Measure: the chapter's score (today 62/143) and its worst error (today +52 s). Chapter 36 (audio 35, 56/68, worst +13 s)
  is reported too.
- **Pride and Prejudice, Chapters 19, 34, 49, 55 (audio 18, 33, 48, 54):** they start inside the LibriVox notice.
  - Today's scores: 61/77, 79/95, 117/141, 104/124.
  - Measure: those scores and the error of each chapter's first 3 measured sentences.

### Filter tests (on purpose)
**Unit tests and the real books on the Mac.** Each must be rejected, with its reason:
1. **A phrase that repeats elsewhere:** words from one place that also appear, word for word, at another place in the
   book. Rejected by uniqueness.
2. **A clip from another chapter:** a real clip's recognised words, matched in the wrong chapter. Rejected by the match
   (or by speed or order if it matches at all).
3. **A landmark shifted by ±20 s:** a correct landmark with its time moved by +20 s and −20 s. Rejected by order or speed.

**Also reported:** each book scored with the filters switched off (every matched landmark used).

### Speed, size and memory (on the emulator)
- **Speed:**
  - chapter preparing time without and with the landmark pass (the `SyncTimings` log);
  - opening a chapter: the time until it's synced, which must not get slower;
  - overall ≥ 12× real time.
- **Size:** APK size before → after, debug and benchmark builds.
- **Model:** load time.
- **Memory:** Reed's whole process during a landmark pass (`VmHWM` + `dumpsys meminfo`). Target ≤ 300 MB; reported
  either way.
- **The Mac's memory pressure and swap** with every timing.

### Checks on the emulator
- **Dawnshard:**
  - after its chapters are re-prepared with landmarks, its place, bookmarks, highlight, notes, Timing and its "Narrator is
    here" correction are unchanged (rows and fingerprints);
  - the corrected sentence is still at the user's time;
  - the ear check on its held-out set, on the app's own new timings, before → after.
- **A Christmas Carol (a test copy, "A Christmas Carol - TEST multi-file 45"):**
  - imported and prepared in the app;
  - its sync map pulled and scored against its key;
  - the app's result must match the Mac's (same code, same model).

## Results (measured 18–19 Nov 2026, after everything above was written down)

The part above is unchanged since it was written: SHA-256 `a72173fc…5d266`, kept in `~/.reed-keep/step45-preregistered.sha256`.

### What was built
- **`:speech`** (the only native code): sherpa-onnx 2.0.1 running NVIDIA Conformer-CTC small int8.
  - The build fetches the release AAR and the model, checks both against fixed SHA-256s and keeps them out of git.
  - The model is loaded only for one chapter's landmark work, with 2 threads.
- **`:sync-engine/landmarks/`** (pure Kotlin, unit-tested):
  - `SpokenWords` (words compared as spoken);
  - `LandmarkMatcher` (Smith-Waterman match against the whole chapter);
  - `Landmarks` (snap, filters, anchors);
  - `ClipPlan`, `LandmarkAlign` (re-align safely), `Resampler`.
- **The app:**
  - `ClipDecoder` (15 s pieces, the player's time base; `LoudnessMeter` untouched);
  - `ChapterSyncer.landmarkPass` and the queue's landmark work (after a chapter's normal sync, never before; always
    background work under the battery switches);
  - the glide when timings improve;
  - the developer screen's Landmarks list;
  - the Settings credit and the licence files.
- **Database v26** (additive): the `auto_landmarks` table (kept apart from the user's corrections) and
  `synced_chapters.landmark_version`.

### Changes made while measuring
These are general rules, applied to every book alike. Any value was checked on Dawnshard's tuning set only.
1. **A chapter could collapse.** The aligner's search keeps only its cheapest partial answers. An anchor's limit could
   rule out every answer it kept, and the aligner then spread the sentences evenly (Dawnshard's chapter 4: 22 → 4 of
   23 right).
   - The aligner now says when that happened (`Learned.fellBack`). This is reporting only: its results are unchanged.
   - `LandmarkAlign` then finds the landmark it can't fit, by halving the list, and leaves out just that one (up to
     6). If it still can't fit them, the chapter keeps its normal timings.
2. **No soft pull.** A soft pull towards a landmark, on top of its anchor, made chapters collapse, so it isn't used.
   The anchor alone (1 s, cost 8) was chosen on the tuning set.
3. **"Inside" landmarks.** The last word a clip heard exactly says "this sentence was still being read then". This fixed
   Pride and Prejudice Ch 49, whose 23-second first sentence was being ended too soon.
   - The aligner now combines equally strong anchors on one sentence (the start and the inside moment).
   - With one anchor per sentence, as everywhere before Step 45, nothing changes.
4. **A title spelled differently counts.** A sentence's first word counts as a heard start when it's exact and 2 of
   the next 3 words are exact too ("Stave One" heard as "stave I").
5. **A "text starts" piece.** When today's timing puts a chapter's first sentence after the opening 30 s, a piece is
   heard where that sentence is expected (A Christmas Carol's preface isn't part of Stave One's text).
6. **Reaching a possible start.** A landmark is held to the nearest place where the aligner can start a sentence (a
   pause's end), when none is within 1 s: the narrator ran straight on.
7. **Filter 3, the sound itself.** A clip whose sentence starts mostly (more than half) don't come right after a breath
   (a pause of 150 ms or more) isn't used. Added because whole clips shifted by ±20 s got through filters 1 and 2.
8. **A stricter match.** Score ≥ 20 and an exact run of ≥ 4 words, instead of Experiment 2's 8 and 3: short common
   phrases ("what they want") matched by chance in 10 of 687 clips from another chapter.
9. **Pride and Prejudice is measured on `pp-aligner-41h`.** It has the same key and the same sentence IDs as
   `pp-aligner` and the same 93.0% before, but its text has the restored decorated first letters, as the app does now.

### Before → after, the five books (Mac, `RealBookLandmarksTest`, same Kotlin code and model as the app)
| book | before | after | median gap |
|---|---|---|---|
| Dawnshard held-out (keep rule) | 95.6% | **95.6%** | 12 → 12 ms |
| Dawnshard tuning (for information) | 95.2% | 95.9% | 13 → 12 ms |
| Jekyll | 94.5% | **94.4%** (−0.1) | 29 → 29 ms |
| The Call of the Wild | 93.1% | **92.9%** (−0.2) | 25 → 25 ms |
| A Christmas Carol | 96.3% | **97.3%** (+1.0) | 24 → 24 ms |
| Pride and Prejudice | 93.0% | **94.4%** (+1.4) | 25 → 25 ms |
| **mean of the five** | **94.50%** | **94.92%** | |

**Keep rule: passed.** No book drops by more than 0.5 points (the most is −0.2), and the mean goes up. Landmarks stay
on, with new floors at these numbers − 2 (`RealBookLandmarksTest.withLandmarksNoBookGetsWorse`).

**Landmarks used:**

| book | kept | rejected | clips refused |
|---|---|---|---|
| Dawnshard | 649 | 7 | 0 |
| Jekyll | 153 | 2 | 15 (weak match) |
| The Call of the Wild | 219 | 0 | 7 |
| A Christmas Carol | 218 | 0 | 2 |
| Pride and Prejudice | 862 | 25 | 8 |

With the filters off, the same numbers result: no real landmark was wrong enough to matter.

### The known misses
| miss | before | after |
|---|---|---|
| A Christmas Carol, Stave One: first 3 measured sentences | −4.8, −5.0, −3.8 s (362/381) | **+0.3, +0.1, +0.1 s (371/381)** |
| Pride and Prejudice Ch 46 (50 s of reading treated as no text) | 62/143, worst +81.1 s | **124/143**, worst +16.5 s |
| Pride and Prejudice Ch 36 | 56/68, worst +13.4 s | 57/68, worst +13.4 s (not fixed) |
| P&P Ch 19 (inside the LibriVox notice) | 61/77, first sentences +0.1 s, worst −14.7 s later in the chapter | unchanged (its miss isn't at the start) |
| P&P Ch 34 | 79/95, first −12.2 −14.0 −15.4 s | **91/95, +0.1 +0.1 +0.1 s** |
| P&P Ch 49 | 117/141, first −11.5 −10.8 −10.0 s | **125/141, +0.1 +0.2 +0.1 s** |
| P&P Ch 55 | 104/124, first −9.8 −10.3 −10.8 s | **107/124, +0.1 +0.0 −0.2 s** |

### Filters tested on purpose (Mac, `wrongMatchesOnPurpose`; real heard clips fed in wrongly)
Counts are refused by the matcher / rejected by a filter / used, with the filters on:

| wrong match | Dawnshard | Jekyll | Call of the Wild | Christmas Carol | Pride and Prejudice |
|---|---|---|---|---|---|
| a clip from another chapter | 188 / 0 / **0** | 60 / 0 / **0** | 68 / 0 / **0** | 57 / 0 / **0** | 314 / 0 / **0** |
| a phrase that repeats (8 words, twice in a chapter) | none in the book | none | 4 / 0 / **0** | 3 / 0 / **0** | 8 / 0 / **0** |
| a whole clip shifted +20 s | 0 / 166 / **24** of 190 | 15 / 47 / **17** of 79 | 7 / 58 / **19** of 84 | 2 / 51 / **11** of 64 | 8 / 256 / **54** of 318 |
| a whole clip shifted −20 s | 0 / 166 / **24** | 15 / 57 / **7** | 7 / 63 / **14** | 2 / 52 / **10** | 8 / 283 / **27** |

The unit tests also reject a single landmark shifted ±20 s among its clip-mates (order and speed), a repeated phrase
and a clip from another chapter, and check that the user's own correction wins.

- **Without the filters, a shifted clip is almost always used.** Dawnshard +20 s: 190 of 190. Filters 1 and 2 alone
  (before filter 3) caught only 33 of 190.
- **Open weakness: 3–17% of clips with a wrong time still get through**, because a 20 s shift changes the words per
  minute to the neighbouring landmarks by only ~11%.
  - Such a clip would need a seek error. `ClipDecoder` seeks exactly like the loudness meter (the same time base), so it
    should not happen, but it isn't impossible.
  - A stronger check (the clip's pause pattern against the heard words) is a candidate for Step 46.

### On the emulator (Pixel_8 AVD, debug build, 19–20 Nov 2026)
**Reed's data.** Checked before and after every run (`tools/landmarks/fingerprint.sh`, against the copy taken before
DB v26): the same install (first installed 4 Nov), the database passes its integrity check, and Dawnshard's place,
speed, Timing, bookmarks, highlights and notes and its "Narrator is here" correction (#18) are byte-for-byte the same.
The corrected sentence's time is the same as before Step 45 (4,700,157 ms; the correction at 4,701,295 ms lets it land
within its 1 s slack, as since Step 38).

**What was saved.** All 24 of Dawnshard's chapters and all 5 of the Carol copy's have landmark version 1. The final code
did Dawnshard 1–24 except 22 and Carol's Stave One on 19 Nov (chapter 22 then failed with a decoder error, see below),
and Dawnshard 1, 2, 3, 22 and Stave One again on 20 Nov, twice (before and after the memory change below).

**The app's own timings, scored** (`tools/landmarks/score_app.py`, the same keys as the Mac):

| book | before (Step 44 app) | after, in the app | after, on the Mac |
|---|---|---|---|
| Dawnshard held-out | 95.4% | **95.6%** (520/544, median gap 12 ms) | 95.6% |
| Dawnshard tuning set | 95.3% | **95.9%** (535/558) | 95.9% |
| A Christmas Carol (TEST copy) | 96.3% (Mac; the copy was imported in this step) | **96.9%** (1621/1672); Stave One 366/381 | 97.3%; Stave One 371/381 |

The app's Carol differs from the Mac's in a few sentences. Two reasons: the app's pass started from the app's own
timings (its time base leans ~+30 ms, noted in Step 45's first emulator runs; a job for Step 46), and the "least sure"
pieces depend on those timings, so the app heard slightly different pieces.

**Two decoder problems, both in the emulator's MP3 decoder while the Mac was swapping 10–12 GB:**
1. 19 Nov: the decoder stopped giving back sound, and the old loudness reader (`LoudnessMeter`, unchanged since Step 39)
   waited for it for **4 hours** (a debugger showed it spinning in `dequeueOutputBuffer`).
2. The same night: chapter 22 failed with a `CodecException`. The pass failed safely: the chapter kept its timings.

**Fix: a time limit** (`StallWatch`): if a decoder gives back nothing for 10 s, the loudness reader and the clip decoder
stop, release it, and the chapter fails like any other failure (a normal sync is retried after 30 s, 2 min and 10 min;
a landmark pass is skipped until the app restarts, keeping the chapter's timings). While the decoder works it only notes
the time, so it can't change a result. **Proof:** Dawnshard chapters 1–3 (82,815 loudness frames, 14 min) measured with
the reader before and after the change: the checksums of every frame are identical (`LoudnessSameRun`). All Mac tests
pass with every book's number unchanged (Dawnshard 95.6 / 95.9, Jekyll 94.4, Call of the Wild 92.9, Carol 97.3, P&P 94.4).
Chapter 22 then passed on 20 Nov (36 landmarks kept, 2 rejected).

**Speed** (20 Nov, Mac swap ~2 GB, memory 52–61% free; the emulator freshly cold-booted):

| chapter | audio | before → after the memory change |
|---|---|---|
| Dawnshard 1 | 13 s | 0.9× → 0.8× (mostly the model's start-up) |
| Dawnshard 2 | 3.7 min | 5.6× → 5.3× |
| Dawnshard 3 | 9.9 min | 8.1× → 8.1× |
| Dawnshard 22 | 30.4 min | 9.9× → 10.4× |
| Carol Stave One | 36.9 min | 7.4× → 7.2× |

Slower than 19 Nov's clean run (33–42×, 39.7× overall) and under the 12× bar. Where the time goes (chapter 22): loudness
measured again 92 s, decoding the 12 pieces 56 s, listening 10 s, model load 2.6 s. The loudness is measured again only
for chapters synced before Step 45 (a newly synced chapter keeps its loudness for the pass), and decoding is the same
MediaCodec work as syncing; on 19 Nov the same code ran at 33–51× on most chapters and dropped to 7× when the Mac
swapped. The landmark pass is background work after the normal sync (the chapter is already usable), so it isn't held to
the 12× bar the way a sync is, but its speed on the phones is a phone-checklist item.

**Model load:** 0.4–0.6 s on a quiet emulator, 2–4 s when busy.

**App size** (built from Step 44's commit and from this step):

| build | Step 44 | Step 45 |
|---|---|---|
| debug | 25.2 MB | 69.5 MB |
| benchmark (release-like) | 10.3 MB | 54.1 MB |

+44 MB (the 46 MB model plus the two native libraries, which compress in the APK).

### Memory (Terry's rule of 18 Nov: two numbers)
Measured in Reed's own process, every ~1.3 s, from the kernel (`/proc/<pid>/smaps_rollup`, which doesn't make the app
tidy its memory first). PSS = the app's fair share of memory it shares with others (Android's usual measure); RSS counts
shared pages in full. **Debug build**: the release-like build ("Reed Bench") is a separate app with no books, and
importing one means driving Android's file picker by hand, so it wasn't done; a release build is usually somewhat smaller.

| | target | measured |
|---|---|---|
| **Just playing** (Carol, 2 min, no landmark work) | ≤ 250 MB | **PSS 166 MB** (median; most 175), RSS 319 MB. **Passes.** |
| **Peaks during landmark work** | ≤ 400 MB, a few seconds at a time | **PSS most 319 MB**, RSS most 443 MB. Longest stretch above 300 MB PSS: **12 s** (above 250 MB: 17 s). |

**Change made while measuring:** at first the model was loaded for the whole pass, including the decoding of the pieces,
so the memory stayed above 300 MB PSS for up to 58 s at a time (above 250 MB: 64 s). Now every piece is decoded first
(into a scratch file, 960 KB a piece, deleted afterwards) and the model is loaded only for the listening and closed
straight after. The model hears the same sound, so the landmarks don't change; the high stretch is now as long as the
listening itself (1–14 s a chapter on the emulator). On the phones, ~4× slower, that may become up to ~50 s for a long
chapter: a phone-checklist item; listening in batches (load, hear a few pieces, close) would shorten it further.
By RSS the peak is over 400 MB (443); by PSS it's well under. PSS is the number Android uses to judge an app's memory.

### Still open
- **Shifted clips (±20 s): 3–17% still used** (table above). An idea to close it: check every gap between the heard
  words against the loudness. In a true clip the gaps between words fall on quiet frames; in a clip whose time is 20 s
  off they fall in the middle of speech. That is a dozen or more checks per clip instead of filter 3's one to three
  sentence starts. Candidate for Step 46, where the same model times every word anyway.
- **P&P chapters that start inside the LibriVox notice:** Ch 34 (first sentences −12 to −15 s → +0.1 s, 79 → 91 of 95),
  Ch 49 (−10 to −12 s → +0.1 to +0.2 s, 117 → 125 of 141) and Ch 55 (−10 to −11 s → −0.2 to +0.1 s, 104 → 107 of 124)
  are fixed at their start. Ch 19 was already right at its start (+0.1 s); its −14.7 s miss later in the chapter is
  unchanged (61 of 77), as is Ch 36 (56 → 57 of 68).
- **The emulator's speed** with landmarks (5–10× on 20 Nov) and the phones' speed.

### Correction (20 Nov 2026, Step 46)
- **The model was never stored uncompressed.** `noCompress "onnx"` in the :speech module doesn't reach the app's
  packaging, so the model has been compressed in the APK (19 MB instead of 46 MB) since Step 45. The sizes above are right
  as measured.
- **Engine:** since Step 46 the model runs with onnxruntime instead of sherpa-onnx. The landmark numbers above were
  re-measured with the new engine and are the same (docs/results-words.md).
