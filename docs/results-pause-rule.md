# Results: the pause rule for room-noise recordings (Step 41f, 16 Nov 2026)

Cause 2 of docs/diagnosis-fourth-book.md, plus the LibriVox start. The sealed fifth book (Pride and Prejudice) was not
touched; its fingerprints were checked unchanged at the end.

**Pass marks (fixed before looking):**
- Dawnshard held-out ≥ 94.6%;
- Jekyll ≥ 93.5%;
- The Call of the Wild ≥ 91.9%;
- A Christmas Carol ≥ 90%;
- word timing on Dawnshard and Jekyll ≤ 5 ms worse;
- Experiment 1, all floors and tests pass;
- preparing ≥ 12×.

**All met. Kept as engine v10.**

| | v9 | **v10** | pass mark |
|---|---|---|---|
| Dawnshard tuning | 95.2% | 95.2% | |
| Dawnshard held-out | 95.6% | **95.6%** | ≥ 94.6% |
| Jekyll & Hyde | 94.5% | **94.5%** | ≥ 93.5% |
| The Call of the Wild | 91.9% | **93.1%** | ≥ 91.9% |
| A Christmas Carol | 48.0% | **96.3%** | ≥ 90% |

## 1. Fix (a) dropped; no replacement
**What changed:**
- Step 41c's fix (a), "quiet = within 6 dB of the measured noise floor", is gone. Quiet is v8's rule again: below 25% of
  the way from the quietest tenth to speech.
- Fixes (b) and (c) stay:
  - (b) the shortest pause is the recording's own split between short gaps and real pauses (Otsu, 50–120 ms);
  - (c) narrator learning learns from real pauses only.
- The noise floor is still measured and logged ("noise floor −59 dB (measured, not used for quiet)").

**Why:**
- On A Christmas Carol, (a) put "quiet" at −53 dB. Jeff Robinson's real pauses aren't flat: breath and room sound rise
  a few dB above the floor, so (a) chopped each pause into short pieces.
- The cut (b) then fell to 60–70 ms and fake pauses came back: 52 a minute, against 29 without (a).
- On The Call of the Wild, (a) also cost 1.2 points (93.1% → 91.9%).
- On Dawnshard and Jekyll, which are muted to digital silence, (a) never acted at all. So it helped no book and hurt both
  room-noise books.

**The one principled replacement tried: "the level inside real pauses".** Quiet = no louder than 90% of the frames
inside unmistakable pauses (quiet runs ≥ 300 ms), measured per chapter, with no chosen margin. It hurt every book, so it
is left out:

| | b + c (v10) | b + c + pause level |
|---|---|---|
| Dawnshard tuning / held-out | 95.2 / 95.6% | 93.4 / 93.0% |
| Jekyll | 94.5% | 89.7% |
| The Call of the Wild | 93.1% | 87.6% |
| A Christmas Carol | 96.3% | 78.8% |

**What the pause finder sees now:**

| | noise floor | quiet below | shortest pause | pauses per minute (v9 → v10) |
|---|---|---|---|---|
| Dawnshard | muted | −78 to −72 dB | 50–120 ms | 23.6 → 23.6 |
| Jekyll | muted | −80 to −74 dB | 120 ms | 20.4 → 20.4 |
| The Call of the Wild | −51 to −47 dB | −42 to −39 dB | 110 ms | 27.9 → 27.5 |
| A Christmas Carol | −59 to −58 dB | −47 to −46 dB | 120 ms | **52.4 → 28.8** |

## 2. The start of a file (audio without text: LibriVox's notice, a preface)
**Diagnosed first:** a temporary printout of where each file-starting chapter's first sentences land against the
answer key, on all three LibriVox books (deleted afterwards).

**Result: the "8 s early" start was a symptom of fix (a), and dropping (a) fixes it.** The chopped pauses inside the
spoken notice gave the aligner a fake early start. With v10, Carol's staves 2–5 place their first sentences within
0.1 s:

| | first sentence after the notice, error |
|---|---|
| Carol, staves 2–5 (v9) | about −8 s |
| Carol, staves 2–5 (v10) | **+0.1 s** (every one) |
| The Call of the Wild, chapters 1–7 | first story sentences +0.1 s or better, unchanged |
| Jekyll, chapters 1–10 | first story sentences +0.1 s, unchanged |

On screen, in stave 3, the narrator began "Awaking in the middle of…" at 11.6 s, and at 12.0 s the highlight and sweep
were on exactly that sentence.

