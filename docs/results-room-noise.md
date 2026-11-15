# Results: pauses that work with room noise (Step 41c, 15 Nov 2026)

Fixes from docs/diagnosis-third-book.md. The Call of the Wild is no longer sealed (it's a check now); a fourth book was
sealed first (below) and wasn't touched.

**Pass/fail (Terry's, fixed before looking):**
- Dawnshard held-out ≥ 94.6% and Jekyll ≥ 92.4% (no more than 1 point below today);
- The Call of the Wild target ≥ 90%;
- word timing on Dawnshard and Jekyll no more than 5 ms worse;
- Experiment 1, all floors and all tests pass;
- preparing meets the 4× rule (≥ 12× real time on the emulator).

**Verdict: all met. Kept as engine v9.**

| | Dawnshard held-out | Jekyll | The Call of the Wild |
|---|---|---|---|
| v8 | 95.6% | 93.4% | 68.6% |
| **v9** | **95.6%** | **94.5%** (+1.1) | **91.9%** (+23.3) |

## 0. The fourth sealed book (set aside first)
**A Christmas Carol**, Gutenberg #46 + Jeff Robinson's solo LibriVox reading (5 files). It went into
`testdata/christmas-carol/`, with its sources and fingerprints in docs/test-material.md, before any engine change.

The only things checked, on the first 20 s of one file:
- **Noise:** the quietest tenth sits at −56 dB, with no digital silence, so it has room noise.
- **Voice:** a median pitch of 131 Hz, different from every narrator so far.

It hasn't been imported, transcribed, measured further or listened to.

## 1. What changed (`Pauses.detect`, all general)
**a. Quiet relative to the measured noise.**
- Each chapter's **noise floor** is the typical level of its quietest 10% of frames (their median, the 5th percentile).
- If that is digital silence (≤ −90 dB), the recording was muted between phrases: nothing changes.
- Otherwise a frame is quiet only when it's also within **6 dB** of the noise floor. Engine v8's rule (25% of the way
  from the quietest tenth to speech) still applies as an upper limit.

**b. The shortest pause comes from the recording.**
- Every quiet run in the chapter is measured. The short gaps inside and between words and the real pauses form two
  groups of lengths.
- **Otsu's method** finds the cut that separates them best, on a log scale, with no setting.
- That cut is the chapter's shortest pause, kept within 50–120 ms.

**c. Narrator learning learns only from real pauses.** It now uses the cleaned pause list. It also explicitly ignores
anything shorter than the chapter's shortest pause, at sentence ends and at commas alike.

The app logs each chapter's result, e.g. "Audio chapter 3 pauses: noise floor none (muted), quiet below −75 dB, shortest
pause 110 ms, 1,234 pauses".

## 2. How each setting was chosen
| setting | value | chosen how |
|---|---|---|
| noise floor | the 5th percentile | **principle**: the middle of the quietest tenth (the same tenth engine v8 already uses) |
| "muted" | ≤ −90 dB | **principle**: digital silence (the decoder's floor is −100 dB; Dawnshard and Jekyll sit at −92 to −100) |
| margin above the noise | 6 dB | **principle**: twice the noise's amplitude, the usual "clearly above the noise" margin in voice detection. Not tuned |
| shortest pause | Otsu's cut | **from the recording itself**: no setting |
| its limits | 50–120 ms | 50 ms: engine v8's value. 120 ms: the longest the Step 41b what-ifs had checked. On Dawnshard's tuning set plus The Call of the Wild, a 200 ms limit gives exactly the same scores (the natural cut is 100–170 ms), so the limit is only a safety rail. In a tie, the lower one, which throws away fewer quiet runs |

Dawnshard and Jekyll were never used to choose a noise setting; they have no noise.

## 3. The numbers (Mac, as the app runs it, with narrator learning)
**What the pause finder sees:**
| | noise floor | quiet below | shortest pause | pauses per minute (v8 → v9) |
|---|---|---|---|---|
| Dawnshard (tuning chapters) | muted | −78 to −72 dB (unchanged) | 50–120 ms | 27.4 → 23.6 |
| Jekyll | muted | −80 to −74 dB (unchanged) | 120 ms | 25.0 → 20.4 |
| The Call of the Wild | −51 to −47 dB | −45 to −40 dB (v8: −42 to −39) | 100–110 ms | **69.0 → 27.9** |

**Each fix alone and together** (sentence starts within 0.5 s; word timing following / shape):
| | Dawnshard tuning | Dawnshard held-out | Jekyll | The Call of the Wild |
|---|---|---|---|---|
| v8 | 95.2% (236 / 98) | 95.6% (244 / 101) | 93.4% (368 / 171) | 68.6% (594 / 132) |
| a only | 95.2% | 95.6% | 93.4% | 75.6% (411 / 129) |
| b + c only | 95.2% | 95.6% | 94.5% | 93.1% (280 / 126) |
| **a + b + c (v9)** | **95.2% (234 / 98)** | **95.6% (245 / 101)** | **94.5% (365 / 171)** | **91.9% (263 / 126)** |

**Honestly:**
- Fix (b) does most of the work.
- Fix (a) on top costs The Call of the Wild 1.2 points of sentence starts but improves how the sweep follows the voice
  (280 → 263 ms).
- Fix (a) was kept because it was asked for and decided by principle, and choosing against it by this book's score
  would be tuning on it.
- Both versions pass.

**The Call of the Wild per chapter:** 91.7%, 89.5%, 90.6%, 89.5%, 93.3%, 92.2%, 93.9%. The long losses of place in chapters 4 and 7
(53% and 47% before) are gone. Median gap 82 → 27 ms.

**What learning learns now** (`NarratorStudy` habits mode):
| The Call of the Wild (Tom Crawford) | v8 | v9 |
|---|---|---|
| sentence-end pause | 450–520 ms | 380–500 ms |
| paragraph-end pause | 750–1,090 ms | 730–1,050 ms |
| clause pause | 320–450 ms | 260–370 ms |
| pause per comma | 390–525 ms | **250–360 ms** |
| pace (frames per unit) | 21.3–21.8 | 22.8–23.4 |

His comma pauses are no longer inflated by fake pauses. His pace now looks a little slower, because the short dips are
counted as speaking time again.

Dawnshard's typical habits are 620 ms after a sentence and 1,070 ms after a paragraph. That matches the reference
values the tuned expectations are scaled by (620 / 1,060 ms), so nothing moves there.

**Word timing:** Dawnshard tuning 236 → 234 ms (following), held-out 244 → 245 ms (+1, within the 5 ms rule); shape
unchanged. Jekyll 368 → 365 ms; shape unchanged.

## 4. Checks
- **Floors** (`RealBookAlignmentTest`, today − 2):
  - Dawnshard tuning 93.2% and held-out 93.6% (unchanged);
  - **Jekyll raised to 92.5%** (94.5 − 2);
  - **The Call of the Wild added: 89.9%** (91.9 − 2).
- **Experiment 1:** passes (93.7–98.5% within 1 s, as before).
- **Chapter finding** (`RealBookChaptersTest`, the same pause finder): all pass.
  - Dawnshard and Jekyll are unchanged.
  - The Call of the Wild's one joined file still puts every break inside the stretch with no book text (median 1.5 s
    from the join). Its worst break moved from 5.8 s to 8.3 s, still in that stretch, and it decoded 27 min instead of
    19 min (both within the test's rules).
- **Silence maps** (`Mp3IndexTest`): pass.
- **New tests:**
  - `PausesAndSyllablesTest`: a muted recording keeps v8's quiet level, and its 60 ms dips are no longer pauses; in a
    noisy one, soft sounds inside words aren't pauses; Otsu's cut and its limits.
  - `NarratorLearningTest`: short dips teach nothing (v8 learned them as 60 ms comma pauses; now 0).
- **One test's range widened:** `ClausesTest.aTitleAtAFileStartDoesNotDecideWhereTheTextStarts`. Its made-up chapter put
  an 80 ms gap before the title. That gap now counts as a gap between words there, so the title starts with its stretch
  of speech (13.2 s instead of 17.7 s). That is still within the title rule's own 6 s limit, so the test now checks that
  limit (it was tighter than the rule) and that the title isn't at the very first sound.
- All unit tests (sync-engine, epub, data, app) pass. Emulator tests: see section 5.

## 5. Emulator (tools/device-test.sh)
- **Before:** Dawnshard's data recorded:
  - reading place 10:305, speed 1.75×, Automatic;
  - 1 highlight, no bookmarks or notes;
  - Timing profiles bluetooth = 0, speaker = 0;
  - the correction, chapters and settings;
  - all 5,706 sentence starts.
- **Install:** `tools/device-test.sh` (backup first; the same install, database and books afterwards).
- **Emulator tests:**
  - app: 66 tests. 65 passed at once; `BookGesturesTest.scrollingUpALittleShowsTheBar`, flaky under load before,
    passed when run on its own.
  - data: 80 tests, all pass.
- **Re-prepared:** all 24 Dawnshard chapters were redone as engine 9 in the background (Automatic mode), without
  playing anything. That happened right after the install; their log lines were lost to a log filter mistake on my side.
- **Speed:** a dry run of the longest chapter (12, 43.6 min), nothing saved:
  - **80.6×** real time at full speed;
  - **45.9×** as prepared ahead (background priority).
  - The rule asks ≥ 12×; Step 41 measured 84.7× on a shorter chapter and 44–48× in the background. Decoding still takes most of the time; aligning took 4.7 s here.
  - Its log: "pauses: noise floor none (muted), quiet below −74 dB, shortest pause 120 ms, 1136 pauses".
- **Before vs after:**
  - reading place, speed, bookmarks, highlights, notes, Timing profiles, chapters, settings, the correction and the
    narrator habits count are **identical**;
  - only the sync rows and clause starts changed;
  - 5,625 of 5,706 sentence starts didn't move, 5,648 moved ≤ 0.1 s, and 28 moved more than 2 s.
- **The correction:** "Narrator is here" at 10:287 (4,701.3 s) still holds; the sentence runs 4,700.2–4,703.0 s.
