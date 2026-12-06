# W8b: an unread caption tinted during a picture's words (6 Dec 2026)

## The problem
TEST 51 chapter 4: while the narrator reads the poster's words, the caption under it ("A poster from the summer fair.",
not narrated) was tinted as the current sentence (docs/screenshots/w8/1-picture-moment-poster.png). The aligner only knows
the book's text: the poster's words are audio with no text, so it laid the unread caption over them.

## The fix (screen only; no sync data changes)
The item allowed two fixes: move the caption out of the picture's stretch in the sync data, or skip its tint while the
picture is read. The second was chosen:
- it is exactly what the design says the band is for ("the picture's version of the sentence tint");
- it changes no saved timings, so no five-book accuracy risk and nothing to migrate (Dawnshard's byte check not needed:
  nothing in the database is touched);
- a caption that *is* narrated after the picture still gets its tint once the picture's words are done.

Rule (`PictureMoment.startsAmongWords`, `PictureMoments.shownSentence`): while a picture's words are read (from 0.15 s
before the first word until the last word is done), a sentence whose start lies between the band's start and the last
word's start isn't tinted; the tint steps back to the sentence before it (the text above the picture, already shown as
said in full by W8's `readingPictureAfter`), or none at the very start of a chapter. The bookmark (the heard sentence)
and the "never back a sentence" hold are unchanged.

## Tests
- Unit tests +3 (PictureMomentsStateTest): the caption skipped only while the words are read; a sentence after the words
  never touched; only captions at a chapter's start = no tint; the window's exact edges.
- Computer tests: 656 ran, 0 failed (app 307, archive 15, data 68, epub 64, sync-engine 202); the five floors pass, all
  five books ran (Dawnshard included).
- Emulator (Pixel 8, debug build through tools/device-test.sh): on-phone app tests 82 / 0 failed; Reed's data intact.
  By hand on TEST 51 chapter 4, at the same moment as W8's screenshot: the band is on the poster, the sentence above it
  keeps its tint (fully read), and the caption has NO tint (docs/screenshots/w8b-caption-1..3.png: just before, the band
  appearing, the words being read). Before the fix: docs/screenshots/w8/1-picture-moment-poster.png.
