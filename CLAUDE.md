# Reed – read and listen to the same book, in sync

## What this app is
An Android app where the user imports an EPUB and its matching audiobook (MP3 / M4A / M4B).
They can read, listen, or both at once. While listening, the current sentence is highlighted
and the text scrolls along, like song lyrics on Spotify. Switching between reading and listening
always continues from the same spot.

## Who you're working with
The owner (Terry) is a complete beginner at app development and is using this project to learn.
- Explain every change in plain, simple language: what you did, why, and what to test.
- Work in small steps. After each step, build the app and fix errors before moving on.
- Before big or hard-to-undo changes, explain the plan and wait for a yes.
- Define technical words the first time you use them.

## Decided tech choices
- Android only. Language: Kotlin. UI: Jetpack Compose (Material 3). minSdk 26.
- Audio playback: AndroidX Media3 (ExoPlayer + MediaSessionService) for background play,
  lock-screen / notification controls, and speed control.
- Database: Room (library, reading positions, sync maps, settings).
- Background work: WorkManager (syncing chapters while not on screen / while charging).
- EPUB: parse it ourselves (unzip → container.xml → OPF spine → XHTML) using jsoup.
  Render text natively in Compose (not a WebView) so we control sentence highlighting.
  Show images inline with their alt text / captions.
- Everything runs on the phone. No cloud, no server, no companion computer.
- Only DRM-free files (e.g. no Audible .aax or Kindle files).

## Project structure & workflow
- Git from the first commit; private GitHub repo from day one. Commit after every working step with a plain-English message. Test books/audio live in /testdata and are git-ignored (copyrighted).
- Gradle modules: :sync-engine (pure Kotlin, no Android imports), :epub (EPUB parsing + sentence splitting), :data (Room), :app (Compose screens, Media3, Android glue).
- Unit tests for :sync-engine and :epub from the start; Experiment 1 becomes a regression test.
- GitHub Actions CI: build + run tests on every push.
- docs/decisions.md: one short entry per big decision (date, decision, why).

## Core concept: the sync map
- Text is split into sentences, each with a stable ID (chapter index + sentence index).
- The sync map stores, for each sentence, its start time in AUDIO time (position in the file),
  never in real-world time.
- One shared bookmark per book: a sentence ID. It converts to an audio position and back.

## Playback speed
- Users can play at 0.5x–3.0x (pitch preserved, via Media3 setPlaybackSpeed). Speed is remembered per book.
- Because the sync map uses audio time and the player reports audio time, speed changes
  never affect sync. Highlighting just follows the player position.
- At high speeds, keep highlighting smooth: no heavy animation per sentence; scroll with easing.
- "Time left" numbers must be divided by the current speed.

## Sync engine design (on-device, no AI required for the main pass)
One shared engine. Only the first step (finding where chapters are) differs by format.

### Step 1 – Chapter finder (format-specific adapters)
- M4B / M4A with chapter markers: read the embedded chapter list → exact chapter start times.
- Multiple audio files (one per chapter): file order = chapter order.
- Single file with no markers (common for MP3): estimate each chapter's start from its share
  of the book's words, then decode a few minutes around the guess and pick the long pause
  (optionally confirm the spoken "Chapter X" later with landmarks).
All adapters output the same thing: a list of (chapter, audio start, audio end).

### Step 2 – Per-chapter processing, lazily
- Process the chapter the user opens first (target: a few seconds), then the next chapters
  in the background. Whole-book processing can happen while charging.
- Stream the audio: seek to the chapter, decode in small chunks (MediaExtractor + MediaCodec),
  compute loudness per 10 ms frame, discard the audio. Never hold a whole book in memory
  (a 64-hour book would need ~15 GB).

### Step 3 – Pause-rhythm alignment (proven in Experiment 1)
- Detect pauses (quiet runs ≥ 50 ms) from the loudness frames.
- Estimate each sentence's length from syllable count (+ small extra for commas/dashes).
- Dynamic-programming match of pauses ↔ sentence boundaries. Must include:
  - "merge" transition for sentences spoken with no pause between them,
  - stronger pauses expected at paragraph ends,
  - skip ability: audio with no text (narrator intro/credits, music) and text with no audio
    (contents, copyright, footnotes, "Also by"),
  - beam pruning so cost grows linearly with length.
