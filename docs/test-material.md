# Test material

Everything here lives in `testdata/` on the Mac. It is git-ignored (too big for git; Dawnshard is copyrighted) and is
never committed. Tests that need it skip themselves when it isn't there (CI).

## Book 1: Dawnshard (the owner's own copy, copyrighted)
Read by **two** narrators (the M4B's narrator tag: Kate Reading, Michael Kramer; found in Step 40b). By voice pitch,
Michael Kramer reads the Prologue and chapters 3, 7, 11, 13, 15; Kate Reading most of the rest.

| file | what it is | made how |
|---|---|---|
| (Downloads on the emulator) | the owner's EPUB and M4B (26 chapter markers) | bought copy |
| `dawnshard-m4b-chapters.json` | the M4B's markers, the answer key for chapter finding | `ffprobe -show_chapters -of json` |
| `dawnshard-mp3-test.mp3` | one VBR MP3, no markers (Step 39) | `ffmpeg -i <m4b> -map 0:a -map_chapters -1 -map_metadata -1 -c:a libmp3lame -q:a 4` |
| `dawnshard-cbr-test.mp3` | one CBR MP3, no markers (Step 39b) | same with `-b:a 64k` |
| `dawnshard-mp3-test.epub`, `dawnshard-cbr-test.epub` | EPUB copies "Dawnshard MP3 Test" / "Dawnshard CBR Test" | `tools/make-test-epub.py` |
| `dawnshard-mp3.f32`, `dawnshard-cbr.f32` | loudness per 10 ms for the Mac tests | `tools/mp3-loudness.py` |
| `dawnshard-aligner/` | the app's aligner input for the 24 synced chapters (numbers only: loudness, syllable units, paragraph ends) + `truth.tsv` (486 measured sentence starts) | `EarCheckClips#exportAlignerInput` (`-e aligndata true -e book "Dawnshard: From the Stormlight Archive"`); truth: `RESYNC=false BOOK=… TRUTH=… tools/earcheck/run.sh 30` (15 Nov 2026, never re-syncs Dawnshard) |
| `dawnshard-aligner/` since Step 40 | `c<N>.tsv` also hold each sentence's spoken text (4th column, re-exported with `RESYNC=false`). **Tuning set:** `truth.tsv` + `words.tsv` (3,109 word starts heard inside those clips: `RESYNC=false … TRUTH=… WORDS=… tools/earcheck/run.sh 30`). **Held-out set** (never tune on it): `truth-heldout.tsv` (462 sentence starts) + `words-heldout.tsv` (3,017 word starts), from `OFFSET=0.5 … run.sh 20`, `OFFSET=0.75 … run.sh 10` and `OFFSET=0.37 … run.sh 13` with every tuning sentence removed (15 Nov 2026) |

## Book 2: The Strange Case of Dr Jekyll and Mr Hyde (public domain)
Chosen 15 Nov 2026 (Step 39c). Short (2 h 50 min), very popular, read by ONE reader, and exactly one file per chapter, so
the joins are a clean answer key. Different from Dawnshard in most ways that matter: one reader instead of two,
a home recording instead of a studio, 22,050 Hz mono 64 kbit/s MPEG-2 MP3 instead of AAC, 1886 prose with long sentences.

| file | source |
|---|---|
| `jekyll/jekyll-gutenberg.epub` | Project Gutenberg eBook #43, <https://www.gutenberg.org/ebooks/43.epub3.images> (downloaded 15 Nov 2026; public domain in the USA; Gutenberg's licence is inside the file) |
| `jekyll/jekyll_01…10_stevenson_64kb.mp3` | LibriVox, read by Kristin Hughes; archive.org item `jekyll_and_hyde_klh_0904_librivox`, <https://archive.org/download/jekyll_and_hyde_klh_0904_librivox/> (public domain, LibriVox) |

Other recordings looked at and not chosen: Bob Neufeld's and David Barnes's (files hold several chapters), Phil
Chenevert's (also solo and per chapter: a good third book later), The Time Machine by Mark Nelson (12 files against 12
chapters + an Epilogue).

