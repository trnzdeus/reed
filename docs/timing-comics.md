# Comics-stage timing session (Steps 48–50) – STOPPED, to be redone

25 Nov 2026, emulator (Pixel_8 AVD, cold boot), debug build of main 66c23c8. Raw results and the logcat:
`testdata/comics/timing/` (git-ignored; the TEST TIMING copies are made from the existing test files, see below).

## Why it stopped
`tools/mac-check.sh strict` passed at the start (Mac up 5 min, swap 0 MB, pressure normal, charger, caffeinate). At
16:18, 45 min in, it failed: macOS memory pressure "warning" and swap 1.2 GB. The browser's helpers had grown to about
1.6 GB, and only 537 MB of the emulator's 4 GB was still resident (the rest compressed or swapped out). From then on
everything got 3–5× slower, even libarchive's own C code. Those numbers say more about the Mac than about Reed, so the
session stopped, and nothing went into docs/phone-checklist.md.

**To redo it:** restart the Mac, keep the browser and other big programs closed, run `tools/mac-check.sh strict`, then
cold-boot the emulator and **wait about 15 minutes before timing anything** (see the warm-up finding).

## Findings that hold whatever the Mac's state
1. **Warm-up after a cold boot.** In the first ~15 minutes after the emulator booted (the Mac's load average was 6–11),
   page decodes took 95–180 ms and 4000 × 6000 page 7 took 1,060 ms, with 48% janky frames while flipping. Once the
   emulator settled, the same 20 flips gave 12–26 ms decodes, 52 ms for page 7 and 0.9% janky frames, the same as
   Step 48. A timing session must wait for the emulator to settle first.
2. **A CBT whose entry names start with "./" shows no pages** (found by accident, a real bug; not fixed here). A tar
   made with `tar -cf comic.cbt .` (a common way) stores "./Part 1/page1.png"… The helper listed 24 pictures, but Reed
   kept 0 pages and the panel stayed empty (no message). Likely cause: the "." path part is treated like a hidden
   folder and skipped as junk (`ComicPages.isJunk` / natural order). Suggested fix: drop a leading "./" (and "." path
   parts) before the junk and order checks; add a test CBT with "./" names. Test copy: `Reed Test Comic TEST TIMING
   (dot-slash).cbt`.
3. **The comic helper process starts cold every time.** Android reported Reed as `run-from-apk` (not compiled ahead of
   time) after this morning's install. In every archive import the helper spent ~1.4 s between "process created" and
   its first work, with nothing logged in between, while libarchive's own work took 35–164 ms (24-page comic). Only the
   very first CB7 import was quick (0.45 s); that may also have been the Mac's memory. Not settled. To check next time:
   time one helper start with the app compiled (`adb shell cmd package compile -m speed -f com.trnzdeus.reed`), since a
   phone compiles installed apps in the background.

## Numbers taken while the Mac was still fine (15:43–16:00)
| What | Result | Earlier step | Bar |
|---|---|---|---|
| CBZ 24 pages, Add → saved | 0.02–0.47 s (median of 6 runs 0.10 s) | – | – |
| CBZ, picking → ready | 0.06–0.52 s | – | – |
| Turning at a normal pace (13 turns) | every page already prepared; decodes 44–167 ms (settling) | 52–63 ms | ≤ 100 ms |
| 20 fast flips (~0.27 s apart), settled | no page waited more than 35 ms (13–35 ms on 9 turns, during the slide); 0.9% janky frames; decodes 12–26 ms, page 7 52 ms | page 7 52 ms | ≤ 100 ms |
| Opening at page 1 (tap → page 1 sharp) | 0.55 / 0.66 / 0.62 s; page 1's decode during the opening 173–199 ms | – | ≤ 100 ms a page |
| Opening at page 7 (4000 × 6000) | 0.73–1.0 s; page 7's decode 368–390 ms while 6 and 8 decode too | 52 ms alone | ≤ 100 ms |
| Pages grid, first time | the 12 visible thumbnails all shown 0.85 s after it starts rising (one by one, page 7 last); later times at once | – | "within about a second" |
| Memory reading, steady | 175–211 MB TOTAL PSS | 151–154 MB | ≤ 250 MB |
| Zoom, page 7, 2.2× (6 runs) | sharp piece 59–139 ms (median ~118 ms), 0.47–0.62 s after the double-tap | 31 ms | ≤ 150 ms |
| Zoom, page 7, 4× (6 runs) | 32–85 ms (median ~72 ms) | 34–55 ms | ≤ 150 ms |
| Memory at 4× | 196–203 MB | 196 MB | ≤ 250 MB |

Possibly affected already (the slowdown's start isn't known): the zoom times. To check again:
- **Opening decodes the page you'll see and both neighbours at the same time,** so that page takes 3–7× longer than
  when it's turned to (page 1: 180 ms instead of ~17 ms; page 7: 370 ms instead of 52 ms). Suggested fix: decode the
  current page first, then the neighbours.

## Numbers taken after the Mac began to swap (not valid, for the record only)
| What | Result | Step 49 |
|---|---|---|
| CB7 (solid) 24 pages, Add | 2.0–2.1 s (one early run 0.45 s) | ~0.37 s |
| CBT 24 pages, Add | 1.7–1.9 s | ~0.37 s |
| Atomic War RAR4 (37 MB), Add | 2.6–3.0 s (libarchive 0.7–0.9 s) | 0.53 s |
| Bride's RAR5 (201 MB), check / Add | 7.0–8.6 s / 7.4–9.2 s (headers pass 4.1–5.0 s) | 1.6 s headers pass / 2.9 s |

Not measured yet: the pictures folder, the three PDFs, PDF opening, turning, flips and zoom (incl. Hand of Fate), the
grid scroll on the biggest comic, Reed + helper memory during the 201 MB import while the Jekyll TEST copy plays.

## Test copies (all with TEST TIMING in the file name and, where the format has one, the title inside)
Made on the Mac into `testdata/comics/timing/`:
- **Reed Test Comic, from its folder plus a ComicInfo.xml** titled "Reed Test Comic TEST TIMING" (this also makes the
  fingerprints differ from the kept Reed Test Comic): a CBZ (stored, like the original), a solid CB7 (`7zz -ms=on`)
  and a CBT;
- **Atomic War and Bride's RAR5:** copied and renamed (they have no ComicInfo);
- **the three PDFs:** their /Title rewritten with qpdf;
- **Jekyll and Hyde TEST TIMING.mp3:** Jekyll's chapter 1, its tags set to the same title.

Every copy imported in the emulator was removed through Remove after checking the panel's exact name. Reed Test Comic,
Dawnshard and its place (CH 04 · 1:21:17, 19%) are unchanged, and the install is the same.
