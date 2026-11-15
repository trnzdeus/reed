# Diagnosis: why Jekyll & Hyde syncs worse than Dawnshard (Step 40b, 15 Nov 2026)

**Question:** with engine v6, 72.6% of Jekyll's measured sentence starts are within 0.5 s (word starts ~650 ms off),
against 94% for Dawnshard (~250 ms). Why? This step only investigates; the engine and the app are unchanged.

**Short answer:** this narrator pauses at **semicolons and colons** almost as long as at full stops, and the book's long
Victorian sentences are full of them. The engine expects a sentence end to have a pause of about 350 ms and has nowhere
to put a 450–630 ms pause in the middle of a sentence. So it takes such a pause as the next sentence's start and loses its
place for a few sentences. Dawnshard has one semicolon in 5,706 sentences, so tuning on it never met the problem. Two
general fixes, tried as estimates, take Jekyll from 72.6% to ~87–88% without lowering Dawnshard (section 5).

How it was measured: everything on the Mac, from data already in testdata/ (the aligner exports with text, `truth.tsv`,
Whisper DTW word times; see docs/test-material.md). The engine's results were dumped by a temporary test (deleted
afterwards); the analysis scripts lived in the scratchpad. No emulator use.

**Correction to earlier notes:** Step 39c said this reader "runs sentences together and pauses at commas". The numbers
below show that's wrong. She pauses *longer* than Dawnshard's narrators before sentences (median 820 vs 660 ms), and
leaves no pause before only 3% of them (Dawnshard 6%). The real difference is semicolons. Also, Dawnshard has **two**
narrators, Kate Reading and Michael Kramer (the M4B's narrator tag; voice pitch per chapter: about 145–190 Hz for most
chapters, about 90–125 Hz for the Prologue and chapters 3, 7, 11, 13 and 15). Our docs said one narrator.

## 1. The third test book: set aside, sealed
**The Call of the Wild** (Jack London): Project Gutenberg #215 EPUB, and LibriVox's solo reading by Tom Crawford
(archive.org `callofthewild_tc_1010_librivox`). Seven MP3s, one per chapter, about 3 h 34 min, 22 kHz 64 kbit/s.
- Chosen because the first two books are read mostly in a higher, female-range voice (Kate Reading's chapters ~145–190 Hz,
  Kristin Hughes ~163 Hz), so the third needed a male-range voice. Crawford's measures a median pitch of **103 Hz**. It is also a
  different author, era and style: plainer sentences, an outdoor adventure story.
- Files: `testdata/call-of-the-wild/` (git-ignored); sources in docs/test-material.md.
- **Sealed:** not imported, exported, ear-checked or listened to. The only measurement made was the pitch of one
  chapter, to choose between two readings. It will be judged once, after the fixes, so it stays a fair test.

## 2. Jekyll's misses, broken down
### Per chapter (engine v6; 661 measured sentence starts)
| file | within 0.5 s | median gap | misses | in runs (≥ 3 misses in a row) | words / sentence | ; : per sentence | sentences > 40 words |
|---|---|---|---|---|---|---|---|
| 01 | 60/66 (91%) | 61 ms | 6 | 0 | 20.9 | 0.51 | 10% |
| 02 | 61/85 (72%) | 66 ms | 24 | 11 (3 runs, worst 8.1 s) | 21.0 | 0.37 | 11% |
| 03 | 20/24 (83%) | 61 ms | 4 | 0 | 18.6 | 0.56 | 12% |
| 04 | 30/35 (86%) | 64 ms | 5 | 0 | 26.0 | 0.64 | 19% |
| 05 | 39/52 (75%) | 72 ms | 13 | 3 (worst 4.7 s) | 16.5 | 0.51 | 7% |
| 06 | 28/40 (70%) | 65 ms | 12 | 4 (worst 4.1 s) | 23.7 | 0.75 | 18% |
| 07 | 15/17 (88%) | 73 ms | 2 | 0 | 15.9 | 0.31 | 3% |
| 08 | 97/122 (80%) | 73 ms | 25 | 10 (3 runs, worst 13.3 s) | 18.3 | 0.35 | 9% |
| 09 | 49/64 (77%) | 71 ms | 15 | 6 (worst 16.1 s) | 24.9 | 0.47 | 17% |
| **10** | **81/156 (52%)** | 81 ms | 75 | 64 (11 runs, worst 25.6 s) | **32.4** | 0.73 | **30%** |
| Dawnshard (all) | 94% | 12 ms | | none seen* | 9.9 | 0.01 | 0.2% |

