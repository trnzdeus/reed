# Diagnosis: Razorblade Tears (R1, night 5 Dec 2026)

Terry's own copy (EPUB + one M4B, 12:00:25, 47 chapter markers named "Chapter 1" … "Chapter 47") synced wrongly on the
Redmi: the flowing highlight ran before the narrator began, and tapping chapter 3 moved the text but not (audibly) the
audio. No app code was changed. Chapter numbers, times, scores and counts only; the heard words and first sentences are in
local/razorblade-tears/diagnosis-full.md (local only).

## Summary in plain words
**Reed pairs every audio chapter of this book with the wrong text, always one chapter later.** The audiobook's first
track is a 28-second opening announcement (credits), so its track "Chapter 3" holds the book's Chapter Two, and so on.
Reed believes the track names, so track "Chapter 3" gets the ebook's Chapter Three. Listening to the start of every
track with Reed's own speech model proves it: all 45 narrated tracks clearly match the section one before Reed's choice
(scores 0.78–1.00, the runner-up at most 0.34). Both bugs Terry saw follow from this one mistake. Track 47 (48 s) is closing credits.

## 1. Reed's own pairing (Q1)
How it was run: `RazorbladeDiagnosisTest` (app unit test, skips without testdata) calls exactly what the app runs at
first play, on the Mac: `Mp4Chapters.read` → `ChapterFinder.find` → `BookSections.of` → `BookSections.chapters` →
`ChapterMatcher.match` (`app/.../audio/ChapterLoader.kt:72-99`).

- The book has 56 sections: 5 front (Title Page, Contents [not listed], Copyright Notice, Dedication, Epigraph), 45 chapters
  ("One" … "Forty-five", sections 5–49), 6 back (Acknowledgments, Also by, About the Author, Newsletter Sign-up, Contents
  [not listed], Copyright).
- Reed's result: audio track n → section n + 4, i.e. **track "Chapter n" ↔ ebook Chapter n** for n = 1…45; track 46 →
  Acknowledgments; track 47 → About the Author. No track is "audio only". The heard truth: track 1 = opening credits,
  track n (2…46) = ebook Chapter n − 1, track 47 = closing credits. **All 47 pairings are wrong.**
- Status Reed gives each (the "sync unsure" check, `sync-engine/.../chapters/SectionCheck.kt:26-30`, words per minute
  outside 75–320, judged only when audio ≥ 2 min and text ≥ 200 words):
  - 17 tracks: SYNC UNSURE (e.g. track 2: 3.6 min of audio for 2,439 words = 674 wpm) → no sentence highlight;
  - 27 tracks: "synced" although the text is wrong (their lengths happen to be within 75–320 wpm, e.g. track 3: 18.0 min
    for Chapter Three's 1,612 words = 90 wpm) → a confident sentence highlight on the wrong text;
  - 3 tracks never judged (too short): track 1 (credits, 0.5 min, paired with Chapter One: 493 words = 1,056 wpm),
    track 46 (paired with Acknowledgments, 141 words), track 47 (credits, paired with About the Author).
  - Whether a chapter is "synced" or "still preparing" on the phone depends on how far the background queue got; the
    pairing above is fixed at first play and saved (finder version 7), so every later sync uses the wrong text.
- **The code that decides:** `ChapterMatcher` (`sync-engine/.../chapters/ChapterMatcher.kt`), a dynamic-programming walk
  along both lists in order (match / skip audio / skip text). It uses order, titles AND lengths:
  - title cost (`:152-160`): both titles have a number → −4 if the numbers agree, +4 if not;
  - length cost (`:121-125`): 1.5 × |ln(audio length ÷ expected length)|, capped at 6;
  - skipping a short track costs 2.0 (`:139`), skipping text by size or name (`:143-149`); "Dedication" and "Epigraph"
    are not in the not-narrated names (skipped only because they're short).
  - Here the markers' names are **track numbers**, not the book's chapter numbers. The by-name path gets −4 per chapter
    (45 × −4 = −180) and pays only the capped length costs, so it beats the right path, which gets +4 per chapter for
    "disagreeing" numbers although its lengths fit almost perfectly (117–153 wpm, spread 8).
- What-if (test only): with titles that are just "Chapter <its own track number>" ignored, the same matcher pairs
  tracks 2–46 exactly as heard (45 of 45). Only the two credit tracks stay wrong (track 1 → Dedication, track 47 →
  Acknowledgments): lengths alone can't tell credits from a short page; listening can.

## 2. The listening check on the Mac (Q2, Terry's idea)
How it was run: `RazorbladeListenStudy` (sync-engine test, only with `REED_R1_LISTEN=1`): the first 90 s of every track
decoded with ffmpeg (16 kHz mono), heard with Reed's own model and Kotlin path (`Fbank` → onnxruntime desktop →
`CtcGreedy`) in 15 s pieces; everything before the first heard word skipped; 30 s of words from there, normalised
("Twenty-One" = "21", case and punctuation ignored) and scored against every section's title + first 120 words (share of
heard words found in order; a misheard word counts when ≥ 75% of its letters agree). One JVM, the model loaded once;
47 tracks heard in 51 s on the Mac.

