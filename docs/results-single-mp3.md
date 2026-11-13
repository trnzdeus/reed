# Results: the chapter finder for one MP3 without markers (Step 39, 13 Nov 2026)

## Test material (on the Mac, `testdata/`, git-ignored, never committed)
- **Audio:** Dawnshard's M4B (AAC, 25,546.7 s, 26 chapter markers) converted with ffmpeg to ONE variable-bitrate MP3
  with no chapters and no tags: `ffmpeg -i <m4b> -map 0:a -map_chapters -1 -map_metadata -1 -c:a libmp3lame -q:a 4`
  → 279 MB, about 87 kbit/s on average, 977,961 frames.
- **EPUB:** a copy titled "Dawnshard MP3 Test" with a new identifier (`tools/make-test-epub.py`): with only the title
  changed, Reed's duplicate check (same `dc:identifier`) would have refused it as "already in library".
- **Answer key:** the M4B's 26 markers (`ffprobe -show_chapters`).
- **Loudness for the computer test:** `tools/mp3-loudness.py` (ffmpeg's astats on exact 10 ms blocks = Reed's formula).

## How the publisher's markers sit
Every chapter break in Dawnshard is a 4.2–4.3 s silence; ordinary sentence pauses are well under 1 s (scene breaks
about 2.6 s). 24 of the 26 markers sit 0.72–0.81 s before the voice comes back, so a found chapter starts 0.75 s
before the voice (`LEAD_IN_MS`, the one constant taken from these markers). The Dedication's marker sits in the
middle of its 4.2 s silence instead.

