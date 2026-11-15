# Diagnosis: why the fourth book scores 0% (Step 41d, 15 Nov 2026)

Report only; the engine and the app are unchanged. Data: `testdata/carol-aligner/` (the app's export) and the answer key
from docs/results-final-exam-2.md. The what-if below came from a temporary input folder (deleted afterwards).

## The short answer
There are two separate failures, and either one alone sinks the book.
1. **Chapter finding (the 0%):** Reed syncs whole EPUB files, but this EPUB puts four staves in one file. Every stave's
   audio got the text of four staves.
2. **Pause detection (v9 itself):** given each stave's own text, v9 still scores only 48.0%. The cause is fix (a) from
   Step 41c, the "within 6 dB of the noise floor" rule. On this recording it breaks real pauses into short pieces.

## 1. Chapter finding: whole EPUB files vs table-of-contents chapters
- **The panel and the sync disagree:**
  - the Chapters panel (`BookSections.chapters`) uses the table of contents and shows the five staves with the right
    lengths;
  - the sync's text uses EPUB files: chapters 1–4 all got "pages 1..1", the same 1,592 sentences.
- **Every multi-file book with this layout will fail the same way.** Big Gutenberg books often have one HTML file for
  several chapters, and so do some commercial EPUBs.
- **Further symptoms:**
  - The saved sync has one start per sentence, so chapters that share sentences overwrite each other.
  - Chapter 5 got the second file. It starts with the last 24 sentences of stave 4 (a picture caption, "The Last of the
    Spirits", sits there), which aren't in its audio. Everything after them is about 60 s late.
  - Tapping a chapter in the panel opened the wrong text and the wrong audio (stave 3 → Gutenberg's front page and "Ch 4").
  - The one-file finder sees only two "chapters", so it looks for one break instead of four.
- **Earlier books hid this:** Dawnshard, Jekyll and The Call of the Wild each have one EPUB file per chapter.

## 2. Pause detection: fix (a) breaks this recording
**What-if** (inputs only): each stave's text split at its "STAVE …" heading, as a table-of-contents split would give it;
the same audio; v9 as the app runs it.

| pause rules | sentence starts within 0.5 s | median gap | words following | shortest pause | pauses per minute |
|---|---|---|---|---|---|
| v8 | 90.8% | 25 ms | 313 ms | 50 ms | 59.5 |
| a only (quiet within 6 dB of the noise floor) | 63.8% | 236 ms | 363 ms | 50 ms | 66.5 |
| **b + c only (shortest pause from the recording)** | **96.3%** | 24 ms | **260 ms** | 120 ms | 28.8 |
| a + b + c (v9 as shipped) | 48.0% | 666 ms | 768 ms | 60–70 ms | 52.4 |

**What happens:**
1. The noise floor is measured as −59 dB, and fix (a) then calls only frames below −53 dB "quiet" (v8: −47 dB).
2. This narrator's real pauses aren't flat: breaths and room sound rise a few dB above the floor, so (a) cuts each real
   pause into short pieces.
3. Fix (b)'s split between short gaps and real pauses then lands at only 60–70 ms (without (a): 120 ms), so many short
   dips count as pauses again.
4. **Result:** long losses of place, 20–35 s off for minutes at a time, as The Call of the Wild had under v8.

**Each stave's first sentence was also placed about 8 s early,** inside the LibriVox notice. This was seen in the v9
what-if; the other rule sets weren't printed sentence by sentence, so it needs a closer look in the fix step.

**This was visible before:** in Step 41c, (a) also cost The Call of the Wild 1.2 points (93.1% → 91.9%). It was kept
"by principle", and the sealed book shows that principle was wrong for some recordings. The margin was chosen without
looking at how a real pause's level varies; the noise floor measures the quietest moments, not a typical pause.

## Proposed general fixes (ranked)
1. **Sync by the same chapters the panel shows (big, needed for any book like this).**
   - Split an EPUB file's text at table-of-contents entries (anchors) when the TOC points inside it.
   - Match audio files to those sections, and give each its own text range.
   - Store sentence IDs so that two chapters never share a sentence: they already have a chapter + index.
   - Then the one-file finder sees every TOC chapter too.
   - Judge with the three ignored `carol…` checks in RealBookChaptersTest.
2. **Drop fix (a), or make it measure a real pause's level.** Without (a), v9 = "b + c", which scores higher on every
   book where it was measured: The Call of the Wild 93.1% vs 91.9%, this book 96.3% vs 48.0%, and Dawnshard and Jekyll
   unchanged.
   - If a noise rule is kept, the threshold should come from the level *inside* long pauses (e.g. the median level of
     runs the v8 rule calls pauses of ≥ 300 ms), not from the quietest 5% of frames.
3. **Check the first sentence after a LibriVox notice** (about 8 s early here): the notice's last words may run into the
   stave title with no pause, as the title rule of Step 40c handles for chapter titles.

**Rule for the fix step:**
- choose on Dawnshard's tuning set and The Call of the Wild;
- Dawnshard held-out and Jekyll may not drop more than 1 point;
- this book is now a check (its numbers have been seen, including the what-if);
- a **fifth sealed book** should be set aside first, ideally with a multi-chapter-per-file EPUB as well as a home
  recording.
