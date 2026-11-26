# Comics-stage timing session (Steps 48–50 + the fix step)

26 Nov 2026, emulator (Pixel_8 AVD, cold boot at 10:02, timing from 10:22 after `tools/mac-check.sh --settled`), debug
build of main 31954b9, installed fresh with `tools/device-test.sh :app:installDebug` (Android: `run-from-apk`). Then the
same opening, zoom and helper measurements after `adb shell cmd package compile -m speed-profile -f com.trnzdeus.reed`
(Android: `verify`). Raw results, the logcat, the watch log and the scripts that drove the emulator:
`testdata/comics/timing2/` (git-ignored).

**The Mac.** Restarted at ~09:10; Dia and Android Studio quit; `tools/mac-check.sh strict` passed except the charger
(Terry kept it on battery, 96%: waived for this session). `tools/mac-check.sh --watch` ran the whole session: 154 checks,
all OK (pressure normal, swap 0 MB, nothing swapped out). Its log has gaps only during the pause Terry asked for
(11:04–13:22, the Mac slept); every measurement was taken with a fresh OK before and after it. **All numbers below are
valid** (indicative, as always on the emulator).

Bars: a page on screen ≤ 100 ms, the sharp zoom ≤ 150 ms, memory ≤ 250 MB reading / ≤ 400 MB Reed + helper while
importing; the Redmi is ~4× slower than the emulator. Medians of 3 unless said.

## Results

| What | Result (fresh install) | Compiled | Earlier | Bar | |
|---|---|---|---|---|---|
| CBZ 24 pages: check / Add | 0.03 / 0.11 s | – | – | – | |
| Pictures folder 24: check / Add | 0.10 / 0.26 s | – | – | – | |
| CB7 solid 24: check / Add | 0.39 / 0.48 s | 0.12 / 0.22 s | ~0.35 / ~0.37 s (Step 49) | – | ⚑ Add +30% |
| CBT 24: check / Add | 0.39 / 0.46 s | – | ~0.37 s | – | ⚑ Add +24% |
| RAR4 Atomic War (37 MB, 36): check / Add | 0.43 / 0.79 s | – | 0.53 s | – | ⚑ Add +49% |
| Solid RAR5 Bride's (201 MB, 36): check / Add (2 runs) | 2.02 / 3.61 s | – | 1.6 s headers / 2.9 s | – | ⚑ Add +24% |
| PDF 24 pages: check / Add | 0.40 / 0.62 s | – | 0.65 s (Step 50) | – | |
| Hand of Fate PDF (36 scans): check / Add | 0.39 / 1.52 s | – | 1.5 s | – | |
| Bride's PDF (65 MB, 36): check / Add | 0.45 / 1.66 s | – | 1.9 s | – | |
| Thumbnails at import (kept, new in the fix step) | 24 test pages ~100 ms (4 ms a page); Atomic War 260 ms (7 ms); Bride's scans 1.44–1.63 s (40–45 ms a page) | – | – | – | |
| Helper: process start → first work (every archive/PDF import, 2 per import) | 0.31–0.35 s | 0.06–0.09 s | ~1.4 s (25 Nov, Mac swapping) | – | |
| Tap → page 1 sharp, CBZ | 0.09 s (0.08–0.14), page 1 decode 13 ms | 0.09 s | 0.55–0.66 s (25 Nov, Mac swapping) | ≤ 100 ms a page | |
| Tap → page 1 sharp, PDF 24 | 0.09 s (0.08–0.14), page drawn 16–39 ms | 0.10 s | – | | |
| Tap → page 1 sharp, Hand of Fate | 0.15 s (0.13–0.16), page drawn 78–84 ms | 0.15 s | 83–89 ms a page | ≤ 100 ms | ⚑ Redmi ~330 ms |
| Turning, 8 turns 1.5 s apart (CBZ, PDF 24) | every page ready before its tap; decodes 16–58 ms (CBZ, page 7 58 ms), 21–26 ms (PDF) | – | 52–63 ms | ≤ 100 ms | |
| 20 fast flips 0.27 s apart, CBZ | each page finished 40–64 ms after its tap; decodes 10–18 ms; 1.7% janky frames | – | ≤ 35 ms, 0.9% janky (25 Nov) | ≤ 100 ms | ⚑ slower |
| 20 fast flips, PDF 24 | 52–71 ms after the tap; drawn 19–27 ms; 1.7% janky | – | – | ≤ 100 ms | ⚑ slower |
| Zoom page 7 (4000 × 6000), CBZ: sharp at 2.2× / 4× | 50 / 39 ms | 47 / 41 ms | 31 / 34–55 ms (48b) | ≤ 150 ms | |
| Zoom page 7, PDF 24: 2.2× / 4× | 27 / 17 ms | 30 / 20 ms | 14–36 ms (50) | ≤ 150 ms | |
| Zoom page 3, Hand of Fate: 2.2× / 4× | 95 / 85 ms | 98 / 86 ms | 85–95 ms (50) | ≤ 150 ms | ⚑ Redmi ~380 ms |
| Memory at 4×: CBZ / PDF 24 / Hand of Fate | 206 / 201 / 214 MB | 164 / 171 / 178 MB | 196 MB / 200–216 MB | ≤ 250 MB | |
| Memory reading, after the 20 flips: CBZ / PDF 24 | 193 / 224 MB | – | 151–154 MB (48) | ≤ 250 MB | close |
| Pages grid, first open, Bride's RAR5 (biggest) | the 12 visible cells 0.05 s (0.045–0.064) after the tap | – | 0.85 s (25 Nov, test comic) | "about a second" | |
| Pages grid, flinging to the end | the next 12 cells 0.13 s; 4.7% janky frames (127 frames) | – | – | – | |
| Memory: 201 MB RAR5 import while Jekyll TEST plays | Reed 213 MB before → peak 246 MB; helper peak 103 MB; together 303 MB; playback never stopped; Add 3.97 s | – | 236 + 104 = 317 MB | ≤ 400 MB | |

