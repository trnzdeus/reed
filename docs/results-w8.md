# W8 / Step 52b: the picture moment ("Hear the picture") (6 Dec 2026)

Built to docs/design.md "Pictures read aloud" (prototype v14) as a CHOICE: Terry hasn't confirmed the look yet.

## What it does
While the narrator reads the words inside a picture (Step 52 found and timed them), in a confidently synced chapter of an
ebook + audiobook:
- the page keeps the picture centred above the player (eased, like normal following);
- a soft tan band sits behind the lines being read, and a sweep moves through them: words already read at full
  strength, the rest washed in the picture's own paper colour (sampled round each line; light letters on a dark or
  coloured poster work too, the paper is the colour covering more of the line);
- when the picture's words are smaller on screen than the reading text, the picture zooms gently inside its frame
  (at most 2.2×) and travels along the line being read; it eases back at the end;
- tap during the moment = the whole picture (tap again = back to the zoom); tap at any other time = full screen (pinch
  and double-tap zoom, the comic reader's `PageZoom`); Back closes it; long-press = "View full screen · Play from here";
- TalkBack: "Picture: <caption>. Words in the picture: <the found words>"; "Remove animations" = band only.
- Never while preparing, SYNC UNSURE or a guess (the R2 rule), never in ebook-only / audiobook-only books or comics.

## Where the look lives
`app/.../book/PictureMoment.kt`, object `PictureMomentStyle`: every colour, opacity, padding, the 1.15 and 2.2× zoom
rules, the timings and the easing rate. Changing the look = editing that one object. Off switch:
`ReedApplication.PICTURES_ON` (the whole picture pass and moment).

## Checks
- Computer tests: 653 run, 0 failed (16 new: `PictureMomentTest` 13, `PictureMomentsStateTest` 3); all five floor books
  ran, all above their floors.
- Emulator (Pixel 8, debug build): on-phone tests app 82 + data 147, 0 failed; Reed's data intact (same install).
- By hand on TEST 51 ("Reed Test Pictures TEST 51", made-up public-domain test book): the poster in chapter 4 shows
  the band and the sweep in the poster's own red; long-press menu; Play from here starts 0.7 s before the poster's
  words; full screen and Back; a chapter still preparing shows no moment.

Screenshots (TEST 51 only): `docs/screenshots/w8/1-picture-moment-poster.png`, `2-picture-long-press-menu.png`,
`3-picture-full-screen.png`.

## Not seen on the emulator
- The gentle zoom: the only TEST 51 picture with small read words (the poem, chapter 5) is in a chapter that wasn't
  synced on the emulator ("PREPARING SYNC"), so no moment there (as designed). The zoom maths is covered by the unit
  tests; on docs/phone-checklist.md.

## Found on the way (not W8's code; follow-ups added to docs/todo.md)
- An unread caption under a read picture gets a sync time that overlaps the picture's words, so the caption is tinted
  as the current sentence while the poster is being read (TEST 51 chapter 4).
- One book's word pass for audio chapter 12 fails ("Cannot coerce value to an empty range", ChapterSyncer.kt:369);
  its sweep keeps the estimate.
- TEST 51 chapters 5–7 show "PREPARING SYNC" while the background queue says "nothing left".