Made from them:
| file | made how |
|---|---|
| `jekyll-multi-test.epub` | `python3 -I tools/make-test-epub.py jekyll/jekyll-gutenberg.epub jekyll-multi-test.epub "The Strange Case of Dr. Jekyll and Mr. Hyde - TEST multi-file 39c"` |
| `jekyll-one-test.epub` | same with `"… - TEST one-file 39c"` (each copy gets its own new identifier) |
| `jekyll-one-test.mp3` | the ten files joined into ONE constant-bitrate MP3 without markers or tags: `ffmpeg -f concat -safe 0 -i jekyll/concat.txt -map_metadata -1 -map_chapters -1 -c:a libmp3lame -b:a 64k -ar 22050 -ac 1 jekyll-one-test.mp3` |
| `jekyll-joins.json` | the answer key: where each file starts in the joined file (exact decoded sample counts, ffmpeg time) and each file's title tag |
| `jekyll-one.f32` | `tools/mp3-loudness.py jekyll-one-test.mp3 jekyll-one.f32` |
| `jekyll-aligner/` | the app's aligner input for the 10 chapters (multi-file import) + `truth.tsv`: 661 sentence starts measured from Whisper transcripts of the ten files (each sentence's first two words found in the transcript, moved to the nearest point where quiet turns into voice, aligned to the ear check's precise measurements: median offset 91 ms) |
| `jekyll-aligner/` since Step 40 | `c<N>.tsv` also hold the spoken text (added on the Mac from `jekyll-multi-test.epub` by `AlignerTextTool`, every row checked against its exported units); `whisper/01…10.json`: Whisper DTW transcripts of the ten files (`whisper-cli -m ggml-base.en.bin -ojf -nfa --dtw base.en`); `words.tsv`: 22,334 word starts matched from them (`python3 -I tools/earcheck/wordtimes.py testdata/jekyll-aligner testdata/jekyll-aligner/whisper`). Judge-only: never used for tuning |
| `jekyll-aligner/` since Step 40c | `truth.tsv` re-measured for every sentence (1,074 of 1,123): `python3 -I tools/earcheck/transcript_truth.py testdata/jekyll-aligner testdata/jekyll-aligner/whisper testdata/jekyll/jekyll_{01..10}_stevenson_64kb.mp3` (the ear check's method; Step 39c's key kept as `truth-39c.tsv`); `words.tsv` re-made after the quote-token fix (`words-40.tsv` = the Step 40 one); `c<N>.tsv` gained a 5th column `is_heading` (AlignerTextTool) |
| `dawnshard-aligner/` since Step 40c | `c<N>.tsv` gained `is_heading` (AlignerTextTool with `dawnshard-mp3-test.epub`, every row checked against the exported text) |
| `dawnshard-aligner/` since Step 41 | `truth.tsv` / `words.tsv` (558 sentences, 3,278 words) and `truth-heldout.tsv` / `words-heldout.tsv` (544, 3,112) re-measured with the fixed ear check (opening-quote bug), same sentences and method: `RESYNC=false … TRUTH=… WORDS=… tools/earcheck/run.sh 30`; held-out from `OFFSET=0.5 … 20`, `0.75 … 10`, `0.37 … 13`, tuning sentences removed. The Step 40 keys are kept as `*-40.tsv` |

The test copies' titles start with the real title, so the app sees the Gutenberg title page as a real import would
("a short page named like the book"), and end in "TEST … 39c", so they can't be confused with anything else.

## Book 3: The Call of the Wild (public domain), judged in Step 41b (no longer sealed)
Chosen 15 Nov 2026 (Step 40b) as the final, never-tuned test, and judged once in Step 41b (docs/results-final-exam.md):
68.6%, below the bar. An UN-muted home recording (room noise at −46 to −50 dB), unlike the other two books. Its numbers
have now been seen, so it's a check from here on, not an exam.
A low, male-range voice (median pitch 103 Hz, vs ~160 Hz for the main earlier readers), solo, one file per chapter, a different
author and style from both other books.