- Experiment 1 result (synthetic narrator, 46 min): ~3 s to align; 84–95% of sentences
  within 1 s, 96–100% within 3 s.

### Step 4 – Landmarks (later phase, optional safety net)
- Small offline speech recognizer listens to ~15 s clips every few minutes; match the words to
  the book text to get exact "you are here" points.
- MUST filter landmarks before use (order check + speaking-speed plausibility check).
  Unfiltered landmarks matched repeated phrases elsewhere and made results worse.

### Step 5 – Precision ("feels perfect" sync)
Target: sentence starts within ~50 ms, word timings within ~50–100 ms. Humans can't perceive
finer than that, and spoken word boundaries are naturally fuzzy by ~20–50 ms.
1. Boundary snapping (Milestone 6): after the pause pass, zoom into ±0.5 s around each
   sentence start at 1 ms resolution and snap to the exact voice onset.
   Tried 2026-11-07, not needed: starts already land within ~11 ms (median) of the onset (see docs/decisions.md).
2. Just-in-time word alignment (Milestone 8): while playing, forced-align the next ~30 s of
   audio against the known upcoming sentences with a small on-device speech model → word timings.
3. Phoneme-based duration estimates (Milestone 8): replace syllable counts with phonemes
   (dictionary-based, e.g. CMUdict) for better first-pass predictions.
4. Narrator learning (Milestone 8): after a chapter is confirmed, learn this narrator's pace
   and pause habits (comma vs full stop vs paragraph) per book and feed them back.

### Playback-side accuracy (these matter as much as the alignment maths)
5. Audio output latency (Milestone 7): Bluetooth headphones add ~150–300 ms. Compensate using
   the device's reported output latency, plus a user "sync offset" slider (ms) in settings.
   Earphone profiles (Milestone 7):
   - Detect the connected audio output (Bluetooth device name via BLUETOOTH_CONNECT /
     "Nearby devices" permission on Android 12+; wired; phone speaker).
   - Save the sync offset per output device and auto-apply it when that device reconnects.
     Wired and speaker profiles default to ~0 ms.
   - Do NOT rely on a brand/model latency list: latency varies by phone, codec (SBC/AAC/aptX/LDAC),
     modes (gaming/ANC) and firmware. Start from Android's reported latency, then measure + remember.
   - Optional 10-second calibration for a new device: play clicks, user taps along, offset =
     average gap between click and tap.
   - Show a small note when it switches: "Using sync profile: <device name>".
6. Seeking in VBR MP3s (Milestone 6): seeking can land seconds off. Analysis and playback must
   share the same time base; enable Media3 index seeking (FLAG_ENABLE_INDEX_SEEKING) for MP3.
   M4B/M4A have exact sample tables and are not affected.
7. Smooth highlight timing (Milestone 6): read player position every frame (~60 fps) and
   interpolate/predict between position updates, accounting for playback speed.
8. User correction (Milestone 7): long-press a sentence → "Narrator is here". Saved as a
   permanent landmark for that book and used to re-align nearby sentences.

### Images with spoken text (later phase)
- Use EPUB alt text and figcaption first. Later: on-device OCR (Google ML Kit) for text inside
  images, matched loosely. When the narrator reads an image's text, show that image in listen view.

## Brand & app icon
- Logo (final, chosen 1 Nov 2026): a row of books seen from their page edges (fore-edge: two
  thin cover strips + cream page block with fine page lines) that gradually turns into rounded
  sound-wave bars. Everything shares ONE centre line. The row runs off both edges of the icon
  ("extended", at ~85% size, not zoomed). Source files live in /design/logo.
- Palette "Oxblood & Cream":
  - background oxblood #5A1E24
  - cream (wave bars, main accent) #E9D8B4
  - paper (page edges) #F6ECD8, page lines #DCCAA8
  - cover accents: tan #C08A5B, red #9C3D3F
- Launcher icon = Android adaptive icon (Milestone 1):
  - background layer: solid #5A1E24
  - foreground layer: reed-icon-foreground-432.png (full 108dp canvas; artwork runs edge to edge,
    the book→wave transition sits in the centre safe zone)
  - monochrome layer (themed icons, Android 13+): reed-icon-monochrome.svg / -432.png (white shapes)
  - The foreground has hundreds of fine page lines: use the PNG for the launcher icon rather than
    converting the SVG to a vector drawable (too many paths).
