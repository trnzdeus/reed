# RW5 results: why the aligner guessed in Rhythm of War (night 2026-12-08, run 5)

Terry's own copy of Rhythm of War (local only). Numbers, track numbers and section kinds only; no book text. Local detail:
local/rhythm-of-war/rw5-diagnosis.txt, rw5-later-study.txt, rw1-every-chapter.tsv, rw1-timing.txt.

## Miss 4: the sentence aligner "guessed" in 7 rightly paired chapters: FIXED
**Cause: the beam.** The aligner's search goes sentence by sentence and keeps only the answers that are at most 25 dearer
than the cheapest one so far (the "beam", which keeps it fast). It compares answers that have placed the same number of
sentences wherever they are in the audio. An answer that skips long stretches of audio as "no text" (each skip costs
only 1) and puts its sentences on the best-fitting pauses can be cheaper so far than the right answer, even though it
runs out of audio later. In long chapters (27–55 min, 410–806 sentences) the right answer drifted more than 25 behind
those and was dropped. By sentence ~100 of 600 some kept answers had already reached the chapter's last pause; at the
end every kept answer had sentences left over and no pauses to put them on, so the chapter was spread evenly (a guess).
Seen with a temporary trace on track 5: the kept answers ended at the last pause with 68 of 600 pieces left.

Ruled out in RW1: the 3 s start window, the clause pieces. Confirmed here: with a beam of 50 or 100 all 7 fit.

**Fix (`PauseRhythmAligner.BEAMS` = 25, 50, 100):** when the search finds no placement, it is tried again with a wider
beam. Only then, and only without anchors (landmarks, "Narrator is here"): with anchors a failed search means a landmark
that doesn't fit, which `LandmarkAlign` finds by aligning many times; widening there made track 5's landmark step 2.3×
slower and would keep landmarks the old beam can't fit. A chapter that fits with the first beam is placed exactly as
before, so every chapter that synced before is unchanged (no engine version change; see "Choices").

| | before | after |
|---|---|---|
| Rhythm of War chapters that guess (127 with text, RW1's export) | 12 | 4 (all given the wrong text by that old export: three interludes for one track) |
| the 7 rightly paired ones (tracks 5, 15, 45, 90, 92, 106, 126) | guess, no habits learned | placed, habits learned |
| track 5: sentence starts the landmark pass then moves > 0.5 s | 587 of 590 | 5 of 590 |
| track 5: aligner time on the Mac | 0.4 s (the guess) | 2.0 s (1,300× real time) |
| tracks 5 + 12 full sync on the Mac (decode, sync, landmarks, words) | 54 s per audio hour | 55 s per audio hour (65× real time) |

The 5 of 590 means the aligner's own placement now agrees with what the speech model hears; before, the landmark pass had
to rescue nearly every sentence. On the phone such a chapter is no longer SYNC UNSURE until the landmark pass.
The four guesses left are wrong text for the audio (expected: a guess is the honest answer there); with RW4's sections
those tracks are paired right.

## Miss 2: the closing credits paired with "About the Author": NOT CHANGED
Track 136 (0.8 min) still pairs by length with "About the Author"; the listening check is unsure (best 0.25), so the
chapter is doubted and gets no highlight. Harmless on screen. A rule for it ("an unsure verdict at the very end, under a
minute, whose best match is back matter → audio only") would fit this one track only; no other test book has a case to
check it on. Left as a known miss (question for Terry in the night report).

## Miss 3: chapters opening with pages read from pictures (tracks 26, 82, 85): NOT CHANGED
Idea tried (study `OpeningListenStudy.rw5LaterOpeningStudy`, REED_RW5_STUDY=1, numbers only): agree with a pairing when
the paired section's first 30 words are heard anywhere in the 90 s the app already hears (not just the 45 s window).
- Right pairings, the seven books: at least 0.57 of those words heard (tuning books and Razorblade), track 82: 0.93.
- Tracks 26 and 85: only 0.17. The Part page and the picture words take longer than the 90 s heard, so the chapter's own
  text is never reached. The idea can't fix them.
- Wrong on purpose (each chapter against the sections just before and after its own): up to 0.50 on the tuning books,
  but on Rhythm of War 13 of 270 wrong pairings score 0.6 or more (up to 1.00): short title pages next to a chapter are
  heard too. So the rule would also hide real pairing mistakes. Not used.
These three chapters are paired right and show chapter-level follow (no sentence highlight) until a better idea, e.g.
hearing further into chapters that open with a picture-only page. Known misses unchanged
(`OpeningListenStudy.RW_WRONG_PAIRING`, `RW_WRONGLY_UNSURE`).

## Checks
See the night report docs/reports/2026-12-08-runs.md "Run 5" for the test counts, the five floors, the speed benchmark
and Rhythm of War's answer key.