| file | source |
|---|---|
| `call-of-the-wild/call-of-the-wild-gutenberg.epub` | Project Gutenberg eBook #215, <https://www.gutenberg.org/ebooks/215.epub3.images> (downloaded 15 Nov 2026; public domain in the USA) |
| `call-of-the-wild/callofthewild_1…7_london_64kb.mp3` | LibriVox, read by Tom Crawford; archive.org item `callofthewild_tc_1010_librivox`, <https://archive.org/download/callofthewild_tc_1010_librivox/> (public domain, LibriVox; 7 files, ~3 h 34 min) |

Made from them (Step 41b):
| file | made how |
|---|---|
| `call-of-the-wild/whisper/01…07.json` | `whisper-cli -m ggml-base.en.bin -np -t 6 --prompt "<names>" -ojf -nfa --dtw base.en` per file |
| `call-of-the-wild/sentences.tsv` | every EPUB sentence with the app's parser: `REED_SENTENCES_EPUB=… REED_SENTENCES_OUT=… ./gradlew :app:testDebugUnitTest --tests '*AlignerTextTool.allSentences*'` |
| `call-of-the-wild/truth-files.tsv`, `words-files.tsv` | the answer key per file, built BEFORE any engine run: `python3 -I tools/earcheck/transcript_truth.py --book …/sentences.tsv …/whisper …/call-of-the-wild <the 7 MP3s>` (md5 46a14468… / be5673d3…) |
| `cotw-multi-test.epub`, `cotw-one-test.epub` | `tools/make-test-epub.py` copies "The Call of the Wild - TEST multi-file 41b" / "… one-file 41b" |
| `cotw-one-test.mp3`, `cotw-joins.json`, `cotw-one.f32` | the 7 files joined (`call-of-the-wild/concat.txt`, the Jekyll ffmpeg recipe), the joins (decoded samples), loudness |
| `cotw-aligner/` | the app's export (`EarCheckClips#exportAlignerInput -e book "The Call of the Wild - TEST multi-file 41b"`) + `truth.tsv` / `words.tsv` (the key mapped to whole-book time with each file's start) |

Not chosen: Mark F's reading (`call_ofthe_wild_1010_librivox`, a higher voice, median 125 Hz); A Christmas Carol
(Kyle Munley, Bob Neufeld), kept in mind as a fourth book.

## Book 4: A Christmas Carol (public domain), sealed in Step 41c, judged in Step 41d (no longer sealed)
Set aside 15 Nov 2026, before any Step 41c engine change. Judged once in Step 41d (docs/results-final-exam-2.md):
0.0%, failed. Fingerprints at sealing (checked unchanged in 41d): `e6e4d753… c119ca04… ad5ed8f9… 45f3bde9… 4e299571…
d3bdf8b4…` (EPUB first, then the five MP3s).
Chosen only from the first 20 s of ONE file (stave 2), as allowed: room noise, not muted (quietest tenth at about
−56 dB, no digital silence), and a solo male-range voice at a median pitch of about 131 Hz (Tom Crawford 103 Hz; the
earlier main readers about 160 Hz). A different author (Dickens) from all three other books.

| file | source |
|---|---|
| `christmas-carol/christmas-carol-gutenberg.epub` | Project Gutenberg eBook #46, <https://www.gutenberg.org/ebooks/46.epub3.images> (downloaded 15 Nov 2026; public domain in the USA) |
| `christmas-carol/christmascarol_01…05_dickens_64kb.mp3` | LibriVox, read by Jeff Robinson; archive.org item `christmascarol_1012_librivox`, <https://archive.org/download/christmascarol_1012_librivox/> (public domain, LibriVox; 5 files, one per stave) |

Not chosen (same 20 s check): Kyle Munley (`christmascarol_km_librivox`) and Peter John Keeble (Version 14), both muted to
digital silence; Greg Giordano (nearly muted, −86 dB); Kara Shallenberg (version 6, −68 dB, 186 Hz) kept as a reserve.

