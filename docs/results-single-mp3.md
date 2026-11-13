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