- App theme: warm and bookish. Dark theme = oxblood/near-black backgrounds with cream text and
  cream highlights; light theme = cream/paper backgrounds with oxblood accents. Use the accent
  sparingly (current-sentence highlight, play button, progress) so reading stays comfortable.

## Screens
1. Library – book covers, progress, import button.
2. Import – pick EPUB + audio file(s) with the Android file picker; copy into app storage;
   show sync status per chapter.
3. Reader – book text, chapters, font size, light/dark theme.
4. Listen view – lyrics-style: current sentence highlighted and centered, auto-scroll,
   tap any sentence to jump the audio there. Chapter icon / image shown when relevant.
5. Player controls – mini player on every screen; full player with play/pause, ±15/30 s,
   speed, sleep timer, chapter list.

## Build order (milestones)
1. Project skeleton, app runs on emulator; Library screen with fake data. ✅ Done 2026-11-03
   (4 modules, launcher icon, light/dark theme, Library grid fed by FakeLibraryRepository).
2. Import EPUB + audio, store in Room, show in Library. ✅ Done 2026-11-03
   (Room database v2, file-picker import with progress, real title/author/cover from the EPUB, duplicate check).
3. EPUB parsing + Reader screen. ✅ Done 2026-11-04
   (chapters/sentences with stable IDs, chapter list, shared sentence bookmark, text size, Paper/Sepia/Night, inline images).
4. Audio player with Media3: background play, notification, speed control. ✅ Done 2026-11-04
   (PlaybackService + notification/lock screen, speed 0.5×–3× remembered per book, sleep timer with fade-out).
5. Chapter finder (M4B markers, multi-file, single-file estimate) → chapter-level sync. ✅ Done 2026-11-04
   (shared chapter list, M4B/M4A marker reader, one-file-per-chapter, matching to the EPUB incl. pages missing from its
   contents, Player chapter list + "End of chapter" timer, Listen-from-Reader / Read-along-from-Player at chapter level).
   To do: the single-file-no-markers adapter, once we have a test book without markers (see docs/decisions.md).
6. Pause-rhythm sentence sync for the current chapter + listen view highlighting,
   with boundary snapping, MP3 index seeking, and frame-smooth highlighting. ✅ Done 2026-11-07, apart from testing on
   Terry's real phone (audio smoothness, sync feel, Bluetooth delay; open to-do in docs/decisions.md).
   Part 1 ✅ 2026-11-04: the pause-rhythm aligner in :sync-engine + synthetic regression test.
   Part 2 ✅ 2026-11-04: on-phone loudness measuring (streamed decoding) + temporary developer screen.
   Part 3 ✅ 2026-11-05: chapters sync in the background when played; sync map saved in Room (DB v9, engine version 3).
   Ear check ✅ 2026-11-06: Whisper (offline, on the Mac) checks sentence starts; engine v4 tuned on real narration:
   95% of recognised sentence starts correct (was 88%). Run on-phone tests only via tools/device-test.sh (protects Reed's data).
   Part 4 ✅ 2026-11-06: the Listen view (lyrics-style, frame-by-frame highlight with prediction, tap to jump, Back to current),
   sentence-exact switching Reader ↔ Listen ↔ Player.
   Boundary snapping tried 2026-11-07 and left out: by ear check it changed nothing (median gap to the voice onset 11 ms
   before and after; the aligner's starts already sit on the onset). MP3 index seeking was already on (PlaybackService).
7. Background syncing of remaining chapters; shared bookmark between reading/listening;
   Bluetooth latency compensation + sync offset slider + per-earphone profiles with optional
   tap calibration; "Narrator is here" correction.
8. Polish; then word-level highlighting (just-in-time alignment), phoneme estimates,
   narrator learning, landmarks, OCR, image moments.

## Test material
- Dawnshard EPUB (owner's own copy) + its audiobook: one M4B file (7:05:46) with 26 embedded chapter markers
  (QuickTime chapter track), so it uses the marker adapter. The single-file-no-markers case needs other test audio.
- Note: Dawnshard's images contain no text (chapter icons, one illustration), so they don't affect sync.

## Out of scope for now
Play Store release, iPhone, cloud features, DRM-protected files, accounts.
