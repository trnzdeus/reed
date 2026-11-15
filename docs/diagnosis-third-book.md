# Diagnosis: why the third book scores 68.6% (Step 41b, 15 Nov 2026)

Report only; the engine and the app are unchanged. Data: `testdata/cotw-aligner/` (the app's export) and the answer key
from docs/results-final-exam.md. The measurements came from temporary scripts and tests (deleted afterwards).

## The short answer
Both earlier books were recorded with their quiet parts muted to **digital silence**: 10% of the audio at −93 to
−100 dB. This recording has natural **room noise**: its quietest 10% sits at −46 to −50 dB. The engine's rules were
tuned and checked only on the muted kind:
1. A pause is any quiet stretch of at least **50 ms**, and "quiet" is set 25% of the way from the quietest tenth to
   normal speech. Here that's only about 8 dB above the noise, so short dips inside quiet speech (soft consonants, word
   endings) count as pauses.
2. Narrator learning then measures those fake short pauses as this narrator's habits and lowers its expectations,
   accepting even shorter ones.

## The numbers
| | Dawnshard | Jekyll | **Call of the Wild** |
|---|---|---|---|
| Quietest tenth (noise floor) | −92 to −100 dB | −93 to −100 dB | **−46 to −50 dB** |
| Pauses found per minute | 28 | 25 | **69** |
| Word gaps (no punctuation) with a "pause" | 5% | 8% | **29%** |
| Pause at a true sentence start: none / median | 5% / 680 ms | 2% / 820 ms | 0% / 560 ms |
| Pause at a comma: median | 120 ms | 170 ms | 180 ms |
| Words per sentence | 9.9 | 22.8 | 18.8 |

The real sentence pauses are all there (every true sentence start has one). They're just hidden among 2.5 times as many
fake ones.

**Where the 482 misses land:**
- 185 after a comma, semicolon or dash;
- **125 between two words with no punctuation** (fake pauses; the other books barely had these);
- 74 at another sentence's start;
- 98 with no heard word nearby.

The pause Reed picked was typically 280 ms; the true one, 590 ms.

**Losing its place:** chapter 4 (53%) and chapter 7 (47%) contain runs of 46 and 69 measured misses, up to 41 s off.
Once several fake pauses in a row look plausible, the aligner drifts and only recovers late.

**Narrator learning made it worse here:** without learning (v7) this book scores 72.2%. Learning measured "sentence
pauses ~470 ms, comma pauses ~450 ms" from the fake pauses and scaled its expectations down.

**Not the cause:**
- chapter finding (7 of 7);
- LibriVox notices (every chapter's first sentence within 0.2 s);
- the sentence splitter;
- the answer key (the app's own sync agrees, with no offset);
- the sweep's shape inside sentences (132 ms, fine).

## Estimates of general fixes
These are what-if runs that change only the *inputs*. They were seen on this book, so they are estimates, not choices:

| what-if | Dawnshard tuning | Dawnshard held-out | Jekyll | Call of the Wild |
|---|---|---|---|---|
| v8 today | 95.2% | 95.6% | 93.4% | 68.6% |
| v7, no narrator learning | 95.9% | 95.4% | 91.5% | 72.2% |
| a software noise gate (frames within 3 dB of the quietest tenth → silence) | 94.1% | 94.3% | 92.3% | 77.4% |
| **a pause must last ≥ 80 ms** | 95.2% | 95.6% | 93.8% | **91.0%** |
| a pause must last ≥ 120 ms | 95.2% | 95.6% | 94.5% | 93.0% |

## Proposed fixes, ranked (all general; none is about this book)
1. **A minimum pause length that suits the recording (big gain).** 50 ms was fine for muted recordings, where every
   dip is real silence. In noisy recordings, short dips inside speech look like pauses. Choose the minimum (or make it
   depend on the noise floor: muted → 50 ms, noisy → longer) **on Dawnshard's tuning set**. Dawnshard is flat between
   50 and 120 ms, so the choice will have to be made by principle, not by this book's score.
2. **Learn only from pauses that are real.** Narrator learning should ignore pauses shorter than the minimum above, and
   blend more towards the tuned defaults when a chapter's learned pauses are implausibly short. Otherwise learning
   amplifies fix 1's problem.
3. **A noise-aware quiet threshold.** Measure the noise floor and set "quiet" relative to it (e.g. a few dB above the
   floor) rather than 25% of the way to speech. That's smaller on its own (77%) than fix 1, but it makes the rule mean
   the same thing in muted and noisy recordings.

**Rule for the fix step:**
- choose on Dawnshard's tuning set only;
- Dawnshard held-out may not drop more than 1 point;
- Jekyll and this book are checks.

**This book can't be a fair final exam again** (its numbers have now been seen). A fourth sealed book should be set aside
before the fix, ideally another un-muted home recording with a different voice, and judged once afterwards.