| track | first sound | first word | Reed's section | heard best (score) | runner-up (score) | agrees |
|---|---|---|---|---|---|---|
| 1 | 2.9 s | 7.2 s | 5 One | 51 Also by (0.31) | 55 Copyright (0.31) | no: credits, no real match |
| 2 | 0.0 s | 2.6 s | 6 Two | 5 One (0.99) | 26 (0.23) | no |
| 3 | 2.6 s | 2.6 s | 7 Three | 6 Two (1.00) | 9 (0.21) | no |
| 4–46 | 1.0–2.5 s | 1.1–5.6 s | n + 4 | **n + 3** (0.78–1.00) | ≤ 0.34 | no (all 43) |
| 47 | 3.9 s | 4.0 s | 52 About the Author | 55 Copyright (0.24) | 5 (0.16) | no: credits, no real match |

- Narrated tracks: best 0.78–1.00 (median ~0.93), runner-up 0.17–0.34. Credit tracks: best ≤ 0.31, no gap to the
  runner-up. A rule like "best ≥ 0.6 and ≥ 0.3 above the runner-up, else no text" would get all 47 right here; R3 must
  choose its numbers on the five tuning books, never on this one (docs/plan-razorblade.md).
- The narrator starts talking 1–5.6 s after each marker (no music).

## 3. Why the highlight ran before the narrator began (Q3)
Path: player position (`ReedAudioPlayer.kt:389-456`, stamped) → `PositionPredictor` (`audio/sync/PositionPredictor.kt:26-51`)
→ per-frame loop in `BookScreen.kt:870-909` (`Timing.displayAt` with the 120 ms lead → `SyncTimeline.indexAt` →
`SentenceHold`) → `SweepTiming.position` (`SweepTiming.kt:55-109`) → `drawSweepMask` (`Highlight.kt:177`).
- **The cause here (most likely; the phone's log wasn't available):** the book opens at Chapter One and playback starts at 0:00, i.e. in **track 1, the 28 s opening
  credits, which Reed paired with Chapter One** (493 words). Track 1 is too short for the unsure check
  (`SectionCheck.MIN_AUDIO_MS` = 2 min), so it counts as synced: the aligner lays Chapter One's sentences over the credits,
  and the sweep runs through Chapter One while only the announcement is playing, before the narrator begins. At 0:28 the
  narrator really starts Chapter One, but Reed is now in track 2, paired with Chapter Two (674 wpm → SYNC UNSURE): the page
  jumps to Chapter Two and follows at chapter level only.
- What the sweep does in each state:
  - still preparing (no sync-map rows): no highlight, chapter-level follow (`BookScreen.kt:871`, `:1150`). No even-spread
    fallback in the screen. Caveat: `BookViewModel.showAudioChapter` (`:636-646`) loads any rows that exist for the range
    without checking they're current (older-engine rows kept during a re-sync are shown, by design).
  - SYNC UNSURE: no timeline at all (`BookScreen.kt:349`, `!audio.unsure`) → no sweep.
  - a guess: the aligner's own fallback `spreadEvenly` (`PauseRhythmAligner.kt:299`, `:575-594`) spreads sentences by
    expected length from the first loud frame when no path fits, and is SAVED AS A NORMAL SYNC (only logged as `fellBack`).
  - synced: the aligner's starts; inside a sentence the estimate until word times arrive. A wrong-text chapter that
    passes the wpm check (27 tracks here) looks exactly like this: a confident sweep on the wrong words.