## Accuracy (found start − M4B marker)
| | on the Mac (frames from ffmpeg) | on the emulator (the app, end to end) |
|---|---|---|
| Opening Credits | 0 (the file's start) | 0 |
| Dedication | +1,585 ms (inside the marker's own silence) | +1,634 ms (same) |
| Acknowledgments | +693 ms | +742 ms |
| Prologue … About the Author (22) | −26 … +80 ms | −8 … +124 ms |
| End Credits | −8 ms | +7 ms |
| **median, worst** | **20 ms, 1,585 ms** | **53 ms, 1,634 ms** |
| within 1 s | 24 of 25 | 24 of 25 |

The emulator's starts are ~40 ms later than the Mac's throughout: ffmpeg drops the MP3 encoder's start delay, Reed
counts it, as Media3 (the player) does. The one start outside 1 s (Dedication) is inside the same silence as the
marker: nothing is heard between them. Every other start is within 125 ms.

Per chapter on the emulator: Prologue +26, 1 +24, 2 −8, 3 +56, 4 +61, 5 +42, 6 +39, 7 +28, 8 −3, 9 +48, 10 +11,
11 +48, 12 +56, 13 +124, 14 +105, 15 +30, 16 +94, 17 +53, 18 +82, 19 +53, Epilogue +63, About the Author +59 ms.

## How much was listened to
Only a few minutes round each guess: 64 of the book's 425 minutes for all 25 breaks (Mac test). Guesses from word
shares were up to 201 s off before anything was found; a narrator's pace varies ~20% from chapter to chapter
(counting paragraphs or sentences too didn't predict it better: 4.7% → 4.6% average error).

## Speed (emulator)
- MP3 frame index (made once, right after import): 2.9 s for 279 MB (0.84 s when the file is cached); 0.1 s on the Mac.
- Decoding a window with the index: ~100× real time. A 30 s window 30 min into the file: 0.68 s with the index,
  40.9 s reading from the file's start (the old way).
- The chapter opened, both its breaks found:
  - **Chapter 3: 3.9 s; Chapter 6: 4.4 s** (a found neighbour, guesses ~30–45 s off: ±45–90 s windows);
  - **Chapter 10: 9.8 s** (guesses ~100 s off: 8-minute windows);
  - **Chapter 12 as the very first: 16 s** (background preparing was running at the same time).
- So the ~3 s target is met only when a guess is good; the phone (≈4× slower) needs ~15–40 s for the first chapter
  opened in a new book. Then the chapter syncs as before (e.g. 1,655 s of audio in 16.9 s, 98× real time).

## Time base and sentence sync (ear check, emulator)
- The index path and Android's own MP3 reader give the same loudness (0.06–0.1 dB) with one constant 40 ms offset
  at 1 min and at 30 min (no drift): Android's reader counts the silent Xing information frame, Media3 and the index
  don't.
- Ear check on 24 sentences across the book (audio chapters 3–23, 11 of them in chapters 17–Epilogue, deep in the
  VBR file): **22 of 23 recognised correct (96%)**, median gap to the voice 22 ms, signed median +4 ms. The one miss
  (16:201, 1.1 s early) is the aligner's usual wrong pause, not seeking.
- The ear check's own clip cutter had to learn the frame index too: with Android's seek in a VBR MP3, 23 of 24 clips
  were the wrong audio.

## Clean-up
"Dawnshard MP3 Test" removed through the app (the panel read "Remove Dawnshard MP3 Test?"), the pushed files deleted;
the real Dawnshard's data identical to before (sync map, chapters, place, the owner's own correction).

# Step 39b: making it fast (13 Nov 2026)

## What changed
- **A silence map, made during the one-time frame scan (no decoding).** Mp3Index v3 notes how "full" each frame is:
  - *VBR files:* the frame's size. The encoder spends only the bits a frame needs, so silence is stored in the
    smallest frames (32 kbit/s). In the test file every one of the 25 real breaks is a 4.0–4.2 s run of them, and
    only 26 runs in the whole book are ≥ 3 s.
  - *Constant-bitrate (CBR) files:* every frame is the same size, so size says nothing. The amount of sound data
    (`part2_3_length`, `big_values`) didn't separate silence either: a CBR encoder fills silent frames with bits anyway.
    What works is the frame's **global gain** (its overall volume setting) on the first channel: quiet = at least 33
    steps below the file's median. That's a weaker hint (gaps of ≤ 2 louder frames are bridged), so it's only ever
    a list of places to check.
  - Runs ≥ 1.2 s are saved in the index as the book's candidate pauses.
- **Candidates first.** For each break the best 3 candidates near the guess are ranked (length vs. distance from the
  guess), and each is confirmed by decoding just 5 s round it (−2 s/+3 s): there must be a real pause there. Only if
  none confirms does Step 39's window search run (it never needed to on either file).
- **Better first guesses at import:** every estimated chapter start is moved onto its best candidate straight away
  (25 of 25 on both files), so the Chapters panel and Play use a likely-right start before anything is decoded.
- **Foreground first:** the break search can be cancelled now (before, it decoded inside `runBlocking`, which ignores
  cancelling, and kept the lock). Opening a chapter cancels background work for it ("Paused … for the chapter you're
  in"); it resumes after.
- **Both breaks of a chapter in parallel,** one decoder each (two cores; the rest stay free for playback).
- **Play straight away:** play starts at the snapped guess; when the break is confirmed only the chapter times
  change, the audio is never restarted or moved.

## Before / after (emulator)
| | Step 39 | Step 39b |
|---|---|---|
| Frame index after import (279 MB VBR) | 2.9 s | 0.96 s (with the silence map); CBR 204 MB: 0.67 s |
| Opening a chapter, both breaks found | 3.9–9.8 s | **0.23–0.25 s** (Chapter 18: 0.36 s) |
| First chapter of a new book, background queued | 16 s | **0.35 s** VBR, **0.37 s** CBR (background paused within ~5 ms) |
| Audio decoded for the chapter opened (Mac test) | 660 s | 17–18 s |
| Audio decoded for all 25 breaks (Mac test) | 64 min | 3 min |
| Play on an unconfirmed chapter | - | started at once, 21 ms from the marker; position kept rising, no jump |

Targets were ≤ 1.5 s and ≤ 3 s; both are met by a wide margin (the phone, ≈4× slower: ~1–1.5 s expected).

## Accuracy (found start − M4B marker; all 26 found every time)
| | Mac VBR | Mac CBR | emulator VBR | emulator CBR |
|---|---|---|---|---|
| median | 19 ms | 20 ms | **22 ms** | **16 ms** |
| within 1 s | 24 of 25 | 24 of 25 | 24 of 25 | 24 of 25 |
| worst | Dedication, inside its marker's own silence (as Step 39) | same | 1.59 s, same | same |

Step 39 on the emulator was median 53 ms, so accuracy did not get worse (target: within ~60 ms).

## Ear check on the CBR copy (emulator)
21 of 22 sentences recognised correct (95%), median gap to the voice 24 ms, signed +24 ms. The one miss is 16:201, the
same aligner miss as the VBR file in Step 39 (not seeking, not chapter finding).

## Per kind of file
- **VBR MP3:** frame sizes; reliable on Dawnshard.
- **CBR MP3:** global gain; reliable on Dawnshard's CBR copy, but its threshold (33 steps) was chosen on this one
  file. Because every candidate is confirmed by decoding and Step 39's search is the fallback, a file where the hint
  is poor gets slower, never wrong. No kind needed to fall back to Step 39 on the test material.

## Test material and clean-up
CBR copy: `ffmpeg … -c:a libmp3lame -b:a 64k` → 204 MB, EPUB "Dawnshard CBR Test" with its own identifier. Both test
books removed through the app (the panels read "Remove Dawnshard CBR Test?" and "Remove Dawnshard MP3 Test?"), the
pushed files deleted; the real Dawnshard's data identical to before, the owner's own correction included.
