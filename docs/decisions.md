# Decisions log

One short entry per big decision: date, what we decided, and why. Newest at the bottom.

## 2026-11-01: Logo and "Oxblood & Cream" palette
A row of books that turns into sound-wave bars, on oxblood #5A1E24 with cream #E9D8B4.
Why: it shows the idea of the app (reading and listening as one) and feels warm and bookish.

## 2026-11-02: Android only, Kotlin + Jetpack Compose (Material 3), minSdk 26
Why: Kotlin and Compose are Google's current standard for Android, so the whole app uses one language.
minSdk 26 still covers almost all phones in use.

## 2026-11-02: Everything on the phone, DRM-free files only
No cloud, server, accounts or companion computer. No Audible/Kindle files.
Why: privacy, no running costs, works offline. DRM files can't legally be read by our own code.

## 2026-11-02: Media3 (ExoPlayer + MediaSessionService) for audio
Why: it handles background play, lock-screen/notification controls and pitch-preserving speed out of the box.

## 2026-11-02: Parse EPUBs ourselves with jsoup and render text natively (no WebView)
Why: we need full control over every sentence to highlight it and scroll to it.

## 2026-11-02: Sync map stores audio time, never real-world time
Why: the player also reports audio time, so changing playback speed can never break sync.

## 2026-11-02: Pause-rhythm alignment as the main sync method (no AI needed)
Match pauses in the audio to sentence boundaries with dynamic programming.
Why: Experiment 1 (46 min) aligned in ~3 s with 84–95% of sentences within 1 s, all on-device.

## 2026-11-02: Speech-recognition landmarks must be filtered before use
Why: unfiltered landmarks matched repeated phrases in the wrong place and made results worse.

## 2026-11-02: Git and a private GitHub repo from day one
Commit after every working step with a plain-English message. Test books/audio live in /testdata and are git-ignored.
Why: every step can be undone, the work is backed up, and copyrighted files never leave the computer.

## 2026-11-02: Four Gradle modules: :sync-engine, :epub, :data, :app
:sync-engine is pure Kotlin with no Android imports.
Why: the hardest logic can be tested quickly on the computer without a phone, and each part stays small.

## 2026-11-02: Unit tests from the start + GitHub Actions CI
Tests for :sync-engine and :epub, with Experiment 1 as a regression test. CI builds and tests on every push.
Why: catches it right away if a later change makes sync worse.

## 2026-11-02: Keep this decisions log
Why: months from now, the "why" is easy to forget. This file remembers it.

## 2026-11-03: App ID `com.trnzdeus.reed`
Why: Android needs a unique reverse-domain style ID. Based on the GitHub username, so it can't clash.

## 2026-11-03: Build tools: AGP 9.5.0, Gradle 9.8.2, Kotlin 2.4.21, compileSdk/targetSdk 37, Java 17 bytecode
Why: matches Android Studio 2026.2 and the SDK already installed. AGP 9 has Kotlin built in (one less plugin).
Java 17 output runs everywhere Android and GitHub's servers need it to.

## 2026-11-03: `:epub` is pure Kotlin too (no Android), like `:sync-engine`
Why: it only unzips files and reads XHTML with jsoup, which needs no Android. Its tests then run fast on the computer.

## 2026-11-03: Download libraries from Google's Maven Central mirror first
Why: Maven Central rate-limited this network (HTTP 404 + "retry-after"). Google's official mirror has the
same files. Maven Central stays as the backup. The company proxy is set in `~/.gradle/gradle.properties`
(this Mac only), not in the project, so other computers aren't affected.

## 2026-11-03: Launcher icon = PNG layers at every screen density
Foreground and monochrome PNGs are scaled from the 432 px source to 108/162/216/324/432 px (mdpi→xxxhdpi).
Why: the fine page lines stay sharper than if the phone shrinks one big image. Not converted to a vector (too many paths).

## 2026-11-03: Theme follows the phone's light/dark setting, with fixed brand colours
Light = Paper #F6ECD8 background, oxblood accent, dark-brown text #2B1A1A. Dark = near-black oxblood #1F0F11
background, cream accent and text. No "Material You" wallpaper colours.
Why: reading stays comfortable in both modes, and Reed always looks like Reed.

## 2026-11-03: Screens get books through a repository (`LibraryRepository` in `:data`)
The Library screen only receives a plain `List<Book>`. Today `FakeLibraryRepository` supplies made-up books.
In Milestone 2 a Room-backed repository replaces it with a one-line change in `MainActivity`.
Why: screen code and data code can change independently, and screens can be designed and previewed with fake data.

## 2026-11-03: Generated covers until real cover images are imported
Coloured block + spine + serif title. The colour is picked from the book's id (stable), from 6 brand-friendly
colours, each paired with a readable text colour. Library grid: 3 columns on a phone.
Why: looks bookish with no image files. Real EPUB covers can replace it later without changing the card layout.

## 2026-11-03: Milestone 1 done
Skeleton, icon, theme and Library screen with fake data all run on the emulator.

## 2026-11-03: Room 2.8.5 for the database (not Room 3.0)
Both are current. Room 2 is mature, and almost every guide and example is written for it, which helps while learning.
Moving to Room 3 later is a contained change inside `:data`.

## 2026-11-03: `:data` hides the database; the app only sees repositories
`ReedData` (in `:data`) opens the database and hands out `LibraryRepository`. `ReedApplication` creates one `ReedData`
for the whole app. Why: the app never depends on Room directly (the build enforced this), so the
database can change without touching screens. One shared database instead of one per screen.

## 2026-11-03: Books table design
Columns: id, title, author, cover_path (optional), epub_path, audio_paths, progress (0–1), added_at (ms).
`audio_paths` is one text column holding the paths in playing order, separated by line breaks (safe because the app
chooses the file names in its own storage). The Library shows newest first (`ORDER BY added_at DESC`).
The table layout is exported to `data/schemas/` and committed, for future upgrades (migrations).

## 2026-11-03: Seed the 6 sample books when the database is first created
Done in Room's `onCreate` callback, which runs exactly once per database file (first launch or after clearing app data),
inside the creation step, so the first screen already has the books. Sample paths are placeholders (`samples/…`).

## 2026-11-03: Database tests run on the emulator (instrumented tests)
`./gradlew :data:connectedDebugAndroidTest`. They use a throw-away in-memory database. When CI is set up, GitHub's
servers will need an emulator for these.

## 2026-11-03: Import copies files into Reed's private storage
The Android file picker (Storage Access Framework) gives one-time read access to the chosen files. Reed copies them
to `files/books/<book id>/` (`book.epub`, `audio-001.m4b`, …) and stores **relative** paths in the database.
Why: the originals can be moved, renamed or deleted at any time; the copy is always there, works offline, and
needs no ongoing permission. Relative paths keep working even if Android moves the app's folder.

