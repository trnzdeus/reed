# Results: the third final exam, Pride and Prejudice (Step 41g, 16 Nov 2026)

The sealed fifth book, judged once with engine v10 as it stands. **No engine or app change in this step.** Its
fingerprints matched the sealing list before and after (62 files; the list's md5 8bcdea42…).

**Pass bar (fixed before looking):**
- PASS: ≥ 90% of sentence starts within 0.5 s, and every chapter found. GOOD: ≥ 93%.
- 85–90%: acceptable, with an explanation of the misses.
- Below 85%: write a diagnosis and stop.
- Word timing: reported, no bar.

## Verdict
**PASS, not GOOD.** 92.98% of sentence starts within 0.5 s (5,228 of 5,623), scored over **all 61 chapters**. That is
just under the 93% GOOD line. Every chapter was found (61 audio files ↔ 61 chapters).

But **"every chapter synced" was not met on the first run.** 59 of 61 chapters synced. Two (the book's Chapters 36
and 47) failed with a decoder error and were synced only after the app was restarted (section 5).

| | result |
|---|---|
| Chapters scored | 61 of 61 (5,623 sentences with a measured start). Without the two that needed a restart: 59 chapters, 92.92% |
| Chapters found (61 files) | 61 of 61, each file to its own chapter |
| Chapters synced on the first run | **59 of 61: not met** |
| One joined file, no markers | **FAIL**: 12 of 60 breaks within 1 s, median 10.0 min off (section 4) |
| SYNC UNSURE | none (160–207 words a minute) |

## 1. The answer key (built first)
- **Method:** the same ear-check method as the other books.
  - Whisper DTW transcripts of all 61 files, with a names prompt;
  - `transcript_truth.py --book`: Whisper − 110 ms, snapped to the voice onset, no calibration.
- **Fingerprinted before the engine ran on the book:** truth-files.tsv `cc0bfaf1…`, words-files.tsv `15256ec0…`.
- **Coverage:** 5,625 of the book's 6,464 sentences have a measured start. The rest is mostly a 4,893-word front section
  the narrator never reads (title pages and a long preface) and Gutenberg's pages.
- **Mapping:** the key was mapped onto the app's export by its own chapter starts. 5,623 starts fell inside the
  chapter's own text.

## 2. Sentence starts and word timing (engine v10, scored once)
| | starts within 0.5 s | median gap | words following / shape |
|---|---|---|---|
| Dawnshard tuning / held-out | 95.2% / 95.6% | 13 / 12 ms | 234 / 98, 245 / 101 ms |
| Jekyll & Hyde | 94.5% | 29 ms | 365 / 171 ms |
| The Call of the Wild | 93.1% | 25 ms | 280 / 126 ms |
| A Christmas Carol | 96.3% | 24 ms | 260 / 108 ms |
| **Pride and Prejudice** | **93.0%** (4,509 = 80.2% within 0.1 s) | **25 ms** | **238 / 110 ms** |

The other four books are unchanged (nothing in the engine changed).

The app's own saved sync, scored against the same key, gives 93.28%. It differs slightly from the Mac's re-run because
the habits blended in narrator learning depend on which chapters were already synced.

**Per chapter (book chapter: right/measured):**
- 54 chapters are at 85% or better; 30 are at 95% or better.
- The seven below 85%: Ch 19 61/77, Ch 31 61/77, Ch 34 79/95, Ch 36 56/68, **Ch 46 62/143**, Ch 49 117/141, Ch 55 104/124.
- Those seven hold 185 of the 395 misses.

**Where the misses come from** (no fix in this step):
1. **A wrong long skip in the middle of a chapter.**
   - **Chapter 46:** 81 misses. Inside Jane's letter, the aligner gives the 170-character sentence "In such an exigence…"
     a whole minute. In effect it treats about 50 s of ordinary reading as audio without text.
   - It then catches up over about 70 sentences (worst +52 s).
   - Whisper's transcript shows the narrator reading straight through, so the key is right and Reed is wrong.
   - Chapter 36 has a smaller one (worst +13 s).
2. **Starting inside the LibriVox notice.**
   - **Chapters 19, 34, 49, 55:** the title and the first sentence are placed at 0.4–0.7 s, inside the spoken notice.
   - The following sentences are 10–17 s early until the aligner catches up.
   - These are exactly the chapters whose first word starts with a decorated picture letter (see finding (c)).
   - The text's first sentence reads "HEN they were gone…", "WO days after…", "FEW days after…"; the pauses alone
     didn't hold the start back.
   - (The key has no time for those first sentences either: Whisper heard "When", not "HEN".)
3. **The rest:** small misses (0.5–2 s), spread thinly across the book.

**What narrator learning learned:**
- It learned 57 of 61 chapters. Too few confident sentences in Chapters 1, 2, 12 and 30, the shortest ones.
- Typical habits: sentence pause 550 ms, paragraph 890 ms, clause 390 ms, comma 115 ms, pace 16.7 frames per unit.
- She is the quickest reader so far (Jeff Robinson ~17.5, Tom Crawford ~23).

## 3. Chapters (61 files, 7 EPUB files)
- **Matching:** all 61 audio files matched their own chapters, in order. The log said:
  - "not narrated: PRIDE. and PREJUDICE (text 1:14–1:347, 4893 words)";
  - "not narrated: THE FULL PROJECT GUTENBERG™ LICENSE";
  - "the audio stops covering the book at sentence 7:0".
- **Gutenberg pages and the unread preface:** skipped correctly.
- **New Mac check, `prideAndPrejudice61FilesMatchThe61Chapters`:** passes.
- **On screen:**
  - Chapter 47 (one of 11 chapters sharing EPUB file 5) opened at its own first sentence, and the top bar named it.
  - While playing, at 40.6 s the highlight was on 5:258, the sentence the narrator was reading (key: 39.0–43.8 s).
  - The sweep looked further along than 1.6 s into a 4.8 s sentence should be. On this starved emulator the screenshot
    and the position reading aren't simultaneous, so I draw no conclusion from one frame.

## 4. One joined file (10.8 h, CBR, no markers): FAIL
- **Result:**
  - Windows only: 12 of 60 breaks within 1 s; median error 602.7 s, worst 1,228 s.
  - Silence map: the same.
- **Cause:** the one-file finder counts the unread 4,893-word front section as narrated. It guesses each chapter's start
  from its share of the book's words, so that section pushes every guess about 20 minutes early (boundary 1: 1,140 s
  off). Most searches then find a pause near the wrong guess.
