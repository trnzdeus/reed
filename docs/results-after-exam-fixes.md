# Results: the after-exam fixes (Step 41h, 16 Nov 2026)

The fixes from docs/results-final-exam-3.md section 6. **The sync rules are unchanged**: engine v10, every sync score is
the same as before, and no sentence ID changed.

| fix | result |
|---|---|
| 0. Emulator memory | Not possible as asked: the emulator won't go below 4 GB (it raises it by itself). Habits instead (below) |
| 1. Failed chapters | Retried after 30 s, 2 min and 10 min; then "COULDN'T PREPARE" + Retry in the Chapters panel |
| 2. Chapter names | From the chapter's own heading: "Chapter II" instead of "I hope Mr. Bingley will like it. CHAPTER II." |
| 3. Decorated first letters | "WHEN they were gone", not "HEN": all 59 such letters in Pride and Prejudice; IDs and saved places kept |

## 0. The emulator's memory
**Found:**
- The Mac is an Apple M3 with 16 GB, and its swap was 9.5 of 10 GB used.
- The emulator is set to **4 GB** (`hw.ramSize=4096`), not 9 GB. The 9.1 GB is the whole emulator program's footprint:
  - its 4 GB of phone memory, 3.9 GB of which the Mac had pushed out to disk;
  - graphics buffers;
  - the program itself.
- Android inside uses about 2.2 GB.
- Other large users on the Mac: a browser helper at 4.9 GB, Gradle's Java helpers about 1.7 GB, another virtual machine
  about 1.1 GB.

**Tried, with your yes:** 3 GB, with config.ini backed up first.
- The emulator refused it: "Increasing RAM size to 4096MB". This Android 17 system image needs at least 4 GB; that is
  also why it was raised from 2 GB earlier.
- So config.ini is back as it was (4096). Reed's data was checked identical after the cold boot.

**What helps instead (now the habit):**
- `./gradlew --stop` after each step's builds (frees about 1.7 GB);
- a cold restart of the emulator before long tests;
- closing large browser tabs during long emulator runs.

Even with the emulator just restarted and Gradle stopped, the Mac still had 8 GB in swap, so most of the pressure comes
from other apps.

## 1. Failed chapters: retried, then shown
**The rule:**
- When preparing a chapter fails, Reed tries again after **30 s, then 2 min, then 10 min** (4 tries in all).
- Meanwhile the chapter keeps its normal "not ready" dot and other chapters carry on.
- If the 4th try fails too, the Chapters panel shows a mono **"COULDN'T PREPARE"** under its name, with a **"Retry"**
  text button and no dot (design.md v4.9, "Couldn't prepare").
- Playing that chapter still says "Couldn't sync this chapter", as before.
- An app restart forgets failures and tries afresh, also as before.

**Fixed on the way:**
- **The background worker stayed too short.** Chapters picked with "Prepare…" (or prepared ahead) are done by the
  background worker. In the first version it stopped as soon as only a retry was left, so the 30 s and 2 min retries
  waited for WorkManager's 15-minute call-back.
- It now stays for a retry that's coming (Android's 10-minute limit can still cut the last wait short; then the work is
  run again).
- This was found on the emulator, not by the unit tests, which then got a test for it.

**Emulator test** ("A Christmas Carol - TEST damaged 41h"; only that test book's copies of its files were replaced by
scrambled copies of the testdata files):

| run | what was done | what Reed did |
|---|---|---|
| 1 | staves 4 and 5 scrambled; repaired before the last try | tries at 20:07:06, +30 s, +2 min, +10 min ("trying again in 30 s / 120 s / 600 s"); the 4th try synced both by itself (183 and 178 wpm) |
| 2 | stave 1 scrambled and left so | 4 tries failed → "gave up until Retry"; the panel showed COULDN'T PREPARE + Retry (no dot); after repairing, **Retry** → the thin "being prepared" line → synced (174 wpm) |

Note: preparing any chapter reads the length of every audio file, so a broken file 5 also stops chapter 4 (seen in run
1). That's how it was before.

