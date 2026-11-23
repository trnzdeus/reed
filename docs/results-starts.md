# Step 47: sentence starts from word timings

Step 46 found that in 3–10% of sentences the first word (forced alignment) starts more than 0.3 s from the sync map's
sentence start. This step checks who is right there, and lets well-supported word times correct sentence starts.

## 1. Diagnosis: method and stop gate (written 21 Nov 2026, BEFORE running it)
- **Which sentences:** every sentence with a measured true start (the ear-check keys) whose first word has a word time
  more than 0.3 s from today's sync map start (the sync map after landmarks, as in the app).
- **The word times:** today's word pass (Step 46, word rules v1), run on the Mac with the app's Kotlin path.
- **Each such sentence is counted as:**
  - **word right:** the word time is within 0.3 s of the true start and closer than the sync map;
  - **map right:** the sync map is within 0.3 s and closer than the word time;
  - **neither:** both are more than 0.3 s off.
- **Also shown:** the same with the word time snapped to the voice onset (the landmark snap, `Landmarks.onsetNear`),
  because the sentence keys are snapped to the voice onset.
- **Books:** Dawnshard (held-out keys judged; tuning-set keys shown), Jekyll, The Call of the Wild, A Christmas Carol,
  Pride and Prejudice.
- **Stop gate:** go on to build the rule only if, pooled over the five books (Dawnshard by its held-out keys), the word
  time is right in at least 60% of these sentences AND it is right more often than the sync map on at least 4 of the 5
  books. Otherwise stop and report.
- **Small samples:** only a few % of ~500–1,100 keyed sentences per book disagree, so each book has only a few dozen.

## 2. Diagnosis: results (Mac, 21–23 Nov 2026)
| book (keys) | first word > 0.3 s from the map | word right | map right | neither | map misses (> 0.5 s) the word gets within 0.5 s |
|---|---|---|---|---|---|
| **Dawnshard held-out** | 34 | **30 (88%)** | 3 (9%) | 1 (3%) | 20 of 21 |
| Dawnshard tuning set | 34 | 31 (91%) | 2 (6%) | 1 (3%) | 20 of 21 |
| Jekyll | 73 | **70 (96%)** | 2 (3%) | 1 (1%) | 55 of 56 |
| The Call of the Wild | 150 | **148 (99%)** | 1 (1%) | 1 (1%) | 98 of 99 |
| A Christmas Carol | 42 | **39 (93%)** | 2 (5%) | 1 (2%) | 39 of 39 |
| Pride and Prejudice | 347 | **341 (98%)** | 3 (1%) | 3 (1%) | 278 of 279 |

- **Stop gate: GO.** Pooled (Dawnshard by its held-out keys): the word time is right in 628 of 646 (97.2%), and it is
  right more often than the sync map on 5 of 5 books.
- **Almost every sentence the sync map misses by more than 0.5 s has a first word close to the truth** (490 of 494).
  The word pass gets its window from the sync map plus a sentence of margin either side, and that is enough to find the
  right place.
- **The few word misses are big and easy to refuse:** a first word placed 12–43 s early (a repeated phrase in a long
  piece: Jekyll 4:0, The Call of the Wild 2:1, Carol 1:56–57) or ~0.35–0.7 s off. A maximum shift and the order checks
  are there for them.
- **Snapping to the voice onset hardly applies:** it found an onset for only a few of these sentences (most first
  words don't sit within −150..+250 ms of a pause end), and it changed no count.

## 3. The rule and the keep rule (written 23 Nov 2026, BEFORE tuning or measuring the rule)
### The rule (`sync-engine` `words/StartRule.kt`)
A sentence's start moves to its first word's time (or that word's voice onset, if the snap setting is on and there is
one) only when all of these hold:
- **good score:** the first word's confidence is at least the threshold. Confidence is the mean log-probability of the
  word's own pieces along the best path (word rules v2).
- **words in order:** the sentence's first 3 words (fewer if it is shorter) all have times, going forward, with gaps
  under 1.5 s.
- **neighbours agree:** the new start comes after the previous sentence's last timed word and its start, and before
  this sentence's second word, its first clause start and the next sentence's first timed word.
- **the shift is at most the maximum.**

Never moved: a sentence anchored by a kept landmark or by the listener's "Narrator is here" (and the sentences next to
one). Those stay as they are.

### Settings, chosen on Dawnshard's tuning set ONLY
- **The grid:**
  - confidence threshold: none, −3, −2, −1, −0.5;
  - maximum shift: 1, 2, 3, 5 s;
  - snap to the voice onset: yes / no.
- **Choice:** the best share within 0.5 s, then the best within 50 ms, then the smaller shift.

### What is measured
- **Sentence starts vs the ear-check keys:** within 0.5 s, within 50 ms, and the median gap, before → after, on the
  five books.
  - Dawnshard is judged on its held-out keys (its tuning set shown too).
  - "Before" is today's sync map after landmarks; "after" is the same with the rule applied, using the word pass's
    times.
