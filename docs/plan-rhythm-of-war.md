# Plan: Rhythm of War as a regression book, and "Narrator is here" v2 (night items RW1–RW3, from 7 Dec 2026)

Terry installed Reed 0.52.2 on his Redmi and imported Rhythm of War (Brandon Sanderson, ~57 hours, two narrators): the
sync worked on the phone without any issue. The goal now: keep it working (a regression book), and build Terry's
"Narrator is here" upgrade.

## Rules (on top of docs/prompts/night.md)
- Rhythm of War is Terry's own copyrighted copy, with the same rules as Dawnshard and Razorblade Tears: local only. Never
  commit or upload it, and never put it or any book text in a GitHub issue, comment, PR, commit message or any log that
  leaves the Mac. Chapter numbers, titles, times, scores and counts are fine.
- The files: testdata/rhythm-of-war/rhythm-of-war.epub and rhythm-of-war.m4b (sizes and SHA-256 in FILES.txt there;
  pulled read-only from the Redmi on 7 Dec). Check the SHA-256s before using them; missing or different → the item is
  BLOCKED (never fetch them again: only Terry's session may touch the phone).
- Night runs may READ testdata/ but never write there; their notes go to local/ (local/rhythm-of-war/).
- Never the phone (every adb call targets the emulator). Never edit Reed's database by hand; never uninstall Reed or wipe
  its data. Dawnshard: engine only, never its saved place, a few seconds of playback at most.

## First look (7 Dec, metadata only; full table: local/rhythm-of-war/first-look.md)
- Audio: one M4B, AAC, 57:26:57, 136 markers named "001" … "136" (track numbers, not chapter numbers); narrator tag
  Kate Reading, Michael Kramer.
- Ebook: 173 contents entries (Prologue, 117 numbered chapters in five parts, interludes, Epilogue, Endnote, Ars Arcanum,
  front and back matter); 32 entries have no words (maps, Shallan's sketchbooks, Navani's notebooks, folios, part and
  "Interludes" headers); 178 pictures in the text.
- Paired in order (track 001, 0.5 min, and track 136, 0.8 min = credits; Title Page, Copyright Notice, Dedication and
  the back matter after Ars Arcanum not narrated): 134 tracks ↔ 134 narrated sections, words per minute 96–169 (median
  132, spread 10.9); two pace groups ~128 wpm (94 tracks) and ~146 wpm (40 tracks), most likely the two narrators. Only
  outlier: the 72-word Endnote (96 wpm). A guess from lengths only; RW1 gives Reed's own answer.

## RW1 [night] Rhythm of War as the seventh local regression book. Cap 3h. No app code changes.
- Run Reed's own import, chapter finder and the R3 chapter-opening listening check on the testdata copy: every audio chapter, the section it's paired with, its status, credits/extras caught. Terry confirmed on the phone that the sync works, so record this pairing as the book's answer key in local/rhythm-of-war/ (local only, no book text committed).
- Add it to the local regression checks the way Razorblade Tears is (all chapters paired as in the answer key), skipped when the files are absent (CI).
- Full sync on the Mac of 2 sample chapters (one per narrator): record the Mac's time and memory per audio hour, for later phone estimates.
- If anything comes out paired wrong or SYNC UNSURE, write it up in docs/diagnosis-rhythm-of-war.md (no book text) and add a new [night] item for the fix after RW3. Don't fix it inside RW1.

## RW2 [night] "Narrator is here", version 2 (Terry's idea, 7 Dec). Cap 5h. Branch step-rw2-narrator-here.
Today (Step 38, docs/design.md "Narrator is here") it only shows in a chapter that has finished syncing, only when the audio is in the same chapter as the page, and it ignores taps more than ~3 minutes from where Reed thinks the narrator is. Version 2 removes those limits safely:
- When it shows: in the long-press menu's second row, in every ebook + audiobook book whose player has a position (playing or paused), whatever the chapter's state: synced, preparing, unsure or guess, and wherever the audio is. Never in ebook-only, audiobook-only books or comics.
- Near, in a synced chapter (within ~3 min of where Reed expects the narrator): exactly as today (correction, nearby sentences re-aligned, the highlight glides; toast "Narrator is here · re-aligned 14 sentences" with Undo).
- In a chapter that is still preparing (or unsure / a guess) and the audio is in this chapter: the tap is saved as a user correction (this sentence ↔ the current audio time) and becomes an anchor. Reed first syncs about ±90 s of audio around the anchor (the speech model's word pass in a priority burst), shows the highlight for that checked stretch as soon as it's ready, then keeps syncing outward from the anchor in both directions before the rest of the chapter. Toast "Narrator is here · syncing from here", then "Synced around here". The full chapter sync keeps the anchor as a fixed point. Outside the checked stretch the R2 rule still applies: chapter-level follow, no sweep.
- Far (more than ~3 min from where Reed expects the narrator), or the audio is in a different chapter: a dark confirm panel (the style of the pair-later confirm): title "Move the sync here?", one plain sentence: "Reed thought the narrator was in chapter 2. If the voice you hear is reading this sentence, Reed will pair what's playing with chapter 3 and sync from here." (with the real chapter numbers), "Cancel" and a cream "Move sync here". On yes: re-pair that audio chapter with this section as a user correction (kept by every re-sync; the listening check never overrides it), anchor, and sync from here as above. Toast with Undo; Undo restores the previous pairing and timings exactly.
- If Detailed logging is on for the book, every Narrator-is-here tap and its outcome is logged (numbers only).
- Look: existing pieces only (long-press menu, dark panel, toast). The confirm wording is a CHOICE (Terry hasn't seen it): put it on "Choices I made" with where the words live.
- If the database changes: DB v34, migration test, pinned backup first.
- Tests: unit tests (anchor maths; re-pair kept through re-sync; Undo restores exactly; the ~3 min rule) plus emulator tests with a public-domain book: in a preparing chapter, tap → highlight near the anchor within a measured time (report the seconds); far tap → confirm → re-paired; Undo; the five floors, Dawnshard byte-for-byte, Razorblade 47 of 47, Rhythm of War as in its answer key.
- Update docs/design.md's "Narrator is here" section to version 2 and add an "RW2" check to docs/phone-checklist.md. Merge only if every check passes.

## RW3 [night] Re-test and hand over (depends on RW1 and RW2; if one didn't merge, re-test what did). Cap 3h.
- If the app changed: the full re-test as in W12 (all seven books), and release 0.52.3 ready (version + notes; no APK). If not, say 0.52.2 stays.
- The night report says plainly what's new for Terry to try on the phone (chapter numbers only, no book text) and whether to install 0.52.3.