**Unit tests:**
- `SyncQueueTest`: 6 new tests in virtual time:
  - the 30 s / 2 min / 10 min tries;
  - a chapter that works on a later try;
  - Retry after giving up;
  - the background work staying for a try to come;
  - finishing once a chapter gave up.
- `ChaptersPrepareTest` (emulator): the label, no dot, the Retry tap.

## 2. Chapter names from the chapter's own heading
**The rule:**
- A chapter's name is its first heading, without picture captions (`class="caption"`, `figcaption`). The heading's text
  and sentences are untouched.
- A subtitle heading right after a chapter label is added with ": ".
- Tidied: no final full stop, ALL CAPITALS in title case, Roman numerals kept.
- The heading is used only when the contents label is made of it (the label = heading + something next to it). Otherwise
  the label stays, so "Title Page" isn't renamed after the book title on that page.

**Matching is unchanged:**
- The chapter matcher still gets the original contents label (its title rules were tuned on those).
- Chapter finder version 5 → 6, so books were matched again: every audio file went to the same chapter with the same
  text range (checked in the database), and nothing was re-synced.

**Pride and Prejudice, before → after** (all 61 now "Chapter I" … "Chapter LXI"):

| before (contents label) | after |
|---|---|
| Chapter I. | Chapter I |
| I hope Mr. Bingley will like it. CHAPTER II. | Chapter II |
| He rode a black horse. CHAPTER III. | Chapter III |
| A note for Miss Bennet. CHAPTER VII. | Chapter VII |
| “On the Stairs.” CHAPTERXXVII. | Chapter XXVII |
| “Lady Catherine, said she, you have given me a treasure.” CHAPTER XXIX. | Chapter XXIX |
| “The first pleasing earnest of their welcome.” CHAPTER XLVII. | Chapter XLVII |
| CHAPTER LXI. | Chapter LXI |
| PRIDE. and PREJUDICE (front matter) | PRIDE. and PREJUDICE (unchanged: no heading there) |

On screen, the Chapters panel read "I hope Mr. Bingley will like it. CHAP…" before; now "Chapter II". The top bar shows
"CHAPTER XXXIV" (its style is capitals).

**The other test books:**

| book | change |
|---|---|
| A Christmas Carol | "STAVE ONE." → **"Stave One: Marley’s Ghost"** … "Stave Five: The End of It"; title pages "A CHRISTMAS CAROL" → "A Christmas Carol" |
| Jekyll & Hyde | "STORY OF THE DOOR" → "Story of the Door", "DR. LANYON’S NARRATIVE" → "Dr. Lanyon’s Narrative" … |
| The Call of the Wild | unchanged ("Chapter I. Into the Primitive" …) |
| Dawnshard | its part page "DAWNSHARD" → "Dawnshard"; everything else unchanged ("Prologue", "1" … shown as "Chapter 1"; "Title Page", "Contents"). Its saved chapter names are unchanged |

**Books without audio:** the Chapters panel lists contents entries; an entry that starts a chapter now shows that
chapter's name.

**Tests:** `ChapterNamesTest` (all five books, Mac), `TocSectionsTest`, `RealBookChaptersTest` (now expecting the new
names; the matching itself is unchanged), and :epub tests for captions in headings.

## 3. Decorated first letters ("drop caps")
**The rule:**
- A picture that is a paragraph's very first thing is checked for being its decorated first letter. An opening quote
  mark may come first, as in "“<img alt="M"/>Y dear Lizzy".
- It counts as the letter when it's followed by a capital ("W" + "HEN"), or by a space and a word if the letter is a word
  itself ("“I" + " hope").
- Where the letter comes from:
  - the picture's alt text, if that's one letter (with an optional opening quote);
  - else a file name that clearly names one ("dropcap-W.png", "initial_t.gif");
  - else the picture stays and the log says "drop cap without a letter: <file>".
- Pride and Prejudice's names ("i_264_b.png") say nothing, so its alt text is used.