Made from them (Step 41d):
| file | made how |
|---|---|
| `christmas-carol/whisper/01…05.json` | `whisper-cli -m ggml-base.en.bin -np -t 6 --prompt "Scrooge, Marley, Cratchit, Fezziwig, Belle, Fred, Tiny Tim, Dick Wilkins, Topper, Ebenezer." -ojf -nfa --dtw base.en` per file (16 kHz WAV) |
| `christmas-carol/sentences.tsv` | every EPUB sentence with the app's parser (`AlignerTextTool#allSentences`) |
| `christmas-carol/truth-files.tsv`, `words-files.tsv` | the answer key per file, built BEFORE any engine run: `transcript_truth.py --book` (md5 bbe8d460… / 3780d360…) |
| `carol-multi-test.epub`, `carol-one-test.epub` | `tools/make-test-epub.py` copies "A Christmas Carol - TEST multi-file 41d" / "… one-file 41d" |
| `carol-one-test.mp3`, `carol-joins.json`, `carol-one.f32` | the 5 files joined (`christmas-carol/concat.txt`, 64 kbit/s CBR, 22,050 Hz mono), the joins, loudness |
| `carol-aligner-41d/` | Step 41d's export (staves 1–4 each given the whole first file) + its mapped key, kept for the record |
| `carol-aligner/` | Step 41e's export (each stave its own table-of-contents section) + `truth.tsv` / `words.tsv` (the same key, mapped the same way; 1,672 measured starts) |
| `carol-mismatch-41e/`, `carol-mismatch-41e.epub` | Step 41e's "Sync unsure" check: stave 1's MP3 and stave 5's MP3 retagged "Stave 02" (`ffmpeg -c copy -metadata title=…`) |

## Book 5: Pride and Prejudice (public domain), sealed in Step 41e, judged in Step 41g (no longer sealed)
Set aside 16 Nov 2026, before any Step 41e code change, as the next never-seen exam. Judged once in Step 41g
(docs/results-final-exam-3.md): 93.0% of sentence starts within 0.5 s. Its fingerprints were checked unchanged before and
after that step.

**How it was chosen** (only these checks were made):
- **EPUB layout:** 61 chapters in 7 XHTML files, a flat table of contents whose links point at anchors inside the files
  (e.g. "I hope Mr. Bingley will like it. CHAPTER II." → `…-h-0.htm.xhtml#pgepubid00028`).
- **The first 20 s of ONE audio file** (chapter 2):
  - room noise, not muted: the quietest tenth sits at −60 dB, with no digital silence;
  - a solo voice at a median pitch of about 211 Hz, the highest so far (Tom Crawford 103 Hz, Jeff Robinson 131 Hz, the
    earlier main readers about 160 Hz).

A different author (Austen) from all four other books.

| file | source |
|---|---|
| `pride-and-prejudice/pride-and-prejudice-gutenberg.epub` | Project Gutenberg eBook #1342, <https://www.gutenberg.org/ebooks/1342.epub3.images> (downloaded 16 Nov 2026; public domain in the USA) |
| `pride-and-prejudice/pride_and_prejudice_01…61_austen_64kb.mp3` | LibriVox, read by Karen Savage; archive.org item `pride_prejudice_krs_librivox`, <https://archive.org/download/pride_prejudice_krs_librivox/> (public domain, LibriVox; 61 files, one per chapter) |

**Fingerprints:** one md5 per file in `testdata/pride-and-prejudice.md5`, made at sealing. That list's own md5 is
`8bcdea427d018b61b4217dcd0c78682d`; check with `cd testdata/pride-and-prejudice && md5 -r * | sort -k2 | diff - ../pride-and-prejudice.md5`.

**Not chosen** (same 20 s check):
- Elizabeth Klett (version 4; −57 dB, 190 Hz), kept as a reserve;
- Annie Coleman (version 2), two chapters per file;
- Micah Sheppard and Linda Lee Paquet (version 5), two readers;
- version 1, a group reading.

