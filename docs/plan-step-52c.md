# Plan: Step 52c – sentence starts next to read pictures (written 27 Nov 2026, waiting for Terry's yes)

No Reed code changed for this plan. Step 52 times the picture lines the narrator reads, but never touches the sync map,
so the sentence right after a read picture keeps the pause aligner's start, which doesn't know the picture's words are
spoken there.

## The problem, measured (emulator, `Reed Test Pictures files TEST 51`, 27 Nov)
| Sentence after a read picture | Reed's start | True start | Error |
|---|---|---|---|
| "She folded the letter twice…" (after the letter, 8 lines) | 22.5 s | 42.5 s | 20.0 s early |
| "The second had been pushed under the sugar bowl." (after note 1) | 65.9 s | 71.2 s | 5.3 s early |
| "The third was written in a careful, looping script…" (after note 2) | 75.8 s | 83.4 s | 7.6 s early |
| "Margaret read it twice and felt her heart beat faster." (after note 3) | 92.1 s | 97.9 s | 5.8 s early |
| "The rest of the article went on about the sea wall…" (after the clipping) | 119.3 s | 135.0 s | 15.7 s early |
Experiment 3 measured the same on real books (up to 23 s, ≤ 76 ms once the lines are in the path).

## What 52c does
1. **Where the new start comes from:** the picture pass already runs the path over the window with the text as well as the
   picture lines (`PictureLineRule.decide` returns `Decision.text`, word frames per text item). For each picture with at
   least one read line, the first sentence after it gets the frame of its first word as its new start.
2. **Only when it is sure** (each a hard rule, all must hold):
   - the sentence's own first 3 words pass the same "ears" check as picture lines (what the model hears there matches,
     similarity ≥ 0.75);
   - the new start is after the last read line's last word, and before the next sentence's start (no reordering);
   - the move is more than 300 ms (smaller ones are Step 47's job);
   - the sentence and its neighbours have no "Narrator is here" correction, and it isn't a kept automatic landmark
     (the same `fixed` set `correctStarts` uses: a listener's correction keeps the sentences on either side too).
3. **How it is saved:** `sync_map.start_ms` = the new start; `aligned_ms` keeps the aligner's start (as Step 47 does), so
   it can always be redone. A new table `picture_starts` (book, chapter, sentence, from_ms, to_ms, rule_version) records
   each move: database v32, additive only (a migration test like 31's: every existing row identical). Sentence IDs never
   change.
4. **Step 47 never undoes it:** `correctStarts` reads `picture_starts` and treats each moved sentence like a kept landmark:
   its start is the moved one (not `aligned_ms`), it is in `fixed`, so `StartRule` neither moves it back nor lets a
   neighbour cross it. (Today `correctStarts` starts from `aligned_ms`: without this it would put the old start back.)
5. **The word timings follow:** after a move, the word pieces that overlap the picture's window are deleted
   (`word_pieces` + `word_timings` of that stretch only) and the chapter's word version is cleared, so the queue's word
   pick redoes just those pieces (it skips every piece already done). `WordPlan`'s text windows use the moved start for
   moved sentences instead of the aligner's start (today they use `aligned_ms ?: start_ms`, which is the wrong place).
   Order in the queue: words → pictures (moves) → words again for the gaps → starts (Step 47) for the chapter.
6. **The highlight never jumps:**
   - a moved start is always LATER than the old one (the sentence after a read picture starts after the picture's
     words), so the sentence before it simply lasts longer; nothing goes backwards;
   - `SentenceHold` (Step 47) already keeps the highlight from going back a sentence when new starts arrive while playing;
   - a sentence keeps the timing it started with (Step 46), so a move landing while that sentence plays changes nothing
     until the next one;
   - during the picture's own words the sentence before stays highlighted, its sweep waiting at its last word (word
     timings), until 52b shows the picture there.

## Checks (all before merging)
- Mac: a `PictureStartsTest` on the TEST 51 fixtures and the real books' windows (Experiment 3's 4 read lines on
  the four real books): sentence starts after read pictures vs the measured truth (`truth-files.tsv`):
  TEST 51 target ≤ 0.5 s for all five above; real books no worse anywhere.
- The five-book floors (RealBookAlignmentTest, incl. Dawnshard): unchanged (the aligner isn't touched; 52c only moves
  starts after read pictures: the four real books have 4 read picture lines in all (Experiment 3), so at most a handful
  of sentences can move, each measured separately against the truth; Dawnshard has none).
- `RealBookStartsTest` (Step 47's start numbers) unchanged or better.
- Migration 31 → 32 test (emulator), every existing row identical.
- Emulator: TEST 51 per-chapter copy: the five starts above; word timings redone only in the five windows; Dawnshard's
  tables byte-for-byte unchanged (no read pictures, so no moves); a playback over a moved start: the highlight never goes
  back.
- GitHub's emulator job green.

## Time: about 3–4 hours of heavy time
(1 h code, 1 h Mac tests incl. the floors, 1 h emulator checks, ½ h docs and merge.)

## Risks
- **A wrong move** would make a good start worse: guarded by the ears check on the sentence itself, the order rule and the
  300 ms floor; the move is recorded and can be undone (`aligned_ms`, `picture_starts`).
- **Ping-pong with Step 47 or catch-up bursts:** prevented by making moved sentences fixed for `correctStarts`; a test
  runs correctStarts twice after a move and checks nothing changes.
- **Database v32:** additive, but it is a second version in a week; the backup rotation now keeps the last v31 copy.
- **The chapter must be paired right:** on TEST 51 from Chapter Four, and Just So Stories, chapter finding is wrong first
  (Step 52d); 52c can only fix what 52d delivers.

## Question for Terry
- None needed to start. One to decide when it works: should a moved start also count as an anchor for re-aligning the
  stretch after it (like a landmark), or stay a single correction? (Recommendation: a single correction first.)
