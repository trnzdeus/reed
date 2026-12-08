# Phone checklist (Milestone 9: Phone round)

Things only a real phone can show. Until Milestone 9 everything is tested on the emulator; this list is worked through
on the Redmi Note 9 Pro Max (Android 12, MIUI) in one go at the end, and on the Galaxy Z Fold8 (Android 17 / One UI 9;
see its own section at the end). Every step adds its own items here. Each phone keeps its own library.

Before starting (the Fold8: the same, with its own serial from `adb devices`): install the RELEASE APK of the newest
release (`tools/release.sh` makes it: build/release/Reed-X.Y.Z.apk) with `adb -s c427823c install -r build/release/Reed-X.Y.Z.apk`
(never uninstall, never clear data). Since 27 Nov 2026 the Redmi has the release-signed Reed: a DEBUG APK can never be
installed over it (a different key: INSTALL_FAILED_UPDATE_INCOMPATIBLE); never "fix" that by uninstalling. MIUI refuses
installs over USB (INSTALL_FAILED_USER_RESTRICTED): Developer options → "Install via USB" and tap Install on the pop-up
in time, or tap the copy in Files → Downloads. Check `adb -s c427823c shell dumpsys package com.trnzdeus.reed | grep firstInstallTime` shows the
same date before and after. Use the made-up "Reed Test Book" for anything that removes a book, never Dawnshard.

Each item: **do** this → **pass** if that.