"Compiled": taken after the pause (the emulator up 63 min, still settled). The lower memory at 4× after compiling is
probably the JIT's code and data no longer needed; not checked further.

## Flagged (no fixes in this session)
1. **Fast flips: each page waits 40–71 ms after its tap (before: ≤ 35 ms on 9 of 20 turns).** Under the bar here, but
   ~160–280 ms on the Redmi. Likely cause: the fix step's "page you see first" (`PageCache.focus`) also waits for the
   current page to be on screen (two frames) before starting its neighbours when that page was ALREADY decoded, i.e. on
   every turn; at 0.27 s between taps the next page isn't ready in time. Suggested fix: wait for the screen only when the
   current page had to be decoded (opening, a jump); when turning onto a ready page, start the neighbours at once
   (the turning direction first). Check: the same 20 fast flips should be back to ≤ 35 ms.
2. **Archive imports are 24–49% slower than in Step 49: the kept thumbnails** (made one after another in Reed after the
   pages are unpacked): ~100 ms for 24 test pages, 260 ms for Atomic War, 1.4–1.6 s for Bride's 36 big scans (40 % of its
   Add). On the Redmi that's ~6 s more for a comic like Bride's. Suggested fix: make thumbnails on two threads, or while
   the helper unpacks (it has each picture in hand), or after the book is added in the background (the grid already
   falls back to the page) so Add finishes sooner. CBZ and pictures already pay the same (~100 ms) but had no older
   number to compare with.
3. **Hand of Fate (scans in a PDF): pages draw in 78–84 ms and the sharp zoom in 84–100 ms**: under the bars on the
   emulator, over them on the Redmi by the 4× rule (~330 / ~380 ms). Unchanged since Step 50 (Android's PdfRenderer
   decoding the page's JPEG at full size); already on the phone checklist. Suggested: decide on the phones; if it's slow
   there, try drawing scanned pages at a smaller size first and the sharp one right after (as the zoom already does).
4. **The helper starts in 0.32 s on a fresh install and 0.06–0.09 s once Android has checked Reed's code.** Not Reed's
   doing (fix step). Compiling also made the CB7 check 3× and its Add 2× faster. A phone compiles in the background
   (idle and charging), so right after `adb install -r` it's the slower case: on the phone checklist.
5. Memory: everything under the bars; the PDF comic after fast flips (224 MB) and at 4× (up to 220 MB) is the closest
   to 250 MB.

## Findings from 25 Nov (still true)
- After a cold boot the emulator is 2–5× slower for ~15 minutes: wait (`tools/mac-check.sh --settled`).
- The 25 Nov "./" CBT bug and the slow opening/grid are fixed (fix step, docs/decisions.md 26 Nov).

## Test copies
`testdata/comics/timing/` (made 25 Nov): every name and title says TEST TIMING (Reed Test Comic's copies have a
ComicInfo.xml titled "Reed Test Comic TEST TIMING"; the 24-page PDF was renamed on the emulator to "Reed Test Comic PDF
TEST TIMING.pdf" so its title differs from the CBZ's; PDF titles come from the file name). Jekyll and Hyde TEST TIMING
(chapter 1, LibriVox, public domain) played during the big import. Every copy imported was removed through Remove after
checking the panel's exact name; the Library is back to Reed Test Comic and Dawnshard, Dawnshard's place unchanged
(CH 04 · 1:21:17) and the install the same (device-test.sh).
