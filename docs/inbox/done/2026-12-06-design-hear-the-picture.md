# Inbox from the Reed chat, 6 Dec 2026: the W8 design ("Hear the picture", Step 52b)

Written by Claude in the Reed chat through the Mac link. This unblocks W8.

What to do with this file (night run, step 2 of docs/prompts/night.md):
1. Add the section below to docs/design.md, after "## Comics" and before "## Find in this book".
2. Move `docs/inbox/2026-12-06-reed-prototype-v14.html` to `design/prototype/reed-prototype.html`. It replaces v5; v5
   stays in the git history. Add one line to design/prototype/README.md: "v14 (27 Nov 2026): adds pictures read aloud,
   comics and the kinds of books. Open it in a browser and tap 'Hear the picture'." The prototype uses only made-up
   books, text, pictures and a made-up comic (no copyrighted material).
3. Move this file to docs/inbox/done/ in the same docs-only commit.

The exact maths is in the prototype's `picUpdate()` and `picTap()` (search for "Picture moment"). The prototype draws
the picture as SVG; the app does the same on its own image. Where this text and the prototype differ, the prototype wins.

---

## Pictures read aloud (prototype v14, 27 Nov 2026; built as a CHOICE, Terry hasn't confirmed the look yet)

Step 52 finds the words inside pictures and times them when the narrator reads them. Step 52b shows that moment. The
picture keeps its normal place and size on the page. Only three things are added, and only while the narrator is
reading the picture's words.

**When it shows.** In an ebook + audiobook book, in a chapter that is confidently synced (never while preparing or
SYNC UNSURE: the R2 rule), for a picture that has timed read lines. The moment starts 0.7 s before the picture's first
timed word and ends 0.9 s after its last (both measured with the usual 120 ms lead). Never in ebook-only books,
audiobook-only books or comics.

**1. Following.** While the picture is being read, the page keeps the picture's centre at the middle of the visible area
above the player (instead of the usual line at ~40%). It eases there like the normal following, never jumping. Manual
scrolling stops following and shows "Back to narrator", as usual.

**2. The band and the sweep (the picture's version of the sentence tint and the eye-flow sweep).**
- Band: one soft rounded rectangle behind all the lines being read (their combined box, padded by ~1.7% of the picture's
  width left and right and ~1% top and bottom; corner radius about 0.4 × the line height). Colour tan #C08A5B at 12%
  opacity in Paper and Sepia, 20% in Night. It shows from 0.15 s before the first word until the last word, then fades
  (350 ms). Shown when the Narrator style is Flow or Sentence; hidden when it's Off.
- Sweep (Flow only): the words already read stay at full strength; the part of each line still to come is covered by a
  wash of the picture's own paper colour at 68%, so those words look lighter, like the 60% ink of the text sweep. The
  wash starts with a soft gradient edge (about 4% of the picture's width) just behind the sweep point, so the edge
  glides. The wash colour is sampled from the picture right around that line (the prototype uses a fixed #ECDFC2 only
  because its picture is made up). Lines already finished have no wash; lines not reached yet are fully washed.
- Sweep position: spread over the characters of the read lines in order (a line break counts as one character), driven
  by the picture lines' own timed words from Step 52 (word timings where Step 46 has them, else the even spread).

**3. The gentle zoom.** Only when the words in the picture look smaller on screen than the book's own reading text:
if a read line's height on screen is less than the reading text size × 1.15, the picture zooms inside its own frame
until that line matches, up to 2.2× at most.
- The frame keeps its size and place on the page; the picture zooms and moves inside it (clipped at the frame).
- Where it looks: the line being read. If the whole line fits in the zoomed view (line width plus a small margin), the
  line is centred. If not, the view travels along the line with the sweep, keeping the sweep point a little right of
  centre (~12% of the view), never showing past the line's ends by more than a small margin, and never past the
  picture's edges.
- Motion: every change (zooming in, moving to the next line, zooming back out) eases continuously, about 63% of the
  remaining way every 0.2 s, so nothing jumps. At the end of the moment it eases back to the whole picture.
- No zoom when: the words are already big enough; the reader has scrolled away (not following); "Remove animations" is
  on; or the reader tapped for the whole picture (below). The zoom happens in every Narrator style (it's part of
  following, like the page scroll), but only while following.

**Taps.**
- Tap the picture during its moment: show the whole picture (zoom eases out; band and sweep carry on). Tap again: back to
  the following zoom. This choice resets when the moment ends.
- Tap a picture at any other time: open it full screen (pinch to zoom, like a comic page). If Reed doesn't do this yet,
  build it with the comic reader's zoom (`PageZoom`) on a plain surround in the theme's comic colour; back closes it.
- Long-press a picture: the small dark menu "View full screen · Play from here".

**Settings.** No new user switch (none in the v14 mockup). The developer switch `ReedApplication.PICTURES_ON` stays.
Keep every look value (colours, opacities, padding, 1.15, 2.2×, timings, easing rate) in one place in the code (for
example a `PictureMomentStyle` object), so changing the look later is a one-file change.

**Accessibility.** TalkBack describes the picture as "Picture: <caption>. Words in the picture: <the found words>".
"Remove animations" on: band only (no sweep, no zoom).

**Why it's a CHOICE.** Terry hasn't confirmed this look in the prototype yet. Put it on "Choices I made" with how to
change it (the style object) and how to turn it off (PICTURES_ON). Screenshots: the emulator with the public-domain
TEST 51 book ("Reed Test Pictures TEST 51"), never Dawnshard or Razorblade Tears.
