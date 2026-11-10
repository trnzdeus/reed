# Phone checklist (Milestone 9: Phone round)

Things only a real phone can show. Until Milestone 9 everything is tested on the emulator; this list is worked through
on the Redmi Note 9 Pro Max (Android 12, MIUI) in one go at the end. Every step adds its own items here.

Before starting: install with `adb -s c427823c install -r app/build/outputs/apk/debug/app-debug.apk` (never uninstall,
never clear data). Check `adb -s c427823c shell dumpsys package com.trnzdeus.reed | grep firstInstallTime` shows the
same date before and after. Use the made-up "Reed Test Book" for anything that removes a book, never Dawnshard.

Each item: **do** this → **pass** if that.

## Step 27 – reaching the top bar (real touchscreen)
- [ ] **Do:** in a book, tap once on a word, then once on the gap between paragraphs. **Pass:** each tap shows or hides
  the top bar exactly once, and the audio doesn't jump.
- [ ] **Do:** scroll down a page, then drag up a little (about a finger's width). **Pass:** the bar comes back.
- [ ] **Do:** play, then pause, and wait 10 s. **Pass:** while paused the bar stays; while playing and following it
  hides after about 4 s.
- [ ] **Do:** long-press a sentence. **Pass:** a small buzz, a dark menu next to your finger with "Play from here";
  tapping it plays from that sentence.
- [ ] **Do:** press the system Back right after tapping a book (while it's still opening). **Pass:** it still lands back
  in the Library with the reverse motion.
- [ ] **Do:** tap Back / Aa / chapters and "Back to narrator" with your thumb. **Pass:** all easy to hit first time.

## Step 28 – removing a book (Reed Test Book only)
- [ ] **Do:** long-press the test book's shelf tile, and its Continue card. **Pass:** a buzz and the menu with "Remove"
  next to your finger, not touching the screen edge; a normal tap still opens the book.
- [ ] **Do:** Remove → read the panel → Cancel. **Pass:** the title and size read clearly on one line each; the book
  stays.
- [ ] **Do:** Remove → confirm → Undo within 5 s. **Pass:** the book comes back unchanged.
- [ ] **Do:** Remove → confirm → wait. **Pass:** after 5 s, Settings → Apps → Reed → Storage drops a little; the files in
  Downloads are still there.
- [ ] **Do:** play the test book, then remove it from the Continue card. **Pass:** the audio and the notification stop
  at once.

## Sync and highlight
- [ ] **Highlight lag, Bluetooth vs speaker. Do:** play the same passage (e.g. the first page of a chapter) once on the
  phone speaker, once with Bluetooth earphones. **Pass:** on the speaker the sweep sits on the word you hear; note how
  far behind (in words, or roughly in ms) it is with Bluetooth. That number is what Milestone 7's latency compensation
  must remove.
- [ ] **Sync speed at chapter starts. Do:** open a chapter that hasn't been synced yet and press play; read the logged
  timings (`adb -s c427823c logcat -s ChapterSyncer`). **Pass:** the first highlight appears within a few seconds and
  the logged sync time is well below the chapter's first sentence (the 4× rule in CLAUDE.md).
- [ ] **Open delay. Do:** tap a book in the Library and watch the start of the motion (the emulator measured a ~157 ms
  pause between the tap and the motion starting). **Pass:** the motion starts without a noticeable hesitation; if it
  hesitates, note it.

## Background play (MIUI)
- [ ] **Do:** play, lock the screen, leave it for 10+ minutes, with Reed's battery setting on the MIUI default.
  **Pass:** it keeps playing, the lock-screen controls work. **Then** with Settings → Apps → Reed → Battery saver →
  "No restrictions": the same. Note which setting it needs.

## Step 29 – import help, omnibus, the % sign
- [ ] **Do:** import a book (a test one) for the first time after installing. **Pass:** the "Which files work" help
  shows first, reads easily, "Got it" goes on to choosing the audio; the small "?" is easy to tap and opens it again.
- [ ] **Do:** look at the player pill's percentage at arm's length. **Pass:** it reads as a number with a % sign (not
  like "8✗").
- [ ] **Do:** import an omnibus EPUB with audio for its first book only (the made-up "Reed Omnibus Test"). **Pass:**
  book 1 plays and highlights; on a page of book 2 the pill says "No audio for this part", and the text reads normally.