## 2026-11-03: Safe import: check first, copy into a ".partial" folder, then commit
Types (EPUB must also start with "PK", i.e. be a ZIP), and free space (+ 50 MB spare) are checked before copying.
Files are streamed in 256 KB chunks (Reed's memory stayed ~13 MB while copying the 406 MB Dawnshard audiobook).
The folder is renamed and the row saved only when every file arrived; on failure or Cancel the partial folder is
deleted, and leftovers from a killed app are removed at the next start.

## 2026-11-03: Multi-file audiobooks are ordered by "natural" file-name order
"Chapter 2" before "Chapter 10". Matches CLAUDE.md: file order = chapter order.

## 2026-11-03: First ViewModel (`LibraryViewModel`)
Holds the books and the import's progress, so a long copy keeps going (and the dialog comes back) when the screen
rotates. Screens stay "draw what you're given"; the ViewModel decides.

## 2026-11-03: Temporary title = tidied EPUB file name; author blank ("Unknown author")
The real title, author and cover are read from inside the EPUB in the next step.

## Known gaps (to do later)
- Importing the same book twice creates two copies (no duplicate check yet).
- The copy runs while the app is alive; a very long copy with the app in the background could be stopped by Android.
  If that becomes a problem, move it to WorkManager.
- No way to delete a book from inside the app yet.

## 2026-11-03: Read title, author and cover from inside the EPUB (`:epub`, jsoup)
`META-INF/container.xml` → the OPF package file → `<metadata>`. Tags are matched by name without their prefix
(`dc:title` = `title`), so EPUB 2 and 3 and different tools all work. Authors = creators with role "aut" when roles are
given (editors etc. left out), else all creators; joined with ", ". Cover search order: EPUB 3 `cover-image` →
EPUB 2 `<meta name="cover">` → an image named "cover" → the guide's cover page. The file name is only a backup title.
Why: real books vary a lot (Dawnshard is a Calibre-made EPUB 2); these rules cover the common layouts.

## 2026-11-03: Covers are copied into the book's folder; the generated cover stays underneath
`books/<id>/cover.jpeg` etc. The card draws the real cover (Coil) on top of the generated one, so a book without a
cover, or a broken image, still looks right.

## 2026-11-03: Duplicate check = same book ID inside the EPUB, or the exact same EPUB file
Each book stores the EPUB's `unique-identifier` and a SHA-256 fingerprint of the file. Checked right after the EPUB is
picked (before the big audio copy) and again just before saving.

## 2026-11-03: Database version 2; the 6 fake sample books are gone
Migration 1→2 adds `epub_identifier` + `epub_sha256` and deletes rows with ids `fake-…`; real books are kept.
New installs start empty. A migration test checks the upgrade against the saved schema files.

## 2026-11-03: DRM-protected EPUBs are refused at import
`META-INF/rights.xml`, or `encryption.xml` encrypting more than fonts → friendly "copy-protected" message (CLAUDE.md:
DRM-free only). Font scrambling alone is allowed.

## 2026-11-03: Test EPUBs are built by the tests themselves
`TestEpubBuilder` writes tiny EPUBs into a temporary folder, so no real (copyrighted) book is ever committed.

## 2026-11-03: Milestone 2 done
Import with progress, real metadata and covers, duplicate check, database with migrations.

## 2026-11-03: Chapter = one spine item, numbered from 0, including title/copyright/picture pages
The "chapter" in every sentence ID is the position in the OPF spine. Front matter and picture-only pages keep their
number even if they have no text, so the numbers never shift. (In Dawnshard the story's chapter "4" is spine item 11.)
Chapter names come from the table of contents (EPUB 3 nav page, or EPUB 2 toc.ncx), else the chapter's first heading.

## 2026-11-03: Sentence IDs = (chapter, sentence), counted over headings and paragraphs
Headings count as sentences, because narrators read "Chapter Four" aloud and the sync engine needs to place it.
The IDs depend only on the EPUB file, which never changes after import, so they're stable forever.

## 2026-11-03: Sentence rule
A sentence ends at . ! ? … (also ?! and ...) plus closing quotes/brackets, only if the next word starts with a capital,
a digit, or an opening quote + capital. So “Stop!” she said. is one sentence; “Run.” He ran. is two.
Known abbreviations (Mr., Mrs., Dr., St., e.g., vs., …), "No./p./Vol." before a number, and single-letter initials
(except "I") don't end sentences. An interrupted line (—” then a new quote) does. Checked by eye on Dawnshard.

## 2026-11-03: The Reader draws text natively (Compose), with italics/bold kept
Serif 18 sp, line height 28 sp, max ~640 dp wide; centred headings; ⁂ for scene breaks. Chapters load in the
background and appear as they're ready. Images are skipped for now.

## 2026-11-03: Test-only "¶ Show sentences" switch
Only in debug (test) builds: colours each sentence and shows its ID, to check the splitting on real books.

## 2026-11-03: Simple screen switching instead of a navigation library
MainActivity remembers which book is open (survives rotation) and Back returns to the Library. Fine for two screens;
switch to a navigation library when the player and settings screens arrive.

## 2026-11-04: The shared bookmark = the first sentence that STARTS on screen
Stored as a sentence ID (bookmark_chapter + bookmark_sentence) on the book's row. If the top line is the middle of a
sentence that began above the screen, the next sentence counts. Restoring puts that sentence's first line at the top,
so measuring again gives the same ID: reopening never drifts. (Checked: 11:15 → reopen → kill app → reopen → 11:15.)
Why: you always restart at the beginning of a sentence, and the same ID will later convert to an audio position.

## 2026-11-04: When the position is saved
Measured continuously while scrolling (cheap); written to the database once scrolling has settled for 1 s, and
immediately when the Reader closes or the app goes to the background. Those saves run in an app-wide scope
(`ReedApplication.appScope`) so they finish even after the screen is gone.
Lesson from a bug found while testing: the measuring code must always use the LATEST list of rows (chapters keep
loading), otherwise it measures nothing and the bookmark stays at the title page.

## 2026-11-04: Progress = share of the book's sentences before the bookmark
"New" until the book is first opened, then "0%"…"99%"; "Finished" when the Reader is scrolled to the very end.
While the book is still loading (total unknown) the bookmark is saved but the old progress is kept.

## 2026-11-04: Database version 3: bookmark_chapter, bookmark_sentence, bookmark_updated_at
updated_at is for later: reading and listening both move the one bookmark, and the newest one wins.

## 2026-11-04: Chapter list = the book's table of contents (nested entries indented), else the spine
Links to a place inside a chapter (#anchor) open the chapter's start for now. The current chapter is highlighted
in the list and shown under the book title in the top bar.

## 2026-11-04: Reading settings live in Room (`reader_settings`, one row), database version 4
Text size 14–28 sp in steps of 2 (default 18; line height 1.55×; headings scale along). Reading themes Paper (paper +
ink brown), Sepia (cream + dark brown) and Night (ink oxblood + cream), from the Oxblood & Cream palette. Until one is
chosen, the Reader follows the phone (Paper/Night). Status-bar icons follow the reading theme. Settings apply to all books.

## 2026-11-04: Changing the text size keeps you on the same sentence
Before the text re-flows, the Reader freezes the current sentence ID; once the paragraphs are laid out at the new size,
that sentence's line is scrolled back to the top. While frozen, nothing is measured or saved. Same for the ¶ test view.
Checked on Dawnshard: 11:15 stayed on top at 18 → 22 → 16 sp.

## 2026-11-04: Images are shown inline, with their space reserved before they load
`Block.Image` keeps the picture's place in the text; its pixel size is read from the file header (PNG/GIF/JPEG/WebP)
without decoding, so the page never jumps. Pictures next to a chapter heading, and small ones (≤ 400 px), are drawn as
small centred icons (80/72 dp tall) and recoloured to the page's ink and paper colours (no white box, works in all three
themes). Other pictures fill the text width (≤ 80% of the screen height). Alt text is the screen-reader description;
empty alt = decorative.

## 2026-11-04: Sentence ID rules are now frozen (version 1)
Images now split a paragraph when they sit inside one, which can renumber sentences in rare cases. From here on the rules
(spine index; headings and paragraphs counted; images, scene breaks and TOC titles uncounted; the sentence rule) must not
change, because sync maps (Milestone 6) will be built on them. Any future change needs a version number and a migration.

## 2026-11-04: Milestone 3 done
EPUB parsing, Reader with chapter list, shared sentence bookmark, reading settings and images.

## 2026-11-04: One app-wide audio player (Media3 ExoPlayer), owned by ReedApplication
`ReedAudioPlayer` wraps one ExoPlayer for the whole app, so audio keeps going between Library, Reader and Player.
Screens only see a `PlayerState` stream and a few commands (load, play/pause, skip, seek). In the next step the
ExoPlayer moves into a MediaSessionService (background play, notification, lock screen); the screens won't change.
For now, audio PAUSES when the whole app goes to the background (there's no notification to stop it yet).

## 2026-11-04: Player settings
MP3 index seeking on (`Mp3Extractor.FLAG_ENABLE_INDEX_SEEKING`), so seeks land on the right time (CLAUDE.md).
Audio attributes = media/speech with audio focus handled (calls and other apps pause Reed) and "becoming noisy"
handled (unplugging headphones pauses). Multi-file books = one playlist item per file; the progress bar shows the whole
book (`BookTime` adds up file lengths, read with MediaMetadataRetriever when the book loads).

## 2026-11-04: The listening position is stored apart from the reading bookmark (database version 5)
`audio_file_index` + `audio_position_ms` (+ `audio_updated_at`): audio time, not real time. Saved every 5 s while playing,
on pause, seek, switching books and going to the background. Kept separate until the sync map exists: only then can
"sentence 11:15" be turned into "1:02:14 in the audio" and back, and the two become the one shared bookmark.

## 2026-11-04: Screens: a small back stack (Library → Reader → Player)
Still no navigation library: MainActivity keeps a saveable list of open screens; Back pops one. The mini player is
passed into the Library and Reader as their bottom bar.

## 2026-11-04: Playback lives in a Media3 MediaSessionService; the screens use a MediaController
`PlaybackService` owns the ExoPlayer and the MediaSession, so audio keeps playing with Reed closed or the phone locked,
and the notification, lock screen, headphone/Bluetooth/car buttons and Reed's own screens all control the same session.
`ReedAudioPlayer` is now just a remote control (MediaController) with the same face as before, so the Player screen and
mini player didn't change. The "pause when Reed goes to the background" rule from Step 13 is gone.

## 2026-11-04: The service decides where a book starts
The app sends one item whose id is the book id; the session callback expands it into the book's files with title, author
and cover, starting at the saved listening position (`PlaybackQueue`). The service also saves the position (every 5 s
while playing, on pause, seek, and when it stops), so saving keeps working with no Reed screen open.

## 2026-11-04: Notification and lock screen: play/pause, back 15 s, forward 30 s, cover
Media3's default media notification + media button preferences (`COMMAND_SEEK_BACK` / `COMMAND_SEEK_FORWARD` in the
previous/next slots, seek steps 15 s / 30 s). Tapping it opens the Player (MainActivity is `singleTop`). WAKE_MODE_LOCAL
keeps the processor awake while playing with the screen off. Swiping Reed away keeps playing; swiping it away while paused
stops the service.

## 2026-11-04: Interruptions
Audio focus: calls and temporary sounds pause Reed and resume it afterwards; another player app taking focus pauses Reed
and it stays paused. Speech pauses instead of "ducking". "Becoming noisy" (headphones unplugged, Bluetooth audio
disconnected) pauses. Checked on the emulator: phone call, another app's player, media keys, notification and lock screen.

## 2026-11-04: Notification permission asked once, politely (database version 6)
Android 13+ exempts media-session notifications, so playback controls appear without it. Terry chose to ask anyway, once:
Reed's own short explanation first, then Android's prompt; playback starts whatever the answer. The "already asked" flag
is `reader_settings.asked_notifications`.

## 2026-11-04: Playback speed per book (database version 7)
Steps 0.5, 0.75, 1, 1.25, 1.5, 1.75, 2, 2.5, 3× (Media3 `setPlaybackSpeed`, pitch kept). Saved in `books.playback_speed`.
The service applies a book's speed when it starts and saves any speed change, whoever made it, so it works in the background.
Time-left and total-time displays are divided by the speed (real time); the position bar and its left label stay in
audio time. The sync map is in audio time too, so speed never affects sync.

## 2026-11-04: Sleep timer runs in the service
15/30/45/60 minutes (real clock time, any speed) or end of track (`pauseAtEndOfMediaItems`; "end of chapter" comes after the
chapter finder). The volume fades out over the last 5 s, then playback pauses and the volume goes back to normal; pressing
play or pause during the fade cancels it. Reed's screens set and cancel it with custom session commands that only Reed's
own package may send, and read its state from the session extras. Test builds also offer "1 minute (test)".

## 2026-11-04: One shared chapter list; adapters per format
Every chapter-finding method ("adapter") outputs the same thing: `AudioChapter(title, startMs, endMs)` in whole-book audio
time, in `:sync-engine` (pure Kotlin). Adapters so far: embedded M4B/M4A markers, and one file per chapter (a file with its
own markers contributes those, shifted). One single file without markers returns null: that's the estimate adapter (next).

## 2026-11-04: Reed reads MP4 chapter markers itself
Android's MediaMetadataRetriever and Media3 don't expose chapters. `Mp4Chapters` hops over the box structure (seeking past the
audio, never reading it), parses `moov` and supports both QuickTime chapter tracks (`tref/chap` → text track; Dawnshard uses
this) and Nero `chpl`. Damaged or non-MP4 files → no markers, never a crash.

## 2026-11-04: Matching audio chapters to the EPUB by dynamic programming
Both lists are in order; the matcher picks match / skip audio / skip text along the cheapest path. Costs: titles compared by
meaning ("1" = "Chapter One" = "I"), audio length vs word count at the book's own pace, cheap skips for typical extras
(credits; cover, copyright, contents, "Also by"). An obvious extra only matches an agreeing title. Dawnshard: 23 of 26 matched;
Opening/End Credits and Dedication (not in the book's contents list) are audio only; Title Page, Copyright, "Also by" not narrated.

## 2026-11-04: Chapters saved in the database (version 8)
`audio_chapters` table (+ `books.chapters_version`): found once on first listen, then loaded instantly. Raising
`ChapterLoader.FINDER_VERSION` makes every book be looked at again with an improved finder.

## 2026-11-04: Sleep timer "End of chapter"
The app sends the chapter's end as a file position; the service fades and pauses there (stays in that file if the chapter ends
with it). Jumping clearly past that chapter switches the timer off.

## 2026-11-04: Chapter-level sync between the Reader and the Player
- Listen from the Reader starts at the beginning of the audio chapter for the page you're reading, unless your listening
  position is already inside that chapter (then it carries on). The Library's Listen is a plain resume.
- Read along from the Player opens the Reader at the chapter playing, unless your reading position is already inside
  that chapter (then it's kept: it's more precise). Each request is carried out once, so rotating doesn't jump again.
- A page belongs to the matched audio chapter that starts at or before it (a chapter split over several files stays one
  chapter); audio-only chapters (credits) use the nearest narrated chapter.
- One naming rule on both screens (`ChapterTitles`): a bare "10" is shown as "Chapter 10".
- Rotating the Reader no longer reloads the book (the clean-up on leaving now skips configuration changes); before,
  rotation jumped back to the start.

## 2026-11-04: Pages missing from the table of contents
`Chapter.label` names a page from, in order: the book's guide (EPUB 2) / landmarks (EPUB 3), its `epub:type`, a short first
heading, its file name. Pages with a label but no contents entry join the matching as "unlisted" sections, which only
match an audio chapter whose title agrees. Dawnshard's Dedication has none of the other clues (files are `partNNNN.html`)
but its guide says `type="dedication"`: now 24 of 26 audio chapters are matched (only the credits are audio only).

## TO DO: test on Terry's real phone
Everything so far was tested on the emulator only. Test on Terry's real phone: audio smoothness (playback, and the Listen
view's glide at 1× and 3×), how the sync feels while listening, and the Bluetooth delay with real headphones (which
Milestone 7's sync offset and earphone profiles will compensate).

## TO DO: "single file with no chapter markers" adapter
Not built yet: Dawnshard has markers, so there's nothing real to test it on. Build it when we have a test book without
markers (e.g. a single MP3): estimate each chapter's start from its share of the book's words, decode a few minutes around
each guess (streamed, MediaExtractor + MediaCodec), and pick the long pause; optionally confirm with landmarks later.
It plugs into `ChapterFinder.find`, which already returns null for exactly this case.

## 2026-11-04: Pause-rhythm sentence aligner (Milestone 6, part 1)
`:sync-engine` `align/` (pure Kotlin): loudness per 10 ms frame + a chapter's sentences → a start (audio ms) per sentence.
Experiment 1's rules: quiet = below p10 + 0.25·(p90 − p10); pause = quiet run ≥ 50 ms; candidates = pause ends; expected
length = syllables (vowel groups) + 0.6 per , ; : — –, × the chapter's pace; cost 4·ln(actual/expected)² +
0.6·|ln(pause/wanted)| (0.9 s at paragraph ends, 0.35 s otherwise); dynamic programming with beam 25, look-ahead 12 (20 for
merges); first sentence anywhere in the first 60 s.
Changes found while testing on made-up chapters (each measured on 20 extra chapters before keeping it):
- merges of up to 3 sentences in one breath (1.5 per extra sentence): with only pairs, the true answer for three
  run-together sentences couldn't be expressed, and the aligner went wrong around it;
- text-less audio (music, asides) costs a flat 1.0: dearer made it stretch sentences over a music break instead;
- the first sentence costs more after a short pause (an intro normally ends with a clear pause);
- two passes: the pace is measured again from where the first pass says the text starts.
Measured: 95.2% of sentences within 1 s, 98.2% within 3 s (1,576 sentences, 20 chapters); 45 minutes in ~0.4 s on the Mac.
The test fails if any chapter's accuracy drops below its measured floor (minus 1 point): this is the regression test.
Known limit: a text-less intro of short spoken phrases right at the start of the audio has the same rhythm as text; the
first minute or two of such a chapter can be off. Usually the chapter finder separates "Opening Credits"; landmarks
(Step 4) are the safety net.

## 2026-11-04: Measuring loudness on the phone (Milestone 6, part 2)
`LoudnessMeter` (app) decodes a chapter with MediaExtractor + MediaCodec and feeds each decoded piece to `LoudnessFrames`
(:sync-engine, pure, tested): stereo mixed to mono, one dB value per 10 ms frame, the sound itself dropped at once.
- Same time base as the player: each piece is placed by its presentation time from the file's own sample tables (which
  ExoPlayer plays by too), not by counting. MP3: no seeking (VBR seeks are estimates); read from the file's start instead.
- Android's AAC decoder (c2.android.aac.decoder) runs in another process and gets one 23 ms piece at a time; that hand-over
  was ~98% of the time (my measuring: 0.24 s of 17.4 s). So a chapter is cut into up to 4 parts (≥ 1 min each), decoded at
  once; each part starts 0.2 s early so the decoder has settled, and the extra is dropped. Same 220 pauses either way.
- Emulator (Apple M3 host), Dawnshard: Prologue 9:52 in 7.3 s (81× real time), 59,297 frames, 220 pauses;
  Chapter 9 43:37 in 31.6 s (83×), 261,745 frames, 1,304 pauses. Memory for measuring: +9 MB Java, +25 MB native
  (4 decoders); the result is 1 MB; Reed's total 158 → 175 MB. The decoded sound would have been ~460 MB.
- Possible small offset to check in boundary snapping: decoders and ExoPlayer may trim AAC "priming" samples differently
  (at most ~50 ms).
- Temporary developer screen (debug builds): long-press the Player's chapter line.

## 2026-11-04: On-phone tests must never uninstall Reed
Running `:app:connectedDebugAndroidTest` uninstalled Reed afterwards (the build tools' default for app test runs), which
deleted the emulator's imported book and positions; I re-imported Dawnshard from Downloads and restored the places by hand.
`gradle.properties` now has `android.injected.androidTest.leaveApksInstalledAfterRun=true`; checked with a marker file that
app data survives a test run.

## 2026-11-05: The sync map (Milestone 6, part 3)
When a chapter plays and isn't synced (with the current engine version, for the same audio stretch), `ChapterSyncer`
measures its loudness, aligns its sentences and saves them. Database v9: `sync_map` (book, chapter, sentence → start ms of
whole-book audio time) and `synced_chapters` (audio chapter, its start/end, engine version, when, sentence count, timings).
- A chapter's text = its matched page + continuation pages up to the next section start (contents entries + named pages,
  the same rule the chapter loader uses). Headings count as paragraph ends.
- Engine version (`PauseRhythmAligner.ENGINE_VERSION`) is saved per chapter; raising it redoes chapters as they're played.
  Already used twice today: v2 = per-chapter start window (3 s from the first sound; 60 s only for the book's first
  narrated chapter, which might hold an intro) + bare-number headings counted as "Chapter N"; v3 = no "text-less audio"
  move before the first sentence (it got around the window). Found on Dawnshard: chapters' first sentences sat 4–13 s
  late (one sentence behind); now all six checked chapters start 0.75–0.81 s in, where the narrator starts.
- While syncing, the Player must not redraw constantly: a spinner + many progress updates halved decoding speed on the
  emulator. Now a still dot and at most one update per percent.
- Emulator timings vary 2–6× with what else runs (the Google app inside the emulator, the Mac's load). Engine v2/v3:
  Prologue (9:52, 152 sentences) ~15 s loudness + 1.2–1.6 s aligning; Chapter 9 (43:37, 641 sentences) best 31 s + 4.8 s,
  worst 119 s + 28 s (Google app busy). Chapter 2 is consistently slower to decode (65–90 s for 27 min): not explained yet.
- Developer screen: sync details, "Sync again", every sentence with its time; tap to play from there; the playing one is
  highlighted.

## 2026-11-06: Ear check with an offline speech recogniser
Decision: check sync by ear automatically with Whisper (whisper.cpp, on the Mac, offline; Terry said yes). An on-phone
test (`EarCheckClips`, skipped unless asked for) cuts 6 s clips around saved sentence starts; Whisper says which words are
spoken when; the loudness gives the exact voice onset. Steps in `tools/earcheck/README.md`. Clips deleted after use.
First result, engine v3, Dawnshard, 6 chapters, 480 sentences spread evenly (58 not recognised, mostly names):
- of the 422 recognised: 369 (87%) start where the narrator starts; most of those within 0.1 s of the voice onset
  (median 20 ms). 23 (5%) are >0.5 s late, 30 (7%) >0.5 s early. Misses are isolated: the next one is right again.
- The early ones share one pattern: dialogue tags. Narrators pause after the quote, then run "Navani said" straight into
  the next sentence, so the boundary is put on the pause inside the previous sentence. Fix in the aligner next.

## 2026-11-06: Engine v4 – pause weights tuned on real narration (speech-tag idea tried and dropped)
Ear check (tools/earcheck), 6 Dawnshard chapters, 480 sentences per sample, Whisper prompted with the book's names:

| | v3 | v4 |
|---|---|---|
| original sample: correct of recognised | 378/429 (88%) | 429/453 (95%) |
| fresh sample (never used for tuning) | 379/426 (89%) | 425/447 (95%) |
| early / late (fresh sample) | 26 / 21 | 15 / 7 |

- Cause found: v3's wrong starts sat on 40–60 ms gaps inside a sentence (between words, at commas), next to a real
  pause of 150 ms or more where the narrator actually starts. v3 punished a too-short pause as little as a too-long one.
- Fix: `AlignerSettings` with separate weights. v4: length 3.5 (was 4.0), too-long pause 0.3 (0.6), too-short pause
  2.0 (0.6), merge 2.5 (1.5). Tuned with `RealChapterTuning` on numbers only (loudness per 10 ms, syllable counts, the
  352 measured true starts); picked from the middle of a broad plateau (the single best fit scored 93%), checked on a
  fresh sample. Sync time unchanged (Chapter 9: aligning 4.2 s).
- Made-up chapters: overall 95.2% → 96.3% within 1 s; one ("narrator intro") 100% → 97.3% (2 sentences near its end);
  its test floor was lowered to match, with a comment.
- Speech tags ("…," Dok said. / "Storms!" + Fimkn said…): built a tag-aware move and tested it. On the 23 measured tag
  boundaries it made no difference (14 vs 13 right): the narrator does pause before the next sentence; the misses there
  were the same short-pause mistake. Removed again (kept out of the code to keep the aligner simple). Snapping inside
  merges also changed nothing measurable: removed; Milestone 6's real boundary snapping is still to do.
- Not recognised by Whisper: 58 → 52 with the names prompt (v3 times); 28–33 with v4 (more starts right where expected).

## 2026-11-06: On-phone tests never wipe Reed's data
`tools/device-test.sh` wraps every Gradle run that uses the emulator (tests, ear check): refuses to run without
`leaveApksInstalledAfterRun=true`; backs up Reed's database first; stops with a warning (never uninstalls) if an install
would need an uninstall; afterwards checks the first-install time, the database (missing / lost over half) and the
books. First version flagged a re-sync as "database smaller": Android databases give back free pages (auto-vacuum), so a
small shrink is normal; the books table and places were verified identical. `:data` tests run in their own test app.

## 2026-11-06: The Listen view (Milestone 6, part 4)
Lyrics-style: the audio chapter's pages as paragraphs (Terry's choice), the spoken sentence in the accent colour on a
soft tint and kept centred, earlier text dimmed, tap a sentence to play from it, "Back to current" after scrolling by hand.
Opened from the Player (lyrics icon) and from the Reader's headphones (now sentence-exact).
- Which sentence, 60× a second: `PositionPredictor` = last position report + time since × speed (reports carry a
  `System.nanoTime` stamp; 10/s while the Listen view shows); small backward corrections eased in, never jumping back;
  `SyncTimeline.indexAt` = binary search. Measured at 3×: prediction off by median 1 ms, 90% ≤ 3 ms.
- Smoothness: only a CHANGE of sentence redraws, and only by painting (tint behind; page-colour wash to dim; the accent
  with a lighten/darken blend), never rebuilding or re-measuring text. The page doesn't recompose with the clock
  (`ListenView` holds what it depends on); the play bar redraws once per second shown. At 3× on the emulator:
  50th/90th percentile frame 17/17 ms, like plain scrolling in the Reader. Tried first and measured worse: rebuilding the
  styled text per sentence (27 slow frames / 30 s), an offscreen layer per paragraph for the colours (54–80).
- Centring: an eased glide (450 ms) to the sentence's lines; a newer sentence cancels it; far jumps (a seek) jump.
- Not synced yet: "Syncing chapter… N%" and the text without highlight; the map loads by itself when the sync is done.
- Shared bookmark: Reader → Listen starts at the Reader's top sentence (no jump if the audio is within 5 s of it);
  Listen/Player → Reader opens at the spoken sentence (`OpenAt`/`JumpTo` carry a sentence). The Listen view saves the
  spoken sentence as the reading bookmark (at most every 5 s, and on leaving). Chapter level where not synced.

## 2026-11-07: Boundary snapping tried and left out; Milestone 6 done (apart from the real-phone test)
Decision: no boundary snapping. Built it (CLAUDE.md Step 5.1): loudness of every millisecond measured in the same pass
(one byte per ms), then each start after a pause moved to the millisecond its voice rises out of that pause's own
background, never across another pause, at most 0.5 s. Measured, then removed, because it changed nothing:

Ear check, Dawnshard, 9 chapters, 724 sentences, onsets now measured to 1 ms (the ear check used 10 ms steps before):

| | v4 | v4 + snapping |
|---|---|---|
| recognised starts correct | 647 / 685 (94%) | 640 / 677 (95%) |
| median gap to the voice onset (correct ones) | 11 ms | 11 ms |
| within 10 / 25 / 50 / 100 ms | 50 / 78 / 84 / 88% | 50 / 78 / 84 / 88% |

Why: the aligner already places a start on the first loud 10 ms frame after the pause, so it's already at the onset;
snapping moved the typical start by 1 ms (sync log), far below what anyone can hear (~50 ms). The misses left are a
wrong PAUSE chosen (0.6–3 s off), which snapping can't fix by design (it never crosses a pause). Also tried: snapping a
sentence said in the same breath as the one before to the nearest gap between words: made-up chapters got worse (gaps
between words can be longer than that one), dropped first. A fresh-sample run hung (Mac asleep overnight) and gave no
numbers. Caveat: the ear check finds the onset from the loudness too, with its own rule, so this measures agreement
between two loudness rules plus Whisper's word recognition, not a human ear.
- MP3 index seeking (the other Milestone 6 item) was already on: `PlaybackService` sets `FLAG_ENABLE_INDEX_SEEKING`.
- Next gains in sync come from choosing the right pause more often (Milestone 7: "Narrator is here" corrections;
  Milestone 8: word-level alignment), not from finer timing.

## 2026-11-07: Fonts bundled in the app; one shared theme for the whole app (design groundwork, Step 23a)
Decision: the five typefaces of docs/design.md are bundled as app resources (res/font), and Paper / Sepia / Night is now
the theme of the WHOLE app (Library, Player, everything), chosen in Aa; none chosen = follow the phone (Paper / Night).
- Fonts: from github.com/google/fonts, commit 86aced91de05cd4f96a06838124cca45be337b2b (ofl/…): Fraunces (variable;
  headings/display, opsz 144 for big text, 36 for titles), Literata + Literata Italic (variable; book text), Manrope
  (variable; UI), IBM Plex Mono Regular/Medium/SemiBold (labels, tabular figures), Doto (variable; big numerals).
  About 3.3 MB. All SIL Open Font License 1.1; each OFL.txt ships in assets/licenses. Left out: Fraunces Italic and the
  other Plex weights (the spec doesn't use them).
- Why bundled, not downloaded: Reed must work fully offline ("everything runs on the phone"), with no request to Google
  revealing who reads what; the letters are the same on every phone and the text never re-flows when a font arrives late
  (which would also move the reading position).
- Typography: Material roles keep their sizes; display/headline/title-large → Fraunces 500 (−0.02 em), the rest → Manrope.
  Extra levels in `ReedText`: reading (Literata), mono (Plex Mono 11 sp, 0.14 em, tabular figures), numerals (Doto 700).
  Text size (18 sp default) and line height (1.55) unchanged for now; the spec's 19 sp / 1.62 come with the Book screen.
- Colours: the spec's five tokens per theme (background, ink, secondary, accent, tint) map onto Material roles
  (background/surface, onBackground/onSurface, onSurfaceVariant, primary, surfaceVariant); panel steps are the page
  nudged 3–11% towards the ink. Dark surfaces (#2A1A1D) and deck/cover colours are named constants for the coming screens.
  Unit test: body text 14.2:1 (Paper), 9.9:1 (Sepia), 13.0:1 (Night); secondary text ≥ 4.5:1 (Sepia 4.7:1).
- `ReedTheme` in MainActivity reads the saved setting, so the Reader and Listen view no longer wrap themselves; the
  status/navigation bar icons follow the theme there too (light icons on Night even when the phone is in light mode).

## 2026-11-07: The new Library (design Step 23); the Library's % is now the real progress
Decision: the Library follows docs/design.md and the prototype (moved to design/prototype, where its README's links
work): glyph + mono date + dark "+ Import" pill, the two-tone Fraunces title, filter chips with counts (All, Reading,
Finished, To start; they filter the shelf), the "Continue" deck and a 3-column "Shelf". Sizes, colours and timings
are the prototype's (where it differs from the spec, e.g. the deck's peek of 56 / 110 dp, the prototype wins).
- Deck: up to 3 books in progress, most recently used first; card colours oxblood / tan / dark stay with their book.
  Tap a peeking card = bring it forward; swipe the front card sideways past 70 dp = it flies out (260 ms ease-in) and
  goes to the back; tap the front card = open the book (plain navigation until Step 25). The deck is only as tall as its
  cards need (one book: no empty space for peeking cards).
- Swipe vs scroll: the front card watches a touch until it passes the touch slop (~8 px); mostly sideways -> the card
  consumes the movements (the page never sees them); mostly up/down -> it lets go and the page scrolls. Tested on the
  phone with 3 made-up books (LibraryDeckTest: tap, bring forward, swipe, vertical drag scrolls and doesn't cycle).
  Needed the Compose test library (Terry said yes) and Espresso 3.7.0 (the 3.5.0 it brings fails on Android 16+).
- The card's "CH 18 · 5:50:54" and "0:42 LEFT": the listening position if listening was last, else the bookmark's
  sentence looked up in the sync map (SentencePlace; its chapter start if not synced). The first try used the reading %
  times the audio length and showed CH 16 instead of 18: the text and the audio don't run at the same pace. Time left is
  divided by the book's speed.
- Stale % (found in Step 23a) fixed: the Listen view now saves the % with the bookmark (audio position / length), and the
  Library shows whichever is more recent, the reading % or listening position / length, so listening in the Player
  alone also counts. No database change (the times were already saved).
- Removed: the headphones button on Library covers (the design has none; listening starts inside the book; the mini
  player stays until the pill in Step 24). BookCard.kt replaced by ShelfTile.
- Smoothness on the emulator (scrolling + card drags): 50th/90th percentile frame 17/18 ms, 2.3% janky (legacy count),
  similar to the Listen view. Labels are worked out in the ViewModel, the waveform is one Canvas pass from a fixed table,
  card movement is drawn (graphicsLayer), not recomposed.

## 2026-11-07: One Book screen for reading and listening, the player pill, dark panels (design Step 24)
Decision: the Reader, the Listen view and the Player are merged into ONE Book screen (docs/design.md "Book screen"),
with the prototype's player pill/sheet (on the Library too) and dark Aa / Chapters panels. The old screens, their
navigation, and the headphones and ¶ buttons are gone. Flow: Library -> Book screen (plus the hidden developer screen).
- The page: the whole book in one list, with a cover page first; a new book opens at the cover, a started one at the saved
  sentence. While this book plays, the Listen view's paint-only highlight runs on the chapter playing (spoken sentence in
  the accent on a tint, earlier sentences of that chapter dimmed); the eye-flow style is Step 26.
- Following: every frame the page moves 8.5% (at 60 fps; the same glide at any frame rate) of the way to where the
  spoken line sits 40% down the visible page above the player, via dispatchRawDelta (no animation objects); a seek far
  away jumps. Scrolling by hand stops it and shows "Back to narrator" above the pill (the arrow points to the narrator).
  Not synced yet: once per chapter, to the chapter's first page.
- Taps: while this book plays, a tap on a sentence of the synced chapter moves the audio there; otherwise a tap shows the
  top bar (it hides after 3 s, when scrolling down, and while following). So a tap to see the bar never moves the audio.
- One shared bookmark: while playing, the spoken sentence (every 5 s and on leaving, with the % from the audio); while not
  playing, the top sentence (1 s after scrolling stops, with the % from the text). A place that hasn't moved isn't saved
  again: re-saving the bookmark the book opened at swapped an audio % (82%) for a text % (80%) in the first try.
- Play: if this book isn't loaded, or you scrolled away from the narrator, it plays from the sentence you're reading
  (listenFromSentence; no jump if the audio is within 5 s of it); otherwise plain play/pause.
- The pill/sheet: 84 dp pill (12 dp inset, 28 dp corners) docking into a 330 dp sheet. Spring = the prototype's
  (stiffness 420, damping ratio 0.86; Compose's spring() is the same model); follows the finger, a quarter speed past
  the ends, a flick over 500 dp/s decides the direction, else the nearer end; a tap toggles. All movement is drawn
  (graphicsLayer / drawBehind), not rebuilt. Pill: title before the ":", "Ch 18 · 13:14 left" (the chapter's time left
  at the speed), the book's % in Doto. Sheet: chapter eyebrow and name, 46-bar scrubber over the chapter (one Canvas),
  -15 / play / +30, speed and sleep as inline option rows (450 ms slide), Chapters. A book not loaded shows its saved
  numbers (the Library's numbers, now shared through AudioFactsLoader).
- Panels: dark, over a 38% scrim. Aa = size (a thin slider over Reed's sizes; the sentence stays in place) + theme
  swatches. The Highlight row (Flow / Sentence / Off) waits for Step 26 (Flow exists then, and the setting needs a
  database change: do it once). Chapters = the audio's chapters (number = position, length, progress line; the
  contents list if there are no audio chapters); a tap moves text and audio together.
- Long titles split at the first ":" (deck cards, shelf, pill, cover page).
- Tests: the pure rules on the Mac (titles, sheet maths, follow maths, pill text); PlayerPillTest on the phone (tap
  open/close, short drag springs back, long drag opens, speed row, play) with made-up content.
- Smoothness on the emulator: dragging the sheet 10x: 50th/90th/99th percentile 17/19/23 ms, 2.5% janky (legacy count).
  Following at 2x for 30 s: 17/18/19 ms, 0% legacy janky. Android's newer count flags many "slow issue draw commands"
  while text scrolls (38% following, 97% for plain hand scrolling of the same page): the emulator draws big text without
  a real graphics chip; the follow loop is no worse than plain scrolling. To re-check on the real phone.

## 2026-11-07: Open/close transition: one cover through a window (design Step 25)
(Replaced on 9 Nov by "into the pill", see the entry below. This one stays as the record.)
Decision: tapping a cover opens a "window" onto it (docs/design.md "Opening a book", prototype frames 04-07), built as a
custom overlay (Terry's choice over Compose's SharedTransitionLayout, which can't hold full screen with labels mid-way,
animate the clip through the 34 dp keyframe, or let the art settle independently of the window; the spec allows both).
- One element at every size: ONE cover (the same picture, the same centre crop) is drawn full screen above the page and
  moved/scaled so it looks exactly like the cover in its slot (deck card, shelf tile, the pill's mini cover); a rounded
  window (a layer clipped to its outline, done by the graphics hardware) shows it. The generated cover is laid out once
  at a 2:3 design size and scaled like a picture, so its text never re-flows into a different-looking cover.
  Crop rule (CoverMath, tested): scale = max(box w / image w, box h / image h) everywhere, so non-2:3 covers never jump.
- Timeline (prototype values, easing cubic-bezier(.22,1,.36,1) per stage, straight lines between keyframes):
  first open: window slot (6 dp) -> slot + 24 dp (34 dp corners) at 30% -> full screen, 650 ms, while the art settles to
  full scale and the Library fades/steps back to 0.97; labels decode in from 330 ms ("CHAPTER_19", the chapter,
  "6:17:18 · SYNCED", Doto %, "OPENING_WHERE_YOU_LEFT_OFF…", 3 scrambling glyphs at the front); from 1000 ms the cover
  tucks into the pill (620 ms) as the page fades up from 22 dp below. Later opens: no labels, 450 + 450 ms.
  Close: pill -> full screen (520 ms) as the page fades and the Library returns, then -> slot + 24 dp at 65% -> the exact
  slot (600 ms); that cover hidden meanwhile. "Remove animations": a plain 200 ms crossfade.
- The pill stays on top throughout (the overlay is drawn under it; during the open the Library's pill already shows the
  opening book). The Library keeps its scroll position (SaveableStateHolder), so the cover is exactly where it was.
- The cover's picture is loaded ONCE per opening into the transition (at most 0.4 s before the window starts), and every
  screen that draws the overlay uses that same bitmap. First try loaded it in the overlay itself: the first frames
  showed the generated cover, and the hand-over between screens reloaded it (a 49 ms hitch).
- The Book screen is built underneath while the cover fills the screen (the label hold), so laying out the book's text
  can't be seen as a hitch in the motion.
- Fixed on the way: opening a book could move the bookmark back one sentence (it scrolled to the bookmark, then measured
  the sentence that starts on the top line, the one before if the bookmark starts mid-line, and saved that). The first
  place measured after opening now counts as "not moved"; checked: two opens/closes leave the bookmark untouched.
- Frame timing on the emulator (3 opens + 3 closes): 50th/90th percentile 20/32 ms; drawing ~15 ms per frame (the
  emulator's software graphics drawing a full-screen picture: its floor, as for every screen), main thread median
  3.3 ms; the big main-thread moments (building a screen) now fall in the label hold. To re-check on the real phone.
- Tests: CoverMathTest (Mac: crop, art transform lands on the slot, window keyframes, ease, decode); CoverTransitionTest
  (phone: the stages in order, the quick open, the close back into the slot, the crossfade).

## 2026-11-09: Change of decision: "into the pill" replaces the window transition (design v4, Step 25b)
Decision: opening a book is now one short flight. The tapped cover (deck card or shelf tile) flies straight into the
player pill's mini cover (460 ms, cubic-bezier(.22,1,.36,1), corners 6 -> 5 dp) while the Library fades and steps back
to 0.97 and the page fades up from 22 dp below. Close (420 ms) is the exact reverse, back to the cover's exact slot.
Same timing every time; "Remove animations": a plain 200 ms crossfade (unchanged).
- Why: the window version (full-screen cover, decoding labels, a hold, then the tuck into the pill, ~1.6 s on first
  open) looked special once but was too slow for opening a book many times a day. Terry chose "into the pill" from the
  options in docs/design.md v4.
- One cover on screen: the flying cover is drawn above the pill; the pill's own mini cover and the cover's original
  slot stay hidden until it lands (open) or until it is back (close).
- Kept from Step 25: the slot registry (coverSlot), the hand-over of the overlay between the two screens, the cover
  picture loaded once (no half-loaded flash), the Library keeping its scroll position, the bookmark-drift fix, and
  building the next screen (and waiting for its slot) BEFORE anything moves, so its slow first layout isn't seen.
- Deleted (git history keeps it, see commit 1ad9b1d): the full-screen stages and window keyframes, the art transform,
  the decoding labels and their strings, the "first open of the session" logic, and the label-only facts in the
  Library model (chapter title, place, synced). Code that is switched off still has to be read, built and kept
  working; deleting it keeps the app simple and the old version is one git command away.
- Frame timing on the emulator (3 opens + 3 closes): 50th/90th percentile 18/34 ms per frame; main thread median
  1.3 ms, 90th 3.8 ms (it was 3.3 ms median with the window); drawing ~15 ms per frame is the emulator's software
  graphics floor. The one big main-thread moment (~157 ms, building the Book screen) happens before the flight starts.
  To re-check on the real phone.
- Checked by screen recording: the cover reaches the pill fast and settles; on close it lands back in the deck card.
  Bookmark, audio place, speed, theme and sync map unchanged after testing.
- Tests: CoverMathTest (Mac: flight start/middle/end, corners, clamping, the ease); CoverTransitionTest (phone: the open
  flies into the pill in ~0.46 s with both slots hidden, every open takes the same time, the close flies back in ~0.42 s,
  "Remove animations" gives a crossfade).

## 2026-11-09: The eye-flow listening highlight, with Flow / Sentence / Off (design Step 26)
Decision: while listening, sentences already spoken stay in full ink; the current one gets a faint rounded tint (one
strip per line, the letters' height, 6 dp corners; the theme's tint at 34% on Paper/Sepia, 55% on Night; fades over
250 ms) with a soft ink sweep moving through it letter by letter (spoken characters full ink, those ahead 60%, a
4-character smoothstep edge); upcoming sentences at 70%. Values from the prototype's paint(). Replaces the old marks
(spoken sentence in the accent colour, past sentences dimmed).
- Styles (Aa panel, saved in the database: reader_settings.highlight_style, version 10): Flow (default); Sentence = the
  tint only (upcoming still 70%, as in the prototype); Off = plain page, the page still follows the narrator.
  "Remove animations" on: Flow shows as Sentence, and the tint appears without fading.
- Timing (sync-engine, SweepTiming, pure Kotlin, tested): each character's share of the time between this sentence's
  start and the next one's: a letter = its word's syllables / letters, space 0.15, `,` `;` `:` `—` `–` 1.1, other 0.2; a 1.6-unit
  pause after the sentence is kept out so the sweep ends before the next sentence starts. 120 ms lead (sentence and
  sweep). True word timings (Milestone 8) can replace SweepTiming without touching the drawing.
- Drawing (why it stays smooth at 3x): nothing is rebuilt per frame. Each paragraph is drawn in layers: the tint behind,
  the row's own layer (70% alpha for a row still to come; an offscreen layer only for the row being spoken), masks
  drawn over the letters with BlendMode.DstIn (keep the letters, lower their ink), and the letters themselves in their
  own layer, recorded once. The sweep position is a state read only inside the spoken row's drawing, so each frame
  repaints one row's handful of rectangles; the letters' layout and the rest of the page are untouched.
- Frame timing on the emulator while following the narrator (last 120 frames each): 1x p50/p90/p99 17.6/20.0/28.9 ms,
  app work median 1.6 ms; 1.75x 17.3/18.6/20.1 ms, 1.9 ms; 3x 17.2/18.5/19.9 ms, 1.0 ms; no frame over 33 ms at
  1.75x or 3x (one at 1x). ~17 ms is the emulator's 60 Hz frame with its software drawing. To re-check on the real phone.
- Checked: screenshots in Night (Flow) and Paper (Sentence, Off); the sweep moves on word by word; "Remove animations"
  falls back to Sentence. Place, speed, theme and sync map put back exactly after testing.
- Tests: SweepTimingTest (Mac), SyncTimeline.startAt (Mac), SettingsRepositoryTest (highlight saved), MigrationTest
  9 -> 10 (settings kept, Flow chosen).


## 10 Nov 2026 – Step 27: reaching the top bar (real-phone feedback, design v4.1)
- Decision: a single tap anywhere on the page (words included) toggles the top bar; scrolling up about 24 dp shows it,
  scrolling down hides it; it hides by itself (after 4 s) only while following the narrator, never while paused.
- Decision: tap-to-jump is removed. Long-press a sentence -> a small dark menu ("Play from here"). The menu takes a list
  of actions, so Milestone 7 adds "Narrator is here" as one more item.
- Decision: the system Back always returns to the Library with the reverse flight. An open panel or the sentence menu
  closes first; the open player sheet no longer holds Back. A Back pressed while the book is still opening waits for
  the open to land, then closes (before, it was silently dropped).
- Why: on the Redmi, a tap on a word while playing jumped the audio and swallowed the tap, and the bar hid after 3 s
  even while paused, so the back / Aa / chapters buttons were hard to reach.
- How: each paragraph uses the standard tap/long-press detector; the page keeps one for the gaps between paragraphs.
  Whichever reader claims a touch consumes it, so a tap toggles exactly once and a drag (past the touch slop) belongs to
  the list. The bar's rules live in TopBarState, shared by the screen and its test.
- Also: "Back to narrator" is now at least 48 dp tall; tools/device-test.sh only ever uses the emulator
  (ANDROID_SERIAL), so a plugged-in phone is never tested on or touched by it.
- Tests: BookGesturesTest (tap on words, tap in a gap, scroll up, long-press -> menu, 4 s hide only while following,
  48 dp menu rows) and CoverTransitionTest (Back while opening still returns to the Library).

## 10 Nov 2026 – Step 28: removing a book (real-phone feedback)
- Decision: long-press a book in the Library (deck card or shelf tile) → the shared dark menu (ui/DarkMenu, also used by
  the Book screen's sentence menu) → "Remove" → a confirmation panel (what goes, its size; the originals in Downloads
  stay) → "Removed <title> · Undo" for 5 s.
- Decision: "Remove" only hides the book. Its database rows and files are deleted when the 5 s are up, or at once if
  Reed is left (ON_STOP) or another book is removed. Why: a deleted file can't be brought back, so an Undo that works
  must come before the delete; the wait costs nothing (the space is freed 5 s later).
- Decision: the delete is written out table by table (books, audio_chapters, sync_map, synced_chapters) in one
  transaction, not left to foreign-key cascades. The app-wide settings row is not per book and stays; the book's own
  bookmark, listening place and speed are in its books row.
- Safety: a book's folder is only deleted after a ".removing" marker is written in it, and the next start finishes
  marked folders only. A folder without the marker is never deleted, so a damaged or empty database can't delete books.
  Ids that aren't a plain folder name delete nothing.
- If the book being removed is in the player: the player is stopped and emptied (its pill and notification go), and any
  sync running for it is cancelled.
- Tested: BookStorageTest (all rows and files gone, the other book and the settings untouched, size, interrupted
  removal, unmarked folders kept, odd ids), BookRemovalTest (Undo deletes nothing, delete after 5 s, a second removal,
  leaving Reed), LibraryRemoveTest (menu, panel, Cancel, Undo, 48 dp targets). On the emulator with a made-up
  "Reed Test Book" (imported, removed, Undo, removed while playing); Dawnshard checked unchanged before and after.

## 10 Nov 2026 – Step 29: testing on devices, the import guide, omnibus books, the pill's %
- Decision: Terry connects the phone only after all milestones. Until then everything is tested on the emulator
  (tools/device-test.sh), and anything only a real phone can show goes into docs/phone-checklist.md with exactly what to
  check; every step adds its own items. Milestone 9 "Phone round" installs on the Redmi without wiping data and works
  through the list. Rule: the phone is ~4× slower than the emulator, so anything that must keep up with playback has to
  run at least 4× faster than needed on the emulator, with its timings logged.
- Decision (matcher): text left over after the last audio chapter costs almost nothing to leave out (0.2 per section
  instead of up to 6). Why: before, an omnibus whose books all have "Chapter 1–5" could match the audio to book 2 just as
  cheaply as to book 1 (it did, in the new test). An audiobook covering the start of an EPUB is normal; text skipped
  before or between audio chapters keeps its full price, so the audio lands as early in the book as it fits.
- Decision (matcher): the narrator's pace is measured twice: first over everything, then again over only what the first
  pass matched. For a normal book nothing changes; for an omnibus the other books' words no longer make the narrator
  look three times too fast.
- Decision: each matched chapter now saves where its text ends (audio_chapters.epub_end, database v11; finder v4 matches
  books again once). Pages from the end of the last narrated chapter on "have no audio": they read normally, the pill
  and the sheet say "No audio for this part" (while not playing), the sentence menu says so instead of "Play from here",
  and Play carries on from where the audio is instead of jumping into a chapter that doesn't read that page.
- Checked: Dawnshard's 26 matches, sync map (3,119 rows), synced chapters, bookmark and speed are identical after its
  re-match; its audio now ends at page 29 ("Also by"), which is right.
- Import: step 2 is now the dark panel with a "?" for "Which files work" (same edition, unabridged, DRM-free, all parts,
  omnibus with Part 1's audio is fine). It opens by itself the first time (reader_settings.import_help_seen).
- The pill's percentage: Doto digits with an IBM Plex Mono % sign (Doto's own % read like "8✗").
- Also: tools/device-test.sh wakes the emulator's screen first (a sleeping screen made every Compose test fail).
- Tests: ChapterMatcherTest (omnibus, the look-alike-books tie, untitled tracks, whole-book audio), OmnibusEpubTest (a
  real made-up 3-book EPUB through the app's own reading and matching), ChapterSyncTest (no audio after the end),
  PillPercentTest, MigrationTest 10→11, SettingsRepositoryTest (help seen kept), ImportHelpTest (first time, "?",
  48 dp). On the emulator with a made-up "Reed Omnibus Test" (3 books, audio for book 1 in 3 files): book 1 matched,
  synced (67 s of audio in 1.2 s) and highlighted; book 2 showed "No audio for this part"; then removed.

## 10 Nov 2026 – Step 30: preparing chapters ahead (faster syncing)
- Measured first (emulator, Dawnshard, nothing saved, debug-only dry run `TimeSyncReceiver`):
  | chapter | audio | text | decode | align | total | × real time |
  |---|---|---|---|---|---|---|
  | Ch 14 | 8.7 min | 0.46 s | 5.7 s | 0.38 s | 6.5 s | 80× |
  | Ch 13 | 12.8 min | 0.32 s | 8.6 s | 0.33 s | 9.3 s | 83× |
  | Ch 1 | 20.1 min | 0.31 s | 13.8 s | 0.83 s | 15.0 s | 80× |
  | Ch 6 | 27.6 min | 0.30 s | 18.9 s | 1.28 s | 20.5 s | 81× |
  Decoding is ~92% of the time. The 4× rule for syncing ahead: the phone must finish a chapter before it's reached even
  at 3×, so ≥ 3× real time on the phone = ≥ 12× on the emulator. Met by far, so nothing was sped up. What made the phone
  slow was *when* syncing happened: only once you reached a chapter (a 27-minute chapter ≈ 80 s on the phone).
- Decision: chapters are prepared ahead by a queue (SyncQueue, order in the pure SyncPlan): 1. the chapter playing,
  2. a chapter you opened or jumped to while reading (not while playing: then the chapter playing decides), 3. the
  chapter after the one playing, 4. the rest in reading order from where you are, wrapping round; the book you're in
  first, then other books by when they were last used. One chapter at a time, each saved at once (one transaction).
- 1–3 run straight away in the app. 4 runs only inside a WorkManager job (PrepareSyncWorker, unique "prepare-sync",
  KEEP, battery not low), started at app start, after an import and when a book opens; if Android stops it, it's run
  again later and carries on from the next unfinished chapter. Chapters prepared ahead use low-priority threads
  (THREAD_PRIORITY_BACKGROUND) and 2 decoders instead of 4: ~45× real time on the emulator.
- Decision: the background never redoes a chapter that has a saved sync, even from another engine version (7 of
  Dawnshard's chapters were saved by an uncommitted engine 5 experiment); only a chapter you play or open is redone
  when its sync is out of date (as before).
- While the chapter playing has no sync yet the pill says "Ch 7 · PREPARING SYNC" (mono caps label, changes only with
  the status) and the page follows at chapter level; when it arrives the page glides (animateScrollToItem) instead of
  jumping, and the first highlight fades in over 300 ms.
- Developer screen: a live readout (predicted position, highlighted sentence + start, gap, lead, output, Android's
  reported output latency via the hidden AudioManager.getOutputLatency, underruns). AudioOutputMonitor logs
  "Output: …, reported latency N ms" (tag AudioOutput) on every change; PlaybackService logs audio underruns (tag
  PlaybackSmoothness).
- Checked on the emulator: Dawnshard's 14 missing chapters synced in the background without playing (bookmark, speed and
  the 10 old chapters identical); with Reed behind the Home button it kept going; after swiping Reed away, Android put
  the job back but hadn't run it 15 minutes later (it carries on when Reed is opened; the phone round checks MIUI).
  Low battery (emulated): nothing ahead, only the chapter playing + the next. A made-up "Reed Sync Test" (6 × 1 min):
  jump to an unsynced chapter → front of the queue, ready in ~1 s, "PREPARING SYNC" then a glide (screenshots).
  Smoothness: 0 audio underruns in 5 runs with and without syncing; janky frames 2.6–4.5 % without, 2.7–8.6 % with,
  worst frames 19–32 ms in both (emulator noise). Note: a dry run with Reed merely in the background (no job) is
  throttled by Android to ~18×; the job itself isn't.
- Tests: SyncPlanTest, SyncQueueTest (once each, never redone, stop keeps finished chapters, jump goes first, book order,
  removed book), SyncTimingsTest, PreparingLineTest, SyncArrivesTest, DevLiveTest, AudioOutputTest, SyncStoreTest
  (syncedChapters), PlayerPillTest (PREPARING SYNC in the pill and sheet).

## 10 Nov 2026 – Step 31: sync choices
- Decision: two modes per book, Automatic (default; what Step 30 does) and "I'll pick" (only chapters you open or pick).
  In both, the chapter you're reading and the next one while listening are prepared straight away. Asked once, after
  the import's last step of the first import since this update; the answer is the default for new books (and the book
  just imported); Back or a tap outside count as Done. Database v12: books.prepare_mode (existing books AUTOMATIC),
  reader_settings.prepare_mode / prepare_asked / only_while_charging / pause_below_20, table prepare_requests (chapters
  picked with "Prepare…" or asked to re-sync; deleted when saved).
- Battery switches apply to preparing ahead only. "Only while charging" = WorkManager's charging constraint. "Pause below
  20%" = WorkManager's battery-not-low constraint (Android's own level, ~15%) plus Reed's own check of 20% before every
  chapter (PrepareRules); my reading of the spec: it doesn't pause while charging. Held back by the 20% rule, the job
  returns retry (looks again within 15 minutes).
- Found while testing: WorkManager never runs a job waiting for "retry later" early, so a "Prepare…" tapped after a
  low-battery pause would have waited up to 15 minutes even on a full battery. Now every request replaces a job that is
  only waiting (a running one is left alone; the constraints still apply).
- Re-sync: the chapter is synced again with force; the old sync stays in use until the new one is saved (one
  transaction), and the pill doesn't say PREPARING SYNC meanwhile.
- The estimate ("~2 min"): this phone's speed = the median of audio length ÷ (measuring + aligning time) over the 12 most
  recently synced chapters (saved with every chapter since Step 19); no measurements yet → 10×. Time = chosen chapters'
  audio ÷ speed + 0.5 s each, rounded up to minutes.
- Settings: the Reed glyph circle opens a dark panel ("Preparing books": default mode, the two switches). Shared dark
  controls (ui/DarkControls.kt); the Aa panel's segmented control now uses it. The long-press menu got a lighter surface
  with an edge when it opens over a dark panel (it disappeared into it).
- Checked on the emulator (test book only): ask-once → "I'll pick" → nothing prepared ahead; playing prepared only the
  chapter playing and the next; "Prepare…" → Next 3 prepared exactly those 3 in ~3 s ("under 1 min"); switching the book
  to Automatic at 18% battery: "waits for the battery to be above 20%", while jumping to an unready chapter still
  prepared it at once; at 50% the waiting re-sync ran; "Only while charging" unplugged: waited, `ac 1`: ran within
  seconds. Dawnshard's bookmark, speed and all 24 synced chapters identical before and after.
- Open: once, right after installing an update while a book was open, the Library came back drawn blank (the screen
  tree was there). Not reproduced in five tries (process killed with a book / panel open, update with a book open).


## 10 Nov 2026 – Step 32: selection, the one long-press menu, bookmarks (design v4.3)
- Decision: one long-press for everything. It selects the word under the finger (our own renderer draws the tint, accent
  20% / 26% in Night) with two teardrop handles (48 dp to touch; dragging moves that end word by word, across
  paragraphs, scrolling slowly near the edges; the ends never cross) and one dark menu above the selection (below it
  when the top bar is in the way). It replaces Step 27's long-press "Play from here" menu. A tap elsewhere closes it
  (without toggling the top bar); Back closes it; while listening it stops following ("Back to narrator").
- The menu's Define / Highlight / Note (Steps 33–34) and "Narrator is here" (Milestone 7) are in the code as hidden slots
  (constants in BookScreen.kt), switched on by the steps that build them.
- Bookmarks: database v13 = a new table `bookmarks` (book, spine page, sentence, created time; one per sentence; the
  migration only adds it, so every book, sync and setting is kept). Removing a book removes its bookmarks (in the same
  all-or-nothing delete as its other rows). The ribbon (10×17 dp, notched) sits in the right margin by the sentence's
  first line. Added from the menu, from an icon-only ribbon chip at the end of the player sheet's chips (the Book screen;
  bookmarks the narrator's sentence) and from a Bookmark button in the media notification and lock screen (a Media3
  custom command, allowed for the notification's controller; the sleep commands stay Reed-only).
- One helper (audio/NarratorSentence.kt) turns an audio place into the sentence spoken there and back; the player, the
  Library's numbers and the service all use it.
- The toast ("Bookmarked · Ch 2 · 42:34 · Undo", "Bookmark removed · Undo") shows 2.8 s above the player, or above the
  sheet when it's open, and over panels. The store announces every add and remove, so a bookmark made in the
  notification also shows the toast when the book is open. Undo is quiet (no second toast) and keeps the original time.
  Chapter numbers in the toast and the Bookmarks tab are the pill's ("Ch 2" for "Chapter 2"), not the audio file's
  place in the list (which counted the opening credits: "Ch 6").
- Chapters panel: tabs Chapters · Bookmarks · Highlights (Highlights empty until Step 33). A bookmark row jumps the page
  to the sentence and, if this book is in the player, the audio to its start. The segmented controls are now 56 dp tall
  so each option is 48 dp to touch (they were 44).
- The Aa panel's "Highlight" row is now "Narrator". Checked: while paused nothing pulls the page back to the narrator
  (both follow effects need playing; 30 s paused after scrolling away: identical screenshots; a text-size change kept
  the top sentence, not the narrator's).
- Found: the blank screen (Step 31's open issue) is Android's splash window left on top of Reed's screen (seen in the
  window list: "Splash Screen com.trnzdeus.reed" above MainActivity), after an update installed while Reed was on screen.
  Reed was drawn underneath; restarting Reed cleared it. Not reproduced on demand afterwards. As a precaution,
  tools/device-test.sh now goes to the home screen before installing. If it ever happens on the phone: note what came
  just before, and `adb shell dumpsys window windows | grep Splash`.
- Checked on the emulator, in Dawnshard (bookmarks only, removed afterwards): selection and handle dragging, Bookmark /
  Unmark / Undo, the ribbon, the sheet chip, the notification and lock-screen buttons (each saved the narrator's
  sentence), the Bookmarks tab (jump, ×, empty state). Sync rows, reading place 9|75 and speed identical; the listening
  place, moved by playing, was put back through the app to 35:53.36 (it was 35:53.70).
- Still to look at: a bookmark jump puts the sentence's first line at the very top, under the top bar (the same place
  opening a book uses, which the saved position depends on).

## 11 Nov 2026 – Step 33: highlights and notes (design v4.3.1, the "Marker" look)
- Decision: highlights are saved as TEXT places, never screen places: each end is a sentence ID plus a character offset
  inside that sentence (the end not included). Database v14 = a new table `highlights` (both ends, the note, created and
  changed times); the migration only adds it, so books, sync, settings and bookmarks are kept. Removing a book removes
  its highlights (in the same all-or-nothing delete).
- Drawing: our renderer turns a highlight into "row, offset" only while drawing (HighlightMath), then the marker wash
  covers 55–94% of each line's height from the first to the last character on that line, spaces included, at the
  accent's 16% (Paper, Sepia) / 22% (Night). It's painted behind the text, above the narrator's tint, outside the row's
  ink layers, and cached per layout, so the sweep's frames don't rebuild it. A note adds a small accent dot after the
  last letter.
- Merging: a new highlight swallows every highlight it overlaps or touches (only spaces or a paragraph break between;
  a picture or other words between keep them apart); their notes are kept, joined with a blank line. All changes go
  through one call that removes and adds in one transaction, which also makes Undo exact (same ids, times, notes).
- Taps: a single tap on a highlight opens its menu (Note / Edit note · Remove · Play from here) instead of showing or
  hiding the top bar; elsewhere a tap works as before. The menu shows the highlight's words without handles.
- Note panel: rises above the keyboard (the panel pads by the keyboard's height; MainActivity uses adjustResize); the
  text box takes the keyboard at once. Save with an empty note keeps just the highlight; Back or a tap outside closes
  without saving the edit. Toasts with Undo: "Highlighted", "Note saved", "Highlight removed".
- Checked on the emulator in Dawnshard (test highlights only, all removed): a highlight across two paragraphs; two
  touching highlights became one; the empty-note Save; tap → Remove → Undo (the same row back); a highlight over the
  sentence being read (the tint and sweep show through); text size 18 → bigger: the highlights stayed on the same
  words, re-wrapped. Smoothness at 3× while following, 20 s each: through highlighted text 1,105 frames, 6.5% janky;
  plain text 1,124 frames, 5.0% (the same within the emulator's noise). Sync rows, bookmarks (0), reading place 10|226,
  speed 1.75, text size and theme as before; the listening place, moved by playing, put back through the app to
  1:00:28.998 (it was 1:00:29.542).

## 11 Nov 2026 – Step 34: the built-in dictionary (word card)
- Decision: an offline dictionary built on the Mac and shipped inside the app; Reed never downloads anything for it.
  Sources and licences:
  - Open English WordNet, 2025 edition (github.com/globalwordnet/english-wordnet), licence CC BY 4.0
    (creativecommons.org/licenses/by/4.0): single-word headwords, their irregular forms, part of speech, up to three
    short definitions per word.
  - The CMU Pronouncing Dictionary (github.com/cmusphinx/cmudict), BSD-style licence (Carnegie Mellon University):
    ARPAbet phonemes, the first pronunciation per word, kept for Milestone 8's phoneme estimates too.
  Credit, as both licences ask: in the word card and the Settings panel; licence texts in app/src/main/assets/licenses.
- tools/build-dictionary.py downloads both (the latest OEWN release via GitHub's releases API; raw files in
  tools/dictionary-src/, git-ignored) and builds data/src/main/assets/dictionary/dictionary.db (+ version.txt, its
  fingerprint): 74,025 headwords, 72,924 definitions (each stored once), 4,447 irregular forms, 125,923
  pronunciations. 12.8 MB; 5.6 MB inside the APK (zipped), so the download grows by ~5.6 MB; on the phone ~18.4 MB in
  all (the APK's copy + the database copied out once per version into no-backup storage, because SQLite can't read it
  inside the APK).
- Sense order (WordNet has no word frequencies): ordinary meanings before capitalised ones ("light" before the Quakers'
  "Light"); one sense of each part of speech first, nouns first unless another part of speech has 5× the senses ("see":
  verb first).
- Base forms (WordNet's own "morphy" method, :epub BaseForm): tidy the word; a headword stays itself, unless it's only
  an adjective made from another word ("warped" → warp, "older" → old); else WordNet's irregular forms ("mice" →
  mouse); else endings come off by rules (nouns, verbs, adjectives; doubled letters undone) until a real headword is
  left. A word none of that finds (e.g. "spren") keeps its own form and is "not in the dictionary".
- Pronunciation spelling (:epub PronunciationSpelling): CMUdict's sounds → syllables (each vowel a syllable; the
  consonants between go to the next syllable as far as English lets a syllable start) → letters from a fixed table →
  the main-stress syllable in capitals ("secret" → SEE-krut).
- Word index: database v15 (word_index + word_index_done; the migration only adds them; removing a book removes them).
  Every word of a book by base form, built on the phone after an import and once for books already there (Dawnshard:
  56,182 words in ~0.6–1 s, at background priority). "In this book" is one indexed query.
- Narrator chip: the word's time inside its sentence uses the eye-flow's own estimate (SweepTiming, now also the other
  way: character → time); the clip runs 0.25 s before to 0.25 s after the word plus Android's reported output latency,
  in audio time at the current speed. The service plays it and puts the player back exactly (same file and position,
  playing or paused; another book reloaded at its place; or empty), and saves nothing meanwhile; the screens neither
  follow nor save while it plays. Checked: the Dawnshard clip of "secrets" was heard as "secrets." by the Whisper ear
  check; reading and listening places unchanged; while the test book played, it went back to the same ms and played on.
  A chapter not synced yet: the chip says "Preparing…" and that chapter goes first in the queue (test book: ready 1.3 s
  later).
- Speed (emulator, debug build): the dictionary lookup takes 1–40 ms. The card's time is mostly the screen's: two
  changes helped (the card has its own small piece of state, so opening it doesn't rebuild the whole Book screen; for
  Define the menu is moved off the screen and removed after the card opens, because removing its window took a frame
  of ~100 ms). Before the emulator crash below: card on screen 122–191 ms, mentions 130–244 ms (target 150 / 300 ms;
  the card's target was met in some runs, not all). After the restart the emulator was short of memory (≈1 GB in swap)
  and much slower: card 200–480 ms, mentions 210–485 ms. Phone check added; to be re-timed on a fresh emulator.
- Incident: the emulator crashed during timing; on restart Android found Reed's newly installed app file damaged and
  deleted it ("Deleting invalid package"), keeping Reed's data. Reinstalling the same build as an update (adb install
  -r, with Terry's yes) brought everything back: same first install, every row and book file identical. Since then
  tools/device-test.sh keeps its newest three database backups in ~/.reed-backups (it used to delete its backup after
  a good run).

## 11 Nov 2026 – Step 34b: re-timing the word card; prefetch and an immediate panel
- A "benchmark" build type: built like a release (R8 shrinks and optimises it; not debuggable; 10.6 MB instead of the
  debug build's 26.5 MB) and installed as a separate app, "Reed Bench" (package com.trnzdeus.reed.bench, own data),
  so speed can be measured as a user would feel it without touching the real Reed. Signed with the debug key; never
  published. Uninstalled after timing (only after checking the name ends in .bench). No R8 keep rules were needed.
- Prefetch: as soon as one word is selected (and the handles have been still for 120 ms) the word is looked up and its
  mentions fetched in the background (~50–160 ms), so Define finds them ready. A new selection cancels the old one;
  the answer is only used for the same word at the same place. Found while testing: the background watcher held on to
  the page as it was when the book opened (before the text had loaded), so it never prefetched; the page is now passed
  in as a value.
- The panel now opens on the very next frame after Define; if the words aren't ready, it shows the word itself and
  fades the card in (it keeps a minimum height so the sliding panel doesn't change size).
- Measured (emulator cold-booted, Gradle daemons stopped; the Mac had 7 GB in swap, the emulator 1.6–1.9 GB free):
  Step 34 code in the benchmark build, "he": card median 326 ms, mentions 362 ms. Step 34b, "he" / "beards" /
  "Urithiru", 10 timed runs each: everything arrives on the panel's first frame, median 312 / 304 / 288 ms (fastest
  156, slowest 386). Mentions now meet the 300 ms target in typical runs except "he" (312 ms); the card's 150 ms target
  isn't met.
- Where the time goes (Android's per-frame breakdown): the dictionary answers in 1–80 ms; the slow part is the frame
  that first draws a panel. Opening the Aa panel (no dictionary at all) costs 95–316 ms of the app's own work in that
  frame too; once, the emulator's graphics took 242 ms more. Options (not done, Terry to choose): a Baseline Profile
  (Android compiles the open-a-panel code ahead of time), composing the card once out of sight when a book opens, or a
  lighter first frame; re-timing on the Redmi decides whether any are needed.

## 12 Nov 2026 – Step 34c: the Book screen's panels kept built
- Decision: the word card, Aa, Chapters and Note panels stay built (composed and laid out) while a book is open, hidden
  instead of thrown away (`Panel(keepBuilt = true)`): not drawn (alpha 0, below the screen), no scrim, untouchable,
  invisible to TalkBack (`clearAndSetSemantics`). Opening one only shows it. The word card is built with an empty card
  before any word is chosen, and with the real card as soon as the background lookup (Step 34b) has the word.
- So hidden panels do no work: what changes while playing is read only while the panel is open (Chapters: the
  listening position, read once without being watched; the preparing progress, frozen while closed; word card: the
  Narrator clip state and its "put this chapter first" effect; Note: the keyboard focus, and its text box is disabled
  while hidden). Checked in the benchmark build: 2 minutes of following at 3× with all four hidden: 0 rebuilds of a
  hidden panel (a temporary counter, now removed), 1.9% late frames.
- Measured (Reed Bench, cold-booted emulator, Mac swapping 5–6 GB, Terry chose to time anyway): see the phone
  checklist. Aa now opens in 113–284 ms (Step 34b: 95–316 ms of work in its first frame); the word card "he" median
  222 ms (34b: 312 ms). The rest is showing a panel on this emulator (the scrim, the slide's first frame).
- Not done: a Baseline Profile; it's in Milestone 8 (best made once the screens are final).
- Each opening is logged (tag PanelTiming): "‹panel› on screen X ms after opening (first time / again)".

## 13 Nov 2026 – Step 35: the sync offset ("Timing")
- Finding: Media3 (1.11.1) already allows for the audio output delay Android reports. `player.currentPosition` comes
  from `AudioTrack.getTimestamp()` (which sample is coming out of the speaker, and when); before timestamps arrive it
  uses the playback head minus `AudioTrack.getLatency()`. On the emulator the position started moving only when the
  sound came out (logged, tag Timing: "Sound started coming out 472 ms after play … Android reports 91 ms output
  latency"). Decision: never add the reported latency again.
- So the Narrator chip's clip (Step 34) no longer adds the reported latency to the end of the word (it counted it
  twice); it keeps its 0.25 s margins. Adding latency twice is the likely cause of the highlight drifting once with
  Bluetooth.
- Timing: an offset the user sets in Aa (−400…+400 ms, 10 ms steps). The highlight is drawn at
  position + lead − offset, so "Later" (+) shows it later. It's animated (150 ms) so moving it never jumps, and it
  doesn't touch playback, the sync map, saved places, bookmarks, highlights or the Narrator clip. The saved reading
  place still comes from the un-offset position.
- Saved per kind of output ("speaker", "wired" (also USB), "bluetooth") in a new table `output_offsets` (database v16,
  nothing else changed). A missing kind is 0. Step 36 will add per-earphone keys to the same table.
- Developer screen: "Simulate Bluetooth" (debug builds, memory only) pretends the sound reaches the ears 200 ms late
  and switches the output to Bluetooth; Timing +200 corrects it (checked on the emulator).

## 13 Nov 2026 – A second test phone: Samsung Galaxy Z Fold8
- Decision: the phone round (Milestone 9) tests on two phones: the Redmi Note 9 Pro Max and a Samsung Galaxy Z Fold8
  (Android 17 / One UI 9; 5.5" 10:16 cover screen, 7.6" 4:3 inside screen). Each keeps its own library.
- Why: the Redmi stays the speed baseline for the 4× rule (it's the slower phone); the Fold8 covers what the Redmi
  can't: big-screen layouts, folding and unfolding, tabletop posture, split screen, and Samsung's own behaviour
  (battery limits, keyboard).
- Big screens and foldables become part of Milestone 8's polish, mockup first, tested on Android Studio's foldable
  emulator with a Fold8-like profile. Android 17 ignores orientation and resizability limits on screens 600 dp and wider
  (no opt-out), so every screen must work at any size and orientation.
- Any native library added later (e.g. speech models) must support 16 KB memory pages.

## 13 Nov 2026 – Step 36: earphone profiles
- Decision: one Timing value per audio output ("profile"): the phone speaker, wired (USB counts as wired), and each
  Bluetooth device. Applied the moment its output connects; the highlight glides to it (250 ms), playback untouched.
  A new device starts at 0 on top of what Media3 already corrects (Step 35).
- Identity: a Bluetooth device is recognised by its address (stays the same when it reconnects). LE Audio earbuds can
  show either bud's address, so with no profile for an address, a single saved Bluetooth profile with the same name is
  used. The current output is read with `getAudioDevicesForAttributes` (Android 13+: where media actually goes).
- Least permission: only BLUETOOTH_CONNECT ("Nearby devices"), no scanning or location. Android hides Bluetooth
  addresses from apps without it ("XX:XX:XX:XX:12:34"), so Reed asks only when the address it sees is hidden, after a
  dark explainer panel, once. "Not now" or "Don't allow": all Bluetooth devices share one "Bluetooth" profile.
- Database v17: `output_offsets` renamed to `output_profiles` (+ name, last_used_at), so Step 35's values stayed where
  they were; + reader_settings.asked_bluetooth.
- Toast "Using sync profile · NAME" when the output changes while a book is open, or playback starts on a different
  output than last time. Settings → Earphones lists the profiles; × forgets one (speaker and wired stay).
- Testing: pretend earphones in debug builds ("Sim Buds A" +200 ms, "Sim Buds B" +120 ms), from the developer screen
  or `adb shell am broadcast -n com.trnzdeus.reed/.dev.SimBudsReceiver --es buds A|B|none` (switches without leaving
  the book).

## 13 Nov 2026 – Step 37: "Match the pulse" instead of tapping along
- Decision: the quick timing check for an output shows a cream dot pulsing every 0.8 s while a soft click plays through
  that output; you drag Timing until they happen together, and Save stores it in the output's profile. It replaces the
  planned tap-along calibration.
- Why: it compares the eye and the ear directly, the same comparison as highlight vs voice. Tapping along adds your own
  finger's reaction and the touchscreen's delay (both vary tap to tap) and still has to be turned into a highlight offset.
- Same clock, same shift: the clicks play through the book's own player (it's lent to the click track, the book paused,
  nothing saved, and put back exactly: file, position, speed, playing or paused). The dot is timed from the player's
  position of the click track and shifted by Timing exactly like the highlight (`Timing.displayAt`), without the eye-flow
  lead. So the value that matches pulse and click matches highlight and voice. Measured on the emulator with Sim Buds A
  (+200 ms): at 0 the dot peaked 200 ms before the click; at +200, on it (logged, tag Timing, "Pulse: …").
- The click is made in the app (ClickTrack): 60 s of 44.1 kHz mono WAV in the cache, one 20 ms 1.4 kHz tone with a soft
  envelope (about −16 dBFS) every 800 ms; 75 whole beats, so looping keeps the beat. The dot is brightest exactly on the
  click (a 60 ms swell before, a soft fade after); with "Remove animations" it simply turns on and off.

## 13 Nov 2026 – Step 38: "Narrator is here" (corrections as anchors)
- Decision: a long-press menu item saves a permanent correction ("landmark": the narrator was inside this sentence at
  this audio time) and re-aligns only the stretch around it. Table `landmarks` (database v18): book, chapter (spine
  page), sentence, audio_ms, source ("user"; Milestone 8's automatic landmarks will be "auto" in the same table),
  created_at, plus what Undo needs: the rows it changed as they were, older corrections it replaced, and the chapter's
  sync time (if the chapter is re-synced since, Undo only removes the correction).
- The moment: what was being heard when the finger went down (the long-press fires a fixed time later, so that time is
  taken back off the predicted position), with Timing applied and without the eye lead. Not the menu tap.
- The engine (:sync-engine, `PauseRhythmAligner.align(..., anchors, preferences)`): an anchor's sentence must contain
  its moment, with 1 s of slack as a hard limit; inside the slack, straying costs 8 per second (about a clearly wrong
  pause), so "contains the moment" wins unless the pauses clearly disagree. Anchored starts can't be hidden in a block
  said in one breath. With no anchors nothing changes: engine version stays 4, Experiment 1's test is unchanged.
- The stretch: between the nearest other corrections or the chapter's edges, at most 3 min each way; only that audio is
  decoded (3–4 s on the emulator for 3–5 min). "Least change": every other sentence of the stretch except the corrected
  one's neighbours prefers its old start (2 per second beyond 150 ms), and past where old and new agree again the old
  starts stay. Without that, one correction moved a slip further along the chapter (measured: 3 right sentences
  became 3 s early).
- Newest wins: a correction that contradicts an older one's order removes it (Undo brings it back). Re-syncing a chapter
  (and an engine-version redo, and "Sync again") keeps every correction as an anchor (dry run on Dawnshard's audio
  chapter 6: "Correction in 10:289 … (kept)").
- Too far: more than 3 min of audio from the sentence → nothing changes, "That's far from the narrator · use Play from
  here".
- Measured on Dawnshard (tools/earcheck, `SENTENCES=` stretches, RESYNC=false, ~50 sentences around each of 3 misses
  > 0.5 s, corrections placed as a listener would: during the sentence actually heard):
  | | before | after |
  |---|---|---|
  | correct / recognised | 89 / 100 | 93 / 101 |
  | misses > 0.5 s | 11 | 8 |
  | 9:269 | 1,340 ms early | 80 ms |
  | 15:196 | 2,890 ms early | moved +2,900 ms (= the measured true start ±10 ms; not recognised by Whisper after) |
  | 22:329 | 1,919 ms early | 11 ms |
  No sentence that was correct got worse; only 6 sync rows changed in the whole book. All 3 then undone ("Clear my
  corrections"): the sync map is byte-identical to before (fingerprint checked).
- A correction fixes where it's made; a run of several wrong sentences may need one correction per wrong spot. Note
  for the ear check: when Reed's start is early, the listener hears the previous sentence while the highlight is
  already on the next, so the correction goes on the sentence they hear, not the highlighted one.

## 13 Nov 2026 – Step 39: chapters of one audio file without markers
- Decision: the third chapter adapter (CLAUDE.md Step 1). The book's read-aloud sections come from the EPUB
  (`SingleFileChapters.narrated`: no known extras, no short page named like the book, nothing after the story from the
  first extra on). Boundary i = where section i starts; before boundary 0 the opening credits, after the last the
  closing credits (audio-only chapters, as with the M4B).
- Guesses: by word share between the nearest found boundaries, or the file's edges (a short intro, short credits)
  where nothing is found on that side; never a pace carried far from where it was measured (Dawnshard's pace varies
  ~20% per chapter). Uncertainty ±12% of the stretch to the nearest found boundary, +30 s when leaning on an edge.
- A break: a pause scored by its length against this narrator's typical pause (log) minus how unlikely its distance is;
  only "clear" pauses count (≥ 2 s and ≥ 3× typical), a pause already used can't be used again. Listening in stages:
  ±45 s, ±90 s, 2.5 σ (≤ 4 min), wider (≤ 8 min; a merely long pause then); a narrow listen is trusted only for an
  unmistakable break (≥ 3.5 s, or ≥ 80% of the breaks found so far) that the usual rule picks too; a wider try only
  decodes the new sides. The chapter starts 0.75 s before the voice.
- Lazy: estimated chapters at once (the Library, player and Chapters panel work straight away); `ChapterRefiner`
  finds a chapter's two breaks right before it's synced, so the queue's order applies (the chapter opened, the next,
  the rest in the background under the battery switches). `audio_chapters.start_found` (database v19). Books whose
  chapter list was saved empty before (a one-file book) are looked at again; FINDER_VERSION unchanged, so no other
  book's chapters are redone.
- MP3s get a frame index (`Mp3Index`, saved next to the file): exact counted time, Xing frame not counted (as Media3),
  any second decodable at once; windows split into 20 s parts. Measured: see docs/results-single-mp3.md.

## 13 Nov 2026 – Step 39b: a silence map from the MP3's frames, candidates first
- **Decision:** the one-time frame scan also records quiet stretches: VBR by frame size (silence = the smallest
  frames), CBR by the first channel's global gain (≥ 33 below the file's median). Each break tries the best 3 nearby
  candidates, confirmed by decoding 5 s round each; Step 39's window search is the fallback. First guesses are snapped
  to candidates at import. Opening a chapter cancels background work first (the search is now cancellable) and finds
  its two breaks in parallel, one decoder each. Play starts at once at the best guess; confirmation only changes the
  chapter times.
- **Why:** Step 39 took 4–16 s per chapter on the emulator (up to a minute on the Redmi). Now 0.23–0.37 s, 3 min of
  audio decoded per book instead of 64, accuracy as good or better (median 22 / 16 ms). Sound-data size
  (part2_3_length) was measured and doesn't mark silence in CBR files, so it isn't used.

## 15 Nov 2026 – Step 39c: a second regression book (Jekyll & Hyde, Gutenberg + LibriVox)
- **Decision:** The Strange Case of Dr Jekyll and Mr Hyde (Gutenberg #43 + Kristin Hughes's solo LibriVox reading, ten
  MP3s, one per chapter; also joined into one CBR MP3) is the second test book. Every aligner or chapter-finder change
  is judged on both books (`RealBookAlignmentTest`, `RealBookChaptersTest`, `Mp3IndexTest`; Mac only).
- **Fixes it showed (all general):** Gutenberg's notice outside its START/END lines isn't counted as read-aloud words;
  a frame with no sound data is silent whatever its gain (LAME stores digital silence with the top gain); MPEG-2 frames
  give their gain too; at the book's edges a weak pause is never taken (no clear break = no credits, chapter 1 at 0:00,
  decided without decoding when the silence map has no candidate); a chapter that starts its own file may begin with an
  intro (60 s window); empty credits aren't listed or counted; title tags lose escaping backslashes.
- **Found, not fixed:** sentence sync is 64% within 0.5 s on this narrator (Dawnshard 93–95%): she runs sentences
  together and pauses at commas. Left for a dedicated aligner step, so it isn't tuned to one book again.
- **Why:** an engine tuned on one book learns that book's habits. The second book broke four assumptions in one day
  (Gutenberg pages, digital silence, intros in every file, a narrator's pause habits).

## 15 Nov 2026 – Step 40: sentence and word lengths from phonemes (engine v6)
- **Decision:** how long a word takes to say = the sum of its sounds (CMUdict phonemes from the built-in dictionary:
  stressed vowels longest, unstressed and schwa short, a few consonant classes), scaled so a unit still means about a
  syllable; unknown words sounded out from their letters; numbers as before; 0.9 units per , ; : — –. Used for the
  aligner's sentence lengths AND the sweep / Narrator chip inside a sentence. :sync-engine stays pure (`Pronunciations`
  interface; the app fills it with one batched query per chapter, the Mac tests from CMUdict read like the app's).
- **Judged fairly:** tuned only on Dawnshard's tuning set (486 sentences); judged on a 462-sentence held-out ear check
  (three fresh samples, tuning sentences removed) and Jekyll & Hyde (never used for tuning). Sentence starts: Jekyll
  64.1% → 72.6% within 0.5 s, Dawnshard held-out 95.0% → 94.2% (4 sentences, under the 1-point "hurts" line). Sweep:
  word starts closer on both (shape 106 → 98 ms and 204 → 193 ms). Details: docs/results-phonemes.md.
- **Engine version 6, not 5:** an uncommitted engine-5 experiment (6 Nov) left six Dawnshard chapters marked 5; with 5
  they'd count as up to date.
- **Re-preparing:** changes Step 30's rule "the background never redoes a saved chapter". In Automatic mode older
  engines' chapters are now redone last in the background (after all unsynced chapters), as re-syncs (old timings used until the new ones are saved), under the same battery switches; "I'll pick" never does
  it by itself. Corrections ("Narrator is here") are kept as anchors.
- **Why:** syllables treat "strength" and "a" alike. A narrator whose pauses don't mark sentence ends (Jekyll) makes the
  aligner lean on lengths, so better lengths matter most there.

## 15 Nov 2026 – Step 40b: why Jekyll & Hyde syncs worse (diagnosis only)
- **Found:** the narrator pauses at semicolons and colons almost like at full stops (median 455 ms); in long sentences
  the aligner takes them for sentence starts and loses its place for 3–8 sentences (126 of 181 misses; 88 of those land
  right after a clause mark). Not the recording, the pace or the sentence splitter (no wrong splits). 11 "misses" are
  truth errors. Dawnshard has two narrators (Kate Reading, Michael Kramer), not one.
- **Decision:** a sealed third book, The Call of the Wild (Tom Crawford, LibriVox), judged once after the fixes.
  Proposed general fixes (Terry to choose): clause pieces at ; and :, then per-chapter pause learning. Rule:
  Dawnshard's held-out set may not drop more than 1 point; choices are made on Dawnshard's tuning set only.

## 15 Nov 2026 – Step 40c: a fair answer key, clause pieces, file-start titles (engine v7)
- **D, answer key:** Jekyll's truth re-measured for every sentence it could find (1,074 of 1,123) with the ear check's
  own method (tools/earcheck/transcript_truth.py), no calibration. A tool bug that dropped most dialogue (an opening
  quote glued the next word onto the previous one) was fixed. New engine v6 baseline: 79.1%.
- **A, clause pieces:** each clause after "; " or ": " is aligned as a piece of its own, judged exactly like a sentence
  (no new setting, so nothing tuned to Jekyll). Sentence IDs unchanged; clause starts stored in `sync_clauses` (DB v20),
  used as sweep / Narrator chip anchors, kept through corrections and Undo (in the existing Undo text). Jekyll +11.6
  points, Dawnshard unchanged.
- **C, titles at a file's start:** with an intro window, a title opening the chapter no longer decides where the text
  starts (+0.7 points). Rejected: judging the first sound like an ordinary pause (no effect); a penalty for long pauses
  inside a sentence (Dawnshard's tuning set couldn't choose its weight, so it would have been tuned on Jekyll).
- **Result:** Jekyll 91.5% (target 85%), Dawnshard held-out 94.2%, word timing better on Jekyll and within 2 ms on
  Dawnshard. Kept as engine v7; books re-prepare in the background as before.

## 15 Nov 2026 – Step 41: narrator learning (engine v8)
- **First, fair keys:** Dawnshard's tuning and held-out ear-check keys re-measured with the fixed tool (the opening-quote
  bug had dropped dialogue): 486 → 558 and 462 → 544 sentences. v7 on today's keys: 95.9% / 95.4%, Jekyll 91.5%.
- **Decision:** after a chapter is aligned, learn its narrator's habits (pauses after sentences, paragraphs, clauses
  and commas; pace) from confident sentences only, blend them with the book's other chapters (w = 0.5, chosen on
  Dawnshard's tuning set: 0.5 and 0.75 tied, the middle value by the rule set in advance) and align once more. The tuned
  expectations are scaled by the narrator's pauses relative to Dawnshard's (measured once), so a Dawnshard-like narrator
  is unchanged. Habits are saved per chapter (`narrator_habits`, DB v21); corrections re-align with the same expectations.
- **Why:** Jekyll 91.5% → 93.4%, Dawnshard held-out 95.4% → 95.6%, word timing within 1 ms or better (all pass/fail
  rules met). Dawnshard's tuning set dips 0.7 points: its narrators already match the tuned expectations. Learning tells
  Dawnshard's two narrators apart (Michael Kramer pauses 50–150 ms at commas, Kate Reading 230–460 ms).
- **Confident sentences only:** a wrongly placed sentence measures wrong pauses; learning from it would push the next
  pass further off. Near corrections, in merged or skipped stretches, or of an unexpected length, sentences don't teach.

## 15 Nov 2026 – Step 41b: the final exam on the sealed third book
- **Result:** engine v8 on The Call of the Wild (never seen): 68.6% of sentence starts within 0.5 s (bar: pass ≥ 90%,
  acceptable ≥ 85%); all 7 chapters found; LibriVox notices skipped; one-file breaks all inside the text-less stretch
  (median 1.5 s from the join). The app's own sync agrees (69.0%).
- **Why:** both earlier books were muted between phrases (digital silence); this recording has room noise. The 50 ms
  minimum pause and the quiet threshold then catch dips inside speech (69 pauses per minute vs ~26), and narrator
  learning learns those fake short pauses (it lowered this book from 72.2% to 68.6%).
- **Decision:** per the rule, nothing was changed; docs/diagnosis-third-book.md proposes general fixes (a minimum
  pause suited to the recording's noise, learning only from real pauses, a noise-aware threshold). Estimated: a 80 ms
  minimum → ~91% here with Dawnshard unchanged, but that was seen on the exam book, so it must be chosen by principle on
  Dawnshard's tuning set and judged on a new, fourth sealed book. Chapter-finding checks for this book were added; no
  sentence-start floor (it would lock in an overfitted score).

## 15 Nov 2026 – Step 41c: pauses that work with room noise (engine v9)
- **First:** a fourth book was sealed before any change: A Christmas Carol (Gutenberg #46 + Jeff Robinson's solo LibriVox
  reading), chosen only from 20 s of one file (room noise at −56 dB, a 131 Hz voice). Not to be touched until judged.
- **Decision:** the pause finder follows the recording instead of fixed numbers.
  - (a) In a recording with room noise, quiet also means within 6 dB of the chapter's measured noise floor (its 5th
    percentile); a recording muted to digital silence (≤ −90 dB) keeps the old rule.
  - (b) The shortest pause is the chapter's own split between short gaps and real pauses (Otsu's method on the quiet
    runs' lengths), kept within 50–120 ms.
  - (c) Narrator learning learns from real pauses only.
- **How chosen:** the 6 dB margin, the noise floor and "muted" by principle; Otsu's cut from the recording; the 120 ms
  limit is only a safety rail (a 200 ms limit scores the same on Dawnshard's tuning set and The Call of the Wild).
  Dawnshard and Jekyll couldn't choose noise settings (no noise).
- **Result (pass/fail fixed before looking, all met):** Dawnshard held-out 95.6% (unchanged), Jekyll 93.4% → 94.5%,
  The Call of the Wild 68.6% → 91.9%; word timing no worse (within 1 ms on Dawnshard, 3 ms better on Jekyll).
  Floors: Jekyll raised to 92.5%, The Call of the Wild added at 89.9%. Engine v9; chapters re-prepared in the background
  with corrections kept. Details: docs/results-room-noise.md.
- **Why:** a fixed loudness or length rule only works on recordings like the ones it was set on. Measuring the noise and
  the gaps in each chapter makes the same rule mean the same thing in a studio-muted and a home recording.

## 15 Nov 2026 – Step 41d: the second final exam on the sealed fourth book
- **Result:** engine v9 on A Christmas Carol (sealed before v9 was written; fingerprints unchanged): **0.0%** of
  sentence starts within 0.5 s (bar 90%); chapters not found correctly. The app's own saved sync agrees.
- **Why (two separate causes):**
  1. The EPUB puts staves 1–4 in one XHTML file. Reed syncs whole EPUB files, so each stave's audio was aligned against
     four staves of text (the Chapters panel, from the TOC, looked right). The one-file finder likewise saw two chapters,
     not five.
  2. With each stave's own text (a what-if), v9 scores 48.0%. Step 41c's fix (a), quiet = within 6 dB of the noise
     floor, chops this narrator's pauses; without it ("b + c") 96.3%, and v8 90.8%.
- **Decision:** per the rule, nothing was changed. No sentence-start floor; the chapter checks were added as @Ignore'd
  targets. docs/diagnosis-fourth-book.md proposes:
  - syncing by table-of-contents sections;
  - dropping fix (a), or measuring the level inside real pauses;
  - checking the first sentence after a LibriVox notice.
  A fifth sealed book comes first.
- **Lesson:** a setting kept "by principle" while it cost points on the one noisy book we had was a warning; the sealed
  book confirmed it.

## 16 Nov 2026 – Step 41e: sync by the book's real chapters (table-of-contents sections)
- **First:** a fifth book was sealed before any code: Pride and Prejudice (Gutenberg #1342, 61 chapters in 7 files, contents
  links with anchors) + Karen Savage's solo LibriVox reading (room noise −60 dB, 211 Hz). Not to be touched until judged.
- **Decision:** a chapter is a section, a range of sentences from one table-of-contents link (its #anchor) to the next.
  It can be part of a file, a whole file or several files.
  - **Fallbacks:** chapter-like headings inside a file, then whole files.
  - **Nesting:** nested entries that don't look like chapters (subtitles, picture captions) stay inside their chapter.
  - **Who uses sections:** sync, the Chapters panel, the top bar, all three chapter finders, "No audio for this part" and
    following all work by sentence.
- **Sentence IDs stay exactly as they were** (file + sentence number); sections sit on top as ranges. No saved place
  needed a migration. Database v22 only adds columns (where a chapter starts and ends inside a file; the text range and
  word count a sync was made with). Finder version 5; engine stays 9.
- **"Sync unsure":** words per minute outside 75–320 (more than ~2× off any narrator's pace; by principle). The page
  follows at chapter level and the pill says "SYNC UNSURE" instead of showing a highlight that can't be right.
- **Result:**
  - A Christmas Carol: chapter checks pass (five staves; 4 of 4 breaks in one joined file); sentence starts 0% → 48.0%,
    the rest being the pause rule (Step 41f).
  - The Call of the Wild: unchanged (91.9%).
  - Dawnshard: identical, not re-synced.
- **Why:** an EPUB's files are a technical split (often by size); the table of contents is the author's chapters. Reed had
  used the files everywhere except the Chapters panel.

## 16 Nov 2026 – Step 41f: drop the noise-floor margin (engine v10)
- **Decision:** remove Step 41c's fix (a) ("quiet = within 6 dB of the measured noise floor"). Keep (b), the shortest
  pause from the recording, and (c), learning from real pauses only. The noise floor is still measured and logged.
- **Why:** (a) chopped real pauses into short pieces where a narrator's pauses aren't flat (A Christmas Carol: 52 fake
  pauses a minute instead of 29), and it never acted on the muted books. With it removed:
  - A Christmas Carol 48.0% → 96.3%;
  - The Call of the Wild 91.9% → 93.1%;
  - Dawnshard and Jekyll unchanged, word timing too.
- **Replacement tried:** one principled alternative, quiet = as quiet as the inside of unmistakable pauses (≥ 300 ms,
  90th percentile). It hurt every book (Carol 78.8%, The Call of the Wild 87.6%, Jekyll 89.7%, Dawnshard 93.0%), so
  nothing replaces (a).
- **LibriVox start:** the "8 s early" first sentences were a symptom of (a), and are fixed by removing it (Carol staves
  2–5 within 0.1 s). Carol's Stave One starts 4–5 s early, because the preface read before it can't be told from the
  title by pauses alone. Left for landmarks; no rule fitted to one file.
- **Narrator learning** now learns Carol's habits (it learned nothing in 41d).
- **Floors:** The Call of the Wild raised to 91.1%; A Christmas Carol added at 94.3%. Dawnshard re-synced in the
  background with its correction kept; every saved place identical.

## 16 Nov 2026 – Step 41g: the third final exam (Pride and Prejudice): passed, two chapters failed to prepare
- **Result:** engine v10, unchanged, scored **92.98%** of sentence starts within 0.5 s over all 61 chapters (5,228 of
  5,623). That is a PASS, just under GOOD (93%). Every chapter was found, no chapter was SYNC UNSURE, and word timing
  was 238 / 110 ms. docs/results-final-exam-3.md.
- **Not met:** two chapters (36, 47) failed to prepare on the first run (a decoder error) and synced only after the app
  restarted. They count against "every chapter synced". One joined file with no markers fails chapter finding (12 of
  60 breaks): the unread 4,893-word preface is counted as narrated.
- **Decision:**
  - added as a permanent regression check (floor 91.0%);
  - the one-file checks kept as `@Ignore`d targets;
  - no engine or app change in this step.
- **Cause of the failures and the slow preparing (median 11.9×):** the Mac's memory (6.4 GB in swap; the emulator had
  0.5 GB of its 9 GB in real memory), not Reed and not the files:
  - no leak: decoders released, files and memory flat;
  - a long-running app was faster than a fresh one;
  - the files are byte-identical and always decode.
- **Findings to fix after the exam:**
  - (a) a failed chapter isn't retried until the app restarts, and the reader is told only if they play it;
  - (b) chapter names carry picture captions;
  - (c) decorated first letters are pictures ("HEN they were gone");
  - (d) the one-file finder counts an unread front section.

## 16 Nov 2026 – Step 41h: after-exam fixes (retries, chapter names, decorated first letters)
- **Failed chapters:**
  - **Decision:** retried after 30 s, 2 min and 10 min; then "COULDN'T PREPARE" with Retry in the Chapters panel
    (design.md v4.9). The background worker stays for a coming retry.
  - **Why:** a chapter that failed once (a decoder hiccup on a busy phone) stayed unprepared until the app restarted,
    and the reader didn't know. Each wait is longer than the last: a short hiccup is over in seconds, and a real problem
    shouldn't be retried over and over.
- **Chapter names:**
  - **Decision:** names from the chapter's own heading, without picture captions, plus a subtitle after a chapter label
    ("Stave One: Marley’s Ghost"), tidied. The matcher still gets the contents label, so matching is identical.
  - **Why:** Pride and Prejudice's contents links carry picture captions ("I hope Mr. Bingley will like it. CHAPTER II.").
- **Decorated first letters:**
  - **Decision:** a drop-cap picture's letter (from alt text or a clear file name) goes back in front of the text, and
    the picture is left out.
  - **How saved data is kept:** sentence breaks are found as before (no ID changes); saved offsets in those sentences
    move along once, with the word-index rebuild (version 3).
  - **Why:** the text read "HEN they were gone", which search, the word card and the aligner all saw.
- **Emulator memory:** 3 GB isn't possible (this system image needs 4 GB). Instead, `./gradlew --stop` after builds and
  a cold restart before long tests.
- **Results:** sync scores unchanged on all five books; Dawnshard identical. docs/results-after-exam-fixes.md.

## 17 Nov 2026 – Step 41i: one-file chapters by the pattern of chapter lengths (front matter read or not)
- **Decision:** before anything is decoded, a one-file book's chapter breaks are placed by matching the pattern of
  chapter lengths to the long pauses of the silence map (`ChapterPattern`, dynamic programming at chapter level).
  - The narrator's pace is measured from the audio: the best fit over 0.25–0.60 s per word.
  - The reading may start or end anywhere in the first and last 10 min.
  - Front and back matter (preface, introduction, dedication, notes, appendix… by name, or before the first / after the
    last chapter) may be read or skipped, and the fit decides.
  - The breaks it puts on clear pauses become the first guesses (σ 5 s) that Step 39b's search confirms by decoding a few
    seconds.
  - Without a silence map (M4A/M4B without markers), unchanged. Chapter finder version 7.
- **Why:** Pride and Prejudice's narrator skips its 4,893-word preface, so the old guesses (the file's start + word share)
  were ~20 min late and only 12 of 60 breaks were found; now all 60.
  - A pattern of lengths doesn't need to know where the reading starts: the gaps between breaks have the same
    proportions wherever the sequence begins.
  - Letting the audio decide on front matter avoids guessing per book which parts narrators read.
- **Not changed:** the 0.75 s lead-in. On LibriVox files it alone makes the found starts 0.74 s early (median), so a
  ~0.1 s mark isn't met. It's one constant from Dawnshard's markers, and the sentence aligner places the first sentence on
  the voice anyway.
- **Results:** docs/results-front-matter.md.

## 17 Nov 2026 – Book kinds: icon badges and a Shelf filter, not separate sections
- **Decision:** a book is an ebook, an audiobook, or both, and the kind always follows from which files it has (never a
  setting). Every cover in the shelf and the Continue deck shows a small icon badge (open book, headphones, or both; no
  words). The Shelf row gets a kind filter (All · book · headphones · both) that combines with the Reading / Finished /
  To start chips. A new "Add a book" panel takes an ebook, an audiobook, or both (prototype v10, design.md v5.0).
- **Why a filter and not sections:** a book's kind changes when its other half is added, so a section would make books
  jump around the Library; and most books are both, so sections would mostly hold one big group. Icons, not words, keep
  the covers clean and read the same in every language.
- **Build split:** Step 42 (this panel, kinds in the database, badges, filter, ebook-only reading, a simple Find), 42b
  (audiobook-only), 43 (pair later).
- **Built to grow (Terry, 17 Nov):** a kind is a set of parts (text, audio), and the badge, the filter and the import
  panel are made from the lists of parts and kinds, so a later "Comic" kind (pictures as a part) needs only its entries,
  icon and words, not a rework. Nothing for comics is built now.
- **The database (DB v23):** the EPUB may now be missing (for 42b). SQLite can't loosen NOT NULL in place, so the books
  table was rebuilt; the migration refuses to run with foreign keys on (a drop would cascade-delete every bookmark) and
  checks every book was copied. Tested with every table filled and by opening a v22 file the app's way; on the emulator
  every table's count and fingerprint was identical after the upgrade.

## 17 Nov 2026 – Step 42b: audiobook-only books; bookmarks at an audio time in their own table (DB v24)
- **Decision:** an audiobook can be added on its own. Its title, author and cover come from the audio's own tags (the
  album most files say, else a single file's title, else what the file names share; the album artist, else the artist;
  the first embedded picture, else a generated cover in oxblood or cream). Files are ordered by track number when every
  file has a different one, else by name as people read numbers. Chapters: markers, else one per file, else the whole
  file as one. The Book screen becomes the listening view (design.md "Audiobook only"); nothing is synced or prepared.
- **Bookmarks at an audio time get a new table, `audio_bookmarks`** (book, whole-book audio ms, when), not new columns on
  `bookmarks`. Making `bookmarks.chapter` / `sentence` optional would have meant rebuilding that table (the risk Step 42
  needed guards for); a new table is purely additive. It also keeps Step 43 simple: each row becomes a sentence bookmark
  through the sync map and is then deleted. Whole-book audio time, like `sync_map` and `audio_chapters`. The place needs
  nothing new: the listening position was already saved as an audio position.
- **Why track numbers first:** a folder sorted by name can put "10" before "2" or name files oddly; the track tag says
  the real order. Only when every file has a different one (missing or repeated numbers: the old name order), so books
  that worked before still work.
- **Chapter names** for these books are tidied when found ("1 - Into the Primitive" → "Into the Primitive"); the chapter
  finder and the matcher used for books with both halves are unchanged.
- **Results:** three test copies of The Call of the Wild (7 MP3s, one M4B with markers and a made-up cover, the joined
  MP3): all read right; tags in 8–184 ms; nothing decoded when the listening view opens.

## 18 Nov 2026 – Step 43: pair later (adding the missing half joins the two into one book; DB v25)
- **Decision:** an open ebook-only or audiobook-only book can be given its other half (listening view "+ Add the ebook to
  read along", Chapters panel "Add ebook…" / "Add audiobook…"). The new files are copied first (into a `.join-partial`
  folder, then moved in under names that can't clash); then ONE database transaction updates the book's row (targeted
  UPDATEs, never a replace, which would delete the row's bookmarks) and clears its audio-only chapters so they're found
  again with the text. If anything fails, the new files are deleted and the row is unchanged. The book keeps its id,
  Library place, progress, place, speed, bookmarks, highlights and notes; the ebook's title, author and cover win.
- **Audio-time bookmarks** become sentence bookmarks when their chapter is synced (not SYNC UNSURE): the sentence whose
  start is at or before the time; inserted (with its original time in `bookmarks.from_audio_ms`) and the audio bookmark
  deleted in one transaction, never the other way round. Until then they show and work as audio bookmarks.
- **Title mismatch** (no meaningful word shared, ignoring case, punctuation, the/a/an and "unabridged") only changes the
  confirm panel's sentence; Join is never blocked.
- **DB v25, additive only:** `books.audio_names` (the picked files' original names, for chapter-name fallbacks; empty for
  books imported before) and `bookmarks.from_audio_ms`. The chapter finder's version is not raised, so existing books'
  chapters are never re-found.
- **Duplicate check for audiobooks:** same title and author and about the same total length (within 2%, at least 60 s).
- **Found while testing:** after a join, the player, the page, the Library and the preparing queue all asked for the
  book's chapters at once, and each found them on its own (four at a time: 24 s on the emulator). The chapter loader now
  looks once per book and the others wait for that answer (3.2 s, then 0.15–0.4 s on a quieter Mac). Nothing about how
  chapters are found changed.
- **Results:** Jekyll (ebook + its 10 LibriVox files): place, bookmarks, highlight and note byte-for-byte unchanged; its
  first synced chapter scored as the regular Jekyll run (207 vs 206 of 211 within 0.5 s). The Call of the Wild (audiobook
  + its EPUB): the title and cover became the ebook's; the page opened at exactly the sentence the answer key says is
  spoken at the saved time; all four audio bookmarks became exactly the key's sentences as their chapters were synced.

## 18 Nov 2026 – Step 44: Experiment 2, the on-device speech model (measured only; nothing added to Reed)
- **Confirmed by Terry (18 Nov 2026).** Built into Reed for landmarks in Step 45.
- **Decision:** landmarks (Step 4) and word timings (Step 5, item 2) both use
  sherpa-onnx (v2.0.1, Apache-2.0) with NVIDIA's Conformer-CTC small int8 (46 MB, CC-BY-4.0: credit shown in Reed).
  One engine, one model, two jobs: recognising a 15 s clip for landmarks, and forced alignment of known text (Viterbi over
  the model's CTC scores) for word times.
- **Why:**
  - 40 clips from all five books, pass bars written down first (docs/experiment-2-speech.md).
  - **Landmarks:** 95% correct within 1 s, 0 wrong of 80 tries (decoys included).
  - **Word starts:** median 37 ms, 96.6% within 150 ms, 99.7% of words timed (made-up names too).
  - **Emulator speed:** 91× real time for alignment and 112× for landmarks (bars 12× and 4×).
  - **Size and pages:** 73 MB added, and every native library 16 KB-aligned.
  - **Vosk small:** passes too, a close second, but it can't time words outside its vocabulary.
  - **Ruled out:**
    - Moonshine tiny: no word times, so 77.5% landmarks;
    - whisper.cpp: a quarter to a third of words untimed, a crash, no official Android library;
    - Android's built-in recognizer: not file-based on Android 12, and different per maker.
- **Not passed:** peak memory. The bench process peaked at 362 MB (landmarks) and 462 MB (with 30 s alignment), against
  ≤ 300 MB; the engine's own part was 247 / 348 MB. Step 45 measures Reed's own process first and aligns 15 s windows.
- **Also found:**
  - The emulator's speed swings 8× with the Mac's swap (14.5× vs 112× for the same run). The phone round times it for
    real.
  - CTC sentence starts lean ~68 ms early after pauses; snapping to the voice onset corrects it.
  - 4 sentences of the existing Whisper word keys are collapsed (every word at one instant). They are left out of
    Experiment 2's scoring.

## 19 Nov 2026 – Step 45: landmarks in Reed (the speech model as the sync's safety net)
- **Decision:** after a chapter's normal pause-rhythm sync, Reed listens to 15 s pieces (the first 30 s, one every
  3 min, and the places the aligner is least sure of), recognises them with the Step 44 model, matches the words to the
  chapter text and re-aligns the chapter with the kept matches as gentle anchors. Switched on (`LANDMARKS_ON`).
  Landmark version 1 per chapter (no engine bump: the pause pass is unchanged). Automatic landmarks live in their own
  table (`auto_landmarks`, DB v26), never in the user's `landmarks`, so "Narrator is here" and Undo are untouched and
  always win.
- **Why:** the keep rule written down before measuring passed (docs/results-landmarks.md): no book lost more than
  0.5 points and the mean of the five went up, 94.50% → 94.92% within 0.5 s. A Christmas Carol 96.3 → 97.3% (Stave
  One's opening, 4–5 s early, now within 0.3 s), Pride and Prejudice 93.0 → 94.4% (Ch 46 62 → 124 of 143),
  Dawnshard held-out 95.6 → 95.6%.
- **Filters (must, from Step 4):** matcher bars (score ≥ 20, 1.5× the next best, an exact run of ≥ 4 words, unique
  in the whole chapter); order (the user's corrections win); speaking speed 75–320 wpm; and a new third one, found while
  measuring: a clip whose sentence starts don't sit after real pauses is dropped whole. Fed wrong clips on purpose:
  other-chapter clips and repeated phrases 0 used; clips shifted ±20 s still 3–17% used (an open weakness, harmless on
  the five books).
- **Memory: two numbers instead of one 300 MB limit (Terry, 18 Nov).** Reed's process while just playing ≤ 250 MB, and
  short peaks during landmark work ≤ 400 MB, a few seconds at a time. Emulator, debug build: playing 166 MB PSS
  (passes); landmark peaks 319 MB PSS (443 MB RSS), the longest stretch above 300 MB 12 s. To get there, a pass now
  decodes all its pieces first and loads the model only for the listening (before: up to 58 s above 300 MB). The phones
  (~4× slower) may stretch the peaks to ~50 s on a long chapter: docs/phone-checklist.md.
- **Also:** decode loops got a 10 s time limit (`StallWatch`), after the emulator's MP3 decoder stopped giving back sound
  and the loudness reader waited 4 hours. It never fires on a working decoder: the loudness is byte-for-byte unchanged
  and every book's number is the same. App size +44 MB (release-like 10.3 → 54.1 MB).
- **Landmark speed, accepted by Terry (20 Nov 2026):** 5–10× real time on the emulator on 20 Nov (33–51× on a quiet
  Mac on 19 Nov). Landmarks are a background bonus on a chapter that is already usable, so their bar is ≥ 4× real time
  on the emulator; the 12× rule stays for anything playback waits for.

## 20 Nov 2026 – One heavy job at a time on the Mac
- **Decision:** `tools/mac-check.sh` before every long test or timing run (refuses when swap is over 2 GB, Whisper is
  running, Gradle daemons are left before an emulator run, or an emulator is running before a heavy Mac job);
  `tools/device-test.sh` runs `./gradlew --stop` and the check by itself. Gradle capped at 3 GB heap + 1 GB class data,
  the Kotlin daemon at 1.5 GB + 512 MB, both quitting after 15 idle minutes (was 4 GB, no other limits).
- **Why:** the Mac has 16 GB and the emulator needs 4 GB. In Step 45 the Mac swapped 10–12 GB: the emulator's speed
  fell from ~40× to 7×, an MP3 decoder stopped for 4 hours, and finally the emulator froze.

## 20 Nov 2026 – Step 46: the speech model runs with onnxruntime instead of sherpa-onnx (chosen by Terry)
- **Decision:** the same model (NVIDIA Conformer-CTC small, int8) now runs with Microsoft's `onnxruntime-android` 1.28.0
  (MIT, Maven Central). The model's input (80 log-mel features every 10 ms, `Fbank`) and both readings (`CtcGreedy` for
  landmarks, `CtcAligner` for word timings) are plain Kotlin in :sync-engine. sherpa-onnx is no longer in the app.
- **Why:** word timings need the model's score for every 40 ms. sherpa-onnx 2.0.1's Android library returns only the words
  it heard. The official onnxruntime Java library can't sit next to it: sherpa bundles onnxruntime 1.28.2, the Java
  library needs 1.28.0, and an app can hold only one `libonnxruntime.so`. Other options: our own C bridge (needs the NDK,
  ~1 GB, and C code to maintain) or the recogniser's own timestamps (misheard words get no time).
- **Checked before switching (docs/results-words.md):**
  - **Features:** the same as sherpa's to 0.0002 (its settings read from its source).
  - **Reading:** 99.0% of words the same as sherpa-onnx on Experiment 2's 40 clips.
  - **Step 45's landmark numbers:** unchanged on all five books with the Kotlin reading; ±1–2 landmarks kept per book.
  - **The emulator gives exactly the Mac's result:** 15,000 of 15,000 frames, 1,637 of 1,637 words.
  - **Speed:** 96× real time on the emulator; model load 0.53 s.
  - **App:** 16 KB-aligned, +1.6 MB.
- **To switch back:** the `Speech` / `SpeechSession` interface is unchanged for landmarks, so a sherpa-based
  implementation can return. The Step 45 version is in git (commit 965d1d8: speech/build.gradle.kts fetching the AAR,
  `SherpaSpeech`). Word timings would then need another way to get scores.
- **Found:** Step 45's `noCompress "onnx"` in :speech never reached the app's packaging, so the model has always been
  stored compressed (19 MB in the APK). Kept that way (storing it uncompressed would add 27 MB and save no memory, since
  onnxruntime copies the weights). The model is unpacked into a direct buffer only while loading.

## 21 Nov 2026 – The memory check, bursts and work in progress (Terry)
- **Memory check:** swap limit raised from 2 GB to 3 GB (a full session of builds and the emulator leaves ~1.4 GB of swap
  that macOS keeps until a restart). It also refuses now when the Mac is swapping right now (anything written to swap
  during a 10-second sample) or macOS reports memory pressure "warning" or "critical": those, not old swap, are what
  slowed the emulator.
- **Catch-up bursts:** playback never waits on them (until a stretch is timed, the sweep uses the estimate), so 12× real
  time on the emulator is their target (they keep up at 3×) and 4× their minimum (they keep up at 1×).
- **Work in progress:** each verified piece of a step is saved as a WIP commit on a branch, never on main, so a bad
  edit can always be undone (in Step 46 a bad edit had to be repaired by hand); merged into main when the step passes.

## 21 Nov 2026 – Step 46: word timings for the eye-flow sweep (kept)
- **Decision:** after a chapter's landmark pass, the speech model times every word (forced alignment in 15 s pieces,
  2 s overlap, the text window from the sync map plus one sentence each side; no onset snap, chosen on Dawnshard's
  tuning set). The sweep crosses each word from its start to its end, waits at the word's end through a pause, and
  falls back to the estimate where a word has no time. "Hear the narrator say it" plays the word's measured stretch.
  Sentence starts are not moved. DB v27: `word_timings`, `word_pieces`, `synced_chapters.word_version`.
- **When:** a background pass after the landmarks, under the battery switches. A catch-up burst times the 3 minutes
  ahead of the playhead when the next 2 minutes aren't done: it ignores "Only while charging" (playback is reaching
  it), stops on "Pause below 20%", and waits until the chapter's landmarks are done.
- **Why (keep rule written before measuring, docs/results-words.md):** every book improved on both figures.
  - Dawnshard held-out: median 246 → 40 ms, within 100 ms 19.9 → 89.1%.
  - Jekyll: 367 → 50 ms, 14.7 → 88.6%.
  - The Call of the Wild: 279 → 30 ms, 18.3 → 89.4%.
  - A Christmas Carol: 259 → 50 ms, 19.5 → 93.4%.
  - Pride and Prejudice: 233 → 50 ms, 23.3 → 90.3%.
  - 99.2–100% of words timed. Floors: + 10 ms / − 3 points.
- **Emulator:**
  - **Bursts:** 28–34× fresh, 5.9× after long load.
  - **Background pass:** 17–33× in the app, but 3.3–4.5× when the app wasn't on screen. Below the 4× minimum once,
    so it's on the phone checklist.
  - **Memory:** 217 MB just playing (≤ 250), peaks ≤ 360 MB for ≤ 4 s (≤ 400).
- **Not kept:** filter 4 against shifted landmark clips (lowered A Christmas Carol's landmark number by 0.5). Left off
  for a later redesign, tuned on Dawnshard only and judged at the final re-test (Terry, 21 Nov).
- **Found:** the loop where a burst request stopped the landmark pass it waited for (fixed, with a test); the Kotlin
  compiler's daemon outlives `./gradlew --stop` (device-test.sh stops it); a sleeping Mac froze the emulator.

## 24 Nov 2026 – Step 47: sentence starts from the first word's voice onset (kept), and the working rhythm
- **Decision:** after a chapter's word pass, each sentence start moves to its first word's voice onset when the words
  agree (`StartRule` v1): the first 3 words timed in order with gaps < 1.5 s, the new start after the previous
  sentence's last word and before the next sentence's first word and the sentence's first clause, a shift of at most
  5 s, any confidence. Never moved: a "Narrator is here" correction and the sentences next to it (the user wins) and
  kept automatic landmarks (they stay anchors). Settings chosen on Dawnshard's tuning set only. The old start is kept
  in `sync_map.aligned_ms`; a re-sync, landmark pass, correction or Undo rewrites the rows as before. Word rules v2
  (each word's confidence and voice onset), so every chapter's word pass is redone in the background, last. DB v28.
  The highlight never goes back a sentence when a chapter's corrected starts arrive while it plays (`SentenceHold`).
- **Why:**
  - The diagnosis was written down before running it. Where the first word and the sync map disagreed by > 0.3 s, the
    word was right 97% of the time (628 / 646, every book).
  - Then the keep rule was written down before measuring, and it passed. Within 0.5 s / within 50 ms, before → after:
    - Dawnshard held-out: 95.6 → 98.9% / 77.9 → 85.9%.
    - Jekyll: 94.4 → 97.8% / 69.8 → 92.7%.
    - The Call of the Wild: 92.9 → 97.3% / 60.0 → 90.0%.
    - A Christmas Carol: 97.3 → 99.3% / 74.3 → 94.9%.
    - Pride and Prejudice: 94.4 → 98.1% / 63.9 → 91.9%.
  - The median gap is now 5–10 ms, and the word sweep is no worse anywhere. docs/results-starts.md.
- **Emulator:**
  - **Highlight:** at 1× and 3×, it changes sentence on the corrected starts exactly as stored.
  - **Speed:** sync 80× / 46.5× ahead, word pass 17–24× on and off screen, burst 37×.
  - **Memory:** 224 MB just playing, peaks ≤ 317 MB.
- **Off screen (F):** Step 46's slow off-screen numbers came from the Mac being short of memory, not from Android.
  Measured properly (Reed's own queue, Reed in Android's background group), the word pass ran as fast as on screen. The
  timing tool can't measure off screen, because instrumentation keeps the app in the foreground group. No priority
  change was made; the phones' slow-core limit is on the checklist.
- **Also fixed:** after a "Narrator is here" correction, the moved sentences' word times were never redone (the
  pieces stayed marked done; Step 46 gap).
- **Working rhythm (Terry, from Step 47):**
  - every step: Mac tests, the Mac speed benchmark (fails at > 25% slower than its baseline), and a short emulator check
    only;
  - one emulator timing session at the end of each stage, after a fresh Mac restart and `tools/mac-check.sh strict`.
  - In practice the session needs the other big apps closed: with them open, the Mac reached "warning" within
    20 minutes.

## 24 Nov 2026 – CI on GitHub, and pushing after every step
Planned on 2 Nov but never built until now (Steps 45–47 had also not been pushed). `.github/workflows/ci.yml` builds the
debug app and runs the tests that need no phone on every push (first runs: 449 passed, 33 skipped, 0 failed).
- Not on GitHub: the emulator tests (an emulator there is slow and flaky) and the Mac speed benchmark (other computers
  give other speeds, so it can't be pass/fail; it needs testdata anyway).
- Gradle and the speech model are cached (the model's cache key is speech/build.gradle.kts, which holds its checksums):
  ~4 min per run instead of ~6–8 min, well inside the free monthly minutes.
- Pushing a CI file needs the GitHub login's `workflow` permission (`gh auth refresh -h github.com -s workflow`).
- From now on main and the step branch are pushed after every merged step, and the CI result is reported.
Why: catches it at once if a change breaks the build or a test, and GitHub keeps a copy of every finished step.

## 24 Nov 2026 – Step 48: chapter numbers count only real chapters
One shared rule (`ChapterNumbers`) for the pill, the Chapters panel, the Library cards, bookmarks and the listening view.
Not a chapter (shown by its name): no text or audio; a whole name like Title Page, Contents, Copyright, Dedication,
Acknowledgments, Credits, Preface, Prologue, Epilogue, Notes, Appendix, Map; a name starting "Also by", "About the author",
"Copyright…", "Prologue:…"; anything with "Project Gutenberg"; in a book whose chapters are numbered in their names (≥ 3),
whatever comes before the first or after the last; a piece under 200 words before the first or after the last long one.
A real chapter keeps the number in its name, else its place among real chapters (Jekyll's "Story of the Door" = CH 01).
Whole names only, so "The Map" or "Notes from the Cellar" stay chapters. Labels only: sentence IDs, sections and sync are
untouched. Checked on all five test books (ChapterNumbersTest.theRealBooks). Small leftover: a bookmark or highlight
inside a part that isn't a chapter shows just its time (no "Ch"), not the part's name.
Why: "CH 03" for the first chapter of a Gutenberg book (title page and contents counted) looked broken.

## 24 Nov 2026 – Step 48: memory after the speech model closes (tried, nothing kept)
Measured on the emulator with the new debug tool `SpeechMemoryReceiver` (loads the model, runs four 15 s pieces, closes
it; touches no book), Dawnshard playing, Reed's PSS every second:
| | just playing, model never loaded | just playing, after the model closed |
|---|---|---|
| today's code | 160 MB | 193 MB |
| V1: `System.gc()` after closing | 160 MB | 192 MB |
| V2: V1 + onnxruntime's memory arena off | 160 MB | 192 MB (and the pieces ~20% slower) |
| reading the model from the APK with plain file reads | 160 MB | 191 MB |
None helped, so none is kept (Terry's rule: keep it only if nothing else changes and it helps). What the ~32 MB is:
- ~16 MB: onnxruntime's own library code (libonnxruntime.so, 28.6 MB, loaded straight from the APK the first time the
  model opens). A loaded native library can't be unloaded from Java. These are clean file pages: Android can drop them
  when it needs memory, so they cost less than the number suggests.
- ~15 MB: native memory onnxruntime freed but the system's allocator (scudo) keeps for reuse.
- The Java heap goes back by itself within a minute; the arena only matters while the model is open (peak 339 → 325 MB).
Both "just playing" numbers stay under the 250 MB bar (Step 47's 224 MB was measured with more of the app warmed up).
Options left for Terry (not done, each a bigger change): run the model in its own short-lived process (all of it
returned when that process ends), or a small native call that asks the allocator to give freed memory back (~15 MB).

## 24 Nov 2026 – Step 48: comics, part 1 (import, Library, the core page reader)
Decision: comics are a fourth kind (`BookKind.COMIC`, a book made of pages), built in four steps: 48 import + Library +
the core reader for CBZ and sets of pictures; 48b zoom, fit, right-to-left, Pages panel, page bookmarks, ComicInfo.xml;
49 CBR/CB7/CBT (licence check first); 50 PDF. How:
- Pages are copied out of the CBZ (Android's own zip support, no new library) into Reed's storage at import
  (`books/<id>/pages/0001.jpg…`, names chosen by Reed, so an archive can't write outside the folder); a ComicInfo.xml is
  kept beside them for 48b. Reading then needs no archive at all, and CBR/CB7/PDF can later fill the same page folder.
- The page list (reading order, each page's width and height read from its header) is its own table `comic_pages`
  (DB v29, additive); the book row gains the page count, the place (page number), and fit / direction for 48b, so 48b
  needs no second migration.
- Page order: natural file-name order, one path part at a time (page2 before page10, folders in order); junk skipped.
- Pages are decoded at screen size, only the current page and its two neighbours, prepared ahead.
- Picking: the Comic row's Choose opens a small menu, "Files…" (a CBZ or several pictures) or "A folder…" (Terry,
  24 Nov: Android has separate pickers for files and folders).
Why: the kind system was built to take a fourth kind; copying pages out keeps the reader simple and fast and memory
small with big scans.
Results (emulator, no timing session): page order and junk skipping as designed (24 pages from a CBZ whose entries were
stored scrambled, two folders, page2 / page10; __MACOSX, ._ files, .DS_Store, Thumbs.db and a .txt skipped); the
4000 × 6000 page decoded at 1080 × 1620 (52 ms), real 2171 × 3056 scans at ~1080 × 1520 (≤ 63 ms); Reed after 20 quick
turns 151 MB (test comic) / 154 MB (real comic) TOTAL PSS, bar 250 MB. DB 28 → 29 kept every row (fingerprint).

## 24 Nov 2026 – Step 48b: comics, part 2 (zoom, fit, right to left, Pages panel, page bookmarks, ComicInfo.xml)
Decision: the rest of the page reader as in design.md "Comics" (prototype v13). How:
- Zoom keeps the screen-size picture and, a moment (100 ms) after zooming or panning stops, decodes only the part on
  screen from the page's own file with Android's BitmapRegionDecoder (the largest power-of-two shrink that still gives a
  picture pixel per screen pixel); one sharp piece at a time, dropped when zoomed out or turned. The maths (the point under
  the finger stays put, pan limits, a sideways drag only moves the strip once the page's edge is reached) is the
  prototype's, pure Kotlin (`PageZoom`).
- Fit Width starts at the page's top, Height at the side you start reading from (the prototype centres both).
- Right to left mirrors one sign (`PageSwipe.side`) so every rule (swipe, flick, rubber band, taps, keys) is the same code.
- DB v30 (additive): `comic_bookmarks`, `comic_pages.label` (ComicInfo Bookmark names), `books.comic_cover_page`.
- ComicInfo.xml: title "Series #N: Title", Writer as the author, Manga YesAndRightToLeft → right to left, FrontCover → the
  cover (it then opens with a fade, not the flight into page 1), Bookmark names → those pages start bookmarked with the
  name as their note. Read with DTDs and external entities off; anything broken falls back to file names.
- Not in the design, added: Ctrl + = / − and the zoom keys zoom (keyboards on the Fold8; lets the emulator reach 4×); a
  tap on an edge never starts a double-tap (fast tapping flips pages instead of zooming).
Why: everything the design asks for, with memory bounded (three screen-size pages + one sharp piece + small thumbnails).
Results (emulator, no timing session): sharp pieces of the 4000 × 6000 PNG page in 31 ms at 2.2× and 34–55 ms at 4×
(the pieces 1000–1819 px wide at full detail); Reed at 4× on that page 196 MB TOTAL PSS (bar 250 MB). DB 29 → 30 kept
every row (fingerprint; only the new columns and table differ). Reed Test Manga: opened right to left by itself, title
"Reed Test Manga #3: The Paper Lantern", writer shown, cover = page 3, pages 5 and 11 bookmarked as "CHAPTER 2" /
"THE DUEL"; the broken copy imported as "Reed Test Manga (broken)". Found and fixed on the emulator: in right to left the
grid's little ribbons sat on the thumbnails' left corner.

## 24 Nov 2026 – Step 49: CBR, CB7 and CBT comics (libarchive, in its own process)
Decision: open RAR (4 and 5), 7-Zip and tar comics with **libarchive 3.8.11** (BSD 2-Clause), built from source with the
NDK (r28, 16 KB pages) together with **liblzma** from XZ Utils 5.8.4 (0BSD; only liblzma's own files, never XZ's GPL /
LGPL tools) and **bzip2** 1.0.8, read side only, plus a small JNI wrapper (module `:archive`). Compared with the
pure-Java route (Commons Compress + XZ for Java + junrar), only libarchive opens RAR5, which most new CBRs use, and one
library covers all three formats. Terry's rule for choosing it was met: it builds cleanly for arm64-v8a and x86_64,
adds 0.29 MB to the APK (release 68,471,429 → 68,764,322 bytes; Reed ships arm64 only), every .so is 16 KB-aligned
(`tools/check-16kb.py`, now a CI step), CI 6 min 23 s. Never GPL / LGPL (no SevenZipJBinding, no 7-Zip code), never
RARLAB's unrar or rar (rar 7.23 only MADE test files on the Mac).
How:
- **A helper process** (Terry's change to the plan): libarchive runs only in `ArchiveService`, `android:process=":archive"`;
  Reed's Application skips all its start-up there (`ArchiveProcess.isHelper`). A crash or a hang ends only the helper.
  Reed (`ArchiveClient`) starts it for each job, kills it on Cancel, after 10 s without a message or after 10 min, and
  always when the job ends; if it dies by itself the import says "This file looks damaged. Nothing was added.".
- The format comes from the first bytes (a .cbr that is a zip goes the CBZ way, a .cbz that is RAR the CBR way); split
  RARs (the volume flag, or names like .part2.rar / .r00 / .7z.001) and RARs with a locked file list are told apart by
  Reed's own header check (`RarHead`) before libarchive sees them.
- Import as for a CBZ: the file is copied to cache/import, a headers pass lists the pictures and reads ComicInfo.xml,
  then one front-to-back pass (solid archives can't jump) unpacks the wanted pictures as "00012.part" (by entry number,
  never by the names inside), and Reed moves them into pages/ in natural order (`ComicPageWriter.adopt`, the same checks
  and fingerprint as a CBZ's). The reader, zoom and thumbnails are unchanged.
- Safety (`ArchiveWalk`, tested on the Mac): names with "..", absolute names, symlinks, hard links and devices are left
  out; any encrypted entry → "password-protected"; ≤ 2,000 pages, ≤ 150 MB a page, ≤ 4 GB in all and never more than
  20 × the archive's size + 64 MB (a bomb) → "too big"; free space for the copy and the pages checked first and every
  50 MB.
- Found on the emulator and fixed (older than this step): a problem found while "Add a book" was open (an ebook "already
  in your Library", now also "password-protected") showed its snackbar behind the panel, where nobody saw it. The
  Library's snackbar is now drawn above the panels.
Results (emulator, no timing session): 24-page Reed Test Comic imported in ~0.37 s as CB7 (solid), CBT and CBR (RAR5)
(the check before it ~0.35 s, mostly starting the helper); Atomic War #3 (real RAR4, 37 MB, 36 pages in nested folders)
0.53 s; a 201 MB solid RAR5 (Bride's Diary's pages) 2.9 s, its headers pass 1.6 s (solid: listing means unpacking).
Peak while importing it and playing Dawnshard: Reed 236 MB + helper 104 MB = 317 MB TOTAL PSS (bar 400 MB). Killing
the helper halfway: Dawnshard kept playing, "This file looks damaged…", nothing left behind. Page turns, zoom (sharp
pieces 12–31 ms) and thumbnails as in Step 48b.

## 25 Nov 2026 – Step 50: PDF comics with Android's own PdfRenderer (no new library)
Decision (Terry's design): a PDF page is drawing instructions, so Reed keeps the PDF and draws its pages live, sharp at
any zoom. How:
- **Import, in the ":archive" helper process** (Step 49's kill rules: Cancel, 10 s without a message, 10 min): the
  helper opens the PDF (a password → "password-protected"; not a PDF Android can read → "looks damaged"), counts its
  pages (over 2,000 → "too big"; a file over 4 GB too), then draws EVERY page once at thumbnail size (320 px wide, on
  white) and page 1 as the cover (600 px). That proves every page draws without crashing Android's PDF engine (C code)
  before the book is added; if the helper dies or a page fails → "This file looks damaged. Nothing was added.". The PDF
  itself is then moved (not copied) into the book's folder as `comic.pdf`; the thumbnails are the pages' files, so the
  Pages grid and the Bookmarks tab are unchanged. No database change: a comic is a PDF when its folder has `comic.pdf`.
- **Page sizes in units** (`PdfUnits`): one scale per PDF, its biggest page 16,384 units on its long side, so the
  reader's fit and zoom maths (written for pictures) ask for sharp detail up to 4× on any screen and a spread keeps its
  real shape next to the single pages. First tried: a fixed 12 units a point, which left the Internet Archive's small
  scans (144 × 215 pt) without enough detail at 4× (the sharp piece shrank as you zoomed in); found on the emulator.
- **Reading, in Reed's own process** (`PdfPages`): one thread per open PDF (PdfRenderer allows one open page at a time);
  pages at the fitted size, the neighbours prepared ahead, a request for a page turned away is dropped before it starts;
  zoomed, only the part on screen is drawn again at exactly its size on screen (a matrix; a picture can only shrink by
  powers of two, a PDF draws at any size: this cut Reed at 4× from 243 to 200 MB); every bitmap filled white first; the
  PDF closed when the comic closes. Everything else is the comics' (fit, right to left, Pages panel, bookmarks, place,
  Continue card, Remove). Title = the cleaned file name (PDF titles are often junk); no author.
- A CBZ or a set of pictures over 2,000 pages now says "too big" too (it was quietly cut to 2,000); "Coming soon" is
  gone everywhere (every comic format opens).
Results (emulator, no timing session): Reed Test Comic TEST 50 (24 pages) imported in 0.65 s (thumbnails 12 ms a page);
Hand of Fate #10 (Internet Archive, 36 scanned pages) 1.5 s; Bride's Diary TEST 50 (65 MB, 36 big scans, the biggest)
1.9 s, helper peak 137 MB, Reed + helper 292 MB (bar 400). Screen-size pages: 16–40 ms (pictures made by Pillow),
49–59 ms (Bride's scans), 83–89 ms (Hand of Fate) (bar 100 ms); zoomed sharp swap 6–9 ms (vector), 14–36 ms (test
comic), 47–54 ms (Bride's), 85–95 ms (Hand of Fate) (bar 150 ms). Reed at 4×: 200–216 MB (bar 250).

## 26 Nov 2026 – Fix step after the comics timing session (names, opening order, kept thumbnails, the watchdog)
The stopped comics timing session (25 Nov) found four things; this step fixes three and explains the fourth.
- **Entry names are tidied before any check, in every format** (`EntryName`, in `:archive`, pure Kotlin): a leading
  "./", "." folders, "\" (→ "/") and "//" (→ "/") are dropped, so `tar -cf x.cbt .`'s "./Part 1/page1.png" is a page
  again (before: 0 pages and an empty panel). A name is hidden only if one of its folder or file names starts with "."
  (not "." itself). The junk check, natural order, the helper's listing and ComicInfo.xml detection all use it. An
  archive with no usable page always says "No pages found in this comic." and adds nothing (CBZ and pictures said a
  vaguer "couldn't add" before). Tiny test files (made-up, committed): the same 4-page layout with odd names as CBT,
  CBZ, CB7 and RAR5 (written by `tools/make-test-archives.py names`, RAR5 by hand, every file stored), one only junk,
  one with fake pictures.
- **Opening decodes the page you see first, alone;** its neighbours start once it's on screen (two frames). Before,
  all three decoded at once and the visible page took 3–7× longer on the stressed Mac.
- **The Pages grid's thumbnails are made once and kept** (`ComicThumbs`: `books/<id>/thumbs/0001.jpg`, 160 px wide,
  JPEG 85) at import for CBZ, pictures, CBR, CB7 and CBT (PDFs already kept theirs). Comics added before get the
  missing ones in the background 1 s after their first page is on screen, the first time they open. The grid decodes
  the stored thumbnail (falls back to the page) and drops requests for cells that scrolled away, so visible cells come
  first. Cost at import: ~4 ms a page on the emulator (24 pages 93–116 ms); disk ~5–10 KB a page.
- **The helper's slow start (~1.4 s) was mostly the swapping Mac, and the rest is Android not having checked Reed's
  code yet.** On a fresh Mac: 0.32 s from "process created" to the helper's first work with the debug install as
  Gradle leaves it (`run-from-apk`: nothing checked or compiled ahead of time), 0.06 s after `cmd package compile -m
  speed-profile -f` (status `verify`: the code checked ahead of time). Nothing in Reed causes it (the helper skips
  Reed's start-up). Phones compile installed apps in the background (idle + charging), so a phone feels the 0.06 s
  case after its first night; a freshly installed one the slower case. Nothing to fix; on the phone checklist.
- **Timing watchdog** (`tools/mac-check.sh --watch / --status / --settled`; strict mode shows the top 5 memory users
  and refuses while a browser is open): any measurement after the first failed check is invalid and the session
  stops; wait 15 minutes after a cold emulator boot before timing anything (CLAUDE.md "Timing procedure").
Before / after on a settled emulator, fresh Mac (indicative; median of 3): tap → page 1 decoded 0.12 → 0.11 s (page 1
now finishes first; it already was fast here, the 0.55–0.66 s of 25 Nov was the swapping Mac); Pages grid, the 12
visible thumbnails 0.095 → 0.06 s (page 7, 4000 × 6000, 36 → 0 ms).

## 26 Nov 2026 – Small fix after the comics timing session (fast flips, thumbnails after adding) + lighter normal steps
- **Turning onto a page that's already prepared starts its neighbours at once**; "the page you see first, then the
  neighbours once it's on screen" is kept only when that page isn't ready (opening, a jump from the grid). The timing
  session had found every fast flip waiting 40–71 ms (`PageCache.focus` waited two frames on every turn).
- **A comic is added to the Library first, then its grid thumbnails are made in the background, 2 at a time**
  (`ComicImporter` → `ComicThumbs.makeMissing(lanes = 2)`); a visible grid cell whose thumbnail isn't made yet makes it
  (and keeps it); each writer has its own temporary file; a comic removed meanwhile never gets its folder back. Making
  them before adding had slowed archive imports by 24–49%.
  Indicative (emulator, under memory pressure "warning"): 20 fast flips 14–32 ms a page (target ≤ ~35); opening page 1
  0.11 s; Add: CB7 0.40 s (was 0.48, Step 49 ~0.37), Atomic War RAR4 0.52 s (0.79; 0.53), Bride's 201 MB RAR5 2.2 s
  (3.6; 2.9), thumbnails then 0.06–0.11 s (24 pages), 0.16 s (36), 0.8 s (36 big scans, was 1.5 s one at a time); the
  grid's visible cells 0.06 s once they're made.
- **Normal steps no longer stop for memory pressure "warning" or an open browser** (Terry: he needs his browser during
  steps). `mac-check.sh` (emulator / mac) refuses only at "critical" or heavy swapping (> 64 MB in 10 s) and with
  `--wait` retries for up to 20 minutes; speed numbers under "warning" are "indicative only"; `device-test.sh` reruns
  failed emulator tests once before they count. Strict mode is only for timing sessions.
- **A lighter emulator for normal steps** (`tools/emulator.sh light`: no window, no audio, quick boot from the saved
  snapshot): macOS counts ~5.8 GB against it instead of ~7.2 GB (~1.3 GB saved), boots in ~5 s. Less RAM isn't possible
  (it raises anything under 4 GB to 4096 MB). Timing sessions keep the cold boot with a window (`tools/emulator.sh timing`).
  Seen once on its first run: Android's own system process crashed (a Bluetooth "hardware error", then system_server's
  garbage collector); after a restart of the emulator every test passed. Watch whether it comes back.

## 26 Nov 2026 – Experiment 3: text in pictures (OCR) (measured only; nothing added to Reed)
- **Waiting for Terry's yes** before anything is built into Reed.
- **Decision (proposed):** PaddleOCR PP-OCRv5 mobile (detector + English recogniser, ONNX, Apache 2.0, 12.7 MB) on
  Reed's own onnxruntime 1.28.0, with a reading order of our own (XY-cut), and the "path and ears" rule for deciding,
  line by line, what the narrator reads (docs/experiment-3-ocr.md).
- **Why:**
  - Pass bars and the decision rule written down first. Test book "Reed Test Pictures TEST 51" (15 pictures, 101 lines,
    `tools/make-test-ocr-book.py`) with a Kokoro narrator (clean + messy copies) and true word times.
  - **Accuracy score:** B 97.3 (emulator) / 97.4 (Mac); ML Kit 89.7 (96.7 with our reading order); Tesseract 82.3. B
    read all three handwriting fonts and the 3-column clipping without a mistake.
  - **Emulator:** load 0.11 s, ≤ 0.63 s a picture, 235 MB peak, 16 KB ok.
  - **Alignment:** 100% of lines decided right, 0 unread lines placed, picture word starts median 32 ms, 99.7% within
    150 ms (clean and messy). Real chapters (Carol, Pride and Prejudice…): 150 OCR lines, 4 placed, all heard there by
    Whisper, 0 unread placed. Dawnshard: no text in its chapter pictures.
- **ML Kit not chosen:** less accurate, a false find on a picture with no text, and its SDK schedules uploads to
  Google's logging service (seen in logcat), against "everything on the phone".
- **Rule history:** "path only" placed 7 unread lines on real chapters (LibriVox notices); "listen then match" failed
  TEST 51; "path and ears" (3.1) passes everything. The real chapters were seen while making it, so a fresh illustrated
  book checks it before Reed relies on it.

## 27 Nov 2026 – Quiet mode, emulator tests on GitHub, cloud sessions (Terry, overnight run)
- **Quiet mode is the default** whenever Terry hasn't said otherwise, so he can work on the Mac while Claude works: no
  emulator and no Python AI models on the Mac, only the fast computer tests; Gradle capped in gradle.properties (2 workers,
  1.5 GB heap, Kotlin daemon 1 GB, both quit after 60 idle seconds). Measured: the fast tests from scratch peak 2.4 GB of
  Java memory, a full from-scratch app build 3.3 GB (target ~3 GB). `tools/free-memory.sh` stops everything Reed-related
  and prints how much came back. Heavy work only on Terry's word; then `tools/gradle-heavy.sh` (the old 3 GB + 1.5 GB).
- **Emulator tests run on GitHub** (`.github/workflows/emulator.yml`): an x86_64 emulator with KVM on ubuntu-latest,
  after every merge to main and by hand. The app gains an x86_64 copy only there (`-Preed.allAbis=true`); the APK Reed
  ships stays arm64. Nothing copyrighted is uploaded. Why: the Mac's emulator takes ~6 GB, which Terry needs. First green
  run: 221 passed, 9 skipped, 0 failed, ~28 min; ~1,250 of the 2,000 free minutes a month with ordinary CI. Getting there
  took 3 fixes: free disk (the runner had 4 GB, the emulator needs 7.5), animations ON (Reed respects "Remove animations",
  5 cover-flight tests need them), a Pixel 8 screen (a panel was off-screen on the default small one).
- **Claude Code cloud sessions** can code, build, run the computer tests and push branches (`tools/cloud-setup.sh`);
  Dawnshard, the Mac's emulator and its data, timing sessions and the five-book tests stay on the Mac. Domains for the
  environment's network access: CLAUDE.md "Testing on devices".

## 27 Nov 2026 – Step 52's sealed OCR exam passed on precision; build plan written
- Experiment 3's rule ("path and ears" v3.1) ran once, frozen, on a book it had never seen: Just So Stories (Gutenberg
  #32488, illustrated; LibriVox, Reynard T. Fox). 0 of 70 unread picture lines placed. No rule change.
- Recall couldn't be tested (the narrator reads no picture text at its place in this book); TEST 51 and Pride and
  Prejudice stay the evidence for it.
- New finding for the build: scanned pages that repeat the book's own text (this edition has 190) must never compete with
  the text; the plan skips picture lines that repeat nearby sentences.
- The build plan (docs/plan-step-52-ocr.md) waits for Terry's yes; no Reed code changed.

## 27 Nov 2026 – Step 52 built on a branch (heavy window), NOT merged: waiting for Terry's yes
- PaddleOCR is in Reed on branch `step-52-ocr`: the OCR engine in pure Kotlin (sync-engine) run by onnxruntime (:speech),
  the "path and ears" rule ported line for line (identical to Python on 456 lines), database v31 (additive: three new
  tables and one column), and a quiet "pictures" stage in the queue after each chapter's word pass. Results:
  docs/results-step-52.md.
- Terry's three questions were answered with the recommended options as CHOICE commits (each one `git revert` away):
  books already in the Library are read in the background (`SyncPlan.PICTURES_IN_BACKGROUND`); no user switch until 52b
  (`ReedApplication.PICTURES_ON` is the developer switch); the models ship in the APK (+11.8 MB debug).
- Not built yet: moving the sentence starts next to a read picture line (plan §3). Read lines get their own times; the sync
  map is never written, so Dawnshard stays byte-for-byte the same.
- Finding: chapter finding (one file without markers, and the multi-file matcher) shares the audio by the text's words
  only, so a book whose narrator reads a lot of picture text (TEST 51) gets its chapters misplaced. Fix later: count the
  picture lines worth trying (it changes chapter finding, so it needs the floors).
- Merged into main the same day: Terry said yes to the three recommended answers, to keeping every choice listed in the
  report, and to merging. ~/reed-step52-rollback/ is no longer needed (delete it once Terry says so).

## 27 Nov 2026 – PROPOSAL (waiting for Terry's yes): the floors' aligner folders for cloud sessions
The four public-domain floors (RealBookAlignmentTest) read `testdata/<book>-aligner/`: Reed's exported loudness per chapter
(`c<N>.f32`), the text units (`c<N>.tsv`), `chapters.tsv` and the measured truth (`truth.tsv`, `words.tsv`). They are made
from public-domain books only (Jekyll, The Call of the Wild, A Christmas Carol, Pride and Prejudice; never Dawnshard), but
on an emulator, so `tools/fetch-public-books.sh` can't download them. What the floors need: ~33 MB (Jekyll 4.6, Call of the
Wild 5.8, Carol 4.5, P&P 18.7); the word tests' `audio16k/` would add ~1 GB and stays on the Mac.
Options:
1. **A release file on Reed's own private GitHub repo** ("testdata-aligner-v1", one .tar.gz, ~15 MB compressed), its SHA-256
   in `tools/public-books.tsv`; `fetch-public-books.sh --aligner` downloads it with `gh release download` (the cloud
   session already pushes to GitHub, so no new account or domain). Not a commit, so "never commit testdata" holds; only
   people with access to the private repo can get it. Undo: delete the release.
2. Git LFS in the repo: these files would then be committed (against "never commit testdata"), and LFS has its own storage
   and bandwidth limits. Not recommended.
3. Make them in the cloud: impossible as they are (they come from Android's own decoder on an emulator); a desktop MP3
   decoder gives slightly different loudness, so the floors would have to be re-measured for the cloud and would no longer
   be the same check as on the Mac. Not recommended.
4. Another storage service (a bucket, a drive link): a new account, a new domain to allow, and the files outside the repo's
   access rules. Not recommended.
**Recommendation: option 1.** It keeps one source of truth (made on the Mac, checked by checksum), costs nothing in
GitHub minutes, and Dawnshard can never be in it (the pack script would list the four folders by name and refuse
anything else). About ½ hour of quiet work (the pack script, the release, the download option, a cloud test run).
Question for Terry: is a release file on the private repo OK for these public-domain-derived numbers?

## 27 Nov 2026 – Sessions: cloud by day, the Mac at night, GitHub for checks (Terry; his company allows cloud sessions)
- By day Reed's work runs in Claude Code cloud sessions (environment "Reed"), so the Mac carries no load; at night the Mac
  does heavy time (Dawnshard, the emulator, timing, merges of "Waiting for the Mac"); by day the Mac is only a fallback in
  "GitHub-first quiet mode". One Claude Code session by day, up to two at night (Terry's usage is shared with work).
- Reed runs from docs/todo.md with standing prompts (docs/prompts/), one report file per session and a daily report
  (07:00 IST, GitHub Actions). Details: CLAUDE.md "Sessions: cloud, Mac and GitHub".
- Test data for the cloud: release testpack-v1 on the private repo (Terry said yes to option 1 of the proposal above);
  the models are mirrored in release models-v1. CI now runs only on main, on demand and on "[ci]"/"[floors]" commits
  (cloud sessions test for free); the emulator job on main, on demand and "[emulator]", at most ~3 a day.
- Why: a check that reported green while running nothing (the emulator job, 27 Nov) and a lost backup (the v30 copy) were
  both predictable; test minimums, the copyright guard, pinned backups and the folder sync prevent the next ones.

## 27 Nov 2026 – Night shift: only the Mac (at night) and GitHub (replaces the cloud-session setup of the same day)
- Claude cloud sessions can't be used (the team's GitHub connection for Claude is off). Terry's day belongs to his job:
  by default no Reed work runs on the Mac by day and Reed uses none of his daytime Claude usage.
- All building and testing happens in night runs: `tools/night.sh N` runs Claude Code headless, one fresh run per item of
  docs/todo.md, with the Mac emulator, the Dawnshard checks and local builds, then winds down so the Mac is light by
  morning. Unattended permissions: `dontAsk` + no prompts + allow/deny lists in .claude/settings.json (never skipping
  all checks).
- Reports and answers go through GitHub issues ("Reed night report <date>", label night-report); a morning watchdog
  (08:00 IST) opens "No night run last night" when no report arrived. CI is a second check on main only; the emulator
  job only on demand or "[emulator]".
- Removed from the cloud setup: tools/cloud-setup.sh and its check workflow, tools/fetch-testpack.sh /
  make-testpack.sh and the release testpack-v1, tools/daily-report.sh and its workflow, tools/sync-laptop.sh and its
  launchd agent (uninstalled), tools/heavy.sh, docs/prompts/cloud.md / day.md / heavy.md, mac-check.sh --room.
  Kept: the test minimums, the copyright guard and hook, pinned backups, the flaky-test log, tools/minutes.sh, the models
  mirror (release models-v1, a fallback for Gradle), docs/inbox/, tools/fetch-public-books.sh (a fresh Mac).
- Why: one place does the heavy work (the Mac, at night, on the charger), and everything Terry needs to read or answer
  reaches his phone as a GitHub notification.

## 27 Nov 2026 – Terry's answers to the night-shift setup questions
- Automatic start: not yet. Terry starts `tools/night.sh` by hand for a week, then we revisit (no pmset wake schedule, no
  Full Disk Access).
- 5 hours a night for the first week; then decided from the usage numbers in the reports.
- GitHub Free stays; decided again in two weeks.
- GitHub minutes stay an estimate (tools/minutes.sh): the gh login's permissions aren't widened, because the unattended
  runs use that login; GitHub's billing page has the exact numbers.
- Why: start small and measure before automating or paying; keep the unattended login's access as narrow as it is.

## 27 Nov 2026 – The optional day session (part of the night-shift setup; off unless Terry starts it)
- `tools/day.sh H` (default 3 h; `tools/day.sh stop`) runs Claude Code headless once per item with docs/prompts/day.md and
  the night's permission lists, plus hard refusals for the emulator, adb, device-test.sh, gradle-heavy.sh and the Python
  AI venvs (`--disallowedTools`, so it isn't only a request in the prompt).
- It writes the code of [night] items that need neither Dawnshard nor the emulator, lets GitHub test it (CI now also runs
  on branch pushes whose newest commit says "[ci]"; job-level concurrency so a skipped push never cancels a real run),
  marks them "BUILT by day", and never merges. The night verifies and merges that work first.
- Light by design: no local Gradle except one quick compile when `tools/mac-check.sh --room` (back again: pressure
  normal and >= 4 GB available) says yes; memory checked every minute: "warning" pauses the running Claude (SIGSTOP of
  its process tree) until normal, "critical" stops the session; always ends cleanly (WIP pushed on its branch, main
  fast-forwarded, tools/free-memory.sh).
- Why: when Terry has usage to spare by day, the slow part of an item (writing code, CI rounds) can happen then, and the
  night spends its hours on what only the Mac can check.

## 27 Nov 2026 – Versions, the release key and tools/release.sh (Terry put Reed on his Redmi early)
- **Versions:** versionName X.Y.Z, where Y is the last merged step (0.52.0 after Step 52; a fix release on top of it is
  0.52.1), and versionCode = X·10000 + Y·100 + Z (0.52.0 = 5200). The versionCode only ever goes up: tools/release.sh
  refuses one that isn't higher than the last release's. Android refuses to update an app with a lower versionCode.
- **The release key:** ~/.reed-keys/reed-release.jks (alias reed, RSA 4096, valid 100 years; certificate SHA-256
  23:81:7E:45:…:FF:D4:22), its password only in the macOS Keychain (item "reed-release-keystore"). Never in the repo, never
  on GitHub (no secrets), never made again: Android only installs an update signed with the SAME key, so a lost key means
  uninstalling Reed, which wipes the phone's library. Terry keeps his own backup of the file and the password.
- **tools/release.sh:** always on this Mac (the key never leaves it), never in GitHub Actions and never in unattended
  runs (tools/unattended-deny.txt). It builds the signed arm64 APK, checks its signature and 16 KB alignment, tags
  vX.Y.Z and makes a private GitHub pre-release with Reed-X.Y.Z.apk, its SHA-256 and plain-language notes
  (docs/releases/vX.Y.Z.md). An existing release is reused, never rebuilt. `--to-phone SERIAL` copies the APK into the
  phone's Download folder, only when Terry asks in that session.
- **The release build isn't shrunk by R8 yet** (CHOICE): the first release runs exactly the code the tests ran; R8 for
  Reed comes with the Baseline Profile (list item 14).
- **Phone safety:** every adb tool goes to the emulator only (tools/emulator-serial.sh: an "emulator-" serial that also
  reports qemu = 1); device-test.sh refuses anything else; unattended runs may use adb only as `adb -e` or with an
  emulator- serial, and are refused installs, pushes and shells on the phone, release.sh and the Keychain. Those refusals
  are in tools/unattended-deny.txt (passed as --disallowedTools), not in .claude/settings.json, because that file also
  applies to sessions Terry is at, which may use the phone by its exact serial (Terry's yes, 27 Nov).

## 5 Dec 2026 – The weekend run (Terry gave the Mac to Reed for the weekend)
- `tools/night.sh --until "Mon 06:30"`: one long unattended run through the list (docs/plan-weekend.md has the order and
  the caps), with a clean early stop, pause/resume (also from the phone, by comments on the weekend issue, trnzdeus only),
  item caps and BLOCKED parking, waiting out Claude's usage limit, the battery rule, a heartbeat with an hourly launchd
  check, and the release script pausing the run for a phone install. Tested with tools/test-night.sh (a fake Claude).
- night.sh now chooses the item (ITEM=…) instead of leaving it to the run, so it can count each item's time and failures.
- R1–R4 (Razorblade) first; 52d part 2 is folded into R3 (both listen for spoken chapter titles); 52c takes DB v33 if R3
  takes v32; 52b is built to the unconfirmed prototype v14 look as a listed choice; new: sync problem reports (W10).
- Local-only notes go to local/ (git-ignored and refused by the copyright guard): testdata/ stays read-only for night
  runs (two attempts to loosen that rule were refused; a new folder needed no loosening).
- Why: a weekend is ~43 hours; without caps one stuck item could eat it, and without a heartbeat and the phone issue
  Terry couldn't tell whether it was still working.

## 5 Dec 2026 – R2: sync safety rules (after Razorblade Tears)
- **The sweep runs only on a confident sync of this exact pairing** (`ChapterText.mayHighlight`): the saved sync must be
  for the same audio stretch and text as the chapter now, and not unsure. Still preparing, a different pairing (chapters
  found again), unsure or a guess: no sweep, chapter-level follow with the existing look. An older engine's sync of the
  same pairing still shows while it's redone (as since Step 40).
- **Short audio is judged too** (`SectionCheck`): 200+ words in under 2 minutes is always "too fast" (Razorblade's 28 s
  credits track had a 493-word chapter, 1,056 wpm, and counted as synced). Short audio is never called too slow.
- **A guess is unsure**: when the aligner finds no placement and spreads sentences evenly, the chapter is reported SYNC
  UNSURE. Kept in memory only (no database change in R2); a later database item may store it.
- **Every jump moves the audio with the page** (`ReedAudioPlayer.jumpWithPage`, `ChapterSync.jumpTarget`): Chapters
  panel rows, bookmarks, highlights and word-card mentions; a seek when the book is loaded, else its saved listening
  place (before: silently skipped); a contents row without a time goes to its paired chapter's start.
- Why: a confident highlight on the wrong words, or text and audio in different chapters, is worse than no highlight.

## 5 Dec 2026 – R3: the chapter-opening listening check (Terry's idea; docs/plan-razorblade.md "R3")
- **What it does:** once per book, in the background, Reed's speech model hears each audio chapter's opening (from its
  start; 45 s from the first heard word, at most 90 s decoded), and the words are compared with every section's title +
  first 200 words (`OpeningCheck`, sync-engine; share of heard words found in order, misheard words forgiven).
- **The rule** (`OpeningCheck` v1), numbers chosen on the five tuning books' 109 chapter openings only (never Razorblade):
  - clear = best score ≥ **0.40** and ≥ **0.20** above the runner-up (right sections scored 0.44–0.99; the best wrong
    section at most 0.28, once 0.42 on a 24-word opening, with the right one at 0.96);
  - no text (credits, an intro) = best below **0.25** (Dawnshard's end credits 0.14), or the best match is a page that's
    normally not read (copyright, "Also by"… by name: an announcement reads the same facts);
  - a short section (< 300 words: a preface, a title page) read just before a chapter still agrees with that chapter
    (A Christmas Carol's first file reads the preface before Stave One).
  Result on the tuning books: 109 of 109 verdicts agree with the right pairing, and the pairing with listening is
  unchanged. Razorblade (judged only, never tuned on): 47 of 47 right (45 clear, both credit tracks "no text").
- **How it's used:** the chapter matcher takes the verdicts as costs (a clear verdict ±8, twice a title agreement;
  "no text" makes the audio extra). Books with markers or one file per chapter are paired again (a chapter whose text
  changes is synced again: a saved sync only counts for the same audio and text). One file without markers keeps its
  order (nothing to pair). Any chapter whose opening sounds like other text is **doubted**: SYNC UNSURE, no sweep.
- **Track-number titles:** audio chapters named only by their own place ("Chapter 1", "Chapter 2"… counted from 1) carry
  no chapter numbers; the matcher ignores those titles (lengths and listening decide). Razorblade without listening:
  45 of 47 right at once (the credits need the listening).
- **Kept** per book in `books/<id>/opening-check.tsv` (numbers only, no words; removed with the book), not the database:
  no DB version used (v32 stays free). To move it into a table later, a DB item reads these files once.
- **Phone limits:** openings decoded 3 at a time, then the model loaded for the listening only (Step 45's lesson).
  Emulator, TEST R3 copy (11 tracks): 33 s, PSS most 374 MB, above 300 MB for ≤ 1.5 s at a time.
- **Not done here (52d part 2's placement):** moving a one-file book's chapter break to where the title is heard. The
  check only doubts a wrongly placed start; the placement stays with W7.
- Why: names and lengths can both be fooled (Razorblade's track numbers); hearing the text is independent evidence.

## 5 Dec 2026 – R4: Reed 0.52.1 ready for the phone (the Razorblade fixes)
- Version 0.52.1 (code 5201): a fix release on top of 0.52.0 (the rule from 27 Nov: R1–R3 are fixes, not a new step).
  Notes in docs/releases/v0.52.1.md. No APK made by the night run: Terry runs `tools/release.sh --to-phone` in a session
  he's at (the key and the phone).
- Why: R2 and R3 change what Terry sees on the Redmi (Razorblade re-paired, no sweep on doubtful chapters); he checks it
  on the phone with three chapters (3, 17, 40, as in docs/phone-checklist.md "R3").

## 5 Dec 2026 – W7 (Step 52d): nested contents and heard chapter titles (docs/results-step-52d.md)
- **Finder version 8:** a run of ≥ 3 contents entries nested under one parent, each starting at its own heading, under a
  parent with ≤ 300 words of its own, are chapters (Just So Stories: 12 of 12 paired, was 1). Page-number entries never.
  A book saved by finder 7 whose sections are unchanged keeps its chapters as saved (no re-finding, no re-sync); only
  changed books are looked at again. Why: a version bump alone would have re-found every one-file book's breaks.
- **TitleBreak v1 (on, `ReedApplication.TITLE_BREAKS_ON`):** a one-file book's found break moves to 0.75 s before the heard
  chapter title. Earlier always; later only when the words before the title are book text (≥ 75% the previous chapter's
  ending, or ≥ 15% with no spoken-notice words). Only found neighbours limit a move. Why: the first version (any heard
  title) moved all 9 of Jekyll's right breaks past LibriVox's notice; this one moves 0 of 127 right breaks on the five
  books and puts TEST 51's one-file breaks right (11 of 12, was 0).
- Cost: ~2.8 s per break on the emulator (the model loaded per chapter); breaks already found are never heard again.
  To switch it off: `TITLE_BREAKS_ON = false` (the refiner then gets no speech model; breaks as before).

## 5 Dec 2026 – W9a: polish round (Find, badge legibility, chapter names), no new look
- **Chapter names are tidied where they're SHOWN, never where they're found or saved** (`ChapterTitles.tidy`, used by
  the top bar, Chapters panel, player, bookmarks and the Library). Why: saved chapters carry a finder version; changing
  the names there would mean re-finding (and maybe re-syncing) every book, and the matcher, the listening check and
  sync would see different text. Shown-only is free: books added long ago get the tidy names too. Rules: capitals with
  small lower-case words count as capitals ("PRIDE. and PREJUDICE" → "Pride and Prejudice"); "Chapter I. Into the
  Primitive" → "Chapter I: Into the Primitive" (as the staves); a paragraph-long name → its first sentence, ≤ 80
  characters. An audiobook-only title tag that is a lower-case machine file name ("just_so_stories_05_…_64kb") becomes
  "Chapter 5" (only new audiobook-only imports; saved names are kept).
- **Find folds the book once per opening** (`BookFind.Index`), not on every search; a stale search stops early. Pride and
  Prejudice: 25 ms to fold, < 1 ms per search on the Mac (was ~25 ms of folding per search). Memory: about twice the
  book's text while the panel is open, dropped when it closes.
- **Badges:** measured, not changed: the cream icons on the 78% dark pill are 7.8:1 on a white cover and 16:1 on black
  (bar 4.5:1; `KindBadgeContrastTest` guards it). Whether the badge covers part of a cover's printed title, and Find's
  look, stay for the polish mockup round (todo item 10).

## 5 Dec 2026 – W9b: landmark clips with a wrong time, "filter 5" tried and NOT kept
- **Decision:** filter 5 (each clip's heard words slid ±30 s along the chapter's pause map; dropped when another place
  fits clearly better) stays in the code, switched off, like Step 46's filter 4. Nothing changes in the app.
- **Why (docs/results-w9b.md, the rule written before measuring):** two versions, each tuned on Dawnshard's tuning set
  only. Both catch most clips shifted ±20 s (v1: 0–2 used per book, was 7–54), but both drop right landmarks on A
  Christmas Carol (v1 −0.72 points, v2 −0.48; v1 also P&P −0.40). The dropped Carol landmarks were nearly all right: on
  that recording the words-against-pauses signal misleads, so no limit makes it safe for every narrator.
- **Next idea (not built):** compare the decoded clip's own loudness with the chapter's loudness map at the time it
  claims. A seek error is then visible directly, whatever the narrator or room noise.

## 5 Dec 2026 – W9c: Android 8.0 emulator, the comic helper ends cleanly
- **Decision:** a second Mac AVD, Reed_API26 (Android 8.0 = Reed's minSdk), started empty each time (`-wipe-data`;
  `export REED_AVD=Reed_API26 && tools/emulator.sh light`). Reed's comic helper now waits for the helper's BYE (posted
  after `onDestroy`) before killing it, then until Android has seen it die. tools/device-test.sh fails a run (or a rerun)
  whose test app couldn't be installed.
- **Why (docs/results-w9c.md):** on Android 8.0, killing the helper too early counted as a service crash and delayed its
  next start 1 s, 4 s, 16 s… ("looks damaged" under the 10 s stall watch); AGP 9.5 can't replace an installed test app
  there and then reports success with no tests run. All 242 on-phone tests: 227 passed, 15 skipped, 0 failed on 8.0.

## 5 Dec 2026 – W9d: the release is shrunk by R8 and carries a Baseline Profile
- **Decision:** the release build is shrunk and optimised by R8 (the rules the benchmark build has used since Step 34b;
  this ends the 27 Nov CHOICE "the release build isn't shrunk"), and Reed ships a Baseline Profile written as rules
  (app, data and the :archive helper's start path; the background maths left to the just-in-time compiler), installed
  on sideloaded phones by androidx.profileinstaller. release.sh keeps R8's mapping file (gzipped) with each release.
- **How it's proven:** on-phone tests can run against the R8 build (`-Preed.testBuildType=benchmark`): the full suite
  with test-only keep rules for Reed's own classes (its tests call them directly), and R8SmokeTest against Reed shrunk
  exactly as released (`-Preed.r8Strict=true`, screen only). 97 / 0 failed and 2 / 0 failed; the real release never gets
  the test keep files. docs/results-w9d.md.
- **Why rules, not a recorded profile:** recording needs the Macrobenchmark plugin, which installs its own build of Reed
  under Reed's package name (a signature clash with the emulator's Reed and its books) and a library with books to
  walk through; package rules cover the same screens with nothing to re-record when screens change.
- **Why:** APK 80.7 → 70.9 MB; first openings compiled ahead of time (Step 34c's 110–340 ms panel openings, the comic
  helper's 0.32 s cold start). The speed itself is judged on the phones (docs/phone-checklist.md W9d).

## 5 Dec 2026 – W11: the weekend's work ships as 0.52.1 (not 0.52.2)
- 0.52.1 (code 5201) was made ready by R4 but never built or installed (no tag v0.52.1). W5–W10b merged after it, all
  under Step 52 (52c, 52d) or fixes, so the release ready for Terry stays 0.52.1 with its notes widened
  (docs/releases/v0.52.1.md) instead of a 0.52.2 nobody would ever see 0.52.1 before.
- Why: one release, one install, one set of spot checks on the Redmi. To switch: bump to 0.52.2 / 5202 in
  app/build.gradle.kts and move the "Also in this release" part into docs/releases/v0.52.2.md.

## 6 Dec 2026 – W10: sync problem reports kept inside Reed (DB v33)
- Decision: "Report a sync problem" (Aa → "Sync looks wrong?", the Chapters long-press) first tries a fix on the phone
  (the chapter-opening listening check heard again, re-paired only when clearly strong, then the chapter re-synced; the
  old sync stays in use until the new one is saved), then keeps a report. Reports and a per-book detailed sync log live
  in Reed's database (v33: `sync_reports`, `sync_log`, `sync_logging`). "Export reports" writes one zip to Downloads;
  `tools/fetch-reports.sh` (Terry only, phone plugged in) copies it to local/reports/ and prints a summary.
- No book text: a log entry is a kind plus named NUMBERS (`SyncLogEvent` has no place for text); reports hold IDs,
  times, the book's own title and the reader's own note. The on-emulator run checks every 4-word run of the chapter's
  text against the export.
- Reports have no foreign key: they stay until deleted, even after their book is removed (its title is copied). The
  logging switch goes with its book. Logging: 14 days at most, off when its report is marked fixed, 20 MB per book (the
  oldest entries dropped), no internet permission.
- Why: apps can repair their own data (a pairing, a chapter's timings), but a bug in Reed's code needs a developer: the
  phone tries first, and only what it can't fix reaches the Mac, with numbers Claude Code can diagnose.
- How to turn it off: remove the `syncReport = …` line in BookScreen.kt (no entry points), and the Settings section by
  passing `syncReports = null`; the tables stay (additive).

## 6 Dec 2026 – W12: the release ready for Terry is 0.52.2 (code 5202)
- Decision: W12 (written by the Reed chat) asked for 0.52.2 after W8 and W10, so the version goes 0.52.1 → 0.52.2
  (5201 → 5202) although 0.52.1 was never built or installed. docs/releases/v0.52.2.md lists W8 and W10 and points to
  v0.52.1.md for the rest since 0.52.0 (the phone still has 0.52.0).
- Why: W8 and W10 (DB v33, a new screen) are a visible change worth their own version; codes only go up, so skipping
  5201 costs nothing. Replaces W11's "ships as 0.52.1" entry above.

## 8 Dec 2026: night runs may run on battery
Terry asked that a night run no longer needs the charging cable. tools/night.sh now starts on battery with at least 50%
charge (REED_BATT_START) and winds down safely below 25% (REED_BATT_FLOOR: the current step gets 10 more minutes, then
the wind-down, which needs ~20 minutes of charge). Why a floor and not "never stop": a Mac that dies mid-run leaves a
half-written branch and no report. How to switch back: REED_BATT_START=101 (never starts on battery).

## 8 Dec 2026: "Narrator is here" v2 keeps the reader's pairings in a file, not the database (RW2)
"Move the sync here" pairs the audio playing with the tapped sentence's section. That choice is saved per book in
books/<id>/user-pairing.tsv (audio chapter start ms, the tapped sentence, when; numbers only) and given to the chapter
matcher as a sure listening verdict, so every re-pairing keeps it and the listening check never overrides it. Why a file:
the listening check's verdicts already live in a file next to it (opening-check.tsv) and the matcher takes them as costs,
so no database version was needed (DB stays v33). The anchor itself is an ordinary user correction (table `landmarks`).
Also chosen: an anchor syncs its whole chapter again at once (first in the queue; a running sync of it restarts) instead
of a ±90 s stretch first, which would need a "partly synced" chapter state. How to switch back: NarratorHere.tap's ANCHOR
and MOVE branches → the old TooFar / NotReady answers, and the menu's `visible` back to `timeline?.startOf(id) != null`.

## 8 Dec 2026 – RW4: a title drawn as a picture counts as a heading (finder 9), listening rule 2
- Decision: in `BookSections.nestedRuns` a picture inside a heading counts by its alt text when no heading of text opens
  the entry (Rhythm of War's interludes become sections). Shown names are NOT taken from the alt text (capitals tidy
  worse than the contents label). One-word audio-only names ("Music", "Credits") count only as a whole name; longer
  phrases ("Opening Credits") anywhere, as before (a CHOICE: the plan said whole names only). Listening rule v2: every
  book's openings are heard again once, because verdicts name sections by number and Rhythm of War's numbers changed.
- Why: docs/diagnosis-rhythm-of-war.md misses 1 and 3/track 18; results in docs/results-rw4.md (123 → 135 of 136).
- How to switch back: `BookSections.of(…, pictureHeadings = false)` by default and FINDER_VERSION 8; ChapterMatcher's
  `looksLike` back to one rule for both lists; OpeningCheck.VERSION 1.

## 8 Dec 2026 – RW3: the release ready for Terry is 0.52.3 (code 5203)
- Decision: RW2 changed the app ("Narrator is here" v2), so as docs/plan-rhythm-of-war.md "RW3" says, 0.52.3 (5203) is
  made ready: version + docs/releases/v0.52.3.md, no APK (Terry runs `tools/release.sh --to-phone`). RW1 changed only Mac
  tests. No database change (v33), so it installs over 0.52.2 like any update.
- Why a patch number and not 0.53: the middle number follows the last merged numbered step (Step 52); RW items aren't
  numbered steps.

## 8 Dec 2026 – RW5: the aligner retries with a wider beam when it finds no placement
- Decision: `PauseRhythmAligner.BEAMS` = 25, 50, 100. The search runs with 25 as always; only if it finds no placement
  (it would spread the sentences evenly, a guess) is it run again with 50, then 100. Only without anchors or preferences
  (with them, LandmarkAlign's own "leave the landmark out" handles a failure). Engine version stays 10 (a CHOICE).
- Why: in long chapters a cheap wrong answer (skipping audio as "no text") pushed the right one out of the beam; 7 rightly
  paired Rhythm of War chapters guessed until the landmark pass (docs/results-rw5.md). A chapter that fits with 25 is
  placed exactly as before: the five books' numbers are identical, Dawnshard byte-for-byte.
- Engine version: not raised, because only chapters that used to guess change; raising it would re-sync every chapter of
  every book in the background for nothing. Chapters saved as a guess before keep their landmark-pass timings (which
  already fixed them on track 5). To re-sync them anyway: ENGINE_VERSION 11.
- Misses 2 and 3 (closing credits; Part pages read from pictures) left unchanged: the "opening heard later" rule would
  also accept 13 deliberately wrong pairings on Rhythm of War (docs/results-rw5.md).
- How to switch back: `BEAMS = doubleArrayOf(25.0)`.

## 8 Dec 2026 – T2: the release ready for Terry is 0.52.4 (code 5204)
- Decision: F1, F2, F3 (and RW4, RW5 after 0.52.3 was made ready) changed the app, so as the T2 item says, 0.52.4 (5204)
  is made ready: version + docs/releases/v0.52.4.md covering everything since 0.52.2 (0.52.3 never went on a phone), no
  APK. No database change (v33), so it installs over 0.52.2 like any update.
- 0.52.3 is skipped, never released: version codes only go up, and nothing was built or tagged for it.