Made from them (Step 41g):
| file | made how |
|---|---|
| `pride-and-prejudice/whisper/01…61.json` | `whisper-cli -m ggml-base.en.bin -np -t 6 --prompt "Elizabeth, Darcy, Bingley, Bennet, Wickham, Collins, Lydia, Jane, Kitty, Charlotte Lucas, Netherfield, Longbourn, Pemberley, Rosings, Gardiner, Lady Catherine de Bourgh, Fitzwilliam, Meryton." -ojf -nfa --dtw base.en` per file (16 kHz WAV) |
| `pride-and-prejudice/sentences.tsv` | every EPUB sentence with the app's parser (`AlignerTextTool#allSentences`; 6,464) |
| `pride-and-prejudice/truth-files.tsv`, `words-files.tsv` | the answer key per file, built BEFORE any engine run: `transcript_truth.py --book` (5,625 sentences; md5 cc0bfaf1… / 15256ec0…) |
| `pp-multi-41g.epub`, `pp-one-test.epub` | `tools/make-test-epub.py` copies "Pride and Prejudice - TEST multi-file 41g" / "… one-file 41g" |
| `pp-one-test.mp3`, `pp-joins.json`, `pp-one.f32` | the 61 files joined (`pride-and-prejudice/concat.txt`, 64 kbit/s CBR, 22,050 Hz mono, 10.8 h), the joins (decoded sample counts), loudness |
| `pp-aligner-41h/` | Step 41h: `pp-aligner` with the 59 sentences whose decorated first letters were put back given their new text (for checking the score is unchanged) |
| `pp-aligner/` | Step 41g's export (61 audio chapters, each its own table-of-contents section) + `truth.tsv` / `words.tsv` (the key mapped by the export's chapter starts; 5,623 measured starts) |

**Other EPUBs checked** for several chapters in one file: Moby Dick also qualifies but is very long. Treasure Island,
The War of the Worlds, A Tale of Two Cities and A Study in Scarlet share a file only between a part title and its first
chapter. Most others have one chapter per file.

## Book 6: Just So Stories (public domain), Step 52's sealed OCR exam (27 Nov 2026, no longer sealed)
Chosen for pictures that hold words: Rudyard Kipling's own drawings (labels, signs, a map, a "menu", lettering) and
Joseph M. Gleeson's colour plates in the 1912 Doubleday edition, with a solo LibriVox reading. Used once for Step 52's
exam (docs/experiment-3-ocr.md "Step 52 exam"); now a regression book for picture text.

**Why it's public domain:** published in 1902 (this edition 1912), so public domain in the USA (before 1929). Kipling
died in 1936 and Gleeson in 1917, so it's also public domain where copyright lasts the author's life + 70 years (UK, EU)
or + 60 years (India). The LibriVox recording is dedicated to the public domain by LibriVox. Gutenberg's licence is inside
the EPUB.

**How it was chosen:** the plain editions of the other candidates (Alice #11, Looking-Glass #12, Peter Pan #16, Oz #55,
Just So Stories #2781) have 1–2 pictures; Rackham's Alice (#28885) has text only on its cover and title pages. OCR (engine
B) on #32488 found text in 197 of its 280 pictures, and LibriVox has one solo reading of it (Reynard T. Fox).

