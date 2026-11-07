# Reed – UI design spec (v3, 6 Nov 2026)

Reference: the interactive prototype "Reed Prototype" (claude.ai artifact) shows every screen and transition below. When the spec and the prototype differ, the prototype wins.

## Principles
- Calm, bookish, premium. The book is the hero; controls stay out of the way.
- Restraint: one accent colour, at most 3 text levels per screen, generous whitespace, no hard divider lines (use space instead), soft shadows only.
- Fewest possible taps and screens: Splash → Library → Book screen. Everything else is a sheet over the book.
- Motion is the signature: continuous shared-element transitions (nothing pops in), spring physics on drags, 60 fps always. Respect "Remove animations".

## Typography (bundle all fonts; all are SIL Open Font License)
- Headings and display: Fraunces (variable; weight 500, optical size large). Letter-spacing −0.02 em.
- Reading text: Literata. Body default 19 sp, user range 15–28 sp, line height 1.62, paragraph spacing 0.8 em, max ~34 em per line.
- UI text (buttons, labels): Manrope 500–700.
- Technical labels (dates, chapter codes, times, percentages): IBM Plex Mono, 10.5–12 sp, uppercase, letter-spacing 0.12–0.16 em, tabular figures.
- Big numerals (time left, progress %): Doto (dot-matrix variable font), weight 700, 22–64 sp.
- Text levels: Title, Body, Caption, Mono label. Don't invent more.

## Colour tokens (one shared theme for Library AND Book; user picks Paper / Sepia / Night)
- Paper: background #F6ECD8, ink #2B1A17, secondary #6B5A52, accent #5A1E24, tint #E9D8B4.
- Sepia: background #EAD9BC, ink #3B2A1E, secondary #6E5A47, accent #5A1E24, tint #D9C29A.
- Night: background #1C1214, ink #E9D8B4, secondary #B8A68E, accent #E9D8B4, tint #5A1E24.
- Dark surfaces (player pill, sheets, Import pill, glyph circle) are always #2A1A1D with cream #E9D8B4 text, in every theme.
- Deck card colours: oxblood #5A1E24 (cream text), tan #C08A5B (ink text), #2A1A1D (cream text).
- Cover accent colours for generated covers: oxblood #5A1E24, tan #C08A5B, red #9C3D3F, cream #E9D8B4, paper #F6ECD8, line #DCCAA8.
- Plain backgrounds, no textures or patterns.
- Body text at least WCAG AA contrast (4.5:1) in every theme; aim for 7:1.

## Shape, spacing, elevation
- 4 dp grid. Reading side margins 28 dp. Screen edge padding 22 dp.
- Corners: covers 6 dp; deck cards 30 dp; mini cover 5 dp; pill/sheets 28 dp; chips fully rounded.
- Shadows: soft and low (covers, deck cards, pill, panels only).
- Icons: Material Symbols Rounded, light weight (300), 22–24 dp. Touch targets at least 48 dp.

## Splash
- Oxblood background, the Reed logo centred; the bars "breathe" in (scale-Y from 0.15 → 1.12 → 1, staggered 45 ms per bar, ~1.4 s), then the whole screen fades and scales 1.06 into the Library. No artificial delay beyond the animation.

## Library (deck + shelf)
- Top row: a dark 44 dp circle with the Reed glyph, then mono labels in three lines (weekday, "06 NOV", "LIBRARY"); on the right a dark "+ Import" pill (oxblood "+" disc inside).
- Two-tone title in Fraunces 46 sp: "Your" in ink, "Library" in secondary.
- Filter chips: All · Reading · Finished · To start, each with a mono count badge; the active chip is ink-filled with background-coloured text.
- "CONTINUE" deck: the three in-progress books as stacked rounded cards (206 dp, 30 dp corners), the front card full size and the two behind peeking 48 and 92 dp above it at 0.95 / 0.9 scale, so each peeking card shows its title and is a comfortable tap target. Tap a card behind to bring it forward (600 ms ease); swipe the front card sideways to send it to the back (the card flies out with a slight rotation, 260 ms); three small dots show which card is in front. Tap the front card to open the book. Vertical scrolling must still work over the deck. Card content: cover (104 dp wide), Fraunces title, author, a small waveform progress strip, a mono "CH 07 · 1:24:05" and the time left in Doto (24 sp) with a small "LEFT".
- "SHELF": a 3-column grid of covers (2:3, 6 dp corners) with title (2 lines) and a thin progress line + "42%" / "New" / "Finished".
- Empty state: faded logo, "Your shelf is empty", Import pill.