**Sentence IDs never change:**
- The text was split into sentences as it was before the letter came back.
- Two quirks of the old reader are kept on purpose:
  - "RS. GARDINER’S caution…" was split after "RS.", so "MRS." stays a short sentence of its own;
  - a quote mark before the picture was a sentence of its own ("“"), so it stays one, now in the same paragraph as
    "I HAVE been thinking…".
- Without this, 2 IDs in Pride and Prejudice would have shifted (seen and fixed in this step).

**Checked on the Mac, the old reader against the new, every sentence of every book:**

| book | sentences | same IDs, same order | text changed |
|---|---|---|---|
| Dawnshard | 5,813 | yes | 0 (byte-identical) |
| Jekyll & Hyde | 1,273 | yes | 0 |
| The Call of the Wild | 1,839 | yes | 0 |
| A Christmas Carol | 1,958 | yes | 0 |
| Pride and Prejudice | 6,464 | yes | **59**, each only by its first letter put back ("HEN" → "WHEN", "R. BENNET" → "MR. BENNET", "hope, my dear" → "“I hope, my dear") |

Pride and Prejudice has 61 decorated letters:
- 59 are pictures with a letter;
- 1 is real text (Chapter I);
- 1 is a picture with an empty alt text whose word already reads "ELIZABETH". It's logged and left as a picture.

**Saved places stay on the same words:**
- A highlight, note or clause start saved inside a sentence that gained a letter moves along by that many characters,
  once. This happens when the book's word index is rebuilt (word-index version 2 → 3) and is logged ("59 decorated first
  letters put back, saved places in them moved along").
- **On the emulator:**
  - with the old build, imported "Pride and Prejudice - TEST names 41h" and highlighted "Elizabeth" in "HEN they were
    gone, Elizabeth" (sentence 4:119, characters 20–29);
  - installed the new build: the highlight became 21–30 and is still exactly on "Elizabeth" in "WHEN they were gone,
    Elizabeth";
  - Dawnshard's highlight (10:290, 6–16) was untouched.
- **Sync:** the 59 sentences get the right letter in the aligner too. Scored with a copy of the export carrying the new
  text (`pp-aligner-41h`): **5,228/5,623 (93.0%)**, word timing 238/110 ms, identical to before.

**The picture: shown or left out? Left out reads better, so it's left out.**
- Reed shows a picture as its own centred block above the paragraph; it can't sit inside the first lines as in print.
- Kept, the page would read as a picture of a "W" followed by "WHEN they were gone": the letter twice.
- Left out, the paragraph reads normally, and the restored word can be searched, defined, highlighted and followed.
- What's lost is the small drawing inside each letter (e.g. a woman seated inside the W). A real drop cap, with the
  picture floated into the first lines in place of the letter, would keep it; that's a polish idea for later.

## 4. Checks
- **Unit tests:** 349, 0 failures (4 skipped: the two one-file Pride and Prejudice targets and two on-request Mac tools).
  This includes Experiment 1 and every floor.
- **Sync scores** (PauseStudy, exam mode): Dawnshard 95.2/95.6%, Jekyll 94.5%, The Call of the Wild 93.1%, A Christmas
  Carol 96.3%, Pride and Prejudice 93.0% (also with the new text). All unchanged.
- **Emulator tests:** app 68, data 82, all pass.
- **Dawnshard (emulator, tools/device-test.sh):** recorded before; after the cold boot, both installs and all testing it
  is **identical**:
  - reading place 10:305, speed 1.75×;
  - 1 highlight, 1 correction, Timing;
  - word index 56,182 (rebuilt as version 3 with the same words);
  - sync map, clause and habits fingerprints, chapters.
- **Clean-up:**
  - the two test books were removed through the Remove panel, which named them ("A Christmas Carol - TEST damaged 41h",
    "Pride and Prejudice - TEST names 41h");
  - the pushed files and the scrambled copies were deleted;
  - Pride and Prejudice's files match their fingerprints.
