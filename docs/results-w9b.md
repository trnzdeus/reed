# W9b: landmark clips with a wrong time (filter 5)

**The problem (Step 45, docs/results-landmarks.md "Still open"):** when a landmark clip's time is wrong (a seek gone
astray), its words still match the right sentences, so the order and speaking-speed filters can't tell. Fed in on purpose
(every real clip moved by ±20 s), 3–17% of them were still used. Step 46's filter 4 ("at least 80% of a clip's word checks
agree with the sound") caught most, but a fixed bar is unfair to noisy recordings: it lowered A Christmas Carol by 0.5
points and was left off (Terry, 21 Nov).

**The redesign (judging the clip as a whole, as Terry suggested on 21 Nov):** each clip is compared with itself. Its word
checks (a heard word doesn't start inside a pause; a gap of 600 ms+ between heard words holds a pause) are scored with the
whole clip slid along the chapter's sound, every 20 ms up to ±30 s. A clip at its true time fits best where it was heard; a
clip whose time is wrong fits better at its true place. The clip is dropped when its fit where it was heard is lower than
its best fit at least 1 s away by more than a bar ("lead" below the bar). A noisy recording lowers every fit alike, so it
isn't held to a fixed number.

## Written BEFORE measuring the other books (5 Dec 2026)

Seen so far: Dawnshard only (the leads of its real and shifted clips, no score): real clips' lead median +0.053, 5% −0.027,
lowest −0.097; shifted clips' lead median −0.262, 95% −0.103, highest −0.032.

### Choosing the bar (Dawnshard's tuning set only)
Bars tried: −0.10, −0.075, −0.05, −0.03, −0.02, 0.00. The chosen bar is the strictest (highest) one whose Dawnshard
tuning-set score with landmarks (within 0.5 s, two decimals) is not lower than with filter 5 off.

### The keep rule
Filter 5 is switched on (the default setting) only if ALL hold, on the Mac (`RealBookLandmarksTest`, the same heard words as
Step 45's floors):
1. **No book's landmark number drops** (within 0.5 s, two decimals; Dawnshard judged on its held-out set; Jekyll, The
   Call of the Wild, A Christmas Carol, Pride and Prejudice).
2. **Fewer shifted clips used on every book** (±20 s, `wrongMatchesOnPurpose`), and no clip from another chapter or
   repeated phrase used (as before: 0).
3. **The computer tests and the five floors pass.**

If it fails, filter 5 stays in the code switched off, and this doc says why.

## Version 1 results (measured after the part above was committed, 5 Dec 2026)

**Bar chosen on Dawnshard's tuning set:** −0.05 (tuning 95.88% at −0.10, −0.075 and −0.05; 95.70% from −0.03 up).

| book | landmarks, filter 5 off | filter 5 at −0.05 | real clips' landmarks dropped by it |
|---|---|---|---|
| Dawnshard held-out | 95.59% | 95.59% | 12 of 656 |
| Jekyll | 94.41% | 94.79% | 39 of 155 |
| The Call of the Wild | 92.89% | 92.96% | 69 of 219 |
| A Christmas Carol | 97.31% | **96.59%** | 108 of 218 |
| Pride and Prejudice | 94.42% | **94.02%** | 330 of 887 |

| shifted clips still used (+20 s / −20 s) | off | at −0.05 |
|---|---|---|
| Dawnshard | 24 / 24 of 190 | 1 / 0 |
| Jekyll | 17 / 7 of 79 | 1 / 0 |
| The Call of the Wild | 19 / 14 of 84 | 0 / 1 |
| A Christmas Carol | 11 / 10 of 64 | 0 / 0 |
| Pride and Prejudice | 54 / 27 of 318 | 2 / 0 |

Clips from another chapter and repeated phrases: 0 used, as before.

**Keep rule: FAILED** (rule 1: A Christmas Carol −0.72 and Pride and Prejudice −0.40 points). It catches almost every
shifted clip, but on the room-noise LibriVox recordings it also drops many real clips: there, a clip slid to some other
place among 3,000 tries often fits the sound about as well as where it really is, because the pause map is rougher. The
bar was chosen on Dawnshard, a clean studio recording, where that doesn't happen. Version 1 stays off.

## Version 2: does a better place STAND OUT? (written before measuring the other books, 5 Dec 2026)

**What changes:** instead of "the best other place fits better than here by more than a bar", the gap is measured in
spreads (standard deviations) of the clip's own fits at all the other places: stand-out = (best elsewhere − here) ÷ spread.
On a rough pause map every place's fit wobbles more, so the spread grows and a chance best place stands out less; a clip
whose time is wrong has one true place far above the rest. Same checks, same ±30 s search.

**Lesson taken from version 1 (structure only, no number from the other books):** choosing "the strictest bar that costs
nothing on Dawnshard" puts the bar at the edge of a clean studio recording. So version 2's limit has a safety margin.

**Seen so far: Dawnshard only.** Real clips' stand-out median −0.68, 95% 0.38, highest 1.30; shifted clips' lowest 0.45,
5% 1.29, median 3.19.

**The limit (fixed now, from Dawnshard alone):** Dawnshard's highest real stand-out (1.30) + 1.0 safety, rounded up to the
next 0.5: **2.5**. A clip is dropped when a place at least 1 s away beats where it was heard by more than 2.5 spreads.
It must also cost nothing on Dawnshard's tuning set (checked next); if it does, version 2 stays off.

**Keep rule:** the same three conditions as version 1 (no book's landmark number drops, two decimals; fewer shifted clips
used on every book, 0 from other chapters or repeated phrases; the computer tests and five floors pass). No further
version is tried tonight: if version 2 fails, filter 5 stays off and the doc says why.

## Version 2 results (measured after the part above was committed, 5 Dec 2026)

**Dawnshard's tuning set at 2.5:** 95.88%, the same as off (shifted clips used 24 / 24 → 5 / 7). So 2.5 was measured.

| book | landmarks, filter 5 off | version 2 at 2.5 | real clips' landmarks dropped by it |
|---|---|---|---|
| Dawnshard held-out | 95.59% | 95.59% | 0 |
| Jekyll | 94.41% | 94.51% | 13 |
| The Call of the Wild | 92.89% | 93.22% | 15 |
| A Christmas Carol | 97.31% | **96.83%** | 29 |
| Pride and Prejudice | 94.42% | 94.45% | 9 |

| shifted clips still used (+20 s / −20 s) | off | version 2 |
|---|---|---|
| Dawnshard | 24 / 24 of 190 | 5 / 7 |
| Jekyll | 17 / 7 of 79 | 5 / 4 |
| The Call of the Wild | 19 / 14 of 84 | 3 / 5 |
| A Christmas Carol | 11 / 10 of 64 | 0 / 0 |
| Pride and Prejudice | 54 / 27 of 318 | 18 / 10 |

Clips from another chapter and repeated phrases: 0 used, as before.

**Keep rule: FAILED** (rule 1: A Christmas Carol −0.48 points; the other four are the same or better).

**Why (a diagnosis, no tuning):** the 29 Carol landmarks version 2 dropped were nearly all RIGHT (most within ~0.1 s of
the measured start; a few 1–7 s off). Most are in Stave One (its score with landmarks 371 → 364 of 381), where landmarks
fixed the preface opening in Step 45. So on that recording the words-against-pauses signal itself is misleading, not just
the limit: a real clip there can fit the sound clearly better 5–20 s away. A check built only on "do the heard words sit
between the detected pauses" can't be made safe for every narrator.

## Outcome
- **Filter 5 stays in the code, switched off** (`Landmarks.Settings.minShiftLead` and `maxShiftStandOut` = null), like
  Step 46's filter 4. The app's landmarks are unchanged (no landmark version change, nothing re-done).
- The tools stay for a later attempt: `RealBookLandmarksTest.shiftStudy` (`REED_LANDMARK_SHIFT=<folders>`),
  `tuneShiftOnDawnshardsTuningSet` (`REED_LANDMARK_SHIFT_GRID=1` or `2`), and `REED_LM_SHIFT` / `REED_LM_STANDOUT` for
  `beforeAndAfter`, `wrongMatchesOnPurpose` and `diagnose`.
- **The real risk stays small:** a shifted clip needs a seek error, and `ClipDecoder` seeks exactly like the loudness
  reader. On the five books the filters-on landmarks are the same with or without filters (Step 45).
- **A better idea for later (not built):** check the clip's own SOUND, not its words. The clip decoder could measure the
  loudness of the 15 s it decoded and compare it with the chapter's loudness map at the time it claims to be. A seek
  error then shows up directly (the two loudness curves don't match), whatever the narrator or the room noise. On the Mac
  that needs the clips' audio (today the test data holds only the heard words), so it is a small app-side item.
