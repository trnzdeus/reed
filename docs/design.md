# Reed – UI design spec (v5.1, 24 Nov 2026)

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
- Import step 2 ("Now choose the audiobook") is the dark slide-up panel with Cancel, a cream "Choose audio" pill and a
  small "?" (a thin ring, 48 dp target) that switches the panel to "Which files work": same book and edition,
  unabridged, DRM-free, select every part, an omnibus with only Part 1's audio is fine. It opens by itself the first time.
- Long-press a book (deck card or shelf tile) → the small dark menu (as on the Book screen): "Remove" (Step 31 adds "Prepare for listening…"). Remove → the dark slide-up panel "Remove <title>?" saying what goes (Reed's copies of the book and audio with their size, the reading place, the sync data) and that the originals in Downloads aren't touched; Remove (cream pill) / Cancel. Then "Removed <title> · Undo" above the pill for 5 s; the files are only deleted once that time is up (or Reed is left). Removing the book in the player stops it and its pill goes.
- Every cover (shelf and deck) carries a small kind badge, and the Shelf row has a kind filter: see 'More kinds of books'.

## Opening a book ("into the pill", chosen 9 Nov 2026; replaces the window-open transition)
- Open (~460 ms, the prototype's ease-out curve, cubic-bezier(.22,1,.36,1)): the tapped cover (deck card or shelf tile) flies straight from its place into the mini cover slot of the player pill, shrinking and keeping its corners (6 dp → 5 dp). At the same moment the Library fades and scales to 0.97, and the Book page fades up from 22 dp below. No full-screen cover, no labels, no hold.
- The flying cover travels above the player pill; the pill's own mini cover stays hidden until it lands, so there is only ever one cover on screen. The cover's original spot stays hidden while the book is open.
- Close (~420 ms): the reverse. The cover flies out of the pill back to its exact place in the deck or shelf as the page fades down and the Library fades back in.
- Same timing every time (no "first open" variant needed). "Remove animations" on → plain 200 ms crossfade.
- Implementation (Android): Compose shared element transition with the cover as the one shared element (deck/shelf cover ↔ pill mini cover); render it above the pill during the flight.
- The window-open transition and decoding labels were tried and dropped: too slow for everyday use.

## Book screen (reading + listening on one screen)
- Opens at the cover for a new book, otherwise at the last sentence (shared bookmark).
- Top bar: back, chapter mono label centred ("CHAPTER 7 · THE LIGHTHOUSE LEDGER"), Aa, chapters; sits on a gradient of the page colour.
  - Updated 9 Nov after real-phone testing: a single tap ANYWHERE on the page (words included) toggles the top bar; scrolling up a little also reveals it; it stays visible while audio is paused and only auto-hides (after 4 s) while following the narrator. The system Back gesture always returns to the Library.
  - The phone's own bars (owner's request, 8 Dec 2026, F2): while a book is open (text, and the audiobook-only listening view) the status bar (time, battery) and the navigation bar are hidden ("immersive"), even while Reed's top bar shows on opening. A tap that SHOWS Reed's top bar (or scrolling up a little) brings them back too; a tap that hides it hides them at once; they also hide by themselves 4 s after coming up, even when the top bar stays (audio paused) (the 4 s is a CHOICE). A swipe from the screen's edge shows them briefly over the page (Android's "transient bars", a CHOICE). Panels (Aa, Chapters, Note, word card, sync report) never bring them back. The page never moves when they come and go: it keeps the bars' room at the top and bottom (the strip under the status bar keeps the page colour, so no text sits under a camera cut-out). The Library, Settings and the import panels keep the bars. Coming back from another app or rotating keeps them hidden.
  - Jumping the audio to a sentence moves to a long-press: long-press a sentence → a small dark menu with "Play from here" (and, in Milestone 7, "Narrator is here").
- Chapter heading: mono eyebrow "CHAPTER 7" + Fraunces title (2 em).
- Images inline, centred, scaled to fit; chapter-head icons max ~64 dp tall.
- Following the narrator: keep the current line about 40% down the visible area (above the pill), easing toward it every frame, never jumping. Manual scroll stops following and shows a dark "Back to narrator" pill above the player.

## Player: one dark pill with two heights, present on every screen
- Mini pill (floating, 12 dp in from the edges, 28 dp corners, 84 dp tall): mini cover 40×60, title + "Ch 7 · 1:04 left" (time left adjusted for speed), progress % in Doto (22 sp), play/pause 48 dp. A 2 dp progress line along the pill's bottom edge. While the chapter playing is still being prepared (synced), the line reads "Ch 7 · PREPARING SYNC" (the label as a mono caps label, 10.5 sp, 0.14 em, eyebrow colour; it changes only with the status, never per percent) and the page follows at chapter level; when the sync arrives the page glides to the spoken line and the highlight fades in (no jump). The sheet's line says "PREPARING SYNC · 42%".
- Expanded (~330 dp; drag or tap): the pill docks to the screen edges (inset → 0, bottom corners square) with a spring (stiffness ~420, damping ratio ~0.86; follow the finger while dragging, flick to open/close). Content: mono eyebrow "CHAPTER 7 OF 22", Fraunces chapter title, time left; a bar-style scrubber (46 bars, done bars in cream) with elapsed/remaining in mono; −15 s, big play (68 dp cream circle), +30 s; a chip row: speed "1.0×", sleep (moon), Chapters.
- Speed and sleep open as an inline row of pill options sliding in from the right inside the same sheet, never a new page. The book text stays visible above the sheet.
- In the Library the pill shows the last-played book; play works from there.
- Light haptic tick on play/pause and speed steps.

