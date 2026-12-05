# W9b: landmark clips with a wrong time (filter 5)

**The problem (Step 45, docs/results-landmarks.md "Still open"):** when a landmark clip's time is wrong (a seek gone
astray), its words still match the right sentences, so the order and speaking-speed filters can't tell. Fed in on purpose
(every real clip moved by ±20 s), 3–17% of them were still used. Step 46's filter 4 ("at least 80% of a clip's word checks
agree with the sound") caught most, but a fixed bar is unfair to noisy recordings: it lowered A Christmas Carol by 0.5
points and was left off (Terry, 21 Nov).

**The redesign (judging the clip as a whole, as Terry suggested on 21 Nov):** each clip is compared with itself. Its word
checks (a heard word doesn't start inside a pause; a gap of 600 ms+ between heard words holds a pause) are scored with the
whole clip slid along the chapter's sound, every 20 ms up to ±30 s. A clip at its true time fits best where it was heard; a
clip whose time is wrong fits better at its true place. The clip is dropped when its fit where it was heard is lower than
its best fit at least 1 s away by more than a bar ("lead" below the bar). A noisy recording lowers every fit alike, so it
isn't held to a fixed number.

## Written BEFORE measuring the other books (5 Dec 2026)

Seen so far: Dawnshard only (the leads of its real and shifted clips, no score): real clips' lead median +0.053, 5% −0.027,
lowest −0.097; shifted clips' lead median −0.262, 95% −0.103, highest −0.032.

### Choosing the bar (Dawnshard's tuning set only)
Bars tried: −0.10, −0.075, −0.05, −0.03, −0.02, 0.00. The chosen bar is the strictest (highest) one whose Dawnshard
tuning-set score with landmarks (within 0.5 s, two decimals) is not lower than with filter 5 off.

### The keep rule
Filter 5 is switched on (the default setting) only if ALL hold, on the Mac (`RealBookLandmarksTest`, the same heard words as
Step 45's floors):
1. **No book's landmark number drops** (within 0.5 s, two decimals; Dawnshard judged on its held-out set; Jekyll, The
   Call of the Wild, A Christmas Carol, Pride and Prejudice).
2. **Fewer shifted clips used on every book** (±20 s, `wrongMatchesOnPurpose`), and no clip from another chapter or
   repeated phrase used (as before: 0).
3. **The computer tests and the five floors pass.**

If it fails, filter 5 stays in the code switched off, and this doc says why.
