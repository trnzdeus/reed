# Results: Step 52d – chapter finding that knows about nested contents and spoken titles (W7, night 5 Dec 2026, run 8)

Plan: docs/plan-step-52d.md. Branch step-52d-chapters. No database change (v32 stays).

## Part 1: stories nested under a title page are chapters (finder version 8)
**Problem:** Just So Stories' contents put all 12 stories one level under the decorated title page. Step 41e's rule kept
nested entries inside their parent unless their name looked like a chapter ("Chapter 3", "Stave One"…), so the book was
two sections (9 words + 33,809 words) and only 1 of 12 audio files was paired with its story.

**Rule (`BookSections.nestedRuns`):** entries one level under the same parent become sections of their own when
- at least 3 of them start at a heading of their own (the heading's words are the entry's label), and
- the parent has at most 300 read-aloud words before its first nested entry (a title page or a part title).
Page-number entries ("[12]", "p. 12", "Page 12") never count. Captions and subtitles still stay inside their chapter
(they don't start at a heading named like them, or come alone, and a chapter has more than 300 words before them).

**Results**
| Check | Result |
|---|---|
| Just So Stories (12 LibriVox files) | **12 of 12** files paired with their story (was 1 of 12); new `JustSoStoriesChaptersTest` |
| Every other test EPUB (30 files incl. Dawnshard, the five books' copies, Razorblade, TEST 51) | sections **identical** under both rules (`TocSectionsTest.theRealBooksSectionsAreUnchangedByNestedRuns`) |
| Made-up EPUBs | nested stories → sections; 3 captions under a chapter and a short part title with captions → stay inside |
| RealBookChaptersTest (five books) | unchanged, all pass |

**Finder version 8 without re-finding everyone:** a book saved by finder 7 whose sections are the same under both rules
keeps its saved chapters exactly (found breaks and pairing; only the version stamp changes), so nothing is synced again.
Only books whose sections changed (Just So Stories) are looked at again.

## Part 2: a one-file book's break moves to the heard chapter title (`TitleBreak` v1)
**Problem:** with one audio file and no markers, breaks come from the words' shares and the pauses. Words the text
doesn't count (a picture's lines read aloud) put TEST 51's breaks 13–54 s off.

**Rule:** after the pause search finds a break, the speech model hears ±45 s round it (the chapter refiner, model loaded
once per chapter, closed after). If at least 75% of the chapter title's words are heard in order (a "Chapter N" title
needs that exact number right after the label), the break goes 0.75 s before the title's first word, when:
- it moves at least 1 s and stays between the found breaks next to it (a guessed neighbour doesn't count);
- moving **earlier** (title heard before the break): always;
- moving **later**: only when the words heard before the title are book text: ≥ 75% the previous chapter's last words,
  or ≥ 15% with no spoken-notice words ("LibriVox", "recording", "public domain", "volunteer", "visit").
Switch: `ReedApplication.TITLE_BREAKS_ON` (on).

**Measured on the Mac** (`TitleBreakStudy`: the five books' one-file copies, every break as the pause search found it,
heard with Reed's own model path; numbers only):
| Book (one file) | Breaks | Title heard | Moved | Right before → after |
|---|---|---|---|---|
| Dawnshard (VBR and CBR copies) | 24 + 24 | 0 | 0 | 24 → 24 each |
| Jekyll | 9 | 9 | 0 | 9 → 9 |
| The Call of the Wild | 6 | 6 | 0 | 6 → 6 |
| A Christmas Carol | 4 | 0 | 0 | 4 → 4 |
| Pride and Prejudice | 60 | 23 | 0 | 60 → 60 |

No right break was harmed. The first version (move to any heard title) put all 9 of Jekyll's breaks after LibriVox's
spoken notice, outside its answer key: hence the "later only after book text" rule. Words heard between a right break and
the title scored 0.15–0.42 as the previous chapter's ending (a notice); with each break put 20 s too early inside plain
text they scored 0.88–0.96, and P&P's 23 such breaks all moved back right.

**On the emulator** (`TitleBreakRun`, the public-domain made-up TEST 51 book as ONE MP3, "Reed Test Pictures TEST W7 one
file", made with `tools/make-test-w7-onefile.py`):
| | Breaks within 2 s of the "Chapter …" line |
|---|---|
| Before (pause search only) | 0 of 12 (13–54 s early) |
| After | **11 of 12** (each 1.3–1.5 s after the line's piece start, i.e. on the voice) |

Chapter 13's title wasn't recognised ("thirteen" not heard as the number), so its break stays 18 s early. Cost: ~2.8 s
per break on the emulator (model load + 90 s of audio heard); the whole 13-chapter book found in 109 s; peak memory 481 MB
in the test process (the bar for Reed's own process is checked in the timing session). Breaks already found (Dawnshard on
the emulator) are never heard again.

## Not done / open
- Chapter 13 of TEST W7: a misheard number word. A looser number match could fix it but risks "end of chapter three,
  chapter four"; left for later.
- Re-finding breaks after the picture pass (plan part 2.1): not needed for TEST 51 now (the heard titles place them).
- Many files: the matcher with the read picture lines' words (plan): not built; TEST 51's per-chapter copy pairs by title.