- The multi-file book isn't affected, because each file is matched to its own chapter.
- **Recorded:** the two checks are in `RealBookChaptersTest` as `@Ignore`d targets with this reason (the Step 41d
  pattern).

## 5. The two failed chapters, the slow preparing, and what caused them
**What happened on the first run** (15:13–16:38):
- **Failures:** two chapters failed with `MediaCodec$CodecException` in `queueInputBuffer` (LoudnessMeter.kt:194):
  audio chapter 35 at 15:35 and audio chapter 46 at 15:48 (the book's Chapters 36 and 47).
- **Speed:** median 11.9× real time, worst 4.2×. The rule asks ≥ 12×; earlier books ran 35–55× on this emulator.
- **No steady decline.** The speed jumped between two levels, about 11× and about 50×. Chapters 6–8, 14–16 and 23–27
  ran 38–52×; chapter 26 ran 52× after 25 chapters.
- **The slow stretch:** after 15:31 it never got fast again, and both failures fall in that stretch.
- **The last chapter** was queued at 16:10 and finished at 16:38, but its own work took 73 s: the app was held from
  outside for about 27 minutes.

**Tests** (dry runs with the debug TimeSyncReceiver, as prepared ahead; nothing saved):

| | Ch 11 | Ch 36 | Ch 47 | Ch 51 |
|---|---|---|---|---|
| Late in the long run (app on screen, after 61 chapters) | 52.6× | 21.6× | 22.3× | 53.7× |
| Fresh restart, app NOT on screen | 6.7×* | 10.4×* | 1.4× (frozen) | 6.1× |
| Fresh restart, app on screen | 3.9× | 7.7× | 10.1× | 7.8× |

\* Overlapped with the app's real background work, which re-synced Ch 36 and 47 at 18:04 and 18:06. Not clean.

**What each test showed:**
- **Reed, after a long run:**
  - it held **no decoders** (the media resource manager listed no clients for it);
  - no MP3 was left open;
  - 213–221 open files, 52 threads;
  - native heap 71–76 MB across four more chapters (flat, not growing);
  - total memory 197–214 MB.
  - After the fresh restart it rose to 237–246 open files and ~38 MB native heap within four chapters, then levelled
    off. A higher level after many chapters, but **no growth chapter after chapter**.
- **The files:**
  - all 61 decode with no errors on the Mac (`ffmpeg -v error … -f null -`);
  - all have the same format (22,050 Hz mono, 64 kbit/s);
  - files 36 and 47 are byte-identical on the Mac, in Downloads and in Reed's own copies;
  - both chapters prepared fine every time afterwards (four dry runs, plus the real re-sync).
- **The Mac:**
  - 16 GB, with **5.7–6.5 GB of swap in use** throughout and 30–45% memory free;
  - the emulator process counted 9.1 GB, but **only 0.5 GB of it was in real memory**: the rest was compressed or
    swapped out;
  - Spotlight indexing used ~33% CPU; no thermal or power warnings, on mains power.
- **The emulator:**
  - it had been running for 34 hours;
  - during the fresh-start tests, Android showed "System UI isn't responding", and single frames took up to 6.4 s;
  - when Reed wasn't on screen, Android froze it outright ("freezing com.trnzdeus.reed"). That only affects the dry-run
    tool, which runs in the background; real preparing runs with the book open or as background work.

**Verdict on the cause:**
- **Not the files.** They are fine and identical everywhere, and both chapters always prepare on a retry.
- **Not a leak in Reed.** Its decoders, files and memory are released and flat. A long-running app was *faster* than a
  fresh one.
- **The Mac's memory, via the emulator.** The same chapter in the same build ran anywhere from 1.4× to 54×. Speed
  followed what the emulator could get from the Mac, not how long Reed had been running.
- **The two decoder failures** fall in the slowest stretch, and nothing on the Reed or file side explains them. Most
  likely the starved emulator's decoder service timed out.
  - I can't prove it: the emulator's full system log was lost when I restarted it (I had saved only Reed's own lines).
  - A real phone can hit transient decoder errors too, so the app finding below matters either way.

## 6. App findings (to fix after the exam, not now)
- **(a) A chapter that fails to prepare is not retried, and the reader is barely told.**
  - The failure goes on an in-memory skip list (`SyncQueue.skip`), so it is never retried while the app keeps running.
  - Only a restart clears the list; here the background worker then synced both chapters.
  - The reader sees "Couldn't sync this chapter" in the player pill only if they play that exact chapter.
  - The Chapters panel shows the same "not ready" dot as a chapter waiting its turn, and the Library shows nothing.
  - A transient error should be retried (say twice, with a pause), and a lasting failure shown where the reader looks.
- **(b) Chapter names carry picture captions.** This EPUB's contents entries read "I hope Mr. Bingley will like it.
  CHAPTER II.". The Chapters panel and the top bar show them as they are (32 of 61 chapters).
- **(c) Decorated first letters are pictures.** The text reads "HEN they were gone", "WO days after"; the word index,
  search, word card and syllable counts all see "HEN". It is linked to the early chapter starts above.
- **(d) The one-file finder counts an unread front section as narrated** (section 4).

## 7. Emulator (tools/device-test.sh), and Dawnshard
- **Dawnshard before:** reading place 10:305, speed 1.75×, 1 highlight, 1 correction, Timing bluetooth = 0 and
  speaker = 0, word index 56,182, 5,706 sentence starts, 47 clause starts, 21 habits, 24 chapters at engine 10.
- **The test book:**
  - imported "Pride and Prejudice - TEST multi-file 41g" from the Library (no book open), one tap per screenshot;
  - Automatic mode; exported (`exportAlignerInput`) and the export deleted from the device;
  - removed through the panel ("Remove Pride and Prejudice - TEST multi-file 41g?");
  - the pushed files deleted; only Dawnshard's folder is left.
- **The restart:** the emulator was restarted once, normally, with data kept.
- **device-test.sh:** backed the data up before its install (~/.reed-backups/20261116-183957) and confirmed the same
  install.
- **Dawnshard after:** **identical** in every one of the above, plus the sync map, clause and habits fingerprints and its
  chapters.
- **Dawnshard's player:** the mini player showed Dawnshard at times during the step. It was never pressed: only the
  test book's own pill was used to play.