## Redmi Note 9 Pro Max: connected early (Terry, 27 Nov 2026)
- The phone (serial c427823c): Android 12 (API 31), MIUI 14 (V14.0.2.0.SJXINXM), Snapdragon 720G (SM7125), arm64-v8a,
  5.4 GB of memory (MemTotal 5,714,584 kB; ~2.1 GB available with Reed open), memory page size 4096 bytes (4 KB pages:
  Reed's 16 KB-aligned libraries work on both).
- Reed 0.52.0 (versionCode 5200, release-signed) installed 27 Nov 18:52 from Files → Downloads (MIUI refused the USB
  install twice); first start: the empty Library (the phone sideways), Reed 104 MB PSS. The APK stays in
  /sdcard/Download/Reed-0.52.0.apk (tapping it reinstalls or updates Reed and keeps the library: same key).
- [ ] **The empty Library sideways. Do:** open Reed with no books, the phone held sideways. **Pass:** it looks intended
  (on 27 Nov the title and Import sat at the top with a wide empty space; the polish round may want a sideways layout).
- [ ] **MIUI background settings. Do:** Settings → Apps → Manage apps → Reed: Battery saver "No restrictions", Autostart
  on; then prepare a chapter with the screen off. **Pass:** it finishes (the Chapters panel shows it ready).

## Step 27 – reaching the top bar (real touchscreen)
- [ ] **Do:** in a book, tap once on a word, then once on the gap between paragraphs. **Pass:** each tap shows or hides
  the top bar exactly once, and the audio doesn't jump.
- [ ] **Do:** scroll down a page, then drag up a little (about a finger's width). **Pass:** the bar comes back.
- [ ] **Do:** play, then pause, and wait 10 s. **Pass:** while paused the bar stays; while playing and following it
  hides after about 4 s.
- [ ] **Do:** long-press a sentence. **Pass:** a small buzz, a dark menu next to your finger with "Play from here";
  tapping it plays from that sentence.
- [ ] **Do:** press the system Back right after tapping a book (while it's still opening). **Pass:** it still lands back
  in the Library with the reverse motion.
- [ ] **Do:** tap Back / Aa / chapters and "Back to narrator" with your thumb. **Pass:** all easy to hit first time.

## Step 28 – removing a book (Reed Test Book only)
- [ ] **Do:** long-press the test book's shelf tile, and its Continue card. **Pass:** a buzz and the menu with "Remove"
  next to your finger, not touching the screen edge; a normal tap still opens the book.
- [ ] **Do:** Remove → read the panel → Cancel. **Pass:** the title and size read clearly on one line each; the book
  stays.
- [ ] **Do:** Remove → confirm → Undo within 5 s. **Pass:** the book comes back unchanged.
- [ ] **Do:** Remove → confirm → wait. **Pass:** after 5 s, Settings → Apps → Reed → Storage drops a little; the files in
  Downloads are still there.
- [ ] **Do:** play the test book, then remove it from the Continue card. **Pass:** the audio and the notification stop
  at once.

## Sync and highlight
- [ ] **Highlight lag, Bluetooth vs speaker. Do:** play the same passage (e.g. the first page of a chapter) once on the
  phone speaker, once with Bluetooth earphones. **Pass:** on the speaker the sweep sits on the word you hear; note how
  far behind (in words, or roughly in ms) it is with Bluetooth. That number is what Milestone 7's latency compensation
  must remove.
- [ ] **Sync speed at chapter starts. Do:** open a chapter that hasn't been synced yet and press play; read the logged
  timings (`adb -s c427823c logcat -s ChapterSyncer`). **Pass:** the first highlight appears within a few seconds and
  the logged sync time is well below the chapter's first sentence (the 4× rule in CLAUDE.md).
- [ ] **Open delay. Do:** tap a book in the Library and watch the start of the motion (the emulator measured a ~157 ms
  pause between the tap and the motion starting). **Pass:** the motion starts without a noticeable hesitation; if it
  hesitates, note it.

## Background play (MIUI)
- [ ] **Do:** play, lock the screen, leave it for 10+ minutes, with Reed's battery setting on the MIUI default.
  **Pass:** it keeps playing, the lock-screen controls work. **Then** with Settings → Apps → Reed → Battery saver →
  "No restrictions": the same. Note which setting it needs.

## Step 29 – import help, omnibus, the % sign
- [ ] **Do:** import a book (a test one) for the first time after installing. **Pass:** the "Which files work" help
  shows first, reads easily, "Got it" goes on to choosing the audio; the small "?" is easy to tap and opens it again.
- [ ] **Do:** look at the player pill's percentage at arm's length. **Pass:** it reads as a number with a % sign (not
  like "8✗").
- [ ] **Do:** import an omnibus EPUB with audio for its first book only (the made-up "Reed Omnibus Test"). **Pass:**
  book 1 plays and highlights; on a page of book 2 the pill says "No audio for this part", and the text reads normally.

## Step 30 – syncing ahead, smoothness, the lag readout
- [ ] **Real sync times. Do:** after installing, open Reed and leave it on the Library for ~15 minutes (charger in or
  battery above ~20%); then `adb -s c427823c logcat -d -s ChapterSyncer SyncQueue`. **Pass:** one "Synced audio chapter"
  line per chapter, each with "× real time" of at least **3×** (the emulator logged ~80× when waited for and ~40× in the
  background; the phone is expected around 10–20×). Note the numbers next to the emulator's in docs/decisions.md.
- [ ] **Does MIUI stop the background sync? Do:** with a book that has unsynced chapters (import the made-up
  "Reed Sync Test"), open Reed, then swipe it away from recents and lock the phone for 10 minutes; then check
  `logcat -s PrepareSyncWorker SyncQueue` (or the developer screen's "Sentence sync" for a later chapter). Try it with:
  Settings → Apps → Reed → Battery saver on the MIUI default, then "No restrictions"; and Autostart off, then on.
  **Pass:** new chapters keep appearing ("Synced audio chapter …") after Reed was closed. Note which settings it needs.
- [ ] **Smooth while syncing. Do:** play a synced chapter of Dawnshard while the background sync is busy with another
  book or chapter (right after importing the test book), for 2 minutes, by ear and watching the highlight.
  **Pass:** no stutters or gaps in the sound; the sweep moves evenly; `logcat -s PlaybackSmoothness` shows no
  "Audio underrun".
- [ ] **A chapter start never waits. Do:** play Dawnshard into the next chapter (skip to ~1 minute before a chapter
  ends). **Pass:** the new chapter highlights from its first sentence, without "PREPARING SYNC".
- [ ] **Jump to an unsynced chapter. Do:** on a newly imported book, open the chapters list and jump to a late chapter,
  then press play. **Pass:** the pill shows "PREPARING SYNC" while the page follows at chapter level; when it's ready,
  the page glides to the spoken line and the highlight fades in, with no jump.
- [ ] **The Bluetooth lag check with the readout. Do:** play Dawnshard, open the full player and long-press the chapter
  title → the developer screen; read "Output", "Reported output latency" and "Gap" on the phone speaker, then with
  Bluetooth earphones (`logcat -s AudioOutput` logs each switch with its reported latency). Listen for when a sentence
  really starts and compare with "Its start". **Pass:** you can write down: speaker latency, Bluetooth latency, and by
  ear how far the highlight is behind with each. These numbers are the input for Milestone 7's latency compensation.

## Step 31 – sync choices (Automatic / I'll pick, battery switches)
- [ ] **Ask once. Do:** import the made-up "Reed Sync Test" (the first import after installing Step 31). **Pass:** after the
  last step, "How should Reed prepare your books?" slides up; both option rows, both switches, the mono note and Done read
  easily and are easy to hit with a thumb. It never comes back on later imports.
- [ ] **Pause below 20% with a real battery. Do:** with "Pause below 20%" on, let the battery run below 20% (off the
  charger) while a book has chapters to prepare (Chapters → "Prepare…" → All). **Pass:** `adb -s c427823c logcat -s
  SyncQueue PrepareSyncWorker` shows "Preparing ahead waits for the battery to be above 20%"; the chapter you play still
  gets prepared at once. Plug in: it carries on within ~15 minutes (or straight away if you tap Prepare… again).
- [ ] **Only while charging with a real charger. Do:** turn it on in Settings (tap the Reed glyph), unplug, pick chapters
  to prepare. **Pass:** nothing is prepared ahead (the dots stay); plug in → within a minute or so the dots turn into thin
  progress lines and then disappear.
- [ ] **Does MIUI let it run while charging? Do:** "Only while charging" on, pick a few chapters, swipe Reed away, lock
  the phone on the charger for 15 minutes. **Pass:** the chapters are ready afterwards (no dots). Try with Battery saver
  on the MIUI default and on "No restrictions", and Autostart off/on; note what it needs.
- [ ] **The Chapters panel at real size. Do:** open Chapters in a book with chapters not ready. **Pass:** the dots and the
  thin progress line are visible but calm (not alarming); "Prepare…", the chips and the cream button are easy to hit;
  long-press on a ready chapter shows "Re-sync this chapter" clearly over the panel.
- [ ] **The estimate. Do:** "Prepare…" → All on Dawnshard-sized chapters (or the test book), note the "~N min", then time
  it. **Pass:** the real time is within about a factor of two of the estimate (it uses this phone's own measured speed).


## Step 32 – selection, the long-press menu, bookmarks
- [ ] **Long-press on a real touchscreen. Do:** in a book, long-press a word, then a word at a line end, then a word
  next to punctuation. **Pass:** the whole word is selected each time, the light haptic tick comes as it appears, and
  the menu (Bookmark, Play from here) opens above it, or below it near the top of the page, never under the top bar.
- [ ] **Dragging the handles. Do:** drag the end handle along a line, onto the next paragraph, and down to the bottom of
  the page; drag the start handle back. **Pass:** it moves word by word with small ticks, never selects half a word,
  the ends never cross, the page scrolls slowly at the edge, the handles are easy to grab (not too small, not hidden by
  the finger).
- [ ] **Bookmark button in the notification. Do:** play, pull down the shade. **Pass:** a Bookmark button sits with
  back 15 / forward 30 (MIUI may show it only in the expanded controls: note where); tapping it adds the narrator's
  sentence (Chapters → Bookmarks) and, with Reed open on the book, shows the toast.
- [ ] **Bookmark button on the Redmi's lock screen. Do:** play, lock the phone, wake it. **Pass:** the lock-screen
  player shows Bookmark and it works without unlocking (note if MIUI hides custom buttons there).
- [ ] **Ribbon and toast at real size. Do:** bookmark a sentence that starts mid-line, then one at a paragraph start.
  **Pass:** the ribbon sits in the right margin beside the sentence's first line, clear of the text; the toast is easy
  to read and Undo easy to hit within its ~3 s, above the pill and above the open sheet.

## Step 33 – highlights and notes
- [ ] **The marker colour on the real screen. Do:** highlight a few phrases, then look at them in Paper, Sepia and
  Night (Aa → Theme), in daylight and in a dim room. **Pass:** in every theme the wash is clearly visible at a glance,
  yet the words read through it easily (it never looks like a heavy block); the note dot is visible but small.
- [ ] **Typing a note with the phone's keyboard. Do:** long-press → Note, type two sentences with the Redmi's keyboard
  (also try voice typing and the emoji key), then Save; reopen with a tap on the highlight → Edit note. **Pass:** the
  panel stays above the keyboard (the quote, the text box and Save all visible), the text box scrolls if long, Save and
  Remove highlight are easy to hit, the keyboard goes away after Save.
- [ ] **Tapping a highlight. Do:** tap a highlighted word, then a plain word. **Pass:** the highlight opens its menu
  (Note · Remove · Play from here) without the top bar flickering; a plain word still shows/hides the top bar.

## Step 34 – the dictionary
- [ ] **Re-time with the benchmark build (Step 34b). Do:** install the benchmark build on the Redmi as the separate app
  "Reed Bench" (`./gradlew :app:assembleBenchmark`, then `adb -s c427823c install app/build/outputs/apk/benchmark/app-benchmark.apk`;
  package com.trnzdeus.reed.bench, so the real Reed isn't touched), import Dawnshard into it, choose "I'll pick", and
  time "he", "beards" and "Urithiru" (Chapter 3's first page) 11 times each; `adb -s c427823c logcat -s WordCard`
  ("Panel moving", "Card on screen", "Mention list on screen"). Uninstall only com.trnzdeus.reed.bench afterwards.
  **Compare with the emulator (11 Nov, cold boot, Mac short of memory: 7 GB in swap):** with the answer prefetched,
  the card and its mentions arrive together on the panel's first frame: median 288–312 ms (fastest 156, slowest 386).
  The Step 34 code took median 326 ms (card) and 362 ms (mentions) for "he". The time is the first frame of opening a
  panel (the Aa panel too: 95–316 ms), not the dictionary (1–80 ms) or the mention query.
- [ ] **Opening panels on the Redmi (Step 34c: panels are kept built, hidden). Do:** in Reed Bench (as above), open Aa,
  Chapters, the Note panel (tap a highlight → Note) and the word card 11 times each; `adb -s c427823c logcat -s PanelTiming
  WordCard`. **Judge the feel** (does it start moving at once?), then compare with the emulator (12 Nov, cold boot, Mac
  swapping 5–6 GB; first open / median of the rest / slowest): Aa 194 / 163 / 284 ms; Chapters – / 182 / 328 ms; Note
  (keyboard included) 255 / 291 / 340 ms; word card, prefetched: "he" 243 / 222 / 366 ms, "beards" 344 / 290 / 345 ms,
  "Urithiru" 272 / 263 / 298 ms (card and mentions arrive together). Following at 3× with all four panels hidden:
  0 rebuilds of a hidden panel in 2 minutes, 1.9% late frames.
- [ ] **Card and mention speed on the Redmi. Do:** in Dawnshard, Define a common word ("he", ~1,200 mentions), a plural
  ("secrets") and "spren", five times each; `adb -s c427823c logcat -s WordCard`. **Pass:** "Card on screen" mostly
  under ~600 ms and "Mention list on screen" under ~1.2 s (the phone is ~4× slower than the emulator's 150 / 300 ms
  targets); note the numbers either way. The emulator after its restart measured 200–480 ms and 210–485 ms.
- [ ] **The Narrator chip with Bluetooth earphones. Do:** connect earphones, Define a word in a synced chapter, tap
  Narrator; try a word at the end of a sentence too. **Pass:** you hear the whole word (the end isn't cut off) and a
  little before and after; the player is back where it was (playing or paused), the Library's place unchanged. Note
  the reported latency (`adb -s c427823c logcat -s AudioOutput`).
- [ ] **Smoothness at 3× through highlighted text. Do:** highlight a few paragraphs ahead, play at 3× while following.
  **Pass:** no visible stutter; `adb -s c427823c shell dumpsys gfxinfo com.trnzdeus.reed` late frames close to plain
  text (the emulator: 6.5% with highlights vs 5.0% without).
- [ ] **The card at real size. Do:** look at the card for a word with three senses and one with "FROM". **Pass:** the
  headword, pronunciation and mono credit are readable; the mention list scrolls; tapping a mention jumps there.

## Step 35 – Timing (sync offset)
- [ ] **Timing with Bluetooth earphones. Do:** connect your earphones, play a passage of Dawnshard, open Aa and move
  Timing until the highlight sweeps exactly with the voice (try a few spots). **Pass:** the output says "BLUETOOTH"; a
  value makes it match; note the value, and the reported latency (`adb -s c427823c logcat -s AudioOutput Timing`).
  Reconnect the earphones later: the same value comes back.
- [ ] **Timing on the phone speaker. Do:** disconnect the earphones, play the same passage. **Pass:** the output says
  "PHONE SPEAKER" with its own value (0 at first) and the highlight already matches, or needs only a few tens of ms.
  Note the value.
- [ ] **Moving it while playing. Do:** drag Timing while the narrator reads. **Pass:** the highlight glides, no jump,
  the sound never stops or stutters.

## Galaxy Z Fold8 (second test phone)
Android 17 / One UI 9; 5.5" cover screen (10:16), 7.6" inside screen that opens wide (4:3). Use the Fold8's serial from
`adb devices` in the commands. Its library is its own: import Dawnshard on it separately.
- [ ] **Cover screen layout. Do:** use the Library and the Book screen (reading, playing, Aa, Chapters, the word card,
  the player sheet) on the cover screen. **Pass:** the same as the phone layout; nothing cut off or overlapping.
- [ ] **Inside screen layout. Do:** the same on the inside screen, upright and sideways. **Pass:** it uses the big screen
  (the Milestone 8 layouts); text lines aren't too long to read; panels and the player sheet look right.
- [ ] **Fold and unfold while playing. Do:** play Dawnshard with a panel open (Aa, then Chapters) and some text
  selected; unfold, then fold again. **Pass:** the place, the audio (no stop or stutter), the open panel and the
  selection all stay.
- [ ] **Tabletop mode. Do:** half-fold the phone on a table while playing. **Pass:** the text sits above the fold and
  the player below; the highlight still follows the narrator.
- [ ] **Split screen. Do:** open Reed next to another app, both ways round, and resize the divider. **Pass:** every
  screen still works and the place isn't lost.
- [ ] **Samsung battery settings. Do:** Settings → Battery → Background usage limits. **Pass:** Reed isn't in "Sleeping
  apps" or "Deep sleeping apps"; with the screen off for 30 minutes, playback and preparing chapters keep going.
- [ ] **Notes with the Samsung keyboard. Do:** highlight a sentence → Note, type a few lines with the Samsung keyboard
  (try autocorrect and a word suggestion). **Pass:** the Note panel stays above the keyboard; the text is saved as typed.
- [ ] **Timing with your earphones on this phone. Do:** as in Step 35: play a passage, set Timing until the highlight
  matches the voice. **Pass:** a value makes it match; note it (it may differ from the Redmi's for the same earphones).

## Step 36 – earphone profiles (on BOTH the Redmi and the Fold8)
- [ ] **Your earphones keep their value. Do:** connect your Bluetooth earphones, play Dawnshard, set Timing in Aa until
  the highlight matches the voice; disconnect them (the phone speaker's own value comes back), then reconnect.
  **Pass:** "Using sync profile · <EARPHONES' NAME>" shows; Aa shows their name and the value you set; no pause in
  the sound, no jump in the highlight. Note the value on each phone (it may differ for the same earphones).
- [ ] **The Nearby devices question on the Fold8 (Android 17). Do:** the first time the earphones connect. **Pass:** the
  dark "Earphone names" panel, then Android's own prompt after Continue (Android's wording is broad: "find, connect to,
  and determine the relative position of nearby devices"; Reed only reads the earphones' identity).
- [ ] **Does the Redmi ask at all? Do:** the same on the Redmi. **Note:** whether the panel appears. Reed only asks when
  Android hides the earphones' address, so an older Android version may never ask and still tell earphones apart.
  `adb -s c427823c logcat -s AudioOutput` shows the address (hidden = "XX:XX:XX:XX:…").
- [ ] **Settings → Earphones. Do:** open Settings. **Pass:** your earphones are listed with their value and
  "LAST USED <today>"; × removes them, and next time they start from 0.

## Step 37 – Match the pulse (on BOTH the Redmi and the Fold8)
- [ ] **The check with your earphones. Do:** connect your real Bluetooth earphones, open a book, play, Aa → "Check
  timing…". **Pass:** the book pauses; you hear a soft click every 0.8 s and the dot pulses; dragging Timing moves the
  pulse; you can find a value where dot and click happen together. Save → "Timing saved · <NAME> · +… MS". Note the
  value on each phone.
- [ ] **The saved value works for reading. Do:** after saving, play a passage. **Pass:** the highlight matches the
  narrator's voice with that value (no further nudging needed, or only ~10–20 ms).
- [ ] **The book comes back. Do:** open and close the check (Cancel, Back, swipe down), once while playing and once while
  paused. **Pass:** the book carries on from exactly where it was, at its own speed, playing or paused as before.
- [ ] **The click. Pass:** soft, short, not harsh, clearly audible at normal volume; no gap or stumble in the beat.

## Step 38 – Narrator is here (on the Redmi, with earphones)
- [ ] **Fixing a sentence that feels off. Do:** listen with your earphones (Timing set for them). When the highlight
  is clearly in the wrong sentence, long-press the sentence the voice is actually in → "Narrator is here".
  **Pass:** the sound never stops; the toast says "Narrator is here · re-aligned N sentences"; the highlight moves to
  that sentence and then stays right with the voice for the next minute. Note how long it took (`adb -s c427823c
  logcat -s NarratorHere`, "Took … ms"; the emulator needed ~1–3 s, so up to ~10 s here is fine: it runs alongside).
- [ ] **Undo. Do:** make a correction, tap Undo on the toast. **Pass:** the highlight goes back to how it was.
- [ ] **Too far. Do:** while listening, long-press a sentence several pages away → "Narrator is here". **Pass:**
  "That's far from the narrator · use Play from here"; nothing changes.
- [ ] **It lasts. Do:** close and reopen the book after a correction. **Pass:** the corrected stretch is still right.

## Step 39 – one MP3 without chapter markers (on the Redmi)
- [ ] **Chapter-finding speed. Do:** import a single-file MP3 audiobook with no chapters (e.g. a VBR MP3 made from
  Dawnshard as in docs/results-single-mp3.md, under a test title), open a chapter in the middle and play;
  `adb -s c427823c logcat -s ChapterFinder`. **Note:** "Indexed … in N ms" (made once after import; emulator 2.9 s),
  each "Chapter break … took N ms", and "Audio chapter N ready to sync in N ms" (emulator 3.9–9.8 s, up to 16 s for
  the first chapter of a new book). **Pass:** under about a minute; playback works meanwhile.
- [ ] **Seeking deep in the VBR file. Do:** jump to a chapter near the end, play. **Pass:** the highlight matches the
  voice as in the M4B (the sound and the text are the same chapter).
- [ ] Remove the test book afterwards (only it: the Remove panel must name it).

## Step 39b – fast chapter finding in one MP3 (on the Redmi; the Fold8 too if time)
- [ ] **Index time. Do:** import a single-file MP3 test book (VBR, e.g. "Dawnshard MP3 Test"; and a constant-bitrate
  copy, "Dawnshard CBR Test"); `adb -s <serial> logcat -s ChapterFinder`. **Note:** "Indexed … in N ms" and
  "N of M moved onto a likely pause" (emulator 0.96 s VBR / 0.67 s CBR; 25 of 25). **Pass:** under ~5 s.
- [ ] **First chapter of a new book. Do:** with Preparing books = Automatic, open a chapter in the middle right after
  the import. **Note:** "Paused … for the chapter you're in" and "Audio chapter N ready to sync in N ms" (emulator
  0.35–0.37 s). **Pass:** ≤ about 3 s; the background resumes afterwards.
- [ ] **Opening other chapters. Do:** open 3 chapters not found yet. **Note:** "ready to sync in N ms" (emulator
  0.23–0.36 s). **Pass:** ≤ about 1.5 s each.
- [ ] **Play straight away. Do:** open a chapter not found yet and press Play at once. **Pass:** the sound starts
  immediately, at the chapter's start; when the break is confirmed nothing restarts or jumps.
- [ ] **Accuracy.** After the background has found all breaks, the chapter starts in the Chapters panel match the
  M4B's (within ~1 s; Dedication may differ by ~1.6 s inside the same silence).
- [ ] Remove the test books afterwards (only them: each Remove panel must name it).

## Step 39c – a second book: LibriVox, one file per chapter (on the Redmi)
- [ ] **Import. Do:** push Jekyll & Hyde as in docs/test-material.md (the EPUB copy "… - TEST multi-file 39c" and the ten
  LibriVox MP3s in one folder), import it, picking all ten files. **Pass:** ten chapters with the right names (no
  backslash in "Lanyon's"); no "Opening Credits"; the Gutenberg title page, contents and licence aren't chapters.
- [ ] **Intro skipped. Do:** play chapter 2 from its start. **Pass:** nothing is highlighted during the ~25 s LibriVox
  notice; the highlight starts with "Search for Mr. Hyde" / "That evening…" (within ~1–3 s: a known weakness, see
  docs/results-second-book.md).
- [ ] **Sync speed.** `adb -s <serial> logcat -s ChapterSyncer`: each chapter's "× real time" (emulator 55–92×). **Pass:**
  ≥ 12×.
- [ ] **One file. Do:** import the joined copy ("… - TEST one-file 39c" + jekyll-one-test.mp3) and press play on the
  cover. **Note:** "Audio chapter 1 ready to sync in N ms" (emulator 353 ms) and the index time (emulator 372–403 ms).
  **Pass:** ≤ about 3 s; the chapter list starts with "01 STORY OF THE DOOR".
- [ ] Remove both test books afterwards (only them: each Remove panel must name it) and delete the pushed files.

## Step 40 – phoneme lengths, engine v6 (on the Redmi)
- [ ] **Re-prepare.** After installing (`install -r`), leave Reed open on Dawnshard in Automatic mode, on the charger.
  `adb -s <serial> logcat -s SyncQueue ChapterSyncer WordLengths`: chapters synced by the old engine are prepared again
  ("ahead, re-sync"), each with "N of M words have phonemes, looked up in N ms". **Note:** the lookup time (emulator
  ~30 ms) and each chapter's "× real time" (emulator ~47× at background priority). **Pass:** ≥ 12×; the lookup under
  ~0.5 s.
- [ ] **Old timings until new.** While a chapter is being redone, play it. **Pass:** the highlight follows as before (no
  "PREPARING SYNC"); when the new sync is saved the highlight stays smooth.
- [ ] **Corrections kept.** The chapter with your "Narrator is here" correction (Dawnshard, chapter 10): logcat shows
  "Correction in … (kept)". **Pass:** the corrected sentence still starts where you put it.
- [ ] **Sweep by ear.** Listen to a few long sentences with mixed short and long words ("a", "strength", names).
  **Pass:** the sweep keeps level with the voice through the sentence, not running ahead on short words and behind on
  long ones. Long-press a long word → Define → Narrator: **Pass:** the clip holds the whole word.
- [ ] **Battery switches.** "Only while charging" on, off the charger: **Pass:** no re-syncs ahead (the chapter you play
  is still redone).

## Step 40c – clause pieces and titles, engine v7 (on the Redmi)
- [ ] **Upgrade.** `install -r` over the Step 40 build (database 19 → 20). **Pass:** firstInstallTime unchanged; Dawnshard
  opens at the same place, with its bookmark, highlight and correction.
- [ ] **Re-prepare.** On the charger, Automatic mode: logcat `SyncQueue` / `ChapterSyncer` shows each chapter "re-sync"
  and its × real time. **Pass:** ≥ 12×.
- [ ] **Sweep in long sentences.** Import Jekyll & Hyde (docs/test-material.md), play chapter 10 around 40:00–46:00 (long
  sentences with semicolons). **Pass:** the sweep keeps pace through each clause; after a semicolon pause it carries on
  with the voice instead of drifting ahead or lagging; the highlight never jumps to the next sentence early.
- [ ] **Chapter 10's start.** Play chapter 10 from its start. **Pass:** nothing is highlighted during the LibriVox notice;
  the title is highlighted around 0:27 and "I was born in the year 18—" around 0:31.
- [ ] **Narrator is here in a long sentence.** Correct a sentence with a semicolon, then Undo. **Pass:** after Undo the
  sweep inside that sentence is exactly as before.

## Step 41 – narrator learning, engine v8 (on the Redmi)
- [ ] **Upgrade.** `install -r` over the Step 40c build (database 20 → 21). **Pass:** firstInstallTime unchanged; Dawnshard
  opens at the same place with its bookmark, highlight and correction.
- [ ] **Re-prepare and learn.** On the charger: logcat `ChapterSyncer` shows per chapter "narrator: sentence pause … ms,
  … comma … ms" and its × real time. **Pass:** ≥ 12×; Michael Kramer's chapters (Prologue, 3, 7, 11, 13, 15) show
  much shorter comma pauses (~50–150 ms) than Kate Reading's (~230–460 ms).
- [ ] **Listen.** Play a Kramer chapter and a Reading chapter of Dawnshard, and Jekyll chapter 10. **Pass:** the highlight
  follows as well as before (Dawnshard) or better (Jekyll's long sentences).


## Step 41c: pauses that work with room noise (engine v9)
- [ ] **Re-prepare.** After installing, Dawnshard's chapters are redone as engine 9 in the background. logcat `ChapterSyncer`
  shows per chapter "pauses: noise floor none (muted), quiet below … dB, shortest pause … ms" and its × real time.
  **Pass:** ≥ 12× real time; Dawnshard says "muted"; the correction at 10:287 is "(kept)".
- [ ] **A home recording.** Import a LibriVox book read with room noise (e.g. The Call of the Wild, Tom Crawford) and play
  a chapter. **Pass:** its log shows a noise floor around −50 dB and a shortest pause of ~100 ms; the highlight stays on
  the spoken sentence (no long stretches seconds off).

## Step 41e: chapters are table-of-contents sections
- [ ] **Upgrade.** `install -r` over the Step 41d build (database 21 → 22). **Pass:** firstInstallTime unchanged; Dawnshard
  opens at the same place with its bookmark, highlight and correction; logcat shows no re-sync of Dawnshard ("nothing left").
- [ ] **Several chapters in one file.** Import A Christmas Carol (Gutenberg EPUB + Jeff Robinson's 5 MP3s). **Pass:** the
  Chapters panel lists STAVE ONE … STAVE FIVE; tapping a stave opens at its own heading with its own audio ("Ch 3"); the
  top bar names the stave you're reading; preparing a stave logs "text 1:838–1:1227" (its own sentences only).
- [ ] **Sync unsure.** Import an EPUB with a deliberately wrong audio file for one chapter (e.g. stave 5's MP3 renamed as
  stave 2). **Pass:** that chapter's pill line reads "SYNC UNSURE" in the quiet mono label, the page shows no sentence
  highlight, and logcat explains it in words per minute.

## Step 41f: engine v10 (the noise-floor margin dropped)
- [ ] **Re-prepare.** After `install -r`, Dawnshard's chapters are redone as engine 10 in the background. **Pass:** logcat
  `ChapterSyncer` shows "noise floor none (muted)" and ≥ 12× real time per chapter; the correction at 10:287 is "(kept)";
  bookmarks, highlights and the reading place unchanged.
- [ ] **A home recording's start.** Import A Christmas Carol (5 MP3s) and play Stave Three from its start. **Pass:** after
  LibriVox's spoken notice, the highlight arrives on "Awaking in the middle of…" as the narrator says it (not seconds
  early inside the notice); logcat shows the narrator's habits learned ("sentence pause ~550 ms, comma ~220 ms").

## Step 41g: a 61-file book (Pride and Prejudice)
- [ ] **Preparing a long many-file book.** Import Pride and Prejudice (61 MP3s), Automatic, book open, screen on.
  **Pass:** logcat `ChapterSyncer` shows every chapter "Synced", none "Couldn't sync"; each ≥ 12× on the Redmi (the
  emulator, starved by the Mac's memory, gave 4–53×). Note any "Couldn't sync" with its time and the exception.
- [ ] **A chapter that failed.** If one fails: what does the reader see in the Chapters panel and the pill, and does it
  get prepared later without restarting the app? (Today: not retried until a restart; told only when playing it.)

## Step 41h: retries, chapter names, decorated first letters
- [ ] **Retry.** If a chapter ever fails to prepare on the phone, logcat `SyncQueue` should show "trying again in 30 s",
  then 120 s, then 600 s. **Pass:** it either syncs on a later try, or the Chapters panel shows "COULDN'T PREPARE" with
  Retry, and Retry prepares it.
- [ ] **Names.** Import Pride and Prejudice. **Pass:** the Chapters panel and top bar say "Chapter II", not "I hope
  Mr. Bingley will like it. CHAPTER II."; A Christmas Carol says "Stave One: Marley’s Ghost".
- [ ] **Decorated letters and saved places.** On the phone that had books before this version: logcat `WordIndex`
  "decorated first letters put back" only for books that have them; Dawnshard's highlights, notes and bookmarks are on
  the same words as before. In Pride and Prejudice, Chapter 34 starts "WHEN they were gone".

## Step 41i: one audio file whose narrator skips the preface
- [ ] **Pride and Prejudice as one MP3.** Import the joined `pp-one-test.mp3` with a test copy of the EPUB. **Pass:**
  logcat `ChapterLoader` "chapter pattern fitted in X ms … not read: PRIDE. and PREJUDICE" (X well under 1 s on the
  Redmi); the Chapters panel shows no preface; open Chapter XXX and play: the highlight starts on "SIR WILLIAM stayed
  only a week at Hunsford" as the narrator says it. Note the "Audio chapter N ready to sync in X ms" times: the first
  chapter opened (emulator 1.9 s) and the next one (emulator 0.2 s).
- [ ] **Dawnshard as one MP3.** Same with `dawnshard-mp3-test`: logcat "front/back matter Dedication, Acknowledgments,
  About the Author; not read: " (nothing skipped), and chapters start where they did before.

## Step 42: "Add a book", book kinds, badges and the Shelf filter, ebook-only books (both phones)
- [ ] **File pickers.** On the Redmi (MIUI's Files app) and the Fold8 (Samsung's My Files): "+ Import" → Ebook → Choose:
  pick an EPUB from Downloads. Audiobook → Choose: pick several audio files at once (long-press one, then tap the others),
  and once from an SD card if the phone has one. **Pass:** the rows show the file name / "N files · H h M m"; nothing
  else opens; Back from a picker returns to the panel with what was already picked.
- [ ] **Badge legibility.** The kind badges on light covers (a cream or white cover) and dark ones, in Paper and Night,
  at arm's length. **Pass:** the icons read clearly on both; the badge never hides the title on the cover.
- [ ] **Ebook-only book.** Import an EPUB alone. **Pass:** no player pill while it's open, no media notification, no
  "Preparing" work in logcat (`SyncQueue` / `PrepareSyncWorker`) for it; the pill comes back for the book you last
  listened to in the Library.
- [ ] **Find.** Open Find in a long book and type a word. **Pass:** results appear within about a second on the Redmi
  (the emulator: instantly); the keyboard doesn't cover the results; tapping one opens that page.
- [ ] **Start-up time.** Force-stop Reed and open it. **Pass:** the Library shows within ~2 s on the Redmi. (On the emulator
  in Step 42 Android reported the first frame at +6–9 s while the Mac was deep in swap; the Library's own work, logged as
  `LibraryViewModel: Library described: N books in X ms`, took 0.6 s. Note both numbers.)

## Step 42b: audiobook-only books (both phones)
- [ ] **Many MP3 files at once.** On the Redmi (MIUI's Files) and the Fold8 (Samsung's My Files): "+ Import" → Audiobook →
  Choose, open a folder of an audiobook's MP3s (e.g. a test copy of The Call of the Wild's 7 files), select them all
  (long-press one, then "Select all" or tap the rest). **Pass:** the row says "7 files · 3 h 34 m"; Add to Library gives
  the book its tags' title and author, its chapters in track order with tidy names. Logcat `BookImporter` "Read tags of
  7 files in X ms" (emulator: 184 ms; note the phone's).
- [ ] **Lock screen.** Play an audiobook-only book with an embedded cover (a test M4B), lock the phone, wake it. **Pass:**
  the lock-screen player shows the cover, title and author, and its Bookmark button works without unlocking (Chapters →
  Bookmarks shows "CH 01 · 41:26"-style rows; logcat `PlaybackService` "Bookmarked … (audio time)"). Note if MIUI or One
  UI hides the custom button there.
- [ ] **10 minutes in the background.** Play an audiobook-only book, turn the screen off for 10 minutes (Redmi with MIUI's
  battery saver on; Fold8 with Reed not in Samsung's "sleeping apps"). **Pass:** it plays the whole time without a gap,
  and the place in Reed afterwards is where the audio got to. Then once more with Reed put in "sleeping apps" on the
  Fold8 and note what happens.
- [ ] **Opening speed.** Open an audiobook-only book from the shelf. **Pass:** the cover flies into the big listening cover
  as the sheet springs open, smoothly; no long pause first (nothing is decoded). On the Fold8's inside screen the cover
  sits centred above the sheet.


## Step 43: adding the missing half (both phones)
- [ ] **Picking the audiobook for an ebook.** Open an ebook-only test book → Chapters → "Add audiobook…". In MIUI's Files
  (Redmi) and Samsung's My Files (Fold8), open the folder of its MP3s and select them all. **Pass:** the dark "Add the
  audiobook" panel shows "10 files · 2 h 50 m" with a cream check; tapping the row opens the picker again; Join copies
  them (the button counts up) and the book becomes "Ebook + audiobook" without leaving the page. Logcat `BookImporter`
  "Joined 10 audio files to … in X ms" (emulator: see the Step 43 report; note the phone's).
- [ ] **Picking the ebook for an audiobook.** Open an audiobook-only test book → "+ Add the ebook to read along" (and once
  via Chapters → "Add ebook…"), pick its EPUB in Files / My Files. **Pass:** the "Add the ebook" panel shows the file
  name; Join turns the listening view into the page at the listening place.
- [ ] **The pill rises.** Join audio to an ebook-only book. **Pass:** the player pill rises from below the screen into
  place with a soft spring, smoothly (no jump, no flicker) on both phones; its line says "Ch N · SYNCING…" until the toast
  "Synced · chapter N ready". Logcat `BookViewModel` "Joined: audio chapter N ready X ms after the join" (note it; the
  Redmi should be within ~4× the emulator).
- [ ] **The cover shrinks into the pill.** Join an ebook to an audiobook-only book with the sheet open. **Pass:** the
  sheet settles to the mini pill, then the big cover shrinks into the pill's cover while the listening view fades out
  (~0.4 s), smoothly, with no second cover flashing; the page shows the narrator's chapter, then glides to the sentence
  once "Synced" shows. On the Fold8's inside screen too.

## Step 44: Experiment 2, the speech model (both phones; nothing is in Reed yet)
This step only measured (docs/experiment-2-speech.md). Reed doesn't have a speech model yet, so these checks use the
bench app from `tools/experiment-2/speechbench/` (package `com.trnzdeus.reed.speechbench`, its own data). Install it with
`adb -s <serial> install`. It is a different package, so it never replaces Reed. Push the clips and models as the results
doc says, and uninstall only that package afterwards.
- [ ] **Speed on the Redmi's chip** (the 4× baseline). Run `-e engine ctc` and `-e engine vosk`.
  - **Pass:** word alignment (`pass30_ms` + `viterbi_ms` for 30 s of audio) ≥ 3× real time, i.e. under 10 s for 30 s of
    audio, so it keeps ahead of playback at 3×.
  - **Pass:** landmarks (`recognise_ms` for a 15 s clip) ≥ 1× real time, i.e. under 15 s.
  - Note the medians next to the emulator's in the results doc. The emulator's numbers ÷ 4 is the expectation.
- [ ] **Same on the Fold8.** Note how much faster it is than the Redmi.
- [ ] **Memory under MIUI and One UI.** In `results-<engine>.json`, `VmHWM` (peak memory). **Pass:** ≤ 300 MB, and the bench
  isn't killed while running. Run it once with Reed playing a book in the background: neither is killed, and the audio
  doesn't stutter.
- [ ] **Model load.** `load_ms`. **Pass:** ≤ 2 s on the Redmi (first run after a reboot, and a second run).
- [ ] **16 KB pages on the Fold8** (Android 17). **Pass:** the bench starts and `page_size` is written (the Fold8 may use 4 KB
  or 16 KB pages; the libraries are 16 KB-aligned, so either works).
- [ ] **Heat and battery during a long listen** (once landmarks are in Reed, Step 45): listen for 1 hour with landmarks
  running (one 15 s clip every few minutes) and the next 30 s aligned ahead.
  - **Pass:** the phone gets no warmer than when playing without them;
  - **Pass:** battery use within ~5% of a plain hour of playback (note both numbers);
  - **Pass:** no "app using battery" warning from MIUI or One UI.

## Step 45: landmarks (the speech model), both phones
Reed now listens to short pieces of each synced chapter with the speech model (docs/results-landmarks.md). It works in
the background after a chapter's normal sync, and the battery switches apply.
- [ ] **Landmark speed.** Play a chapter of a book that has both halves, and watch logcat `ChapterSyncer` "Landmarks for
  audio chapter N: … | total … ms | ×real time | peak memory … MB".
  - **Pass:** the chapter playing and the next one get their landmark pass within a few minutes of starting, and the
    ×real time is ≥ 3× on the Redmi (the emulator's number ÷ 4 is the expectation; note both).
  - Model load (`Speech model loaded in … ms`) ≤ 2 s.
- [ ] **A stuck decoder doesn't hang.** Not something to cause on purpose: if logcat ever shows "The audio decoder gave
  nothing back for … s", check that the chapter was tried again (or kept its timings) and Reed carried on.
- [ ] **Memory under MIUI and One UI.** During a landmark pass, Settings → Developer options → Memory (or `adb shell dumpsys
  meminfo com.trnzdeus.reed`). Note the peak.
  - **Pass:** Reed isn't killed, the audio keeps playing without a stutter, and the page keeps scrolling smoothly.
  - Terry's two numbers (18 Nov): **just playing ≤ 250 MB** (TOTAL PSS while a chapter plays and no landmark work runs),
    and **landmark peaks ≤ 400 MB, a few seconds at a time**. Note the peak and how long it stays above 300 MB (the
    emulator: 319 MB, at most 12 s; on a phone up to ~4× longer is expected for a long chapter).
  - If a peak lasts much longer than a few seconds: try listening in batches (load the model, hear a few pieces, close).
- [ ] **No jump when timings improve.** Listen through a chapter while its landmark pass finishes (the log line appears).
  **Pass:** the highlight and the page glide to the improved place; nothing jumps.
- [ ] **A whole book prepared on the charger.** Import a book with both halves in Automatic mode, plug in, screen off, and
  leave it until every chapter has had its landmark pass (developer screen → Landmarks: version 1 for each).
  - **Pass:** the phone is no warmer than when charging normally (note it), and the battery still reaches full.
  - Note how long the whole book took.
  - With "Only while charging" on, nothing runs while unplugged.
- [ ] **Settings → About the dictionary.** **Pass:** the speech model credit reads "SPEECH MODEL: NVIDIA CONFORMER-CTC
  SMALL (CC BY 4.0), QUANTISED".
- [ ] **App size.** In Android's app info, Reed's size after installing over the old version. Note it (about +44 MB is
  expected: the release-like build went from 10.3 to 54.1 MB).

## Step 46: word timings (the sweep follows real words), both phones
The speech model times every word of a chapter after its landmark pass (docs/results-words.md). A catch-up burst times
the next 3 minutes ahead of the playhead when that stretch isn't done yet.
- [ ] **Burst speed at 3×.** Play an untimed chapter (Chapters panel → long-press → Re-sync this chapter, then play it),
  set 3×, seek ahead. logcat `ChapterSyncer` "Words for audio chapter N (catch-up …): … | ×real time".
  - **Pass:** ≥ 4× on the Redmi (the minimum: it keeps up at 1×); note it (the target is 12×, which keeps up at 3×).
  - Until a stretch is timed, the sweep uses the estimate; it must never stop or stutter while a burst runs.
- [ ] **Background word pass speed with the screen OFF.** Plug in, Automatic mode, screen off, ~10 minutes. logcat
  "Words for audio chapter N: … ×real time".
  - **Pass:** ≥ 4× (on the emulator: 17–33× with Reed on screen, but only 3.3–4.5× when Reed wasn't on screen; note both
    phones).
- [ ] **Battery and heat during the background word pass** (charging, screen off, a whole book). **Pass:** no warmer
  than normal charging; the battery still reaches full. Note how long the book took.
- [ ] **The sweep's smoothness with word times.** Listen at 1×, 2× and 3×. **Pass:** the ink sweep moves smoothly
  across each word, waits at the end of a word during a pause instead of creeping through it, and never jumps
  (including when a chapter's word times arrive while it plays).
- [ ] **"Hear the narrator say it"** (word card, Narrator chip) in a timed chapter. **Pass:** the clip is the word
  itself, with a quarter second each side.
- [ ] **Memory.** TOTAL PSS while just playing (no preparing) ≤ 250 MB (emulator, debug build: 217 MB); during a word
  pass while playing, peaks ≤ 400 MB lasting a few seconds (emulator: at most 360 MB, ≤ 4 s).


## Step 47: sentence starts from word timings, both phones
After a chapter's word pass, sentence starts move to their first word's voice onset (docs/results-starts.md).
- [ ] **The highlight changes sentence on time.** Play a word-timed chapter at 1× and 3×; watch the start of 10 sentences
  each. **Pass:** the tint moves to the next sentence as the narrator starts it (not before, not noticeably after), and
  never goes back to the previous sentence when the chapter's corrected starts arrive while it plays.
- [ ] **Older chapters are corrected in the background.** After installing over the old version, leave the phone on the
  charger with the screen off ~30 min. logcat `ChapterSyncer` "Starts for audio chapter N: … moved". **Pass:** lines
  appear for the book's chapters; the place, bookmarks, highlights and notes are unchanged.
- [ ] **Off-screen speed, the phones' own limits.** `adb shell cat /dev/cpuset/background/cpus` and
  `/dev/cpuset/top-app/cpus` (note both phones), then the word pass with Reed in the background (Home) and with the
  screen off, on the charger and on battery. logcat "Words for audio chapter N: … ×real time". **Pass:** ≥ 4× on the
  charger. On the emulator: 24× on screen, 24× in the background, 16–24× screen off (every group may use every core
  there). If the phones fall below 4× in the background, try normal thread priority while charging (Step 47 report).
- [ ] **Memory.** TOTAL PSS just playing ≤ 250 MB (emulator: 224 MB); word-pass peaks ≤ 400 MB lasting a few seconds
  (emulator: at most 317 MB, ≤ 8 s).

## Step 48: chapter numbers count only real chapters (either phone)
- [ ] **Dawnshard. Do:** open the Chapters panel. **Pass:** Opening Credits, Dedication, Acknowledgments and Prologue have
  no number; "Chapter 1" is 01 … "Chapter 19" is 19; Epilogue, About the Author and End Credits have no number. The pill
  and the Library card say "Ch 3" / "CH 03" in chapter 3; in the Prologue they say "Prologue".
- [ ] **Jekyll (if imported for another check). Pass:** "Story of the Door" is 01 and CH 01 everywhere (pill, Library
  card, bookmarks); the Gutenberg title page, contents and licence show their names.
- [ ] **Step 48 memory (debug build).** `adb -s <serial> shell am broadcast -n com.trnzdeus.reed/.dev.SpeechMemoryReceiver`
  while a chapter plays; `adb -s <serial> logcat -s SpeechMemory`. **Note:** PSS before / open / closed, and TOTAL PSS
  just playing a minute later (emulator: 160 MB before the model was ever loaded, ~192 MB after). **Pass:** ≤ 250 MB.

## Step 48: comics, part 1 (both phones: the Redmi and the Fold8's cover screen)
Import "Reed Test Comic.cbz" (made by `python3 tools/make-test-comic.py`, see docs/test-material.md) and, if there's room,
the real public-domain comic (Bride's Diary #7, 300 DPI scans).
- [ ] **Import.** "+ Import" → Comic → Choose → "Files…" → the CBZ. **Pass:** the row says "Reed Test Comic.cbz · 24
  pages", the Ebook and Audiobook rows are dimmed, the note says a comic is added on its own; "Add to Library" adds it with
  the comic badge. Choose → "A folder…" works with each phone's own file manager (MIUI's and Samsung's My Files).
- [ ] **Swipe feel. Do:** swipe slowly and quickly through 10 pages, both ways; tug past page 1 and the last page; flick
  forwards then back before letting go. **Pass:** the page follows the finger without lag; a quick flick turns, a slow
  drag turns past about a sixth of the width, a flick back cancels; past the ends the page gives a little and springs
  back; at the last page "The end of Reed Test Comic". Tapping the outer edges turns; the middle shows/hides the controls.
- [ ] **Big scans on the Redmi. Do:** open the real comic, turn 10 pages at a normal pace; then page 7 of the test comic
  (4000 × 6000). logcat `ComicPages` "Decoded … in N ms". **Note:** the decode times. **Pass:** the next page is always
  already there when you turn (never a blank page flash at a normal pace); first appearance of a page you jumped to with
  the scrubber under ~1 s.
- [ ] **Memory while reading a comic, MIUI and One UI.** Flip 20 pages quickly, then `adb shell dumpsys meminfo
  com.trnzdeus.reed | grep -E "TOTAL PSS|Native Heap|Graphics"`. **Pass:** TOTAL PSS ≤ 250 MB (emulator: see the Step 48
  report). Also check the app isn't killed when you switch away and back (the page you were on comes back).
- [ ] **The place.** Leave the comic on page 9, close Reed from Recents, open it again. **Pass:** the Continue card says
  "PAGE 9 OF 24" and "15 PAGES LEFT"; the comic reopens at page 9 (fading in); a comic at page 1 opens with its cover
  flying into the page.

## Step 48b: comics, part 2 (both phones: the Redmi and the Fold8's cover screen)
Use "Reed Test Comic" (in the Library) and "Reed Test Manga.cbz" (`python3 tools/make-test-comic.py`).
- [ ] **Pinch feel. Do:** pinch in and out on a page, slowly and fast; double-tap a speech balloon, drag around, double-tap
  again. **Pass:** the point between your fingers (or under the double-tap) stays under them; zoom stops at 1× and 4×;
  the "2.2× · DOUBLE-TAP TO RESET" pill shows while zoomed; dragging a zoomed page sideways turns only once its edge is
  reached; a pinch never turns the page.
- [ ] **How fast zoom turns sharp on the Redmi. Do:** page 7 of Reed Test Comic (the 4000 × 6000 PNG), double-tap, then
  pinch to 4×; also a page of a real JPEG scan. logcat `ComicPages` "Sharp piece of … in N ms". **Note:** the times.
  **Pass:** the soft zoomed page turns sharp within about half a second after you stop (the emulator: see the Step 48b
  report); memory (`dumpsys meminfo com.trnzdeus.reed`, TOTAL PSS) ≤ 250 MB at 4×.
- [ ] **Thumbnails. Do:** open the grid (top right), scroll the 24 pages up and down fast. **Pass:** thumbnails appear
  within about a second, the current page is outlined and in view, bookmarked pages carry a ribbon; tapping one opens it.
- [ ] **Right to left feel. Do:** open Reed Test Manga. **Pass:** it opens right to left by itself (the arrows on the
  pages point the way you swipe: swipe right for the next page; the left edge's tap goes forward); the scrubber and the
  progress line run from the right; the grid starts at the right; pages 5 and 11 are already bookmarked ("CHAPTER 2",
  "THE DUEL"); its cover is page 3 (the oxblood frame); the Library shows "R. Tester".
- [ ] **Fit. Do:** Aa → Fit Width on the spread (page 12), then Height. **Pass:** Width starts at the top and pans up and
  down; Height starts at the left (right for the manga) and pans sideways; the choice is remembered after reopening.

## Step 49: CBR, CB7 and CBT comics (both phones: the Redmi and the Fold8)
Test files: `python3 tools/make-test-archives.py comics --rar <rar>` (testdata/comics/: Reed Test Comic as CB7, CBT and
CBR, plus `bad/`), and the real `testdata/comics/real/Atomic War 003 (Ace 1953).cbr` (RAR4). Copy them to Download.
- [ ] **The files show up and can be picked. Do:** + Import → Comic → Files…, then the phone's own file app: MIUI's Files
  on the Redmi, Samsung's My Files on the Fold8 (from the picker's ☰ menu or by sharing a file to Reed if it offers that).
  **Pass:** .cbr, .cb7 and .cbt files are not greyed out and can be picked; each imports with its pages in order and the
  title from its ComicInfo.xml ("Reed Test Comic" copies) or file name (Atomic War). Also put one in a subfolder of
  Download: it must show there too (on the emulator, the system picker's "Downloads" listed a subfolder pushed by adb as
  empty; files directly in Download were fine).
- [ ] **A big CBR (300 MB or more). Do:** import one (e.g. a public-domain omnibus from the Internet Archive). Time it from
  "Add to Library" to the toast; meanwhile keep using the Library. **Note:** the time, and logcat `ComicImporter` /
  `ComicArchive` ("listed in N ms", "Unpacked N pages in N ms"). **Pass:** no "Reed isn't responding"; the progress
  ("Adding… 12 of 300 pages") moves; afterwards Settings → Apps → Reed → Storage grew by about the comic's size (not
  twice: the temporary copy is gone).
- [ ] **The helper on the phone. Do:** during that import, `adb shell ps -A | grep reed`. **Note:** the memory of
  `com.trnzdeus.reed:archive` (`dumpsys meminfo com.trnzdeus.reed:archive`, TOTAL PSS) and of Reed. **Pass:** the helper
  is gone a few seconds after the import ends; Reed + helper ≤ 400 MB.
- [ ] **A bad file. Do:** import `bad/Reed Test Comic (locked).cbr`. **Pass:** "This comic is password-protected. Reed
  can't open protected files." and nothing is added.
- [ ] **Listening while a comic imports. Do:** play an audiobook, then import the big CBR. **Pass:** playback never
  stutters or stops.

## Step 50: PDF comics (both phones: the Redmi and the Fold8)
Test files: `<python with Pillow> tools/make-test-pdfs.py` → testdata/comics/pdf/ (every name and title says TEST 50), and
the real `testdata/comics/real/Hand of Fate 010 (Ace 1952).pdf` (copy it as "… TEST 50.pdf"). Copy them to Download.
- [ ] **Pages look right (the Redmi's Android 12 has an older PDF engine). Do:** import Reed Test Comic TEST 50.pdf,
  Reed Test Vector TEST 50.pdf and Reed Test Mixed Sizes TEST 50.pdf; page through each. **Pass:** every page looks like
  the same page on the Mac (Preview), on white (never a black or see-through page); the spread (page 12 of the comic,
  page 2 of Mixed Sizes) is shown whole like a wide picture; on the vector pages the 2 pt line of text is readable when
  zoomed to 4× and the hairlines stay thin and sharp.
- [ ] **Render speed while turning fast. Do:** flick quickly through Reed Test Comic TEST 50.pdf and the Hand of Fate copy;
  logcat `ComicPages` "Drew PDF page N at W×H in N ms" and "Drew PDF sharp piece". **Note:** typical times. **Pass:** a
  page is never blank (the previous drawing or the paper colour shows until it's drawn), pages you rest on are sharp
  within about half a second, the zoomed sharp swap within about half a second; no stutter while flicking.
- [ ] **A big PDF (200+ pages). Do:** import one (e.g. a public-domain omnibus). Time it from "Add to Library" to the toast;
  logcat `ComicArchive` "Drew N PDF pages at thumbnail size in N ms". **Pass:** "Adding… 12 of 240 pages" moves steadily,
  no "Reed isn't responding"; afterwards Settings → Apps → Reed → Storage grew by about the PDF's size (plus about 20 KB a
  page of thumbnails), not twice.
- [ ] **Picking PDFs. Do:** + Import → Comic → Files…, from MIUI's Files (Redmi) and Samsung's My Files (Fold8), also from
  a subfolder of Download. **Pass:** PDFs can be picked and import; a password-protected one says "This comic is
  password-protected. Reed can't open protected files."

## Fix step after the comics timing session (both phones)
- [ ] **A CBT made with `tar -cf x.cbt .`. Do:** import `testdata/comics/fix/Reed Test Comic TEST FIX (dot-slash).cbt`
  (copy to Download). **Pass:** 24 pages in order, the cover is page 1.
- [ ] **Thumbnails at import. Do:** import the big CBR (300 MB+) from Step 49; logcat `ComicThumbs` "Made N of N
  thumbnails in N ms". **Note:** the time and how it compares with the whole import. **Pass:** under about a quarter of the
  import; the Pages grid then shows the visible cells at once (no page-by-page filling in).
- [ ] **Comics added before this step. Do:** open one that was added before (no `thumbs/` folder), read for 2 s.
  **Pass:** logcat "Made N of N thumbnails"; turning pages meanwhile never stutters; the grid is then instant.
- [ ] **The helper's first start right after installing. Do:** right after `adb install -r`, `adb shell dumpsys package
  dexopt | grep -A3 "\[com.trnzdeus.reed\]"` (note the status), then import a CB7 and note "Start proc …:archive" to
  "Listed N pictures" in logcat. Repeat the next day after a night on the charger. **Pass:** the second is faster (Android
  compiled Reed overnight); the first is under about 1.5 s on the Redmi (emulator 0.32 s fresh, 0.06 s compiled).

## Comics timing session (26 Nov; both phones). Emulator numbers: docs/timing-comics.md
- [ ] **Fast flips. Do:** in a picture comic and a PDF comic, flick through 20 pages as fast as you can; logcat
  `ComicPages` "Decoded …" / "Drew PDF page …". **Pass:** no blank page shows during the slide; no stutter. (Emulator:
  each page ready 40–71 ms after the tap, flagged as slower than before.)
- [ ] **Scanned PDF pages (Hand of Fate TEST copy). Do:** turn pages, double-tap to zoom. **Note:** "Drew PDF page N … in
  N ms" and the sharp piece. **Pass:** pages sharp within about half a second, zoom within about half a second
  (emulator 78–84 ms / 84–100 ms; the 4× rule says ~330 / ~380 ms on the Redmi).
- [ ] **A big comic's Add with thumbnails. Do:** import Bride's Diary TEST (201 MB RAR5) while an audiobook plays.
  **Note:** the time from Add to the toast and "Made 36 of 36 thumbnails in N ms". **Pass:** playback never stutters; the
  thumbnails take less than half the Add (emulator 3.6 s, thumbnails 1.4–1.6 s; Reed + helper peak 303 MB, bar 400).

## Experiment 3: OCR (26 Nov 2026; only once OCR is built into Reed)
- [ ] Both phones: a book with text in pictures (TEST 51): OCR of all pictures finishes in the background without
  slowing syncing or playback; the clipping picture (0.63 s on the emulator) takes ≤ ~3 s on the Redmi.
- [ ] Both phones: memory of the process running OCR (bench 235 MB on the emulator) stays within the bars with playback on.

## Step 52: words in pictures built into Reed (27 Nov 2026; both phones: the Redmi and the Fold8)
Use a public-domain TEST copy with pictures the narrator reads: `Reed Test Pictures files TEST 51` (one MP3 per chapter;
made as in docs/results-step-52.md), imported with "TEST 51" in its file names and title; remove it afterwards through
Remove, checking the name. Never Dawnshard for playback checks beyond a few seconds.
- [ ] **How long a picture takes. Do:** import the TEST copy, let it prepare; logcat `PicturePass` "OcrTimings picture …"
  and "Pictures for audio chapter …". **Note:** each picture's ms, the slowest, and the model loads. **Pass:** the
  clipping (p03, 32 lines: 1.02–1.08 s on the emulator, so ~4 s on the Redmi by the 4× rule) and every other picture
  finish; nothing is retried or fails.
- [ ] **It never delays playback. Do:** play Chapter One while Chapters 2–3 prepare (their picture passes run in the
  background). **Pass:** no stutter, no gap, the highlight keeps following; "Pictures for audio chapter …" lines appear
  only after that chapter's "Words for audio chapter …".
- [ ] **It never delays the next chapter's sync. Do:** play near the end of Chapter 2 so Chapter 3 is wanted next.
  **Note:** the SyncQueue log order. **Pass:** Chapter 3's sync starts before any waiting picture pass (a picture pass is
  quiet background work; the next chapter's sync always comes first) and is ready before playback reaches it.
- [ ] **Memory. Do:** during a picture pass with playback on, `adb shell dumpsys meminfo com.trnzdeus.reed` a few times.
  **Pass:** ≤ 250 MB while playing, ≤ 400 MB peaks (emulator: 187–192 MB playing, 362 MB peak).
- [ ] **Books already in the Library. Do:** leave the phone charging with Reed in the background for a while (Automatic
  mode). **Pass:** older books' pictures get read last (logcat "Pictures for audio chapter …" for them only after every
  sync, landmark and word pass), and the battery switches ("Only while charging", "Pause below 20%") hold them back.

### R3: the chapter-opening listening check (5 Dec 2026)
- [ ] **Razorblade Tears is paired right. Do:** after installing, open Razorblade Tears and leave it a few minutes (the
  check runs in the background, once). logcat `OpeningPass` "Listening check of …". **Pass:** "paired again", verdicts
  about 45 CLEAR + 2 NO_TEXT; then tap chapters 3, 17 and 40 in the Chapters panel and listen: the narrator reads the
  chapter on screen (the bare number, then its first words). Track 1 and the last track show as audio only.
- [ ] **How long it takes. Do:** note the "in … ms" of that log line. **Pass:** about 47 openings in a few minutes at
  most (emulator: 11 openings in 33 s, so ~2.5 min for 47 on the Redmi by the 4× rule); playback never stutters.
- [ ] **Memory. Do:** `adb shell dumpsys meminfo com.trnzdeus.reed` a few times while it runs. **Pass:** peaks ≤ 400 MB,
  each only a few seconds (emulator: most 374 MB PSS, above 300 MB ≤ 1.5 s at a time).
- [ ] **Done once. Do:** close and reopen Reed. **Pass:** no second "Listening check of <Razorblade>" with openings heard
  (the verdicts are kept in the book's folder); a doubted chapter still shows SYNC UNSURE after the restart.

## W7 (Step 52d): nested contents and heard chapter titles (5 Dec 2026, docs/results-step-52d.md)
- [ ] **Opening a chapter of a one-file book. Do:** import a public-domain TEST copy with one MP3 and no markers (e.g.
  `tools/make-test-w7-onefile.py`, title "Reed Test Pictures TEST W7 one file"); open Chapter 6 first, then 10. **Pass:**
  each is ready within ~15 s on the Redmi (emulator: ~9 s per chapter, ~2.8 s of it the title check; logcat "Title check
  of 1 breaks took … ms"); playback never stutters; each chapter's text starts at its "Chapter …" line.
- [ ] **Memory. Do:** `adb shell dumpsys meminfo com.trnzdeus.reed` while a chapter's break is found. **Pass:** ≤ 400 MB,
  only for a few seconds (the speech model is loaded for the title check only).
- [ ] **Dawnshard unchanged. Do:** open Dawnshard after the update. **Pass:** same chapters and highlight timing; logcat
  "Finder 8: sections unchanged, the … saved chapters are kept" once.

## W9a: polish round (5 Dec 2026)
- [ ] **Find while typing. Do:** open Find in Pride and Prejudice (or another long book) and type "elizabeth" quickly,
  then change it to "pemberley". **Pass:** the count and results follow the last word typed within about a second on the
  Redmi (Mac: 25 ms to prepare the book once, then < 1 ms per search); no stutter while typing.
- [ ] **Tidy chapter names. Do:** open The Call of the Wild (or a test copy) and the Chapters panel and top bar.
  **Pass:** "Chapter I: Into the Primitive" (a colon, as Stave One: Marley’s Ghost), no name in capitals, no name cut
  mid-word without "…".

## W9c: older Android (5 Dec 2026, docs/results-w9c.md)
- [ ] **Comics one after another (both phones). Do:** import three CBR/CB7/CBT comics in a row (e.g. the TEST 49
  archives, `tools/make-test-archives.py`), then a PDF comic. **Pass:** each is added within a few seconds; none says
  "looks damaged"; `adb logcat | grep "Scheduling restart of crashed service"` shows nothing for Reed's ":archive" helper
  (on the Android 8.0 emulator before W9c each one waited 1–4 s more, and a longer run could reach "looks damaged").

## W9d: Baseline Profile and R8 in the release (5 Dec 2026, docs/results-w9d.md)
- [ ] **The R8 release works everywhere (both phones, the first release after W9d). Do:** install it over the old one
  (keeps the library), then open a book, play it a minute, open every panel (Aa, Chapters, word card, Note, Find), import
  an EPUB and a CBR comic, let a chapter prepare. **Pass:** no crash anywhere; if one happens, keep the crash text and read
  it with that release's `Reed-X.Y.Z-mapping.txt.gz` (Android Studio: Analyze Stack Trace).
- [ ] **First opening after install is quick (the Redmi). Do:** right after installing, wait ~1 min, then open Reed, a
  book and the word card; `adb shell dumpsys package dexopt | grep -A3 com.trnzdeus.reed` once Reed has run. **Pass:** the
  status says `speed-profile` (Android used the profile); opening a panel feels instant (Step 34c measured ~110–340 ms
  before; logcat tag PanelTiming); a CBR comic's helper starts in well under 0.3 s.

## W8: the picture moment, "Hear the picture" (6 Dec 2026, docs/results-w8.md)
- [ ] **The moment, the sweep and the zoom (both phones). Do:** on TEST 51 ("Reed Test Pictures TEST 51"), let chapters
  4 and 5 prepare, then long-press the poster (chapter 4) → Play from here, and the poem (chapter 5) → Play from here.
  **Pass:** the picture moves to the middle above the player and stays still; a soft band sits behind the lines being
  read and the sweep follows the narrator's voice word by word, smoothly at 1× and 3×; on the poem (small words) the
  picture zooms in gently, travels along each line and eases back out at the end; nothing jumps.
- [ ] **Taps (both phones). Do:** during a moment tap the picture, then tap again; after it, tap a picture; press Back.
  **Pass:** whole picture, then the zoom again; then full screen with pinch zoom; Back closes it (not the book).
- [ ] **Fold8 inside screen. Do:** the poem's moment on the open Fold8. **Pass:** the zoom stays inside the picture's
  frame and the band lines up with the words.
- [ ] **W8b: the caption stays untinted (both phones). Do:** on TEST 51 chapter 4, Play from here on the sentence just
  above the poster, and watch the caption "A poster from the summer fair." while the poster's words are read.
  **Pass:** the caption is never tinted while the band is on the poster; the sentence above the poster keeps its tint,
  fully read; after the poster's words the highlight moves on to the next sentence normally.

## W10: sync problem reports (6 Dec 2026, docs/results-w10.md; the look is a CHOICE)
- [ ] **Report a sync problem (Redmi first). Do:** in an ebook + audiobook book, play a chapter, open Aa → "Sync looks
  wrong?", choose "The highlight is ahead of the voice", type a short note, tap "Try a fix"; close the panel while it
  works. **Pass:** the panel shows "LISTENING TO THE OPENING…" then "RE-SYNCING CHAPTER N…"; playback never stops; after
  it the toast says "Chapter N re-synced · tap where the narrator is?" (or "Nothing to fix automatically · report
  saved"); the listening check takes at most a few minutes on the Redmi (time it).
- [ ] **Tap-to-lock. Do:** tap "Tap" on that toast, then tap the sentence the narrator is reading. **Pass:** the pill
  "Tap the sentence the narrator is reading" shows above the player; the tap gives "Narrator is here · re-aligned N
  sentences" with Undo, and the highlight follows the voice from there.
- [ ] **Chapters long-press. Do:** long-press a chapter (ready and not ready) in the Chapters panel. **Pass:** "Report a
  sync problem" is in the menu (under "Re-sync this chapter" on a ready chapter) and opens the report panel for that
  chapter.
- [ ] **Settings → Sync reports. Do:** open Settings (the Reed circle). **Pass:** each report shows book, "CH 07 · 6 DEC ·
  HIGHLIGHT AHEAD", its status, and "LOGGING ON · UNTIL …"; tap → Open the book there (page and audio together), Mark as
  fixed (logging turns off), Detailed logging On/Off, Delete report (Undo under the list).
- [ ] **Export (both phones; the Redmi is Android 12, so straight to Downloads). Do:** "Export reports", then Files →
  Downloads. **Pass:** "reed-sync-reports-<date>.zip" is there; the reports now say EXPORTED (unless fixed); nothing asks
  for a storage permission. Then on the Mac with the phone plugged in: `tools/fetch-reports.sh` copies it into
  local/reports/ and prints a plain summary.
- [ ] **Logging stays light. Do:** keep a book's detailed logging on for a day of normal reading and listening.
  **Pass:** no slowdown; Settings → Sync reports still opens at once (the log is capped at 20 MB per book).
- [ ] **Library long-press. Do:** long-press an ebook + audiobook book. **Pass:** "Detailed sync logging · On / Off" is in
  the menu above Remove (not on ebook-only, audiobook-only books or comics).

## RW2: "Narrator is here", version 2 (8 Dec 2026; both phones; an ebook + audiobook book, e.g. Rhythm of War)
- [ ] **Shows everywhere. Do:** play a book, long-press a word in a chapter that is still preparing (a dot or a thin line in
  the Chapters panel), in a SYNC UNSURE one, and in another chapter than the one playing. **Pass:** "Narrator is here" is
  in the menu's second row each time (and never in an ebook-only or audiobook-only book, or a comic).
- [ ] **Anchor in a preparing chapter. Do:** while it plays a chapter that isn't ready yet, long-press the sentence you
  hear → Narrator is here. **Pass:** toast "Narrator is here · syncing from here"; time how long until "Synced around
  here" (the emulator's number is in docs/results-rw2.md; the Redmi may take ~4× as long); then the highlight follows the
  voice from that sentence.
- [ ] **Far / other chapter. Do:** long-press a sentence in the NEXT chapter while this one plays → Narrator is here.
  **Pass:** the dark "Move the sync here?" panel with the real chapter numbers; Cancel changes nothing; "Move sync here"
  gives "Sync moved here · syncing from here", and Undo puts the chapters back exactly as they were (Chapters panel).
- [ ] **Near, synced (as before). Do:** in a ready chapter, long-press the sentence being read. **Pass:** "Narrator is here ·
  re-aligned N sentences" with Undo, no panel.

## RW4: interludes as their own chapters (8 Dec 2026; the Redmi; Rhythm of War, docs/results-rw4.md)
- [ ] **Interludes. Do:** after updating, open Rhythm of War and leave it a few minutes (on the charger if you can: its
  chapters are looked at again and every opening is heard once more in the background). Open the Chapters panel.
  **Pass:** each interlude (I-1 … I-12) is its own row; playing I-2 (or I-5, I-8, I-11) highlights that interlude's
  words, not the next Part's title page.
- [ ] **Chapter 15. Do:** play chapter 15. **Pass:** no SYNC UNSURE pill once it's prepared; the highlight follows.
- [ ] **Nothing else moved. Do:** in another book you've read (e.g. Razorblade Tears), open your place. **Pass:** same
  place, its chapters ready as before (no "preparing" dots coming back).
- [ ] **Time it. Do:** note how long the background listening takes for Rhythm of War (roughly: when the Chapters
  panel's thin lines stop; logcat "Listening check of …" gives the exact time). Mac: ~2 min; the Redmi
  maybe ~10 min.

## RW5: long chapters no longer "guess" (8 Dec 2026, docs/results-rw5.md)
- [ ] **A long chapter, new sync. Do:** in a book imported after this update (or a chapter you Re-sync from the
  Chapters panel: long-press → "Re-sync this chapter"), play a long chapter (40+ min; in Rhythm of War e.g. chapter 3,
  audio track 5). **Pass:** once it's prepared the highlight follows the voice at once, no SYNC UNSURE pill while
  the background listening is still going.
- [ ] **Time it. Do:** logcat (tag ChapterSyncer) "Synced audio chapter N …" for that chapter: its align time; and no
  "no placement fitted, sentences spread evenly (a guess)" line for it. **Pass:** aligning takes under ~10 s on the
  Redmi (Mac: 2 s for 44 min of audio).

## F1: comic reader on black (8 Dec 2026; both phones; any comic)
- [ ] **Black in every theme. Do:** open a comic; in Aa switch Paper, Sepia, Night. **Pass:** around the page is plain
  black each time (like the screen is off), the page itself looks as before; the top bar's back arrow, caption, Aa and
  grid icon are cream and easy to read; the clock and battery icons at the top are light when they show (since F2 they show only for a moment after a tap).
- [ ] **Opening and closing. Do:** open a comic from the Library and go back. **Pass:** the area around the flying page
  is black, never a beige or dark-red flash.
- [ ] **Progress line. Do:** turn a few pages. **Pass:** the thin line along the very bottom is cream and grows; its
  track is a faint cream.
- [ ] **Pictures in books unchanged. Do:** in an ebook, tap a picture → full screen. **Pass:** its surround is the
  theme's colour as before (not black).

## F2: the phone's bars hidden while reading (8 Dec 2026; both phones; any book and any comic)
- [ ] **Opening hides them. Do:** open an ebook, an audiobook-only book and a comic. **Pass:** the clock / battery row at
  the top and the navigation bar (or gesture line) at the bottom are gone, though Reed's own top bar shows. The first
  time, Android itself may show "Viewing full screen · Got it" once: tap Got it.
- [ ] **A tap brings them back for a moment. Do:** tap the text to hide Reed's top bar, then tap again. **Pass:** the
  phone's bars come back with the top bar, and go away again by themselves after about 4 s even though the top bar stays
  (audio paused). A tap that hides the top bar hides them at once.
- [ ] **Nothing jumps. Do:** watch the first line of text and the player pill while the bars come and go. **Pass:** the
  text and the pill never move; no text sits under the camera hole.
- [ ] **Swipe from the edge. Do:** with the bars hidden, swipe down from the top edge (and up from the bottom). **Pass:**
  the bars show for a moment over the page and slide away again; the notification shade still opens with a second swipe.
- [ ] **Panels. Do:** open Aa, Chapters, a word card, a note. **Pass:** the bars stay hidden; the Note panel's keyboard
  still sits right under the panel (no gap, nothing hidden behind the keyboard).
- [ ] **Leaving and coming back. Do:** go to the Library, Settings and the import panel; then open a book, switch to
  another app and back, and rotate the phone. **Pass:** the Library, Settings and import show the bars; the book comes
  back with them hidden.
- [ ] **Both navigation styles. Do:** in the phone's settings switch between gestures and the three buttons (Redmi:
  Settings → Additional settings → Full screen display; Fold8: Settings → Display → Navigation bar). **Pass:** the
  same in both; with buttons, they appear at the bottom on a tap and the pill doesn't move.
- [ ] **Fold8. Do:** the same on the cover screen and the inside screen, and while folding with a book open. **Pass:** the
  bars stay hidden after folding or unfolding.

## F3: momentum in the comic reader (8 Dec 2026; both phones; any comic)
- [ ] **A flick glides. Do:** double-tap a page to zoom in, then flick it up, down and sideways. **Pass:** the page keeps
  moving after your finger lifts and slows down smoothly, like scrolling a list; it feels as smooth as scrolling the
  Library (no stutter).
- [ ] **Edges. Do:** flick hard towards an edge of the zoomed page. **Pass:** it stops softly exactly at the page's edge
  (no bounce, no empty gap), and the page does NOT turn; a new sideways swipe from there turns it.
- [ ] **A touch stops it. Do:** flick, then touch the page while it's still moving. **Pass:** it stops at once, under your
  finger.
- [ ] **Double-tap glides. Do:** double-tap to zoom in and again to zoom out. **Pass:** both glide (about a quarter of a
  second) around the point you tapped, no jump.
- [ ] **Pinch. Do:** pinch out with two fingers and move both fingers together while pinching; then pinch far past the
  largest zoom and far below the smallest, and let go. **Pass:** the spot between your fingers stays under them; past the
  limits the page gives way a little, then eases back to 4× / the whole page when you let go.
- [ ] **Sharp. Do:** zoom into small lettering on a real scan, flick, and wait for it to stop. **Pass:** the lettering is
  sharp a moment after the glide stops (it may be a bit soft while it moves). Note anything that feels too fast, too
  slow or too slippery (the feel is a choice and easy to change).
