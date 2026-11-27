# Plan: Step 52d – chapter finding that knows about pictures (written 27 Nov 2026, waiting for Terry's yes)

No Reed code changed for this plan. Two problems seen in Step 52's tests, diagnosed on 27 Nov; both are about which audio
belongs to which text, before any picture is read.

## Problem 1: Just So Stories – 12 stories nested under a title page
**Facts** (Gutenberg #32488, its `toc.ncx`, and Reed's import on the emulator):
- The contents are three levels deep. At the top: "Just so stories" (the book) and "Pages". Under the book:
  "JUST SO STORIES", "JVST SO STORIES" (the decorated title page, its heading drawn in capitals with V for U). And ALL the
  stories sit one level further down, under "JVST SO STORIES": "RVDYARD KIPLING", "CONTENTS", "HOW THE WHALE GOT HIS
  THROAT" … "THE BUTTERFLY THAT STAMPED", the licence. "Pages" holds 174 entries "[1]" … "[250]" (the printed book's page
  numbers) pointing at page markers inside the story files themselves (not at the scans).
- So it isn't the plates that confuse Reed: it's the nesting. Step 41e's rule (`BookSections.kt`, the `listed` filter):
  an entry nested under another becomes a section of its own only if its name looks like a chapter ("Chapter 3",
  "Stave One", a number…). "HOW THE WHALE GOT HIS THROAT" doesn't, so all 12 stories stay inside "JVST SO STORIES": the
  whole book is one giant text section, plus the tiny "JUST SO STORIES".
- The matcher (`ChapterMatcher`) then has 12 audio files ("01 - How the Whale Got His Throat" …) and essentially one
  real section; the cheapest path matched audio 10 to "Just So Stories" and audio 11 to "Jvst So Stories" (the whole
  book's text), and called the other 10 files audio only. That is why only 2 of 12 files had text.
- The titles would have matched perfectly (the audio's tags name every story), but the stories never reached the matcher.

**Fix:** when a nested run of entries under one parent has at least 3 siblings, and the parent's own text before its first
child is small (≤ 300 words: a title page, a part title) OR the siblings' titles agree with the audio files' titles,
the siblings are sections (the parent keeps only its own text, usually unnarrated). Plus: a contents list whose entries
are only page numbers ("[12]", "12", "p. 12", "Page 12": Gutenberg's "Pages" list) is never a source of sections.
The rule that keeps picture captions and subtitles inside their chapter stays for runs that don't meet this (a caption
list is short entries spread through one chapter; their titles never agree with audio file titles).
Finder version 8 (books whose sections change are re-found and re-synced in the background, keeping places: sentence
IDs never change, chapters are only ranges of them).

## Problem 2: chapter finding counts only the text's words
**Facts** (TEST 51, 13 chapters, a Kokoro narration that reads 54 picture lines):
- One file without markers: the finder shares the audio out by each chapter's words (then refines with pauses, σ 5 s).
  Picture words aren't counted, so every chapter after a read picture comes too early. Reed placed Chapters 3–13 14–40 s
  off (Chapter Five at 145 s; really 163 s); the share alone says up to 30.9 s off.
- One file per chapter: the matcher compares each file's length with its text's words. Chapters that are mostly picture
  words look "too long" for their text, and the cheapest path paired Chapter Four's text with the fifth file, and so on.
- What would fix it, computed from TEST 51's key (start of each chapter by the share, against the truth):

| Words counted | Worst chapter start error |
|---|---|
| text only (today) | 30.9 s |
| text + every picture line ≥ 3 letters | 31.5 s (unread lines, e.g. the clipping's 25 and the map labels, overshoot) |
| text + picture lines at weight 0.25 / 0.5 | 19.1 s / 18.7 s |
| text + the picture lines actually read | **4.1 s** (inside the pause search's 5 s: the long pauses then pin every break) |

  So no fixed weight works: the finder needs to know which picture lines are read, which only the picture pass knows.

**Fix (two parts):**
1. **Use what the picture pass decided.** The OCR (cheap: ~0.1–0.6 s a picture) runs at import or just before chapter
   finding, so every picture's lines are known. When a chapter's picture pass has decided its lines, the breaks of the
   chapters after it that aren't synced yet are found again with the read lines' words added (one file: the share; many
   files: the matcher's lengths). Chapters already synced stay as they are unless their stretch moved (then the normal
   background re-sync, keeping the old timing until the new one is saved).
2. **Hear the chapter title.** Where a chapter's text starts with a heading ("Chapter Five. A Song for the Harbour."),
   the speech model listens ±45 s around the guessed break for those words (forced alignment of the heading only, the
   landmark machinery of Step 45, model loaded per batch) and puts the break there when the ears agree (the same ≥ 0.75
   match). This works even before any picture is decided, and for any narrator who reads titles. CLAUDE.md already plans
   it ("optionally confirm the spoken 'Chapter X' later with landmarks").
For many files, the matcher also gets the read lines' words, and a title match (tags vs contents) outweighs a length
mismatch when picture words are known to be missing.

**How TEST 51 would come out:** with the heading search alone, all 13 breaks within the pause search's reach (every TEST 51
chapter opens with "Chapter N."); with part 1 alone, ≤ 4.1 s before the pause search, ≤ 1 s after it. On the per-chapter
copy, the matcher pairs all 13 files by title. Then Step 52's picture pass places all 54 read lines (it placed 24/24 in
the chapters that were paired right).

## Checks
- Mac: `RealBookChaptersTest` (all five books' chapter breaks) unchanged; `ChapterMatcherTest` + new cases (nested
  story lists, page-number lists, a caption list that must stay inside its chapter); Just So Stories: 12 of 12 files
  paired by title; TEST 51: 13 of 13 breaks within 1 s (single file) and 13 of 13 files paired (multi-file).
- The five-book floors (RealBookAlignmentTest, incl. Dawnshard): no book worse (chapter finding feeds the aligner).
- Dawnshard's chapters byte-for-byte unchanged (no nesting, no read pictures: finder 8 must give the same sections).
- Emulator: Just So Stories TEST copy: all 12 stories synced; its pictures then tried; Dawnshard unchanged.

## Time: about 4–5 hours of heavy time (two parts; part 1 of the fix, the contents, alone ~1½ h)

## Risks
- **Other books' sections change** with the new nesting rule: guarded by the five-book chapter tests and Dawnshard's
  byte-for-byte check; finder 8 re-finds in the background, keeping places.
- **Re-finding chapters after the picture pass** could move a chapter someone is reading: only chapters not yet synced
  are re-found; a synced one is redone as a normal re-sync (old timing kept until the new one is saved).
- **Hearing titles costs model time** at the start of every chapter: a few seconds per chapter, background only.

## Questions for Terry
1. Do the two parts in one step, or the contents fix first (it fixes Just So Stories alone, ~1½ h)? Recommendation:
   contents first, then the heading search.
2. Should the heading search also run on books without pictures (it would also catch narrators who skip a preface)?
   Recommendation: yes, but measured on the five books before it's switched on.
