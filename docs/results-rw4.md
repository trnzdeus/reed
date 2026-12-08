# RW4 results: Rhythm of War's interludes as their own sections, and the "Music" title (night 2026-12-08)

Fixes misses 1 and 3/track 18 of docs/diagnosis-rhythm-of-war.md. Numbers, chapter numbers and section numbers only; no
book text. Local detail: local/rhythm-of-war/ (rw4-before-names.tsv, rw4-after-names.tsv, answer-key-rw1.tsv = the key
before RW4).

## What changed
1. **A title drawn as a picture counts as a heading** (finder version 9). Each interlude's heading in this EPUB is a
   picture inside an `<h1>`, its name only in the alt text. The EPUB reader now remembers that a picture sits inside a
   heading (`Block.Image.heading`, its level; sentence numbering untouched). Step 52d's rule for chapters nested under a
   title page (`BookSections.nestedRuns`) counts such a picture as the entry's heading when no heading of text opens it
   and its alt text's letters are the contents label's (the same test as for a text heading).
   - NOT used for shown names (`nameOf`), though the plan said "and nameOf": the alt text is in capitals ("3. THE …"),
     and the tidied capitals read worse than the contents label ("3. the Fourth Bridge" instead of "3. The Fourth
     Bridge"; 40 chapter names changed on the first try). Names stay as they were in every book.
2. **One-word audio-only names match only a whole name.** `ChapterMatcher`'s audio-only words ("music", "credits",
   "intro", "outro", "preview", "sample", "audible") count only when they are the whole name ("Music", "03 - Credits"),
   never as a word inside a chapter's name (chapter 15's title ends in "Music"). The longer phrases ("opening credits",
   "this is audible"…) still count anywhere in a name (a CHOICE: the plan said "whole name only"; a track called
   "<Book> - Opening Credits" is common and should stay audio only).
3. **Listening rule version 2** (`OpeningCheck.VERSION`): the check's verdicts name sections by their number, and a book
   whose sections changed (Rhythm of War: 12 more) must not keep old numbers; the audio-only change also changes a
   verdict ("no text" → clear for chapter 15). So every book's openings are heard once more in the background (Mac:
   136 openings in ~136 s; phone ~4× that), then paired again; a pairing that doesn't change is kept as it is.
4. **Saved chapters kept where nothing changed.** A book saved by finder 7 or 8 whose sections are the same under the old
   and the new rule keeps its chapters exactly (no re-sync); only Rhythm of War (and Just So Stories, from finder 7) are
   looked at again.

## Results (Mac)
- Rhythm of War: 155 sections (was 143): each of the four "Interludes" title pages keeps 0 words and its three interludes
  are sections of their own; every other section has the same text and name (`TocSectionsTest.rhythmOfWarSplitsOnlyItsInterludes`).
- Pairing (OpeningListenStudy, with listening): **135 of 136 audio chapters paired right** (was 123), 132 with the right
  sync status (was 120). Tracks 23–25, 50–52, 82–84, 110–112 each read their own interlude (117–155 words a minute, no
  SYNC UNSURE by pace); track 18 (chapter 15) is no longer doubted (clear, 0.92). Every other key chapter unchanged
  (0 different). The answer key was rewritten (exactly those 13 rows changed).
- Still known misses: track 136 (closing credits, paired with About the Author; RW5) and three chapters paired right but
  doubted because the narrator first reads pages that exist only as pictures: 26 and 85 (Part pages), and now 82 (I-7:
  the group's title page and a sketchbook page first). All three are RW5's "miss 3".
- Other books: every other test EPUB's sections identical under finder 8 and 9 (`TocSectionsTest`); the five tuning
  books' verdicts all agree, Razorblade 47 of 47.
