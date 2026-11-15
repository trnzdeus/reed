# Results: sentence and word lengths from phonemes (Step 40, 15 Nov 2026)

**Question:** does estimating how long words take to say from their **phonemes** (CMUdict, already in the dictionary
since Step 34) beat counting **syllables**, for (1) the sentence lengths the aligner expects and (2) the timing inside a
sentence (the eye-flow sweep and the Narrator chip)? **Answer:** yes for both, so it's kept: engine **v6** (see "Engine
version" below for why not 5).

## The model (`sync-engine/.../align/SpokenLength.kt`)
- A word = the sum of its sounds. Relative lengths from published average sound durations (Klatt):

  | sound | units |
  |---|---|
  | stressed vowel (1) / lighter stress (2) / unstressed (0) / schwa (AH0) | 1.0 / 0.85 / 0.55 / 0.45 |
  | long or gliding vowel (AA AO AW AY EY IY OW OY UW) | +0.2 |
  | stop p b t d k g / fricative f v th dh s z sh zh h / affricate ch j / nasal m n ng / l r w y | 0.45 / 0.55 / 0.6 / 0.45 / 0.4 |

  × 0.65 (fixed: syllables ÷ phoneme sum over Dawnshard's words), so an average word still scores about its syllables
  and the aligner's other settings keep their meaning. 0.9 units per , ; : — – (syllables: 0.6).
- Words CMUdict doesn't know (5.7% of Dawnshard's words: Rysn, Lopen, Nikli, spren, Urithiru…): sounded out from their
  letters (vowel group = one vowel, the first stressed; th/sh/ch/ph/ng/ck/gh/wh one sound; double letters one; silent
  final e dropped). This beat "use their syllables" on the tuning set (word starts 242 vs 251 ms). Numbers keep the
  syllable rule. "Rysn’s" = rysn + s; curly apostrophes count as apostrophes ("didn’t" is one word, found in CMUdict).
- Pure Kotlin: phonemes come through `Pronunciations`. The app fills it from the dictionary database
  (`Dictionary.phonemesFor`, batched); the Mac tests from `tools/dictionary-src/cmudict.dict` read with the same rules
  as `tools/build-dictionary.py` (`CmuDict`).

## How it was judged
- **Tuning set (the only data any choice was made on):** Dawnshard's evenly spread ear check (`truth.tsv`, 486 measured
  sentence starts; `words.tsv`, 3,109 word starts heard inside those sentences).
- **Judged on, never used for tuning:**
  - Dawnshard's **held-out set**: three fresh ear-check samples (OFFSET 0.5 / 0.75 / 0.37) with every sentence of the
    tuning set removed: **462** measured sentence starts, 3,017 word starts (`truth-heldout.tsv`, `words-heldout.tsv`).
    (Aimed at ~480; the samples overlapped the tuning set more than expected.)
  - **Jekyll & Hyde** (Step 39c): 661 sentence starts, 21,600 word starts from Whisper transcripts of the whole files.