\* Dawnshard's measured sentences are about one in twelve, too sparse to see runs. Its misses are spread one per
chapter or so.

**Drift or isolated?** See [the gap chart](diagnosis/jekyll-gaps.svg): one row per file, a dot per measured sentence
(Reed's start minus the true start). The misses mostly come in **short runs**. The aligner loses its place for 3–8
sentences, 3–16 s off, then gets back on track, usually within a paragraph. Her **pace is steady** (speech time per unit
varies only ±5% across 5-minute windows of the longest chapters), so it isn't a slow drift.

**By sentence length** (measured starts): under 10 words 79%, 10–20 words 81%, 20–35 words 74%, 35–60 words 60%,
over 60 words 46%. A start after a sentence of more than 35 words is right only 65% of the time (83% after one of
10–20 words).

### Every miss classified (181 of 661)
The rules are applied in this order and are repeatable (scripts described above):

| class | count | what it means here |
|---|---|---|
| 1. Ear-check error / truth unsure | 38 | Whisper's own first-word time disagrees with the truth by > 300 ms, or the first words weren't matched. Rechecked: **11** have Whisper agreeing with *Reed* (truth wrong, Reed right); 17 unclear (gaps 0.5–1 s); 5 real misses; 5 not heard clearly |
| 2. Text/audio mismatch | 12 | 3+ words skipped, added or changed near the sentence, or the chapter's first sentences: chapter 10's LibriVox notice is still not skipped (5 starts placed 0–25 s early). Others: small edition differences ("his love of me" vs "of life") |
| 3. Sentence splitting | 0 | none found (section 4) |
| 4. Pause detection | 5 | no detected pause within 0.15 s of the true start (she ran straight on) |
| 5. Lost its place (run) | 85 | 3+ measured misses in a row, same direction |
| 6. Isolated wrong pause | 41 | a single miss, a real pause existed at the true start |

**The common thread (across classes 5 and 6):** in **88 of 126** of these misses, Reed's chosen start sits right after
punctuation *inside* the previous sentence. That's **33 after a semicolon or colon** and **48 after a comma** (taken from
which heard word is at Reed's time). Overall, 97 of all 181 misses land on such a clause pause.

**Examples** (file, time in the file):
- *Run, semicolons:* file 10, 40:31–46:07. Sentences 190–212 are long ("…it was always as Hyde that I awakened.
  Under the strain of this continually impending doom…"; "God knows; I am careless; this is my true hour of death…").
  Reed puts each start at a semicolon or comma pause in the previous sentence, 6 s early at first and 20.6 s by 45:48,
  and doesn't recover before the chapter ends.
- *Run, commas:* file 02, 03:25–03:38 ("At sight of Mr. Utterson, he sprang up…", "The geniality, as was the way of
  the man, was somewhat theatrical…", "For these two were old friends, old mates both…"): three starts 5–6 s late, each
  placed at a comma pause.
- *Isolated:* file 01, 08:12 ("The next thing was to get the money; and where do you think he carried us…"): 2.0 s late.
  File 02, 05:08: 2.2 s early.
- *Truth wrong, Reed right:* file 01, 02:41 ("For all that, the two men…"): truth 41.30 s, Reed 41.95 s, Whisper hears
  "For" at 41.91 s. File 01, 12:07 ("It was a man of the name of Hyde."): truth 07.06, Reed 07.67, Whisper 07.63.
- *Mismatch, LibriVox notice:* file 10 starts with ~27 s of the notice and title. Reed puts the heading at 0:01.5 and the
  first sentence at 0:06; the narrator starts the text at 0:30.
- *Pause detection:* file 05, 02:37 ("I bind my honour to you that I am done with him in this world."): no pause
  before it.

### The last chapter (81 of 156)
- **Start:** the LibriVox notice isn't skipped (5 misses up to 25.6 s early). Recovered at sentence 10 (02:30). The
  Step 39c rule allows a 60 s intro, but here the notice runs straight into the heading with only a short pause, and the
  aligner prefers starting at the first sound.
- **Middle:** 9 short runs of 3–7 sentences, 3–14 s off, each recovered within a paragraph.
- **End:** from 40:31 to the last sentence (46:07) a run of 16 measured misses, up to 20.6 s early, never recovered.
  This stretch has the book's longest sentences (32 words on average in the chapter; 30% over 40 words) and the most
  semicolons and colons (0.73 per sentence).

## 3. The two recordings compared
| | Jekyll (Kristin Hughes) | Dawnshard (Kate Reading / Michael Kramer) |
|---|---|---|
| Recording | home, 22 kHz mono MP3 | studio M4B |
| Noise floor (10th-percentile loudness) | −93 to −100 dB (digital silence between phrases) | −92 to −100 dB (same) |
| Quiet threshold (`Pauses.threshold`) | −74 to −80 dB | −73 to −79 dB |
| Speech level (median / 90th pct) | −30 / −20 dB | −27 / −15 dB |
| Pause before a sentence start: none / median / ≥ 350 ms | 3% / 820 ms / 87% | 6% / 660 ms / 82% |
| Pause before a paragraph start (median) | 1,035 ms | 920 ms |
| Pause at a comma: none / median / ≥ 350 ms | 36% / 180 ms / 26% | 44% / 105 ms / 29% |
| **Pause at a semicolon / colon: none / median / ≥ 350 ms / ≥ 500 ms** | **6% / 455 ms / 65% / 44%** (494 measured) | (1 in the whole book) |
| Pause at a dash (median) | 360 ms | 310 ms |
| Word gaps with no pause | 94% | 96% |
| Words per sentence | 21 (chapter 10: 32) | 10 |
| Pauses inside a sentence | 2.4 per sentence | 1.0 |
| Speaking pace (speech ms per unit) | 193, steady (±5% across a chapter) | 224 |

The recordings themselves are alike: the same kind of digital silence between phrases, the threshold landing in the
same place, clear pauses, steady pace. The narrator's habits and the text are different.

**Where the engine's assumptions break on Jekyll:**
| assumption (engine v6) | Jekyll | Dawnshard |
|---|---|---|
| A sentence end has a pause of about 350 ms (`sentencePauseFrames` 35), a paragraph end 900 ms | ✗ semicolons/colons: median 455 ms, 65% ≥ 350 ms, so they look like sentence ends; real sentence ends are ~820 ms | ✓ (no semicolons) |
| Only a pause *shorter* than expected weighs against a sentence end; a longer one hardly counts | ✗ a 450–600 ms clause pause isn't "too short", so it costs almost nothing as a fake sentence end | ✓ |
| A sentence's inside pauses are fewer and shorter than the pause at its end | ✗ 2.4 inside pauses per sentence; 11% of sentences contain an inside pause at least as long as their own end pause | ✓ 1.0 per sentence |
| Sentence lengths are predictable from text | ✓ mostly; the error grows with length, and 30% of chapter 10's sentences are over 40 words | ✓ |
| Pace is constant through a chapter | ✓ (±5%) | ✓ |
| An intro may take up to 60 s where a file starts (Step 39c) | ✗ in chapter 10 only: the notice runs into the heading with a short pause | n/a |
| Text and audio match | ✓ mostly (small edition differences) | ✓ |

**Smaller, measurement-side:** the Jekyll truth itself is shaky in places. 11 "misses" are truth errors, and its starts
sit ~100 ms after Whisper's word times because Step 39c's calibration added +91 ms, so part of the "64 ms early" on
correct sentences is the truth's own offset. Against Whisper, Reed is about +40 ms on Jekyll (−10 ms on Dawnshard).

## 4. The sentence splitter on Jekyll's text
Every split of all 1,123 Jekyll pieces (and Dawnshard's 5,706) was scanned for these patterns:
- ending in an abbreviation or initial;
- the next piece starting in lower case or with a closing quote;
- 1–2-word pieces in mid-paragraph;
- ending at ; or : or a dash;
- an end mark followed by lower case inside a piece.

**No wrong splits were found.**
- "Mr.", "Mrs.", "Dr." are never split (they occur hundreds of times).
- *"Indeed?" said Mr. Utterson* stays in one piece, which is right.
- The suspects were all correct:
  - "No." used as a word;
  - "M.P." at a true sentence end;
  - the letter signature "H.J." and "P.S.—";
  - 2 pieces ending at a colon before a quoted letter (a real break: the letter is a new block in the EPUB).
- Dawnshard: no wrong splits either (its many 1–2-word pieces are short lines of dialogue: "There!").
- So the splitter isn't a cause. Semicolons and colons are *correctly* not sentence ends. The problem is that the
  engine treats every pause inside a sentence as ordinary.

## 5. Proposed fixes, ranked by expected gain
Each one was estimated with a what-if run. Only the *inputs* to today's engine were changed, so these are estimates,
not engine changes:

| what-if (inputs changed, engine untouched) | Dawnshard tuning | Dawnshard held-out | Jekyll |
|---|---|---|---|
| today (engine v6) | 93.2% | 94.2% | 72.6% |
| A: each `;` / `:` clause aligned as its own piece | 93.4% | 94.2% | **86.7%** |
| B: expected sentence pause learned per chapter, 0.45 × the typical long pause | 92.6% | 94.6% | 77.0% |
| B, 0.55 × | 93.0% | 95.0% | 84.1% |
| B, 0.65 × | 93.8% | 94.8% | 87.0% |
| A + B (0.65 ×) | 94.0% | 95.0% | 88.5% |

1. **A. Clause pieces (general; biggest gain, +14 points estimated).** Let the aligner place `;` and `:` clauses as
   pieces of their own, with the option of no pause between them (its existing "merge" step), and keep the sentence
   start as the first piece's start. Narrators commonly pause at semicolons and colons, and this gives those pauses
   somewhere to go instead of being mistaken for sentence ends. It does nothing where a book has none (Dawnshard
   unchanged), so it can't hurt. Bonus: the sweep gets a real time inside long sentences (word shape error was 193 ms on
   Jekyll vs 98 on Dawnshard).
2. **B. Learn each narrator's pause lengths per chapter (general; +11–14 points estimated; this is "narrator learning",
   CLAUDE.md Step 5 item 4).** The expected sentence pause comes from the chapter's own pauses (e.g. the median of its
   longest n−1 pauses, n = number of sentences, × a fixed factor), instead of the fixed 350 ms. Then a 450 ms clause
   pause counts as "too short" for a narrator whose sentence pauses are 800 ms. It mainly helps the comma landings (48 of
   the 126 run/isolated misses). The factor must be chosen on Dawnshard's tuning set only (there 0.65 scored best,
   94.0%), never on Jekyll.