## Opening a book (the signature transition, ~1.4 s total; after the first open in a session, skip the label hold → ~0.9 s)
1. Window opens (650 ms, ease-out): the tapped cover (6 dp corners) becomes a rounded rectangle (34 dp) and grows to fill the whole screen. The cover art inside settles from medallion scale to full scale, so the window appears to open onto the cover rather than stretch it. The Library fades and scales to 0.97 behind it. The player pill stays on top throughout.
2. Labels decode in (from 330 ms): mono labels over the cover in the cover's foreground colour: "CHAPTER_07", the chapter name, "1:24:05 · SYNCED"; a big Doto "42%" lower-left; "OPENING_WHERE_YOU_LEFT_OFF…" under it. Each label types in left to right with 3 scrambling glyphs at the front (400–700 ms).
3. Tuck (from 1000 ms, 620 ms): the full-screen cover shrinks into the small cover slot of the player pill (same art, same shape), while the Book page fades up from 22 dp below. Result: the thing you tapped now lives in the pill.
- Closing reverses it: cover grows out of the pill over the page, then shrinks back into its place in the deck or shelf (that cover is hidden meanwhile) as the Library fades in. ~1.1 s.
- Implementation notes (Android): one shared element = the cover drawable, rendered at every size. Use Compose shared-element transitions (or a custom overlay) with clip shape animating circle → RoundedCorner(34) → full, plus a scale on the art; "Remove animations" on → plain 200 ms crossfade.

## Book screen (reading + listening on one screen)
- Opens at the cover for a new book, otherwise at the last sentence (shared bookmark).
- Top bar: back, chapter mono label centred ("CHAPTER 7 · THE LIGHTHOUSE LEDGER"), Aa, chapters; sits on a gradient of the page colour. It hides while following the narrator or scrolling; tap the page to show it; auto-hides after 3 s.
- Chapter heading: mono eyebrow "CHAPTER 7" + Fraunces title (2 em).
- Images inline, centred, scaled to fit; chapter-head icons max ~64 dp tall.
- Following the narrator: keep the current line about 40% down the visible area (above the pill), easing toward it every frame, never jumping. Manual scroll stops following and shows a dark "Back to narrator" pill above the player.

## Player: one dark pill with two heights, present on every screen
- Mini pill (floating, 12 dp in from the edges, 28 dp corners, 84 dp tall): mini cover 40×60, title + "Ch 7 · 1:04 left" (time left adjusted for speed), progress % in Doto (22 sp), play/pause 48 dp. A 2 dp progress line along the pill's bottom edge.
- Expanded (~330 dp; drag or tap): the pill docks to the screen edges (inset → 0, bottom corners square) with a spring (stiffness ~420, damping ratio ~0.86; follow the finger while dragging, flick to open/close). Content: mono eyebrow "CHAPTER 7 OF 22", Fraunces chapter title, time left; a bar-style scrubber (46 bars, done bars in cream) with elapsed/remaining in mono; −15 s, big play (68 dp cream circle), +30 s; a chip row: speed "1.0×", sleep (moon), Chapters.
- Speed and sleep open as an inline row of pill options sliding in from the right inside the same sheet, never a new page. The book text stays visible above the sheet.
- In the Library the pill shows the last-played book; play works from there.
- Light haptic tick on play/pause and speed steps.

## Aa panel and Chapters panel
- Dark panels sliding up from the bottom over a 38% scrim, 28 dp top corners.
- Aa: text-size slider with "A" / "A" ends; theme swatches Paper / Sepia / Night as 46 dp circles; highlight segmented control Flow / Sentence / Off. Changes apply live; the current sentence stays in place.
- Chapters: mono number, name, mono duration, thin per-chapter progress line; current chapter in cream. Tap to jump text and audio together.

## Listening highlight ("eye flow")
- Past sentences in full ink; the current sentence has a faint rounded tint behind its lines (tint at ~34% in light themes, ~55% in Night; fades 250 ms); inside it a continuous sweep moves letter by letter: spoken characters at full ink, characters ahead at 60% ink, joined by a soft edge ~4 characters wide. Upcoming sentences at 70% ink.
- Timing: per-character times estimated within each sentence (syllable-weighted between this sentence's start and the next; commas add a small pause); later replaced by true word timings without changing the look. Lead of ~120 ms ahead of the voice.
- Performance: update the sweep in the draw phase every frame; never rebuild the page per frame. Smooth at 3×.
- "Sentence" style = tint only; "Off" = no highlight, page still follows. "Remove animations" on → Sentence style.

## Accessibility
- TalkBack labels on all controls; follow the system font scale; 48 dp targets; colour never the only signal.

## Don'ts
- No new screens for player, speed, sleep or settings. No bold flashes, bouncing, confetti or loud colours. Never more than one accent colour on screen. No background textures or patterns.