- **Measures:** % of sentence starts within 0.5 s of the narrator and the median gap; for words (Whisper's DTW word
  times, 110 ms delay taken off; a word counts only inside a run of 3+ exactly matched words):
  - *following*: the sweep spread over the aligner's own sentence spans, what you'd see (includes wrong sentence
    starts, so it's large where those are);
  - *shape*: only the sweep's shape inside a sentence, pinned to its first and last heard word.
  Whisper's word times are rougher than the sentence starts (no loudness refinement), so they're for comparing the two
  estimates, not an absolute figure.

## Tuning (Dawnshard tuning set)
39 variants: syllables; phonemes with the starting weights; unknown words by syllables; a grid of unstressed vowel
(0.4 / 0.55 / 0.7) × all consonants (×0.6 / 0.8 / 1.0 / 1.25) × punctuation (0.4 / 0.6 / 0.9).
- **Sentence starts:** no variant beat syllables (93.4%); all were 92.2–93.4%, a spread of a few sentences (noise).
- **Words:** every phoneme variant beat syllables (following 237–251 ms vs 261; shape 98–102 vs 107).
- **Chosen:** the starting weights (the middle of the plateau) with 0.9 per punctuation mark: in every row of the grid
  0.9 was a little better than 0.6 on words and as good or better on sentence starts. 93.2%, following 238 ms, shape
  100 ms.

## Verdict (sets never used for tuning)
| | sentence starts within 0.5 s | median gap | word starts, following | word starts, shape |
|---|---|---|---|---|
| **Dawnshard held-out**, syllables | 439/462 (95.0%) | 12 ms | 262 ms | 106 ms |
| … syllable aligner + phoneme sweep | 95.0% | 12 ms | 250 ms | 98 ms |
| … phonemes (aligner + sweep) | 435/462 (94.2%) | 12 ms | 248 ms | 98 ms |
| **Jekyll & Hyde**, syllables | 424/661 (64.1%) | 73 ms | 816 ms | 204 ms |
| … syllable aligner + phoneme sweep | 64.1% | 73 ms | 769 ms | 193 ms |
| … phonemes (aligner + sweep) | **480/661 (72.6%)** | 71 ms | **647 ms** | 193 ms |

- **(1) The aligner: kept.** Jekyll +8.5 points (its last chapter, where it fell furthest behind, 34 → 81 of 156);
  Dawnshard −0.8 points (4 of 462 sentences; the median gap unchanged), under the 1-point "hurts" line set before
  judging. On the tuning set: 93.4 → 93.2%. Rule: helps one book, doesn't hurt the other.
- **(2) The sweep and the Narrator chip: kept.** Better on both books: the shape 8 ms (Dawnshard) and 11 ms (Jekyll)
  closer; following 12–14 ms (Dawnshard) and 47 ms (Jekyll, sweep alone) closer. It needs no re-sync (worked out on
  screen from the saved starts).
- **Why phonemes help Jekyll most:** "strength" and "a" are one syllable each; "idea" is three short sounds. On a
  narrator whose pauses don't mark sentence ends, the aligner leans on lengths, so better lengths matter more; Dawnshard's
  narrator pauses clearly, so its pauses already decide.

## Checks still passing
- Experiment 1 regression test (made-up chapters, unchanged), and new: the same chapters with phoneme lengths (every
  made-up word sounded out from letters, audio made by syllables, the worst case): 96.6% / 98.3% (45 min) and 92.8% /
  96.4% (music break), above the 80% / 95% targets.
- `RealBookAlignmentTest`, new floors (today − 2): Dawnshard tuning 93.2%, Dawnshard held-out 94.2%, Jekyll 72.6%.
- `RealBookChaptersTest`, `Mp3IndexTest`: unchanged (chapter finding doesn't use lengths).

## Engine version
Saved as **6**, not 5: an engine-5 experiment on 6 Nov 2026 was never committed, but six of Dawnshard's chapters on the
emulator still carry its number. With 5 they'd count as up to date and keep that experiment's timings. 6 makes them
(and every v4 chapter) redo.

## Re-preparing books
- In Automatic mode, chapters synced by an older engine are now redone in the background, after every chapter that has
  no sync at all, through the same queue and battery switches ("Only while charging", "Pause below 20%"). "I'll pick"
  never redoes them by itself. The chapter you play or open is redone at once, as before.
- Each is a re-sync: its old timings stay in use (and the chapter shows as ready) until the new ones are saved.
- "Narrator is here" corrections are kept: a re-sync passes them to the aligner as anchors (Step 38).

## Speed
- Looking up a chapter's words (700–1,100 distinct words, one batched query): **6–43 ms** on the emulator (logged by
  `WordLengths`); the dictionary is already open (copied at app start since Step 34).
- A whole chapter: background re-syncs of Dawnshard ran at **46–48× real time** on background priority (the 13 s and
  57 s credits chapters 15× and 28×: fixed costs dominate); a full-speed dry run of the longest chapter (27.6 min) **87×**
  (`TimeSyncReceiver`; Step 30 measured ~80×). Decoding is still ~92% of the time; the aligner itself didn't get slower.
  The 4× rule asks ≥ 12×.
- Opening a book: its whole word list (5,765 distinct words for Dawnshard) is looked up once in the background: 266 ms
  on the emulator; until then the sweep uses syllables.

## Emulator check
Through tools/device-test.sh only. All on-device tests pass (new: `DictionaryTest.manyWordsPhonemesAtOnce`).
- Dawnshard's data recorded before (snapshot with fingerprints of bookmarks, highlights, notes, landmarks, reader
  settings, Timing profiles, chapters, sync map) and after: **identical except the sync rows**. All 24 chapters were
  redone in the background as engine 6 (18 were v4, 6 the old experiment's "5"), in Automatic mode, without playing.
- Of 5,706 sentence starts, 90% moved ≤ 0.1 s and 91% ≤ 0.5 s; 247 (4%) moved more than 2 s (partly the six
  experiment chapters).
- The "Narrator is here" correction (sentence 10:287 at 4,701.3 s) still holds: the sentence now runs 4,700.2–4,703.0 s.
- The reading screen logs "Word lengths: 5311 of 5765 words have phonemes, in 266 ms" when Dawnshard opens; it opened at
  the same place.
- Not done on the emulator (no ear there): judging the sweep by eye and ear while playing; that's in
  docs/phone-checklist.md (Step 40). Playing would also have moved the listening position.