3. **A + B together:** about 88% estimated. Most of B's gain overlaps with A's.
4. **C. Chapter-start intro (general; about +0.8 points).** When a file starts with speech that the text doesn't have
   (a LibriVox notice, credits), prefer the first clear break inside the 60 s window over the very first sound. Only
   chapter 10 is affected now (5 starts).
5. **D. Better truth for Jekyll (measurement, not engine; about +1.7 points of apparent accuracy).** Re-measure Jekyll's
   truth with the DTW transcripts and the ear check's onset rule (no +91 ms calibration), so 11 false misses and the
   ~60 ms offset go away. This doesn't change what you hear, only how fairly it's scored.

Nothing book-specific is proposed. Fixes ruled out as not general: special-casing "Henry Jekyll's statement", tuning
anything on Jekyll's chapters, or treating LibriVox titles specially.

**Realistic target for Jekyll:** about **85% within 0.5 s** after A and B (the estimates say 87–88%; I allow a few points
for the estimates being optimistic). Plus about 1.7 points from D if the truth is re-measured. The rest is unclear truth
and genuine ambiguity in very long sentences.

**Rule for Dawnshard:**
- The held-out set may not drop more than **1 point** (94.2% → at least 93.2%).
- Anything chosen (e.g. B's factor) is chosen on the tuning set only.
- Jekyll is a check, never a training set.
- The Call of the Wild is judged once, at the end.

## Lesson
A rule that works on one book can be invisible on it: Dawnshard has no semicolons, so "pauses at semicolons" never came
up. The second book showed the problem, but the first explanation ("she runs sentences together") was a guess. Measuring
pause lengths by punctuation replaced the guess with the real cause.
