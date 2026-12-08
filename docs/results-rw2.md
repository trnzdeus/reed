# RW2: "Narrator is here", version 2 (8 Dec 2026, night run 2)

Terry's idea (docs/plan-rhythm-of-war.md "RW2"): "Narrator is here" works everywhere in an ebook + audiobook book, not
only near the narrator in a finished chapter. No database change (still v33).

## What it does now
- The long-press menu shows "Narrator is here" whenever this book is in the player (playing or paused), whatever the
  chapter's state and wherever the audio is. What the tap does is decided on tap (`NarratorHereRules.decide`, tested):
  - **Near** (≤ 3 min) in a confidently synced chapter: the Step 38 correction, unchanged.
  - **Not confidently synced** (preparing, SYNC UNSURE, an aligner guess) and the audio is in this chapter: an **anchor**.
    The tap is saved as a user correction and the chapter is synced again at once with it as a fixed point. The
    queue puts it first (`SyncPlan`: a re-sync of the chapter playing comes before everything else), and a sync of that
    chapter already running is stopped and restarted (`SyncQueue.restartSync`), because a sync that started before the tap
    would finish without the anchor and clear the request. Toast "Narrator is here · syncing from here" (Undo), then
    "Synced around here" once the new sync is saved and may highlight.
  - **Far** (> 3 min) or **another chapter**: the dark "Move the sync here?" panel. Yes = the audio playing is paired with
    the tapped sentence's section (the reader's pairing, `UserPairings`, books/<id>/user-pairing.tsv), then anchored.
    The matcher gets the reader's pairing as a sure listening verdict, so every re-pairing keeps it and the listening check
    can't override it. Undo removes the correction, restores the pairing exactly and syncs the chapter again.
- Every tap goes into the detailed sync log (numbers only) when it's on for the book.

## Checks
- Unit tests (Mac): the decide rule (near / far / not confident / other chapter / outside every chapter), the pairing file
  (written and read back, a newer pairing replaces the older), the reader's pairing beating the listening check, the
  matcher pairing as the reader said, the chapter playing's re-sync first in the plan.
- Emulator (`NarratorHereV2Run`, on request, Reed Test Pictures TEST 51, public domain): near = correction, the next
  chapter's sentence = ask; an anchor in chapter 1: **synced again from it 0.8–0.9 s after the tap** (a ~1 min chapter;
  highlighting), the anchored sentence holds; Undo removes it; "Move": audio 1 paired with section 2, Undo puts the
  pairing back exactly and removes the reader's pairing; nothing left behind.
- Dawnshard's sync data byte-for-byte identical before and after the emulator runs.

## What a long chapter will take
TEST 51's chapters are about a minute, so 0.9 s says little. For a real chapter: the sentence sync runs ~80× real time on
the emulator (Step 30; decoding is ~90% of it), so a 45-minute Rhythm of War chapter should be highlighted from the anchor
about 30–40 s after the tap on the emulator, and ~2–3 min on the Redmi (the 4× rule). Words and landmarks follow later,
as for any sync. The phone check (docs/phone-checklist.md "RW2") times it.

## Not as in the plan (CHOICES, easy to change)
- The plan asked for ±90 s around the anchor first, then outward. Built: the whole chapter at once, first in the queue.
  Showing a highlight for a stretch before its chapter is synced needs a "partly synced" chapter state (the highlight,
  the R2 safety rule and the queue all work per chapter today); a follow-up if the phone shows the wait is too long.
- The confirm panel's words and the toasts (strings.xml `narrator_here_*`, `move_sync_*`).

## Seen while testing
- A made-up "Move" (TEST 51's audio 1 said to read section 2, which it doesn't) re-paired 9 of 13 chapters: the matcher
  keeps the order, so one chapter moved forward pushes the following ones. With a true tap the listening check's verdicts
  agree with it and little else moves; Undo puts everything back either way.
- The reader's pairings are applied when the listening check runs or on "Move"; after a future chapter-finder version
  bump they'd come back only when the check runs again (as the check's own verdicts do today).