- **The word sweep:** Step 46's figures (median, % within 100 ms, every word but each sentence's first) with the new
  starts.

### The keep rule
Keep the rule only if all three hold:
1. no book's share within 0.5 s drops by more than 0.5 points;
2. the five together improve: the mean of the five books' shares within 0.5 s rises, and their mean within 50 ms does
   not fall;
3. the word sweep does not get worse on any book: the median is not higher, and the share within 100 ms is not lower by
   more than 0.5 points.

If kept: floors (today's figures minus the usual margins) in `RealBookStartsTest`.

## 4. Results (measured 23 Nov 2026, after section 3 was written)
The part above (sections 1–3) is unchanged since it was written: its first bytes still match the checksum in
`~/.reed-keep/step47-preregistered.sha256`, whose length is in `step47-preregistered.bytes`.

### Settings, chosen on Dawnshard's tuning set only (`RealBookStartsTest.tuneOnDawnshardsTuningSet`)
| setting | within 0.5 s | within 50 ms | median |
|---|---|---|---|
| before (today's sync map) | 95.88% | 81.36% | 12 ms |
| confidence any, max 1 s, snap | 96.24% | 84.77% | 10 ms |
| confidence any, max 2 s, snap | 98.39% | 86.56% | 10 ms |
| confidence any, max 3 s, snap | 98.92% | 86.92% | 10 ms |
| **confidence any, max 5 s, snap** (chosen) | **99.10%** | **87.10%** | **10 ms** |
| confidence any, max 5 s, no snap | 99.10% | 68.46% | 30 ms |
| confidence ≥ −3, max 5 s, snap | 98.75% | 86.38% | 10 ms |
| confidence ≥ −1, max 5 s, snap | 98.21% | 85.48% | 10 ms |
| confidence ≥ −0.5, max 5 s, snap | 98.03% | 84.23% | 10 ms |

(All 40 settings: `testdata/starts-tune.txt`.)
- **Snapping to the voice onset matters for sentence starts** (87% vs 68% within 50 ms), unlike for words in Step 46.
  The sentence keys are snapped to the voice onset; the word keys aren't.
- **The confidence threshold is off:** every threshold refused more good moves than bad ones. The order and neighbour
  checks and the maximum shift catch the wrong first words.
- **5 s is the edge of the grid** that was written down. It wasn't widened after seeing this, because that would be
  tuning after the fact.

### Before → after, the five books (Mac; "before" = today's sync map after landmarks)
| book | within 0.5 s | within 50 ms | median gap | word sweep: median / within 100 ms |
|---|---|---|---|---|
| **Dawnshard held-out** (judged) | 95.59% → **98.90%** | 77.94% → **85.85%** | 12 → 10 ms | 40 ms / 89.1% → 40 ms / 89.8% |
| Dawnshard tuning set | 95.88% → 99.10% | 81.36% → 87.10% | 12 → 10 ms | 40 ms / 90.4% → 40 ms / 91.1% |
| Jekyll | 94.41% → **97.77%** | 69.83% → **92.74%** | 29 → 8 ms | 50 ms / 88.6% → 50 ms / 89.0% |
| The Call of the Wild | 92.89% → **97.26%** | 59.97% → **90.03%** | 25 → 9 ms | 30 ms / 89.4% → 30 ms / 89.9% |
| A Christmas Carol | 97.31% → **99.28%** | 74.34% → **94.86%** | 24 → 5 ms | 50 ms / 93.4% → 50 ms / 94.0% |
| Pride and Prejudice | 94.42% → **98.13%** | 63.92% → **91.89%** | 25 → 6 ms | 50 ms / 90.3% → 50 ms / 91.0% |
| **mean of the five** (Dawnshard held-out) | 94.92% → **98.27%** | 69.20% → **91.07%** | | |

- **The keep rule passes. The rule is kept** (`ReedApplication.STARTS_ON`). The three conditions:
  1. no book drops; every book rises 2.0–4.4 points within 0.5 s;
  2. the five together improve (mean within 0.5 s +3.35 points, within 50 ms +21.9 points);
  3. the word sweep is no worse anywhere: the same medians, and within 100 ms up 0.4–0.7 points.
- **CLAUDE.md's ~50 ms target for sentence starts:** about 86–95% of sentence starts now meet it (they were 60–81%),
  with a median gap of 5–10 ms.
- **What moved (per book, all chapters):**
  - Dawnshard: 5,118 starts moved. Not moved: 48 had no time for their first word, 22 failed the order check, 15 the
    neighbour check, 8 were too far, and 495 are held by a landmark.
  - P&P: 5,187 moved; 121 / 48 / 17 / 34 / 583.
- **Floors** (`RealBookStartsTest`, run with `REED_STARTS=1`): each book's within 0.5 s − 2 points and within 50 ms − 3
  points.
- **Why it helps so much at 50 ms:** the aligner places a start on a pause's edge from loudness. The first word's voice
  onset is the actual moment speech begins, the same thing the ear-check keys measure.