**Not fixed, on purpose (no new rule):**
- **Carol, Stave One:** the file reads the book's preface before "STAVE ONE." (about 18–43 s), and the preface belongs
  to a front-matter section, not to the stave. The first three sentences land 4–5 s early, on the pause at 43.6 s
  instead of 47.4 s. Between those two pauses the narrator says "Stave One. Marley's Ghost."; just before 43.6 s he
  finishes the preface. Both are short phrases between clean pauses, so **pauses alone can't tell a preface's last line
  from a chapter's title**. A rule that fixed it would fit this one file. The words can tell them apart: that's
  landmarks' job (CLAUDE.md Step 4). The stave still scores 95% (362 of 381).
- **Chapter titles read inside the notice** (The Call of the Wild, Jekyll): the answer key times a title where it is
  first spoken, in the announcement ("Chapter 4. The Carew Murder Case. This is a LibriVox recording…"). Reed places it
  just before the text, by design (Step 40c). These are 2–20 s "errors" on titles only, unchanged.

## 3. What narrator learning learns on A Christmas Carol now
In Step 41d it learned nothing ("too few confident sentences"). Now it learns every stave, the same on the Mac and in the
app:

| stave | sentence end | paragraph end | clause (; :) | per comma | pace (frames per unit) | from |
|---|---|---|---|---|---|---|
| 1 | 570 ms | 820 ms | 400 ms | 245 ms | 17.6 | 439 |
| 2 | 570 ms | 850 ms | 370 ms | 226 ms | 17.2 | 449 |
| 3 | 550 ms | 780 ms | 370 ms | 220 ms | 18.3 | 456 |
| 4 | 550 ms | 780 ms | 340 ms | 240 ms | 17.5 | 427 |
| 5 | 540 ms | 750 ms | 370 ms | 185 ms | 17.5 | 212 |

He is a quicker reader than Tom Crawford (pace ~23), with clause pauses about two-thirds of his sentence pauses.

## 4. Details
**Per chapter (v10):**
- **A Christmas Carol:** 362/381, 335/358, 354/369, 363/366, 196/198; median gap 24 ms; words following 260 ms, shape
  108 ms.
- **The Call of the Wild:** 163/180, 136/143, 237/254, 137/152, 300/313, 209/231, 246/261; median gap 25 ms.

**Word timing:**
- **Dawnshard:** tuning 234 / 98 ms and held-out 245 / 101 ms (following / shape), identical to v9.
- **Jekyll:** 365 / 171 ms, identical.
- **The Call of the Wild** (no pass mark): following 263 → 280 ms; shape unchanged. Its sentence starts are better
  (91.9% → 93.1%).

## 5. Checks
- **Floors** (`RealBookAlignmentTest`, score − 2):
  - Dawnshard tuning 93.2% and held-out 93.6%, Jekyll 92.5% (unchanged; their scores didn't move);
  - **The Call of the Wild raised to 91.1%**;
  - **A Christmas Carol added: 94.3%**.
- **Experiment 1:** passes.
- **Chapter finding** (`RealBookChaptersTest`, 13 checks, all books): passes.
- **`PausesAndSyllablesTest`:** in a noisy recording the soft dips inside words are still not pauses (now because of the
  cut, not a margin); v9's rule is kept as `PauseRules.V9` for studies.
- **All unit tests:** 269 pass. **Emulator tests:** app 67, data 82, all pass.

## 6. Emulator (tools/device-test.sh)
- **Before:** Dawnshard's saved places and its sync, clause and habits fingerprints recorded.
- **Install:** the database stays at v22 (no schema change). Automatic mode redid Dawnshard's 24 chapters as engine 10 in
  the background, without playing.
  - Speed: 35–46× real time for its chapters at background priority (the 13 s credits piece 14.9×, as in earlier steps).
    The rule asks ≥ 12×.
  - The log reads "noise floor none (muted)" for every Dawnshard chapter.
  - "Narrator is here" at 10:287 (4,701.3 s): "(kept)"; the sentence runs 4,700.2–4,703.0 s.
- **After:** every saved place is **identical**: reading place, speed, bookmarks, highlights, notes, Timing profiles,
  word index and the correction.
  - Only the sync rows and the engine number changed.
  - 5,696 of 5,706 sentence starts didn't move at all, 5,698 moved ≤ 0.1 s, and 3 moved more than 2 s.
  - The clause and narrator-habit rows came out byte-identical.
- **A Christmas Carol on screen:**
  - imported "A Christmas Carol - TEST multi-file 41f" from the Library (no book open), one tap per screenshot;
  - Automatic: 5 staves at 51–53×, each 174–183 wpm, none unsure, habits learned (above);
  - stave 3's start, checked against the answer key (section 2);
  - removed through the panel ("Remove A Christmas Carol - TEST multi-file 41f?") and the pushed files deleted.
- **The fifth book:** `md5 -r` of `testdata/pride-and-prejudice/` matches `testdata/pride-and-prejudice.md5`.