- First-sentence window: 60 s only for the first narrated chapter or a chapter starting its own file
  (`ChapterText.kt:77-85`); every later chapter of a single M4B gets 3 s, and audio before sentence 0 can't be skipped
  (`PauseRhythmAligner.kt:451-463`). Fine for this narrator (talks within 1–5.6 s), but a track opening with > 3 s of
  music would pin the first sentence onto the music.
- A slower phone: if playback starts before the chapter is synced there is no highlight; when the sync arrives mid-play the
  sentence already playing keeps its old timing (`BookScreen.kt:792-813`, `:896`; "a sentence keeps the timing it started
  with") and `SentenceHold` keeps the shown sentence until the new timeline passes it. Neither caused this bug: with the
  wrong text, a finished sync is wrong on a fast phone too.

## 4. Why tapping chapter 3 moved the text but not the audio (Q4)
Path: Chapters panel row (`BookPanels.kt:513-514`, rows from `chapterLines` `:671-691`: one row per AUDIO track, named
after its paired section) → `BookScreen.kt:1532-1541`: the text jumps to the paired section's first sentence; the audio
seeks to the track's start **only if** `line.startMs != null && audio.thisBook` (the player has this book loaded,
playing or paused) via `ReedAudioPlayer.seekToBookPosition` (`:243`, `:374-379`).
- **The cause here:** the row "3" is track 3 paired with Chapter Three. The text jumps to Chapter Three; the audio jumps
  to track 3's start, where the narrator begins **Chapter Two**. So the audio always lands one chapter behind the text,
  and the narrator never reads what's on screen: it sounds as if the audio "didn't follow".
- Two more holes found on the way (they can make the audio truly not move):
  - `audio.thisBook` false (e.g. after a restart the pill shows the book idle, or another book is loaded): the text moves,
    the seek is silently skipped and the saved listening place isn't updated (`BookScreen.kt:1537`).
  - Before the chapters are found (first open) or if finding them failed (`ChapterLoader.kt:59-64`, not saved, retried),
    the panel shows contents rows with `startMs = null`: text only.
- Other jumps: there is no next/previous chapter control in the app, the notification or the lock screen (only −15 /
  +30 s and Bookmark, `PlaybackService.kt:78-96`); headset next/previous fall to Media3's defaults (by file: nothing
  useful for one M4B; not checked on a device). Bookmarks/highlights (`BookScreen.kt:1496-1526`) and word-card mentions
  (`:1374-1383`) seek only if `thisBook`; Play from here (`:1237-1277`) uses the sync map or the chapter start; the scrubber
  only within the loaded chapter; Back to narrator moves the text, never the audio; search results move the text only
  (on purpose).

## 5. The narrator and the extra tracks (Q5)
- 2 of 47 tracks are extras: track 1 (opening announcement, 28 s) and track 47 (closing credits, 48 s). No music.
- The narrator announces each chapter by its **bare number** (no "Chapter"): the model heard the number as the first word
  in 36 of 45 narrated tracks; in 6 of the other 9 there is sound ~3 s before the first heard word (most likely the number,
  missed by the model). So a title check on spoken numbers would help but can't be the only evidence; the opening words
  decide.

## What this means for R2 and R3
- R3's listening check would have caught this book completely (45 narrated tracks clearly matched, 2 credit tracks with
  no match). A cheaper, general matcher rule also helps: marker names that are just "Chapter <own track number>" are
  track numbers, not evidence (the what-if above: 45 of 47 right with lengths alone).
- R2's jump rule should also cover `thisBook` false (use the saved place / load the book, never skip the audio silently)
  and the unsure check should judge short chapters too (a 28 s track with 493 words is 1,056 wpm).
- Existing books keep their saved, wrong pairing until the finder version goes up: R3 must raise `FINDER_VERSION` (or
  re-check) so Terry's copy is re-paired; sentence IDs never change.

## Lesson you can reuse
A name is a hint, not a fact: "Chapter 3" on an audio track only says it's the third track. When two sources of evidence
disagree (names vs lengths), check with a third, independent one (here: listening) before trusting either.