**Its 280 pictures:**
- 88 sit in the story text (Kipling's drawings, the colour plates, the map, the title page);
- 191 are scans of whole printed pages (`io-NN.png`). Gutenberg links them from the page numbers; in the spine they come after the licence, so Reed shows them at the book's end;
- 1 is the cover.

| file | source |
|---|---|
| `just-so-stories/just-so-stories-gutenberg.epub` | Project Gutenberg eBook #32488 (the illustrated edition), <https://gutenberg.pglaf.org/cache/epub/32488/pg32488-images-3.epub> (Gutenberg's own mirror; www.gutenberg.org refused downloads that night with HTTP 503; downloaded 27 Nov 2026) |
| `just-so-stories/just_so_stories_01…12_kipling_reynard_64kb.mp3` | LibriVox #585, read by Reynard T. Fox; archive.org item `just_so_stories`, <https://archive.org/download/just_so_stories/> (12 files, 3 h 33 min; every file checked against archive.org's SHA-1, `sha1sums.txt`) |
| `just-so-stories/whisper/01…12.json` | `whisper-cli -m ggml-base.en.bin -np -t 6 --prompt "Best Beloved, Djinn, Parsee, Pestonjee Bomonjee, Baviaan, Kolokolo Bird, Limpopo, Taffimai Metallumai, Tegumai Bopsulai, Suleiman-bin-Daoud, Balkis, Yellow-Dog Dingo, Nqong, Kangaroo, Armadillo, Jaguar, Hedgehog, Tortoise." -ojf -nfa --dtw base.en` per file (16 kHz WAV) |
| `just-so-stories/sentences.tsv` | every EPUB sentence with the app's parser (`AlignerTextTool#allSentences`; 2,286) |
| `just-so-stories/truth-files.tsv`, `words-files.tsv` | the answer key per file, built BEFORE the exam ran: `transcript_truth.py --book` (1,384 sentences; md5 e42dd14f… / 2819c138…) |

## Comics (Step 48)
- **Reed Test Comic** (made up, ours): `python3 tools/make-test-comic.py` writes `testdata/comics/Reed Test Comic.cbz` and
  the folder `testdata/comics/Reed Test Comic (folder)/`. 24 pages with their number drawn large, three panel outlines
  and a reading-direction arrow; "Part 1/page1…12", "Part 2/page13…24" (natural order across page2 / page10 and the two
  folders); page 7 is 4000 × 6000 (screen-size decoding), page 12 a 3600 × 1800 double spread; odd pages PNG, even
  pages JPEG (made with macOS `sips`; nothing on the Mac writes WebP, so WebP is covered by the header tests only); junk
  to skip: `__MACOSX/` with `._` files, `.DS_Store`, `Thumbs.db`, `notes.txt`. The CBZ's entries are stored in a
  scrambled order, so Reed must sort them itself.
- **Bride's Diary #7** (Ajax-Farrell, November 1955; 300 DPI scans, light restoration, by "Lyzardegod"):
  `testdata/comics/real/Brides Diary 007 (Ajax-Farrell 1955).cbz`, from the Internet Archive item
  `brides-diary-007-ajax-farrell-1955-c-2-c-ver-2-lyzardegod`. Public domain: a US work of 1955 needed its copyright
  renewed in its 28th year to stay protected, and Ajax-Farrell's comics were not renewed; the Digital Comic Museum, which
  hosts only comics its staff have checked are public domain, lists the series (Bride's Diary #4–#10). Used for real scan
  sizes only; never committed (testdata/ is git-ignored).

## CMUdict for the Mac tests (Step 40)
`tools/dictionary-src/cmudict.dict` (git-ignored), downloaded by `python3 tools/build-dictionary.py --fetch-only` (or a
full build). `RealBookAlignmentTest` and `PhonemeStudy` read it with the same rules as the app's dictionary and skip
without it.

## Pushing to the emulator
```
adb -s emulator-5554 push testdata/jekyll-multi-test.epub testdata/jekyll-one-test.epub testdata/jekyll-one-test.mp3 /sdcard/Download/
adb -s emulator-5554 shell mkdir -p /sdcard/Download/jekyll-test-39c
adb -s emulator-5554 push testdata/jekyll/jekyll_*_stevenson_64kb.mp3 /sdcard/Download/jekyll-test-39c/
adb -s emulator-5554 shell content call --uri content://media --method scan_volume --arg external_primary  # so the picker sees them
```
Afterwards: remove the test books in the app (the Remove panel must name them), then delete the pushed files.

### Reed Test Manga (Step 48b)
Made by `python3 tools/make-test-comic.py` next to Reed Test Comic: `testdata/comics/Reed Test Manga.cbz` (16 pages,
arrows pointing left, a ComicInfo.xml: "Reed Test Manga #3: The Paper Lantern", writer "R. Tester",
Manga = YesAndRightToLeft, FrontCover = page 3, Bookmark names on pages 5 and 11) and `Reed Test Manga (broken).cbz`
(the same pages, its ComicInfo.xml cut off mid-tag: must import fine, named from the file). Made up by the script, so free
to use; never committed (testdata/ is git-ignored). Imported for the Step 48b check and removed afterwards.

## Comic archives (Step 49)
- **Atomic War #3** (Ace Magazines, February 1953; "ctc" scan): `testdata/comics/real/Atomic War 003 (Ace 1953).cbr`,
  RAR4, 37 MB, 36 pictures in nested folders, from the Internet Archive item `atomic-war-003`
  (`Atomic_War_003_195302_ctc.cbr`). Public domain: a US work of 1953 needed its copyright renewed in its 28th year
  (1981) to stay protected, and Ace Magazines' comics were not renewed; the Digital Comic Museum, which hosts only comics
  its staff have checked are public domain, lists Atomic War. Never committed.
- **Reed Test Comic as archives:** `python3 tools/make-test-archives.py comics --rar <rar>` writes
  `testdata/comics/Reed Test Comic (solid).cb7`, `(not solid).cb7`, `.cbt`, `(RAR5).cbr` and, in `bad/`, a locked CB7
  and CBR, a CB7 cut short and a CBR split into four parts. RAR4 can't be made any more (RARLAB's rar 7 dropped it), so
  the RAR4 checks use Atomic War and libarchive's own small test files.
- **Brides Diary 007 TEST 49 (RAR5).cbr** (`testdata/comics/`): Bride's Diary's pages repacked as a 201 MB solid RAR5
  with rar 7.23, for the big-import and kill-the-helper checks.
- **Tiny test files** (committed, made up or from libarchive's tests, BSD): `data/src/androidTest/assets/archives/`
  (its README says where each comes from).
- Tools used only on the Mac: 7-Zip 26.06 (`brew install sevenzip`), RARLAB rar 7.23 for macOS (trial, from
  rarlab.com: Homebrew turned its cask off in Sep 2026), kept in the session's scratch folder, never in the repo.

## PDF comics (Step 50)
- **The Hand of Fate #10** (Ace Magazines, April 1952): `testdata/comics/real/Hand of Fate 010 (Ace 1952).pdf`, 36
  scanned pages of 144 × 215 pt, from the Internet Archive item `hand-of-fate-10` (`Hand_of_Fate_10_1952_04.pdf`).
  Public domain: a US work of 1952 needed its copyright renewed in its 28th year (1980) to stay protected, and Ace
  Magazines' comics were not renewed; the Digital Comic Museum, which hosts only comics its staff have checked are public
  domain, lists The Hand of Fate. On the emulator it is imported as "Hand of Fate 010 (Ace 1952) TEST 50.pdf". Never
  committed.
- **Made test PDFs:** `<python with Pillow> tools/make-test-pdfs.py` writes testdata/comics/pdf/ (every file name and
  PDF title says TEST 50): Reed Test Comic TEST 50 (24 pictures), Reed Test Vector TEST 50 (lines and text only),
  Reed Test Mixed Sizes TEST 50 (a comic page, a landscape spread, a small square), a locked copy (qpdf, password
  "ReedTest"), a copy cut in half, Reed Test Many Pages TEST 50 (2,001 pages) and Brides Diary 007 TEST 50 (65 MB, from
  Bride's Diary's scans). Tools only on the Mac: Pillow 11.3.0 (in a venv in the session's scratch folder), qpdf 12.4.2
  (`brew install qpdf`).
- **Tiny test PDFs** (committed, made up): `data/src/androidTest/assets/archives/tiny-*.pdf` (its README).
