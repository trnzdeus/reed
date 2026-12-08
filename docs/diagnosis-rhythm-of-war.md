# Diagnosis: Rhythm of War (RW1, night 2026-12-08)

Terry's own copy (EPUB + one M4B, 57:26:57, 136 markers named "001" … "136"), the seventh local regression book
(docs/plan-rhythm-of-war.md). Numbers, chapter numbers and section names only; no book text. Local detail:
local/rhythm-of-war/ (rw1-pairing.tsv, answer-key.tsv, rw1-every-chapter.tsv, rw1-timing.txt).

## What Reed does with it (its own import path on the Mac, the R3 listening check included)
- 143 text sections, 136 audio chapters. The listening check heard all 136 openings in 136 s: 121 clear, 10 "no text",
  5 unsure. It changed 7 pairings (all around the interludes, see below).
- **123 of 136 audio chapters are paired with the right text**, and 120 of those also get the right sync status.
- Terry saw the sync work on the phone: that is true for the chapters he tried. The misses below are in other places.

## Miss 1 (12 tracks): each group of three interludes is ONE section
The book has 12 interludes, in four groups of three, each group under an "Interludes" contents entry (a title page with
no words; each interlude is its own file and its own nested contents entry). The narrator reads each interlude as its
own audio track: tracks 23–25, 50–52, 82–84, 110–112.
- Reed makes ONE section per group ("Interludes", 4,476–9,171 words). The first track of a group gets all three
  interludes' text (268–492 words a minute; only track 50 is caught as SYNC UNSURE by its pace, tracks 23 and 110 are
  not, track 82 is doubted by its opening); the other two tracks get no text (track 24 is paired with the next Part's
  empty title page). So in those 12 tracks the highlight is wrong or missing.
- Most likely cause: Step 52d's rule for stories nested under a title page (`BookSections.nestedRuns`) needs each nested
  entry to start at a heading named like the entry. Here every interlude's heading is a **picture** (the title is only
  its alt text), so no heading is found, the run doesn't count, and the nested entries (which don't look like chapters:
  "I-1. …", no chapter number) stay inside their parent. Numbered chapters nested under Part pages pass anyway
  (`looksLikeChapter`), which is why only the interludes are hit.
- Fix idea (not done in RW1): let a picture heading's alt text count as the heading's name in `nestedRuns` (and
  `nameOf`), so each interlude becomes its own section. That changes sections, so finder version 9: books whose sections
  don't change keep their saved chapters (as in 52d); Rhythm of War's interlude tracks would be re-paired and re-synced.

## Miss 2 (1 track): the closing credits are paired with "About the Author"
Track 136 (0.8 min) is the publisher's closing credits. The listening check is unsure about it (best 0.25), so the
matcher keeps the pairing by length with "About the Author" (152 words); the check then doubts it, so it gets no
highlight. Harmless on screen, but wrong. Fix idea: an unsure verdict whose best match is the book's own front or back
matter and whose audio is under ~1 min at the very end may be audio only.

## Miss 3 (3 tracks): paired right, but SYNC UNSURE
- Track 18 (chapter 15): the chapter's name ends in "Music", a word on the matcher's audio-only list
  (`ChapterMatcher.AUDIO_ONLY`, meant for a track called "Music"). So the section counts as "extra", the listening
  check calls its clear match (0.92) "no text", and the chapter is doubted. Fix idea: the audio-only words should
  only match a whole name ("Music", "Opening credits"), not the last word of a chapter's name.
- Tracks 26 and 85 (chapters 20 and 73): each starts with a Part page read aloud (the Part's name, then words that are
  only in pictures: a map and a page of glyphs). The Part page has no words in the text, so the opening sounds unlike
  any section (best 0.30 and 0.22) and the chapter is doubted. Fix idea: a doubted chapter whose heard opening matches
  its own section later in the 90 s (after the picture words) is fine; or let a weak, unsure verdict never doubt a
  pairing that lengths and order agree on.

## Miss 4 (found while timing): the sentence aligner "guesses" in 7 rightly paired chapters
The sentence sync alone (no landmarks yet) was run on all 127 audio chapters with text. In 12 the aligner found no
placement and spread the sentences evenly (a guess: SYNC UNSURE, chapter-level follow, until the landmark pass). Five
of those are wrongly paired tracks (23, 51, 82, 110, 136; expected: three interludes' text, or credits; this run used
the pairing before listening, where track 51 rather than 50 gets the second group's text). The other **7 are paired right**: tracks 5,
15, 45, 90, 92, 106 and 126 (both pace groups, 129–147 words a minute). It is not the 3 s start window (60 s also
fails) and not the clause pieces (without them it also fails).
- On sample track 5 the landmark pass then rescued it: 70 landmarks kept (one left out), 587 of 590 starts moved, and
  the word pass timed every word. So on the phone those chapters most likely show SYNC UNSURE for a while and are then
  fine. Still worth a look: an aligner with no anchors should not run out of placements (the beam pruning, or a cost
  that rules out every path, in a long chapter with fewer pauses per sentence: 794 pauses for 590 sentences, against
  1,032 for 619 in track 12).

## After RW4 (night 2026-12-08, docs/results-rw4.md)
Miss 1 and track 18 of miss 3 are fixed: 135 of 136 paired right, 132 with the right status. Track 82 (I-7) is now
paired right but doubted, the same kind as tracks 26 and 85 (its opening is the group's title page and a sketchbook page,
both pictures): RW5's miss 3 now covers 26, 82 and 85.

## After RW5 (night 2026-12-08, docs/results-rw5.md)
Miss 4 is fixed: the cause was the search's beam (a cheap wrong answer that skips audio pushed the right one out); a failed
search is now run again with a wider beam. The 7 rightly paired chapters are placed (track 5: the landmark pass moves 5 of
590 starts, was 587). Misses 2 and 3 are unchanged: no rule was found that fixes them without also accepting wrong
pairings.

## Fix items (added after RW3, docs/todo.md)
- RW4: interludes as their own sections (miss 1) and the "Music" title (miss 3, track 18).
- RW5: why the aligner guesses in 7 rightly paired chapters (miss 4), then the closing credits (miss 2) and the Part
  pages (miss 3, tracks 26 and 85).
Each must keep the answer key's right chapters as they are (OpeningListenStudy.rhythmOfWarPairsAsTheAnswerKey), the five
floors, Razorblade 47 of 47 and Dawnshard byte-for-byte.