## Aa panel and Chapters panel
- Dark panels sliding up from the bottom over a 38% scrim, 28 dp top corners.
- Aa: text-size slider with "A" / "A" ends; theme swatches Paper / Sepia / Night as 46 dp circles; highlight segmented control Flow / Sentence / Off (labelled "Narrator"). Under it, "Timing" (v4.4): a thin cream slider
  from −400 to +400 ms in 10 ms steps, cream from the middle (0) to the value, "Earlier" on the left and "Later" on the
  right; below it the value in mono ("+40 MS"; double-tap it to reset to 0) and the current output's name in mono
  ("GALAXY BUDS3" / "PHONE SPEAKER" / "WIRED"; v4.5), and a small "Check timing…" text button (v4.6, see "Match the
  pulse"). 48 dp touch targets. Changes apply live; the current sentence stays in place.
  Timing moves only the highlight and the following (never the sync map, saved places, bookmarks, highlights or the
  Narrator chip's clip) and is saved per audio output (see "Earphone profiles"). The player's position already allows for the output delay
  Android reports, so Timing is only for what Android doesn't know (often Bluetooth earphones).
- Chapters: mono number, name, mono duration, thin per-chapter progress line; current chapter in cream. Tap to jump text and audio together.

## Preparing books (v4.2, Step 31)
"Preparing" = syncing a chapter's sentences to the audio. Two modes per book:
- **Automatic** (default): Reed prepares the whole book in the background, starting where you are.
- **I'll pick**: Reed prepares only the chapters you open or pick.
- In both modes the chapter you're reading, and the next one while you're listening, are always prepared straight away
  (never held back by the battery switches).

Ask once: the first time a book is imported after this update, after the import's last step, a dark panel (the shared
slide-up Panel) asks "How should Reed prepare your books?". Two large option rows (≥ 64 dp, Manrope title, muted caption,
the chosen one with a cream ring/fill): "Automatically" — "Reed gets the whole book ready in the background, starting
where you are"; "I'll pick chapters" — "Reed prepares only the chapters you open or pick". Below them the two battery
switches, then a mono note "CHANGE THIS ANY TIME IN SETTINGS" and a cream "Done". The answer is the default for every
later book (and the book just imported). Never asked again; Back or a tap outside count as Done.

Battery switches (whole app; background preparing only): "Only while charging" (off by default), "Pause below 20%"
(on by default). Switches: cream thumb on a dark track, 48 dp touch target, label in Manrope 14.5 sp.

Settings: tap the Reed glyph circle in the Library → the same dark slide-up panel as Aa, titled "Settings". Section
"Preparing books": the default mode as a segmented control (Automatic / I'll pick, same look as the Highlight control),
a muted caption "For new books. Each book can change it in its Chapters panel.", and the two switches. Later settings
(sync offset, earphones, dictionary credit) join this panel. The developer screen's hidden long-press stays as it is.

Chapters panel:
- Ready chapters look as before. A chapter not ready yet gets a small dot (5 dp) after its duration; a chapter being
  prepared shows a thin progress line (1.5 dp) instead of the dot. Secondary colour (#A08B77), never a warning colour.
- Bottom row: a mono label "PREPARING · AUTOMATIC" or "PREPARING · I'LL PICK", a small switch for this book's mode
  (on = Automatic), and a "Prepare…" text button.
- "Prepare…" turns the list into a selection: checkboxes on chapters not ready yet (ready ones dimmed), quick chips
  "From here to the end" · "Next 3" · "All" (counted from the current chapter), a cream button
  "Prepare 6 chapters · ~2 min" (the estimate from this phone's own measured syncing speed), and Cancel back to the list.
- Long-press a ready chapter → the small dark menu: "Re-sync this chapter". The old sync is used until the new one is done.
- Progress shows in the Chapters panel, and for the chapter playing as the pill's "PREPARING SYNC". No notification.

## Sync unsure (v4.8, Step 41e)
- **When:** a chapter's text and audio don't fit at any narrator's pace (its words per minute of audio below 75 or above
  320; only judged for chapters of ≥ 2 min and ≥ 200 words). It usually means the wrong text was matched to the audio.
  Reed doesn't pretend.
- **The page:** follows at chapter level, as while a chapter is being prepared. It scrolls once to where the chapter
  starts, with no sentence highlight and no sweep.
- **The pill:** its line reads "Ch 3 · SYNC UNSURE", in the same place and style as "PREPARING SYNC" (a mono caps label,
  10.5 sp, 0.14 em, eyebrow colour), instead of the time left. The sheet's line says "SYNC UNSURE".
- **Tone:** quiet and informative, never a warning colour, an icon or a toast. Playback, chapters, bookmarks and
  "Play from here" work as usual.
- **The log** says why: "Audio chapter 3: sync unsure: 26,146 words in 36.9 min = 708 wpm (narrators: 75–320)".

## Couldn't prepare (v4.9, Step 41h)
- **When:** preparing a chapter failed (e.g. its audio file couldn't be decoded). Reed tries again by itself, a little
  later each time: after 30 s, 2 min and 10 min. Meanwhile the chapter keeps its "not ready" dot, and other chapters
  carry on. Only when the last try fails too does the panel say so. An app restart forgets failures and tries afresh.
- **Chapters panel:** under that chapter's name, where its progress line would be, a mono label "COULDN'T PREPARE"
  (10.5 sp, 0.14 em caps, secondary colour #A08B77) and, at the right, a "Retry" text button (Manrope SemiBold 15 sp,
  cream, 48 dp tall). No dot after the duration. "Retry" tries it at once, then the row looks as any chapter being
  prepared. The chapter can't be chosen in "Prepare…" (Retry is the way).
- **Playing it:** as before, the pill's line says "Couldn't sync this chapter" and the page follows at chapter level.
- **Tone:** like "Sync unsure": quiet and plain, never a warning colour, an icon or a toast.
- **The log** says each try: "Audio chapter 4 of … failed (try 1 of 4): <reason>; trying again in 30 s", then
  "… gave up until Retry".

## Earphone profiles (v4.5, Step 36)
- Reed remembers the Timing value for each audio output: the phone speaker, wired earphones, and each Bluetooth device
  by name. When an output connects, its value is applied at once (the highlight glides there; playback never pauses).
  A new device starts from 0.
- When the output changes while a book is open (or playback starts on a different output than last time), the dark
  toast says "Using sync profile · <NAME>" (mono name, no Undo, ~2.8 s).
- The Aa panel's Timing row shows the current output's name in mono under the slider ("GALAXY BUDS3", "PHONE SPEAKER",
  "WIRED").
- Settings panel, section "Earphones": one row per saved profile: name, mono offset ("+180 MS"), mono
  "LAST USED 12 NOV"; × removes a profile (it starts from 0 again next time). Speaker and Wired are always listed and
  can't be removed. 48 dp rows and × targets.
- Bluetooth names need Android's "Nearby devices" permission on Android 12 and newer. Ask only the first time a
  Bluetooth output appears (and only if the phone hides the earphones' identity without it), after a dark panel
  explaining: "Reed uses your earphones' name to remember their timing. Nothing leaves your phone." Buttons: "Continue"
  (then Android's own prompt) and "Not now". Without the permission, all Bluetooth devices share one "Bluetooth" profile.

## Narrator is here (v4.7, Step 38)
- In the long-press menu's second row, "Narrator is here" appears when the chapter is prepared and the player is in this
  chapter (playing or paused).
- It means: "the voice I'm hearing right now is in this sentence". Reed saves that as a permanent correction for the
  book, re-aligns the nearby sentences, and the highlight glides to the chosen sentence (no jump, no pause in playback).
- Toast: "Narrator is here · re-aligned 14 sentences" with Undo (Undo restores the previous timings exactly).
- If the chosen sentence is far from where the narrator is (more than ~3 minutes of audio away), nothing changes; the
  toast says "That's far from the narrator · use Play from here".
- The moment used is when the long-press began (what was being heard then, Timing applied), not the tap on the menu;
  about a second of slack either way.

### Version 2 (RW2, 8 Dec 2026; Terry's idea; the words are a CHOICE until Terry sees them)
- When it shows: in every ebook + audiobook book whose player has this book (playing or paused), whatever the chapter's
  state (synced, preparing, SYNC UNSURE, a guess) and wherever the audio is. Never in ebook-only, audiobook-only books or
  comics. What the tap does is decided on tap (`NarratorHereRules.decide`):
  - Near (≤ ~3 min from the sentence's synced start) in a confidently synced chapter: exactly as above.
  - The audio is in this sentence's chapter, but it isn't confidently synced (preparing, unsure, a guess): the tap is saved
    as a correction (this sentence ↔ what was heard) and the chapter is synced again AT ONCE with it as a fixed point
    (first in the queue; a sync of it already running restarts, so the anchor is never missed). Toast "Narrator is here ·
    syncing from here" with Undo; when that sync is saved and may highlight: "Synced around here".
  - Far (> ~3 min) or the audio in another chapter: the dark confirm panel (the pair-later style), title "Move the sync
    here?", one plain sentence: "Reed thought the narrator was in chapter 2. If the voice you hear is reading this
    sentence, Reed will pair what's playing with chapter 3 and sync from here." (same chapter: "…was somewhere else in
    chapter 2 … Reed will sync chapter 2 again from here."), "Cancel" and a cream "Move sync here". Yes: the audio playing
    is paired with this sentence's section (the reader's pairing, books/<id>/user-pairing.tsv: every re-pairing keeps it,
    the listening check never overrides it), then anchored as above; toast "Sync moved here · syncing from here" with
    Undo (the pairing as before, the correction removed, the chapter synced again). If the chapters can't be paired that
    way: "Couldn't pair what's playing with this part · nothing changed".
- Built differently from the plan (a CHOICE): the anchor's whole chapter is synced first (on the emulator ~tens of
  seconds), not a ±90 s stretch around it first; the stretch-first version needs a "partly synced" chapter state.
- Every tap is in the detailed sync log when it's on for the book (numbers only: chapter, sentence, times, anchor /
  re-paired).
- Words: app/src/main/res/values/strings.xml (`narrator_here_*`, `move_sync_*`).

## Sync problem reports (W10, 6 Dec 2026; built as a CHOICE, Terry hasn't seen the look yet)

(From docs/inbox/done/2026-12-06-design-sync-reports.md; the brief is in docs/plan-sync-reports.md.)

Only existing pieces: the small dark menu, the dark slide-up panel, option rows like "+ Import", the note text box, the
dark toast, the Settings panel sections. No new colours, no warning colours, no new screens.

**Where it starts (two places, ebook + audiobook books only).**
- Aa panel: under the Timing row, next to "Check timing…", a text button "Sync looks wrong?".
- Chapters panel: long-press a chapter → the small dark menu gains "Report a sync problem" (under "Re-sync this
  chapter"). It reports that chapter.
- Ebook-only, audiobook-only books and comics: not shown (nothing is synced).

**The report panel** (dark slide-up panel over the book, like the Note panel):
- Title "Sync problem" (Fraunces 22). Under it in mono: "CH 07 · 1:24:05" (the chapter and the audio time now).
- "What's wrong?" as four option rows (night background, 18 dp corners, a cream outline on the chosen one; one choice):
  "The highlight is ahead of the voice" · "The highlight is behind the voice" · "Wrong chapter or wrong text" ·
  "Something else".
- A text box "Add a note (optional)…" (the Note panel's box).
- Bottom row: "Cancel" (text button) and a cream "Try a fix" pill (disabled until a choice is made).

**Try a fix (on the phone, in this order, playback never stops):**
1. Re-listen: run the chapter-opening listening check (R3) on this chapter again, with the latest rules.
2. Re-pair: if the check says this audio belongs to a different section, re-pair it (the same decision rule as R3:
   listening wins only when clearly strong; otherwise SYNC UNSURE at chapter level).
3. Re-sync: re-sync the chapter in the background ("Re-sync this chapter"; the pill shows "PREPARING SYNC"; the old sync
   stays in use until the new one is ready).
While it works, the panel shows one line of mono progress ("LISTENING TO THE OPENING…", "RE-PAIRING…",
"RE-SYNCING CHAPTER 7…") over a thin progress line (the Chapters panel's preparing line). The reader can close the panel;
the fix carries on and ends with the toast below.
4. When it's done, the panel closes (if still open) and the dark toast says "Chapter 7 re-synced · is it right now?"
   with the action "Still wrong" (instead of Undo), for 6 s.
   - No tap → the report is "Fixed on phone".
   - "Still wrong" → a dark pill above the player (like "Back to narrator"): "Tap the sentence the narrator is reading"
     with a "Cancel" text button. The next tap on a sentence is "Narrator is here" (saved as a user correction, its usual
     toast "Narrator is here · re-aligned 14 sentences" with Undo). The report becomes "Still wrong" until the reader
     marks it fixed in Settings.
   - For "ahead" and "behind", step 4 offers the tap straight away (the toast reads "Chapter 7 re-synced · tap where the
     narrator is?" with the action "Tap").
5. If re-listening finds nothing to change and the re-sync gives the same timings: toast "Nothing to fix automatically ·
   report saved" and the report is "Still wrong".

**Every report is saved** (even after Cancel during a fix): book, chapter, date and time, the choice and note, what Reed
tried, what changed (re-paired from/to section numbers, timings moved or not), and the status.

**Settings panel, new section "Sync reports"** (after "Earphones"):
- One row per report, newest first: the book title (Manrope 14.5, 600); under it mono "CH 07 · 6 DEC · HIGHLIGHT AHEAD";
  on the right the status in mono in the secondary colour ("FIXED ON PHONE" / "STILL WRONG" / "EXPORTED"); when the
  book's detailed logging is on, a second mono line "LOGGING ON · UNTIL 20 DEC".
- Tap a row → the small dark menu: "Open the book there" (page and audio jump to that place together) · "Mark as fixed"
  or "Still wrong" · "Detailed logging: On / Off" · "Delete report" (toast with Undo).
- Under the list: a text button "Export reports" and a mono note "ONE FILE TO DOWNLOADS · NO BOOK TEXT".
- Empty state, one plain sentence: "No sync reports. If the highlight and the voice ever disagree, use Aa › Sync looks
  wrong?"

**Detailed logging (per book).**
- Turned on by a report for that book, and switchable in the book's menu (long-press the book in the Library: "Detailed
  sync logging · On / Off") and in the report row's menu.
- Records, for that book only, while reading and listening: chapter pairing decisions (with scores), sync status
  changes (preparing / synced / unsure / guess), chapter taps and every jump (from where to where, text and audio),
  where the highlight was vs. where the reader corrected it, playback speed and timing offset, audio output kind,
  the engine/finder/landmark/word-rule versions, and timings. Sentence IDs and audio times only: NO book text (no
  sentences, words, heard words or titles from inside the book; the book's own title is fine).
- Turns itself off after 14 days, or when its report is marked fixed. Capped at 20 MB per book (oldest entries dropped
  first). Works in the release build. Stored in Reed's own app storage. No internet permission.

**Export.**
- "Export reports" writes one file `reed-sync-reports-YYYY-MM-DD.zip` to the phone's Downloads: on Android 10 and newer
  straight to Downloads (no permission needed); on Android 8–9 through Android's own "Save" picker opened at Downloads
  (no storage permission added). Inside: one JSON per report plus that book's logs, the device model, Android and Reed
  versions. No book text.
- After export, those reports' status becomes "EXPORTED" (unless "Fixed on phone"), and the toast says "Exported ·
  Downloads › reed-sync-reports-2026-12-06.zip".

**The Mac tool `tools/fetch-reports.sh`** (run only when Terry types it, with the phone plugged in):
- Finds the one plugged-in real phone (refuses if there is none, or more than one, or only the emulator), pulls only
  `/sdcard/Download/reed-sync-reports-*.zip` (read-only; never deletes or changes anything on the phone), copies it to
  `local/reports/` (git-ignored, refused by the commit check), unzips it there and prints a plain summary per report
  (book, chapter, choice, what Reed tried, status, the pairing table with scores, the jumps around the reported time).
- It is the only tool besides `tools/release.sh --to-phone` allowed to touch the phone, and only when Terry runs it.

**Why it's a CHOICE.** Terry asked for the feature (the brief above) but hasn't seen this look. Put the entry points,
the toast wording and the Settings section on "Choices I made", with how to change each.

## Match the pulse (v4.6, Step 37)
A quick timing check for an audio output (instead of tapping along).
- Opened from a small "Check timing…" text button in the Aa panel's Timing row and from each Bluetooth row in Settings →
  Earphones (active for the output connected now); also offered once in the "Using sync profile" toast the first time a
  new Bluetooth device connects ("Check timing" instead of Undo).
- A dark bottom panel over the book: title "Match the pulse" (Fraunces), the output name in mono, one plain sentence:
  "Drag until the dot and the click happen together." In the middle a cream dot (~56 dp) that pulses every 0.8 s (quick
  swell, soft fade, no bounce) while a short soft click plays through the current output at the same moment, using the
  same player path as the book.
- Below it the Timing slider (same range and look as in the Aa panel, starting at the current value) with the value in
  mono; moving it shifts the pulse live. Buttons: "Cancel" (text) and a cream "Save" pill. Saving updates that device's
  profile and shows "Timing saved · <NAME> · +180 MS".
- Book playback pauses while the panel is open and resumes where it was after; closing it any way (Cancel, Back, swipe
  down) never moves the saved place. Respect "Remove animations": the dot simply turns on and off.
- The pulse is timed from the player's own position of the click track (the clock the highlight uses) and shifted by the
  slider exactly the way Timing shifts the highlight (without the eye-flow lead), so a value that makes the pulse match
  the click also makes the highlight match the voice.

## Bookmarks, notes, highlights and dictionary (v4.3; highlights v4.3.1)
Built in steps: Step 32 = selection, the one long-press menu, bookmarks, the toast, the Chapters panel tabs (Highlights
tab empty for now), the Aa rename. Step 33 = highlights and notes. Step 34 = the dictionary. Until then Define, Highlight
and Note are hidden slots in the menu; "Narrator is here" stays hidden until Milestone 7.

- One long-press for everything. Long-press a word → it is selected (tint: accent ~20% in light themes, ~26% in Night)
  with two teardrop handles in the accent colour (48 dp touch targets; drag to extend, snapping to whole words), and a
  dark menu (#2A1A1D, 18 dp corners, soft shadow) appears above the selection, or below it when there is no room under
  the top bar. Top row, icon over label: Define (single word only) · Highlight · Note · Bookmark ("Unmark" if that
  sentence is already bookmarked). Second row: ▶ Play from here · Narrator is here (v4.7, Step 38: see "Narrator is here").
  Tap anywhere else to close. Light haptic tick when the selection appears. While audio plays, selecting pauses
  following and shows "Back to narrator".
- Tap a highlight → the same menu style: Define (single word) · Note / Edit note · Remove · Play from here.
- Bookmarks: a small accent ribbon (10×17 dp, notched bottom) in the right margin beside the first line of the
  bookmarked sentence. Add one from the long-press menu, from an icon-only ribbon chip at the end of the player sheet's
  chip row (bookmarks the narrator's current sentence), and from a Bookmark button in the media notification / lock screen.
- Toast: a dark pill above the player ("Bookmarked · Ch 7 · 1:24:05", "Highlighted", "Note saved", "Highlight removed")
  with Undo, ~2.8 s. It sits above the sheet when the sheet is open.
- Highlights: "Marker" look (owner's choice, 11 Nov; Underline and Margin were the other options). A highlighter-pen
  wash behind the lower part of each line, from ~55% to ~94% of the line height, continuous across words, spaces and
  line breaks. Colour: accent at ~16% in Paper/Sepia, ~22% in Night. Drawn by our text renderer in the draw phase, under
  the text and above the narrator's sentence tint. A highlight with a note gets a small accent dot after its last
  letter. Highlights that touch merge into one.
- Note panel: dark bottom panel "Note"; the highlighted text as an italic quote (max 3 lines); a text box "Add a note…";
  "Remove highlight" (text button) and a cream "Save" pill. Saving an empty note keeps just the highlight.
- Chapters panel: three tabs at the top (segmented): Chapters · Bookmarks · Highlights. Bookmark row: small cream
  ribbon, the sentence (Literata, max 3 lines), mono "CH 07 · 1:24:05", × to remove. Highlight row: thin cream bar, the
  passage, its note (mono "NOTE ·" prefix), mono label, ×. Tap a row → page and audio jump there together. Empty
  states: one plain sentence saying how to add one.
- Word card (Define): dark bottom panel. Headword in Fraunces 34 sp (the base form, with mono "FROM “WARPED”" when it
  differs); pronunciation spelling in mono under it; a "Narrator" chip on the right that plays the narrator saying the
  word (small moving bars while it plays); senses as a mono part of speech + Literata definition; "IN THIS BOOK · N":
  mentions with mono chapter number and a snippet with the word in bold, the first tagged "FIRST MENTION", tap → jump;
  mono credit "DEFINITIONS: OPEN ENGLISH WORDNET". A word the dictionary doesn't know: one sentence "Not in the
  dictionary…", no pronunciation, mentions and Narrator still shown.
  Built (Step 34, v4.3.2): the credit reads "Definitions: Open English WordNet (CC BY 4.0) · Pronunciations: CMU
  Pronouncing Dictionary" and is also in the Settings panel ("About the dictionary"). The Narrator chip says
  "Preparing…" while the word's chapter isn't synced yet (that chapter goes first in the queue); a chapter without a
  number is labelled with its name ("PROLOGUE") in the mentions.
- Aa panel: the "Highlight: Flow / Sentence / Off" row is renamed "Narrator", so it isn't confused with the reader's own
  highlights.
- While audio is paused, the page never pulls itself back to the narrator; it only moves after a jump (seek, chapter,
  bookmark, mention) or to keep the current sentence in place when the text size changes.

## More kinds of books (prototype v10, 17 Nov 2026)
A book can be an ebook only, an audiobook only, or both ("Ebook + audiobook", the normal case). The kind always follows from which files the book has; it is never a separate setting.

**Kind badge.** On every cover in the shelf and the Continue deck, top-right, 6 dp in: a small dark pill (22 dp tall, ~6 dp side padding, fully rounded; #1C1214 at ~74% with a light blur, soft shadow) holding cream line icons (13 dp, ~1.9 dp stroke): an open book = Ebook, headphones = Audiobook, both icons side by side (3 dp gap) = Ebook + audiobook. TalkBack names: "Ebook", "Audiobook", "Ebook and audiobook". No words on covers. The badge is hidden with the cover while the cover is flying.

**Kind filter.** The Shelf label row: mono "SHELF · 7" on the left; on the right a small segmented control on a faint ink track (7%): "All" (text) · book icon · headphones icon · both icons · comic icon. Segments 36 dp tall with 48 dp touch targets; the active one ink-filled with background-coloured text/icons; thin 1 dp dividers (ink at ~22%, inset 10 dp top and bottom) between neighbouring segments, hidden on both sides of the active one (Terry, 24 Nov). It filters the Shelf only (the Continue deck always shows the three latest books) and combines with the chips (Reading / Finished / To start). It is a filter, not separate sections, because a book's kind changes when its other half is added and most books are both. Empty result: one plain sentence ("No ebooks here yet." / "No audiobooks here yet." / "No ebook + audiobook pairs here yet." / "No comics here yet."). Resets to All after an import.

**+ Import.** Tapping "+ Import" opens a dark bottom panel "Add a book" (replaces the old first import screens):
- Two rows (night background, 18 dp corners): book icon · "Ebook" · mono "EPUB" · "Choose" outline pill; headphones icon · "Audiobook" · mono "MP3 · M4A · M4B" · "Choose" (several files allowed). Choose opens Android's file picker. Once picked, the row gets a cream outline, the mono line shows the file name (several files: "12 files · 6 h 12 m"), and the button becomes "Remove".
- A "?" circle top-right shows the existing import help (same book and edition, unabridged, DRM-free, choose all audio files; an omnibus EPUB with only one part's audio is fine).
- Plain note: "Add one or both. You can add the other half any time, and Reed will sync them."
- Bottom row: on the left the kind in mono after its line icons (book + "EBOOK", headphones + "AUDIOBOOK", both + "BOTH"); on the right a cream "Add to Library" (disabled until something is picked).
- After adding: the panel closes, the filter resets to All, the new book appears first on the Shelf (fades and rises 12 dp), toast "Added to your Library · preparing sync / ready to read / ready to listen".
- The one-time "How should Reed prepare your books?" question appears after the first import that includes an audiobook (an ebook alone has nothing to prepare).

**Ebook only.** The same Book screen, with no player.
- Opening: no pill to fly into, so the cover stays in its spot and the page fades up from 22 dp below while the Library fades and scales to 0.97 (~460 ms). Close: the reverse (~420 ms). The player pill is hidden while this book is open (fades out/in ~300 ms); back in the Library it shows the last-played book with audio again, or nothing if there is none.
- No narrator tint or sweep; every sentence in full ink. Aa panel: Size and Theme only (no Narrator, no Timing).
- Long-press menu: Define · Highlight · Note · Bookmark (no Play from here, no Narrator is here). Word card: no Narrator chip; mentions jump the page only.
- Chapters panel: mono reading time per chapter ("19 MIN", from word count at ~230 words a minute) instead of durations; no preparing dots; bottom row mono "NO AUDIOBOOK YET" with a text button "Add audiobook…" (pair later).
- Bookmarks and highlights work as in a both-book; labels and toasts drop the time ("CH 07", "Bookmarked · Ch 7").
- Continue deck card: a thin progress bar instead of the waveform, "CH 14 · 73%", and the reading time left in Doto with a small "TO READ".
- Place = sentence ID (the shared bookmark), as today.

**Audiobook only.** The Book screen becomes a listening view.
- Title, author and cover come from the audio's own tags (MP3 ID3 / M4B atoms). No cover → a generated cover in the palette (oxblood or cream, title in Fraunces, author in mono). Chapters from M4B markers, else one per file (names from tags, else cleaned file names), else one chapter for the whole file.
- Layout: the page colour; the cover centred (2:3, 6 dp corners, soft shadow) taking the height left above the player, between 96 and 264 dp tall; under it the title (Fraunces 22 sp, max 2 lines, balanced), the author (secondary), and an outlined pill "+ Add the ebook to read along" (accent "+" disc). The whole group is centred vertically in the space above the player.
- The player sheet opens expanded when this book opens. Dragging it down to the mini pill makes the cover grow live (the space above the player drives the cover size every frame).
- Opening: the tapped cover flies into the big listening cover (not into the pill), the page fades up, the sheet springs open (~540 ms). Close: the cover flies back to its spot while the sheet settles to the mini pill. Tapping the background toggles the top bar.
- Top bar as usual (back, chapter label, Aa, Chapters). Aa panel: Theme only. Chapters panel: durations, bottom row mono "AUDIOBOOK ONLY" with "Add ebook…".
- Bookmarks are audio times: the player's ribbon chip and the notification button add them; Bookmarks tab rows show the chapter name (Literata) and mono "CH 03 · 41:26"; tap → the audio jumps there. Highlights tab: "Highlights need the text. Add the ebook (Chapters › Add ebook…) to highlight passages and add notes."
- No sync, no "PREPARING SYNC", no sync question. Speed per book, sleep timer, background play, notification controls as usual. Place = audio position.
- Built in Step 42b (17 Nov 2026), without "+ Add the ebook to read along" and "Add ebook…" (Step 43): the Chapters panel's
  bottom row says just "AUDIOBOOK ONLY", the Highlights tab just "Highlights need the text.". As built:
  - The cover's size: the space between the top bar and the player, minus the title and author, 20 dp gap and 24 dp
    above and below, kept within 96–264 dp. On a tall phone (Pixel 8) it is already 264 dp with the sheet open, so
    dragging the sheet down only re-centres it; it grows visibly on shorter screens and with a larger display size.
  - The generated cover of an audiobook alone: oxblood with cream, or cream with oxblood (by the book's id); author in
    mono capitals.
  - A file with no title tag can't be named by its file name (Reed keeps only its own copy, "audio-003.mp3"): it is
    "Chapter 3".
  - No "Using sync profile" toast and no Timing here: Timing moves only the text's highlight. Earphone profiles still
    switch as outputs connect.

**Pair later.** Adding the missing half to an open book joins them into one book.
- Entry points: "+ Add the ebook to read along" (listening view) and "Add ebook…" / "Add audiobook…" in the Chapters panel's bottom row. Android's file picker opens first; then a dark confirm panel: title "Add the audiobook" / "Add the ebook", the picked file as a row with a cream check (tap the row to choose again), one plain sentence (ebook gaining audio: "Reed checks it's the same book, then syncs the two on your phone. Your place, bookmarks, highlights and notes stay where they are." / audiobook gaining text: "Reed finds your listening place in the text, so you carry on from the same spot. Your bookmarks come along too."), "Cancel" and a cream "Join".
- Ebook gains audio: the player pill rises up from below the screen into place (spring), the pill reads "SYNCING…" while the current chapter is prepared, then the toast "Synced · chapter 14 ready"; the rest prepares in the background per the book's preparing mode.
- Audiobook gains text: the sheet settles to the mini pill, the big cover shrinks into the pill's cover slot while the listening view fades out (~440 ms), revealing the page at the narrator's place; "SYNCING…" then "Synced". Toast at join: "Ebook added · place + bookmarks kept". Audio-time bookmarks become sentence bookmarks through the sync map.
- Clear title mismatch (the two titles share no meaningful word, ignoring case, punctuation, "the/a" and "unabridged"): the confirm panel's sentence becomes 'Its tags say "<title>". Join only if it's the same book and edition.' Join stays available; never a block.
- The badge, filter and Continue card update at once. The book keeps its place in the Library and its progress. The ebook's title, author and cover are used from now on (they're usually cleaner than audio tags).
- Until an audio-time bookmark's chapter is synced it stays an audio bookmark (it still works); then it becomes a sentence bookmark. Nothing is deleted before its replacement is saved.
- If the halves don't match (different book or edition), the existing "No audio for this part" / SYNC UNSURE rules apply; nothing already saved is lost.
- Built in Step 43 (18 Nov 2026). As built:
  - The confirm panel's file row says "10 files · 2 h 50 m" for audio (as the Add a book panel); while copying, Join reads
    "Copying · 40%" and only Cancel works (it deletes what was copied).
  - "SYNCING…" shows only for the chapter synced first after a join; elsewhere the pill keeps "PREPARING SYNC".
  - The cover that shrinks into the pill is already the ebook's cover (the book has it from the moment it's joined).
  - An ebook with no cover keeps the audio's cover.
  - Until converted, audio bookmarks sit among the sentence bookmarks in place order, with their "CH 02 · 27:21" label;
    tapping one moves the audio there and the page to its chapter.

## Comics (prototype v13, 24 Nov 2026; owner: "I love the design")
A comic is a fourth kind of book. It is always added on its own (never paired with an ebook or audiobook) and opens in a page reader instead of the text page. No player pill, no sync, no narrator.

**Library.** Kind badge = a page-with-panels icon (rounded square split into three panels), same badge style as the other kinds; TalkBack "Comic". The Shelf kind filter gains a fifth segment with that icon. The cover is the comic's first page (or the cover image a ComicInfo.xml names). Shelf progress shows the percentage of pages read. Continue card: like the ebook card, with a thin progress bar, mono "PAGE 4 OF 12" and the pages left in Doto with a small "PAGES LEFT".

**+ Import.** A third row in "Add a book": comic icon · "Comic" · mono "CBZ · CBR · CB7 · PDF · images" · "Choose" (CBT too, and several image files or a folder of pictures). Choosing a comic clears and dims the ebook and audiobook rows, and choosing either of those clears and dims the comic row. When a comic is chosen the note reads "A comic is added on its own and opens in Reed's page reader." The bottom-left kind label shows the comic icon + "COMIC". The "?" help adds one sentence about comic formats.

**Opening and closing.** If the comic opens at page 1, the tapped cover flies straight into the page (it is the same picture), ~520 ms; otherwise the reader fades up from 22 dp while the Library fades and scales to 0.97. Closing is the reverse (the page flies back into its cover when on page 1). The player pill is hidden while a comic is open.

**Page reader.**
- The page is shown whole on a plain black surround (#000000) in every theme, as if the screen were off around the page (owner's choice, 8 Dec 2026, F1; it replaces Paper #E4D9C3, Sepia #D8C6A4, Night #110B0C), with a soft shadow. This includes the area around a page while it flies in or out. The controls on black are cream (#E9D8B4; the caption cream at 70%), and the status-bar and navigation-bar icons are light. Since F2 (8 Dec 2026) the phone's bars are hidden while a comic is open, as in the Book screen: a tap in the middle that shows the controls brings them back, hiding the controls (by a tap, a turn or after ~3 s) hides them, and they hide by themselves after 4 s at most; the page keeps its place (it fits inside the bars' room whether or not they show). A picture opened full screen from a book keeps the old theme colours. Pages are decoded at screen size (never the full-resolution image unless zoomed), and the neighbours are prepared ahead so turning never waits.
- Turning: swipe sideways (the page strip follows the finger; a light rubber band at the first and last page; a quick flick turns, a slow drag turns past ~16% of the width; flicking back cancels), or tap the outer 28% on either side. Keyboard / d-pad arrows also turn. At the last page a toast says "The end of <title>".
- Tap the middle to show or hide the controls. They show on opening and hide by themselves after ~3 s and on every page turn, so the art gets the whole screen.
- Zoom: double-tap zooms to ~2.2× around the tapped point (double-tap again to zoom out); pinch zooms 1–4×. While zoomed, dragging moves around the page and a sideways drag only turns the page once the page edge is reached. A small dark pill near the top shows "2.2× · double-tap to reset" while zoomed.
- Top bar (on a gradient of the black surround; cream icons and text): back, mono caption "<TITLE> · PAGE 4 OF 12", "Aa" (Page view), and a grid icon (Pages).
- Bottom: a dark floating pill (60 dp, like the player pill) with mono "4 / 12", a page scrubber, and a ribbon button that bookmarks the current page (filled when bookmarked; Undo toast "Page bookmarked · page 4"). A bookmarked page shows a small accent ribbon at its top-right corner. A 2 dp progress line runs along the very bottom of the screen at all times (since F1: cream on a track of cream at 10%, in every theme; Paper's and Sepia's oxblood accent would vanish on black).

**Page view panel (Aa).** "Fit": Screen (whole page) · Width · Height (pan sideways/up-down when larger than the screen). "Reading": Left → right · Right → left (manga). Right-to-left flips everything that has a direction: swipe right for the next page, the page strip, the scrubber, the progress line, the thumbnail grid and the tap zones. A toast confirms the direction ("swipe right for the next page"). "Theme": the same Paper / Sepia / Night swatches as the book (one shared theme). Fit and direction are remembered per comic; ComicInfo.xml "Manga: YesAndRightToLeft" sets right-to-left by default.

**Pages panel (grid icon).** Dark panel with tabs Pages · Bookmarks. Pages: a 4-column grid of page thumbnails (2:3, 4 dp corners) with mono page numbers; the current page outlined in cream and scrolled into view; bookmarked pages carry a small cream ribbon; tap → that page. Bookmarks: rows with a small thumbnail, "Page 7" and a mono note (the page's ComicInfo title, if any), × to remove; tap → that page. Empty: "No page bookmarks yet. Tap the ribbon at the bottom of the page view."

**Place.** A comic's place is its page number. Removing a comic removes its bookmarks. Two-page spreads on wide screens come with the Fold8 layouts.
- Built in Step 48 (24 Nov 2026): import, Library and the core reader (fit Screen, swipe / taps / arrows, controls, the
  pill's "4 / 12" + scrubber, the progress line, "The end of <title>", the open and close transitions). Zoom, Fit Width /
  Height, right-to-left, the grid button, the Pages panel, the ribbon and page bookmarks come in Step 48b. As built:
  - The Comic row's "Choose" opens a small dark menu, "Files…" (a CBZ, or several pictures) / "A folder…" (Terry, 24 Nov:
    Android has separate pickers for files and folders). CBR / CB7 / CBT / PDF picked: the row's mono line says
    "Coming soon: CBR files". The row's mono "CBZ · CBR · CB7 · PDF · images" is cut short with "…" on a phone (as in the
    prototype's CSS).
  - The page fits inside the safe area (clear of the status bar and the gesture bar), so it sits a little smaller than
    the prototype's full-height page.
  - The Aa panel is titled "Page view" and has Theme only for now.
  - The scrubber is Material 3's slider in cream (the prototype's is a plain range input).
  - A comic has no author: the Continue card leaves that line empty, TalkBack says "<title>, comic, 16%".
  - Remove says "Deletes Reed's copies of the comic's pages (1.7 MB) and your place."
  - A quick swipe during a turn's glide finishes that turn at once (no turn is lost when flipping fast).
- Built in Step 48b (24 Nov 2026): zoom (double-tap 2.2×, pinch 1–4×, the pill, pan and turn at the edge; a zoomed page
  is sharpened by decoding only its visible part), Fit Screen / Width / Height, right to left, the grid button and the
  Pages panel (Pages · Bookmarks), the page ribbon and page bookmarks, ComicInfo.xml. As built:
  - Fit Width starts at the page's top and Height at the side you start reading from (left, or right for right to left);
    the prototype centres both.
  - A tap on an edge never starts a double-tap, so tapping fast flips pages (in the prototype the second of two quick edge
    taps zooms). Double-tap zoom is for the middle of the page, or anywhere once zoomed.
  - Added (not in the design): Ctrl + = / − and the keyboard zoom keys zoom around the middle of the screen.
  - After a pinch, the finger left on the screen only moves the page (it doesn't turn it).
- Momentum (F3, owner's request 8 Dec 2026; the feel values are a CHOICE until Terry tries them):
  - Letting go of a drag on a zoomed page (or one larger than the screen) lets it glide on at the finger's speed and
    slow smoothly to a stop: Android's own fling curve (the same as scrolling a list; OverScroller's spline, ported to
    `PageZoom.Fling`). A glide that would run past the page's edge is shortened to end exactly at the edge, still slowing
    softly (no bounce, no gap). A touch stops it at once.
  - A glide never turns the page (it never moves the strip): once the edge is reached, a new sideways swipe turns it, as
    before.
  - Double-tap zoom in and out glides in 250 ms with the ease-out curve (cubic-bezier .22, 1, .36, 1) around the tapped
    point.
  - A pinch keeps the point between the fingers under them, also when both fingers move; past 1× or 4× it gives way
    softly (a third of the extra, at most 0.7× / 5×) and eases back into 1–4× in 250 ms when the fingers lift.
  - The sharp piece of a zoomed page is decoded 100 ms after the glide stops, never during it. Emulator: the glide draws
    a frame every 16.7 ms (60 fps, worst frame 16.7 ms; ComicGlideFramesTest).
  - ComicInfo.xml: the title is "Series #3: Title" (or what's there), Writer is the author line; a FrontCover that isn't
    page 1 is the cover, and such a comic opens with the fade (the cover isn't page 1, so it can't fly into it); a page's
    Bookmark name makes it a bookmark from the start, with the name as its mono note.
  - The Comic row's mono line is "CBZ · CBR · PDF · pictures", which fits on a phone.
  - Remove says "…the comic's pages (1.7 MB), your place and your page bookmarks."

- Built in Step 49 (24 Nov 2026): CBR (RAR4 and RAR5), CB7 and CBT, imported exactly like a CBZ (same row, same picker,
  same reader). As built:
  - "Coming soon" now only for PDF; the "?" help says "A comic can be a CBZ, CBR, CB7 or CBT file, or several pictures
    (JPG, PNG, WebP) or a folder of them. PDF comics are coming soon."
  - While adding, the dialog says "Adding… 12 of 24 pages" (every comic format).
  - A file that can't be added says why, in the Library's snackbar (now drawn above the "Add a book" panel, so it's seen
    while the panel is open): "This comic is password-protected. Reed can't open protected files." · "This comic is split
    into several files. Reed can't open split comics yet." · "This file looks damaged. Nothing was added." · "No pages
    found in this comic." · "Reed can't open this file. It isn't a comic archive Reed knows." · added: "This comic is too
    big for Reed (over 2,000 pages or 4 GB). Nothing was added."
  - Settings' credits gain "Comic archives: libarchive (BSD 2-Clause) · XZ Utils liblzma (0BSD) · bzip2 (bzip2
    licence)" under the speech model's.
- Built in Step 50 (25 Nov 2026): PDF comics, imported and read exactly like the others (same row, picker, reader, Pages
  panel, bookmarks). As built:
  - Every comic format opens: "Coming soon" is gone; the "?" help says "A comic can be a CBZ, CBR, CB7, CBT or PDF file,
    or several pictures (JPG, PNG, WebP) or a folder of them."
  - A PDF's title is its cleaned file name, never the PDF's own title; it has no author line.
  - Pages are drawn on white (the page's paper colour shows for the moment before a page is drawn, as with pictures).
  - A password-protected PDF says "This comic is password-protected. Reed can't open protected files."; one Android
    can't read says "This file looks damaged. Nothing was added."; over 2,000 pages (now a CBZ too) says "too big".
## Pictures read aloud (prototype v14, 27 Nov 2026; built as a CHOICE, Terry hasn't confirmed the look yet)

(From docs/inbox/done/2026-12-06-design-hear-the-picture.md. The exact maths is in the prototype's `picUpdate()` and
`picTap()`, search for "Picture moment"; where this text and the prototype differ, the prototype wins.)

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
- The text around it (W8 + W8b, 6 Dec 2026): while the picture's words are read, the sentence before the picture keeps its
  tint and counts as said in full; a sentence whose sync time falls among the picture's words (typically an unread
  caption under it) is not tinted then. After the last word, the text highlight carries on as usual.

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

**Built** in W8 (6 Dec 2026, docs/results-w8.md; screenshots in docs/screenshots/w8/): the look in `PictureMomentStyle`
(app/.../book/PictureMoment.kt). The wash colour is the line's paper: the pixels round the line split into a lighter and
a darker group, the paper being the group that covers more (dark letters on light paper and light letters on a coloured
poster alike).

## Find in this book (v5.0, Step 42; built before a mockup)
- A magnifier in the Book screen's top bar (48 dp, between the chapter label and Aa) opens a dark panel "Find in this book" with
  one text box (the keyboard raises the panel, as for a note) and the sentences found below it: mono "CH 07" on the left and
  the sentence in Literata with the match in bold (as the word card's mentions). Tapping one opens the page there and closes
  the panel (following the narrator stops, like any jump made by hand).
- It finds every sentence containing what's typed (2 letters or more), ignoring capitals, accents ("cafe" finds "café") and
  curly vs straight quotes; a mono count above ("12 SENTENCES", "NOTHING FOUND"); the first 200 are listed.
- Works for every kind of book. A mockup round can refine its look later.
- W9a (5 Dec 2026): the book's text is folded (lower case, no accents, straight quotes) once when Find opens and dropped
  when it closes; each search then takes under 1 ms on the Mac for Pride and Prejudice (folding: 25 ms). A search made
  stale by more typing stops early. Look unchanged.

## Chapter names as shown (W9a, 5 Dec 2026)
- One rule for every screen (top bar, Chapters panel, player, bookmarks, Library), applied only when a name is SHOWN
  (`ChapterTitles.tidy`); saved chapters and sync never change:
  - ALL CAPITALS → title case (as before); capitals whose only lower-case words are small ones count too ("PRIDE. and
    PREJUDICE" → "Pride and Prejudice", the stray full stop going);
  - a label and number before a title get a colon, like the staves: "Chapter I: Into the Primitive";
  - a name that is really a paragraph is cut to its first sentence, at most 80 characters (a word boundary + "…");
  - an audiobook's title tag that is a machine file name ("just_so_stories_05_kipling_reynard_64kb") shows as "Chapter 5".

## Listening highlight ("eye flow")
- Past sentences in full ink; the current sentence has a faint rounded tint behind its lines (tint at ~34% in light themes, ~55% in Night; fades 250 ms); inside it a continuous sweep moves letter by letter: spoken characters at full ink, characters ahead at 60% ink, joined by a soft edge ~4 characters wide. Upcoming sentences at 70% ink.
- Timing: per-character times estimated within each sentence (syllable-weighted between this sentence's start and the next; commas add a small pause); later replaced by true word timings without changing the look. Lead of ~120 ms ahead of the voice.
- Performance: update the sweep in the draw phase every frame; never rebuild the page per frame. Smooth at 3×.
- "Sentence" style = tint only; "Off" = no highlight, page still follows. "Remove animations" on → Sentence style.

## Accessibility
- TalkBack labels on all controls; follow the system font scale; 48 dp targets; colour never the only signal.

## Don'ts
- No new screens for player, speed, sleep or settings. No bold flashes, bouncing, confetti or loud colours. Never more than one accent colour on screen. No background textures or patterns.
