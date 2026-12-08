# Reed to-do list: work top to bottom

## How to use this list
- **Tags:** [night] = a night run on the Mac (`tools/night.sh N`, docs/prompts/night.md). [terry] = Terry's decision or
  hands. [chat] = Claude in the Reed chat; its results arrive in docs/inbox/.
- **Which item:** the first one that isn't DONE, whose "Needs" are done. Claim it in a commit ("IN PROGRESS: night <date>
  RUN <n>, <branch>"), finish it (when "Done when" is met: "DONE <date>, <hash>: <one line>"), and split big items into
  parts that each end tested and pushed. Never start a part that can't finish before the night's stop time.
- **Never wait for Terry:** questions go into the night report (and "Questions for Terry" below) with your recommendation
  first, as checkboxes; a technical, easy-to-undo one may go ahead as a "CHOICE:" commit if unanswered, anything users
  see or hard to undo waits.
- **Don't reorder or add big items** without Terry; small follow-ups may be added, marked "added by <date>".
- **Day sessions (optional, only when Terry starts `tools/day.sh`):** a day session may write the code of a [night] item
  first (on its branch, tested on GitHub with "[ci]"), marked "BUILT by day on <branch>, needs the night: <checks>". The
  night always verifies it on the Mac (floors, Dawnshard, the emulator) and merges it; a day session never merges.

## Questions for Terry
(Each night report repeats the open ones as checkboxes; tick one in the GitHub issue, or comment.)
1. **Claude's sign-in for unattended runs** (seen 27 Nov: every headless run prints "this sign-in can end at any time
   from now until 2026-11-30 … use claude setup-token for unattended jobs"). If it lapses, night runs fail at the start
   (the morning watchdog would then report "No night run").
   - [ ] A (recommended): type `claude setup-token` once in Terminal (it opens a browser page to approve; the long-lived
     token it makes is for this Mac's unattended runs). Then tell a session, and it checks a night run still works.
   - [ ] B: sign in again with `claude auth login` whenever it lapses.
   - Blocks nothing yet; must wait for you (it needs your login).

## Answered
- 8 Dec 2026, weekend report 2026-12-06 (issue #60; read by the night run 2026-12-08 RUN 1): no boxes ticked, no
  comments. Answered in effect: Terry installed 0.52.2 on the Redmi (7 Dec, docs/plan-rhythm-of-war.md) and added RW1–RW3.
  Still open: the W8 look, trying "Sync looks wrong?", the tidy-up by hand, the W9b follow-up, and question 1 above.
- 6 Dec 2026, weekend report 2026-12-06 (issue #58; read by the night run 2026-12-06 RUN 1, afternoon): no boxes
  ticked, no comments. The run was restarted on the charger (issue #59), so W8 continues from its branch.
- 6 Dec 2026, weekend report 2026-12-05 (issue #56; read by the night run 2026-12-06): no boxes ticked, no comments.
  W8 and W10 were answered in effect with A: the Reed chat wrote both designs into docs/inbox/ (applied in 67643da).
  Still open: install 0.52.1 on the phone, the W9b follow-up (A recommended, blocks nothing), deleting
  ~/reed-step52-rollback, and question 1 above.
- 27 Nov 2026, the four setup questions (Terry):
  1. Start night runs automatically? **A: not yet.** Terry starts `tools/night.sh` by hand for a week, then we revisit
     (around 4 Dec). No pmset wake schedule, no Full Disk Access.
  2. Hours a night? **A: 5 hours** for the first week (`tools/night.sh 5`), then decide from the usage numbers in the
     reports' Health sections.
  3. GitHub minutes plan? **A: stay on Free**; decide again in two weeks (around 11 Dec).
  4. Exact GitHub minutes? **B: keep the estimate** (`tools/minutes.sh`). The gh login's permissions are NOT widened (the
     unattended runs use it); GitHub's billing page shows exact numbers if ever needed.

## Database versions
- v31 = Step 52 (pictures), merged 27 Nov 2026.
- v32 = R3 (the chapter-opening listening check) IF it needs a database change (5 Dec 2026); otherwise unused.
- v32 = 52c (moved starts next to read pictures, `picture_starts`): R3 needed no database change, so W6 took v32
  (5 Dec 2026). v33 is free again.
- v33 = W10 (sync problem reports: `sync_reports`, `sync_log`, `sync_logging`; 6 Dec 2026).
- v34 = RW2 (Narrator is here v2) IF it needs a database change (7 Dec 2026); otherwise free.
- Only one database-changing item at a time.

## The list
PHONE FEEDBACK (Terry, 8 Dec 2026; added by the Reed chat through the Mac link): P1, F1, F2, F3 and T2 come before
everything else below, in this order. Start: `tools/night.sh --until "Wed 06:30"`. The usual rules hold (public-domain or
TEST books only for screenshots and emulator checks; no book text in anything committed or posted; merge only when every
check passes; look details are a CHOICE on "Choices I made").

P1. [night] A live progress view for night and weekend runs (Terry, 8 Dec: "why can't the terminal show a progress bar
    for the process that's running?"). Cap 2h. Branch step-p1-watch.
    - A NEW script, tools/night-watch.sh. Do NOT edit tools/night.sh while a run is going (bash reads a running script
      as it goes, so editing it can break that run). If night.sh itself needs a change, add a small follow-up item.
    - Refreshes every 5 s in the Terminal window until Ctrl+C; closing it never affects the run. Plain characters only
      (the full block and light shade characters), fits 80 columns, nothing to install. Like this:
        Reed night run · started Tue 22:40 · stops Wed 06:30
        Time   [####----------------]  about 1 h 32 min used · 6 h 18 min left
        Jobs   [######--------------]  2 of 5 done · 0 blocked
        Now    F3 Comic momentum · 41 min of its 3 h cap
               step 4 of 7: emulator gesture tests
        Next   T2
        Last   22:51 F2 merged
        Health heartbeat 1 min ago · on charger 92% · memory OK
    - The jobs bar is exact (docs/todo.md with night.sh's own item rules); the time and cap bars are honest estimates
      (nobody knows in advance how long a fix takes), so they say "about".
    - The step line: every night run writes its current step to a one-line file in the run's state folder at each step of
      its item (for example "4/7 emulator gesture tests"); add that rule to docs/prompts/night.md. `tools/night.sh status`
      keeps working as it is.
    - Plain-word warnings when they apply: on battery (with the %), waiting for a usage-limit reset (with the time),
      paused from the phone, heartbeat older than 15 min. When no run is going: when the last run ended, why, and the
      report issue's link.
    - Light: reads local files only, no network calls, well under 1% CPU.
    - Tests: a test script with a fake state folder (running, paused, usage-limit wait, finished, no run), run in CI.
      Add the command to the run report's "WHILE IT RUNS" box and to docs/operating-plan.md.
    DONE 2026-12-08, 98e3ee2: tools/night-watch.sh (live view) + tools/night-step.sh (the step line), 39 tests on CI,
    docs/operating-plan.md; night.sh's start message is follow-up 19 (only while no run is going).

F1. [night] Comic reader: black background. Cap 1h. Branch step-f1-comic-black.
    - Terry (phone feedback, 8 Dec): the surround behind comic pages should be plain black, like the screen is off. In
      every theme (Paper, Sepia, Night) the comic reader's surround is #000000, replacing docs/design.md's #E4D9C3 /
      #D8C6A4 / #110B0C, including the top bar's gradient and the area around a page while it flies in or out.
    - Unchanged: the page itself; the dark controls (cream #E9D8B4 text in the top bar, the bottom pill, the zoom pill);
      the Aa and Pages panels; the 2 dp progress line (its track becomes cream at low opacity on black). All text on
      black at least WCAG AA.
    - Update docs/design.md "Comics" (surround black, owner's choice 8 Dec). Screenshots in Paper and Night with a
      public-domain TEST comic only. Emulator check; merge if every check passes.
    DONE 2026-12-08, 7f4bd54: black surround in every theme (cream controls, light system-bar icons, cream progress
    line, a CHOICE); book pictures full screen keep the theme colours (a CHOICE); ComicReaderTest +1 (black in all three
    themes, screenshots); phone-checklist F1.

F2. [night] Hide the phone's status bar while reading. Cap 3h. Branch step-f2-immersive.
    - Terry (8 Dec): the time and battery icons at the top stay visible inside a book; they should go away, and come back
      when he taps the text.
    - In the Book screen (text, and the audiobook-only listening view) and the comic reader: hide the status bar and the
      navigation bar (Android's immersive mode via WindowInsetsControllerCompat, behaviour "show transient bars by
      swipe", so a swipe from the screen edge still brings them up briefly).
    - Opening a book or comic hides them. A tap that SHOWS Reed's top bar (or the comic controls) also shows the system
      bars; a tap that hides the top bar hides them. The system bars also hide on their own after 4 s, even when Reed's
      top bar stays (audio paused). "Scrolling up a little shows the bar" keeps working (BookGesturesTest). Panels over
      the book (Aa, Chapters, Note, word card, sync report) don't bring them back.
    - The page never moves or jumps when the bars come and go (draw edge to edge; Reed's top bar keeps its place; no
      text under a camera cut-out).
    - The Library, Settings and the import panels keep the bars visible. Returning to Reed from another app, or
      rotating, keeps the reading state (hidden).
    - Test on the Pixel 8 AVD and the API 26 AVD, with gesture navigation and three-button navigation; screenshots.
      Update docs/design.md "Book screen" and "Comics". The 4 s and the swipe behaviour are a CHOICE. Merge if every
      check passes.
    DONE 2026-12-08, ae7b244: ImmersiveBars (Book screen, listening view, comic reader); bars peek 4 s when Reed's
    controls are shown; steady insets so nothing moves; Pixel 8 (gestures + 3 buttons, rotation, back from another
    app) and Android 8 checked; ImmersiveBarsTest +3, BarsPeekTest +4; phone-checklist F2.

F3. [night] Comic reader: momentum when panning and zooming. Cap 3h. Branch step-f3-comic-fling.
    - Terry (8 Dec): zooming and sliding a zoomed page feels static; the picture should keep sliding with momentum after
      the finger lifts, like scrolling a list.
    - Pan: after a drag on a zoomed page, the page keeps moving at the finger's speed and slows smoothly (Android's
      standard fling decay, the same feel as list scrolling: Compose's spline-based decay or OverScroller), stopping
      softly at the page's edges (no bounce past the edge). A touch stops the glide at once.
    - Page turns while zoomed keep today's rule: a fling never turns the page; once an edge is reached, a new sideways
      swipe turns it.
    - Zoom: double-tap zoom in and out animates (~250 ms, the prototype's ease-out) around the tapped point instead of
      jumping; a pinch keeps the point between the fingers under the fingers; letting go below 1x or above 4x eases back
      into range.
    - The sharp tiles for the zoomed view are decoded once the glide stops (the existing 100 ms rule), never per frame;
      60 fps during the glide (measure frame times on the emulator and report them).
    - Tests: unit tests for the decay maths in PageZoom (speed to distance, edge clamp, a touch stops the glide),
      emulator gesture tests on a public-domain TEST comic (a fling keeps moving, stops at the edge, never turns the
      page; double-tap animates). Update docs/design.md "Comics". Merge if every check passes.
    DONE 2026-12-08, 2e4f568: a zoomed page glides on after a drag (Android's fling curve, `PageZoom.Fling`), stops
    softly at its edges, never turns the page, a touch stops it; double-tap glides 250 ms ease-out; a pinch follows the
    fingers and eases back into 1–4× (feel values a CHOICE); emulator 60 fps (worst frame 16.7 ms); PageZoomTest +5,
    ComicReaderTest +4, ComicGlideFramesTest +1; phone-checklist F3.

T2. [night] Re-test and hand over (after P1, F1, F2 and F3; re-test what merged). Cap 3h.
    - If the app changed: the full re-test as in W12 (the five floors, Razorblade 47 of 47, Rhythm of War as its answer
      key), and release 0.52.4 ready (version + notes covering everything since 0.52.2, because 0.52.3 was never put on
      the phone; no APK).
    - The run report says plainly what's new to try on the phone (docs/phone-checklist.md F1, F2, F3 plus RW2 and RW4),
      that Terry installs it with tools/release.sh --to-phone, and where the built APK file ends up so he can send it
      to a friend.
    DONE 2026-12-09, MERGEHASH: main re-tested after RW4, RW5, P1, F1, F2, F3: computer 687 ran, 0 failed (5 floor books
    ran); Razorblade 47 of 47; Rhythm of War as its key (135 of 136, 0 different; fingerprints checked); 16 KB OK
    (debug + release); emulator app 97 + data 154 passed on the Mac and on GitHub (run 48135301258), no reruns. Fixed:
    F3's frame-speed test failed on GitHub's software-graphics emulator (~60 ms a frame there), now judged on real
    graphics only. Release ready: 0.52.4 (code 5204), docs/releases/v0.52.4.md (no APK).

RHYTHM OF WAR FIRST (Terry, 7 Dec 2026): RW1–RW3 come before everything else; plan and rules, word for word:
docs/plan-rhythm-of-war.md (local-only files, no book text in anything committed or posted). Start:
`tools/night.sh --until "Tue 06:30"`.

RW1. [night] Rhythm of War as the seventh local regression book (docs/plan-rhythm-of-war.md "RW1"). Cap 3h. No app code
    changes. Done when the answer key (local/rhythm-of-war/), the local regression check (skipped without the files) and
    the two sample-chapter timings exist, and anything paired wrong or SYNC UNSURE is written up with a fix item after RW3.
    DONE 2026-12-08, c06bd25: answer key (123 of 136 paired right; 13 + 3 known misses listed) and its Mac check
    (OpeningListenStudy), Mac full sync of tracks 5 and 12 (~56 s per audio hour, 65× real time; docs/results-rw1.md),
    docs/diagnosis-rhythm-of-war.md; fix items RW4, RW5 added after RW3.
RW2. [night] "Narrator is here", version 2 (docs/plan-rhythm-of-war.md "RW2"). Cap 5h. Branch step-rw2-narrator-here.
    DB v34 if the database changes. Merge only if every check in the plan passes.
    DONE 2026-12-08, 807c1c3: shown in every ebook + audiobook book in the player, any chapter state; near = Step 38
    correction, not confidently synced = anchor + that chapter re-synced first (a running sync restarts), far / other
    chapter = "Move the sync here?" (the reader's pairing in books/<id>/user-pairing.tsv, beats the listening check);
    Undo exact; no DB change; docs/results-rw2.md. CHOICE: whole chapter first, not ±90 s first.
RW3. [night] Re-test and hand over (docs/plan-rhythm-of-war.md "RW3"). Cap 3h. Needs RW1 and RW2 to have been TRIED
    (re-test what merged). Release 0.52.3 ready if the app changed (version + notes; no APK), else 0.52.2 stays.
    DONE 2026-12-08, 5b14bb6: main re-tested after RW1 + RW2: computer 674 ran, 0 failed (5 floor books ran);
    Razorblade 47 of 47; Rhythm of War as its key (123 of 136, 0 different); 16 KB OK (debug + R8 release); emulator app
    88 + data 154 passed on the Mac and on GitHub (run 48074286909), no reruns; CI green. Release ready: 0.52.3 (code
    5203), docs/releases/v0.52.3.md (no APK).
RW4. [night] (added by 2026-12-08, from RW1) Rhythm of War: interludes as their own sections, and the "Music" title
    (docs/diagnosis-rhythm-of-war.md misses 1 and 3/track 18). Cap 4h. A picture heading's alt text counts as its name
    in `BookSections.nestedRuns`/`nameOf` (finder version 9; books whose sections don't change keep their chapters);
    `ChapterMatcher.AUDIO_ONLY` words match a whole name only. Done when tracks 23–25, 50–52, 82–84, 110–112 and 18 are
    right in OpeningListenStudy (key and known-miss lists updated), every other key chapter unchanged, the five floors,
    Razorblade 47 of 47, Dawnshard byte-for-byte, the other books' sections unchanged.
    DONE 2026-12-08, 6da2cc2: a picture inside a heading counts by its alt text in nestedRuns (finder 9; NOT for names:
    the capitals tidied worse, a CHOICE); one-word audio-only names whole only; listening rule v2 (every book heard once
    more). Rhythm of War 135 of 136 paired right (was 123), 132 with the right status; tracks 23–25, 50–52, 82–84,
    110–112 and 18 right (82 paired right but still doubted: a sketchbook page read first, the same kind as 26/85 → RW5);
    key rewritten (exactly those 13 rows). Five floors, Razorblade 47/47, Dawnshard byte-for-byte, other books' sections
    identical and kept on the emulator. docs/results-rw4.md.
RW5. [night] (added by 2026-12-08, from RW1) Rhythm of War: why the sentence aligner guesses (spreads evenly) in 7
    rightly paired chapters with no anchors (miss 4: tracks 5, 15, 45, 90, 92, 106, 126;
    `RhythmOfWarSyncTiming.everyChapter`), then the closing credits (miss 2) and the Part pages read from pictures
    (miss 3, tracks 26, 85 and, since RW4, 82). Cap 4h. Diagnose first; an aligner change follows CLAUDE.md's rules (Jekyll up or
    equal, Dawnshard held-out within 1 point, the five floors). Needs RW4.
    DONE 2026-12-08, 2182ef5: cause of miss 4 = the search's beam (a cheap wrong answer that skips audio pushed the
    right one out in long chapters); a failed search now runs again with a wider beam (25 → 50 → 100, without anchors
    only), so every chapter that fitted before is unchanged (five books identical, Dawnshard byte-for-byte). Rhythm of
    War guesses 12 → 4 (the 4 = wrong text in RW1's old export); track 5's landmark pass moves 5 of 590 starts (was
    587). Misses 2 and 3 studied, NOT changed: the "opening heard later" rule also accepts 13 wrong pairings on purpose,
    and 26/85's own text isn't reached in the 90 s heard. CHOICE: engine version stays 10. docs/results-rw5.md.

WEEKEND RUN (Terry, 5 Dec 2026): work top to bottom with `tools/night.sh --until "Mon 06:30"`. Caps and rules:
docs/plan-weekend.md. Razorblade plan and rules: docs/plan-razorblade.md (local-only files, no book text in anything
committed or posted). An item at its cap, or failed twice, is parked on its branch and marked BLOCKED; the run moves on.

T1. [terry] (was a night item) Terry's request from the phone (2026-12-05, https://github.com/trnzdeus/reed/issues/50#issuecomment-7434620547): Ready for your phone: plug in the Redmi and type tools/release.sh --to-phone, then spot-check chapters 3, 17, 40 (Razorblade Tears, Reed 0.52.1: leave the book open a few minutes first, on the charger if you can; in each chapter the narrator should say that chapter's number and read the words on screen, with the highlight following). Cap 3h.
    NOT A NIGHT TASK (night 2026-12-05 RUN 5): not Terry's comment. R4's run posted its hand-over line itself (Terry's
    GitHub login, no "🤖 Reed run:" prefix), so night.sh read it as Terry's. It needs the phone and tools/release.sh,
    which night runs never touch; it stays on Needs Terry. Fix: docs/prompts/night.md now forbids plain comments from
    runs (the COMMENT-START block, or the prefix).
R1. [night] Diagnose Razorblade Tears, no app code changes (docs/plan-razorblade.md "R1"). Cap 4h. Done when
    docs/diagnosis-razorblade.md (committed, no book text) and local/razorblade-tears/diagnosis-full.md (local) answer
    every R1 question.
    DONE 2026-12-05, 0478c9d: every audio track is paired one chapter late (the M4B's "Chapter N" names are track
    numbers; the matcher's title bonus beats the lengths); tracks 1 and 47 are credits; the listening check matched all
    45 narrated tracks clearly (0.78–1.00 vs ≤ 0.34). docs/diagnosis-razorblade.md.
R2. [night] Safety fixes: the sweep only in confidently synced chapters; every chapter jump moves text AND audio
    (docs/plan-razorblade.md "R2"). Cap 4h. Not blocked by R1 (if R1 failed, still do R2). Branch step-r2-sync-safety.
    Done when the unit + emulator tests (a public-domain book), the five floors and Dawnshard's byte-for-byte check pass;
    then merge.
    DONE 2026-12-05, 8869a3f: the sweep runs only on a confident sync made for the chapter's current pairing (short
    audio now judged "too fast", aligner guesses unsure in memory); Chapters panel, bookmark, highlight and mention
    jumps always move the audio too (a seek, or the saved listening place when the book isn't loaded).
    Follow-up for a database item (R3 if it takes v32, else later): store "a guess" so it survives a restart.
R3. [night] Chapter-opening listening check inside Reed (docs/plan-razorblade.md "R3"). Cap 6h. Needs R1. Branch
    step-r3-listen-check; may take v32 (see "Database versions"). It also covers 52d part 2 (listening for spoken chapter
    titles; docs/plan-step-52d.md): build it once, here, and mark 52d part 2 done in R3's DONE line. Done when Razorblade
    (local regression book) pairs every chapter and catches every extra track, the five floors hold, memory bars met;
    then merge. In parts.
    DONE 2026-12-05, 7184094: Reed hears each chapter's opening once in the background and pairs chapters by it
    (OpeningCheck, numbers from the five tuning books: 109 of 109 agree); Razorblade 47 of 47 on the Mac (both credit
    tracks caught); track-number titles ignored; a chapter heard as other text is SYNC UNSURE. No DB change (v32 free).
    52d part 2: only the check part; moving a one-file break to the heard title stays in W7.
R4. [night] Re-check and hand over Razorblade (docs/plan-razorblade.md "R4"). Cap 3h. Needs R2 and R3 to have been TRIED
    (re-check what merged). Done when main is green (tests, floors, 16 KB, CI), docs updated, a release ready for Terry
    (the version and docs/releases/vX.Y.Z.md on main; no APK built: Terry runs tools/release.sh --to-phone), and, when R4
    is merged, the weekend issue has the comment "Ready for your phone: plug in the Redmi and type tools/release.sh
    --to-phone, then spot-check chapters X, Y, Z" (chapter numbers and what to listen for only) and the same line on
    Needs Terry.
    DONE 2026-12-05, f456cf6: main re-checked (600 computer tests 0 failed, 5 floors ran, 16 KB OK, CI green, GitHub
    emulator job 223 passed 0 failed); CLAUDE.md sync section updated; version 0.52.1 (code 5201) and
    docs/releases/v0.52.1.md ready; Terry runs tools/release.sh --to-phone and spot-checks chapters 3, 17, 40.
W5. [night] Watchdog: ONE reused "No night run" issue instead of a new one every day (comment on it when another night
    is missed), closed automatically after a run that finishes (night.sh closes it). Keep the weekend heartbeat check
    separate (tools/heartbeat-check.sh). Cap 2h. Test with `gh workflow run morning-watchdog.yml` once; no other Actions.
    DONE 2026-12-05, 8260b63: a missed night is now a comment on ONE issue "No night run" (label night-watchdog;
    reopened if closed, created only the first time); night.sh closes it after a real run finishes
    (tools/watchdog-issue.sh). Tested with a fake gh (19 checks) and on GitHub (test=true run 47498352449 green).
W6. [night] 52c, start moves next to read pictures (docs/plan-step-52c.md): DB v33 if R3 took v32, else v32; additive, a
    migration test, a pinned backup first; no extra re-align after a moved start at first (Terry, 27 Nov). Cap 5h. Done
    when the tests, the five floors (none worse), Dawnshard byte-for-byte, TEST 51 and the Mac emulator migration pass;
    then merge and delete ~/reed-step52-rollback/.
    DONE 2026-12-05, 6d0ce20: the sentence after a read picture now starts where the narrator really says it (TEST 51:
    5 of 5 within 0.5 s, were 5–20 s early); DB v32 (`picture_starts`); floors, Dawnshard byte-for-byte, migration pass.
    ~/reed-step52-rollback/ NOT deleted (the run isn't allowed outside the project): on Needs Terry.
    TEST 51 (one MP3 per chapter, "Reed Test Pictures TEST 51") left in the emulator's library for W8's screenshots.
W7. [night] The rest of 52d (docs/plan-step-52d.md): part 1, the contents fix (Just So Stories 12 of 12 files paired;
    the title search on all books once measured); part 2: R3 built the listening check (it hears each found chapter
    start and doubts a wrong one), but NOT moving a one-file book's break to the heard title: that placement is still
    part 2 here (added by 2026-12-05). Branch step-52d-chapters. Cap 5h. Done when
    the unit tests, the five books' chapter tests, the floors, Dawnshard byte-for-byte and Just So Stories pass; then
    merge.
    DONE 2026-12-05, e3a82e3: chapters nested under a title page are sections (finder 8; Just So Stories 12 of 12, was
    1; every other book unchanged and kept); a one-file book's found break moves to the heard chapter title (TitleBreak,
    on; five books 0 of 127 right breaks moved; TEST 51 as one MP3 11 of 12 within 2 s, was 0). docs/results-step-52d.md.
W8. [night] 52b: the picture moment ("Hear the picture") built to the prototype v14 look (docs/design.md; Terry hasn't
    confirmed it: put it on "Choices I made" with how to change it, and keep the look in one place so it's easy to
    adjust). Screenshots of the emulator in the weekend issue (public-domain book only). Cap 5h. Needs W6.
    Design arrived 6 Dec 2026 from the Reed chat: applied in 67643da (docs/design.md "Pictures read aloud",
    design/prototype/reed-prototype.html = v14).
    IN PROGRESS: night 2026-12-06 RUN 1, step-52b-picture-moment
    PART BUILT (parked 2026-12-06 09:01, the Mac went on battery 20 min into the run): on step-52b-picture-moment
    (pushed, 4 commits, c3be3ee): the picture-moment maths + PictureMomentStyle (one place for the look) with unit tests,
    the Book-screen moment (band, sweep, gentle zoom, centring, taps, full screen, long-press menu, TalkBack), Play from
    here before the book is loaded. Left: check the last parked commit compiles and its tests pass, the full computer
    tests + floors, the emulator check on TEST 51 + screenshots for the weekend issue, the "Choices I made" line, merge.
    Not counted against its 5 h cap beyond the 20 min used.
    DONE 2026-12-06, 58be16c: the picture moment built (centring, band + sweep in the picture's own paper colour, gentle
    zoom for small words, taps, full screen, long-press menu, TalkBack; the look in `PictureMomentStyle`, a CHOICE);
    computer tests 653 / 0 failed, five floors pass; emulator app 82 + data 147 / 0 failed; screenshots of TEST 51 in
    docs/screenshots/w8/. The zoom wasn't seen on the emulator (the poem's chapter wasn't synced): phone checklist.
    docs/results-w8.md.
W8b. [night] (added by 2026-12-06, found in W8) An unread caption under a read picture gets a sync time overlapping the
    picture's words, so it's tinted as the current sentence while the picture is read (TEST 51 chapter 4: the poster's
    caption isn't narrated). Find where the aligner places text with no audio next to a read picture and keep that
    caption out of the picture's stretch (or skip its tint while a picture moment reads); five floors, Dawnshard
    byte-for-byte if sync data can change. Cap 2h.
    DONE 2026-12-06, 8dda304: screen-only fix (no sync data change): while a picture's words are read, a sentence
    starting among them isn't tinted, the sentence before the picture keeps its tint; unit tests +3, computer tests
    656 / 0 failed, five floors pass; emulator app 82 / 0 failed; TEST 51 poster checked by hand (screenshots).
    docs/results-w8b.md.
W8c. [night] (added by 2026-12-06, found in W8) One book's word pass for audio chapter 12 fails on the emulator
    ("Cannot coerce value to an empty range: maximum -5690 is less than minimum 0", ChapterSyncer.kt:369, in wordPass);
    its sweep keeps the estimate. Find which book and why the range is negative (a chapter end before its start?), fix,
    with a unit test. Cap 1h.
    DONE 2026-12-06, 863ff60: "TEST W7 one file" (TEST 51 as one MP3): break 13 sat 5.7 s before break 12, so chapter
    12 ended before it started. The break search may now only place a break strictly between the breaks already found
    on either side (`SingleFileChapters.Search.inOrder`), and the word pass skips a chapter with no length (like "sync
    unsure") instead of failing. Unit test +1; computer tests 657/0, five floors pass. That test book's saved chapters
    stay as they are (no finder version bump: it would re-find every one-file book, Dawnshard included).
W8d. [night] (added by 2026-12-06, found in W8) TEST 51 on the emulator: chapters 5–7 show "PREPARING SYNC" while the
    background queue logs "nothing left" (nothing prepares them). Check why the queue skips them (engine / finder
    version, "I'll pick", a failed state), fix if it's Reed's bug, else note it. Cap 1h.
    DONE 2026-12-06, f767597: Reed's bug. The queue judged a saved sync by its audio stretch only, the pill (and the
    sync itself) by audio AND text; TEST 51's sections moved after it was synced (chapters 4–12 kept syncs made for the
    previous chapter's text), so the queue saw nothing to do and the pill waited forever. One rule now
    (`ChapterText.samePairing`). Emulator: exactly those 9 chapters synced again, nothing in any other book; Dawnshard
    byte-for-byte identical. Unit test +1 (fails on the old rule).
W9a. [night] Polish round: the polish items that need no new look decision (Find in this book, badge legibility on light
    covers, clean chapter titles); anything that needs a look decision goes on "Needs Terry". Cap 5h.
    DONE 2026-12-05, c0cf3bc: Find folds the book once per opening (P&P: < 1 ms per search on the Mac); chapter names
    shown tidy on every screen, display only ("Pride and Prejudice", "Chapter I: Into the Primitive"); badges measured
    legible (7.8:1 on white), unchanged. Look questions (Find's look, badge over a cover's title) stay with item 10.
W9b. [night] Part F: landmarks still let 3–17% of clips shifted by ±20 s through (docs/decisions.md). Redesign, tuned on
    Dawnshard's tuning set only; five-book floors. Cap 5h.
    DONE 2026-12-05, 35cbd76: redesigned ("filter 5": a clip's words slid ±30 s against the pause map), two versions
    tuned on Dawnshard only; both catch most shifted clips but drop right landmarks on A Christmas Carol (−0.72, −0.48),
    so by the rule written first it stays OFF (nothing changes in the app). docs/results-w9b.md. Next idea on Needs
    Terry: compare the decoded clip's own loudness with the chapter's loudness map.
W9c. [night] Older-Android check on the Mac emulator: an API 26 AVD (system-images;android-26;google_apis;arm64-v8a,
    installed 5 Dec; create it with avdmanager, never touching the Pixel_8 AVD), Reed's tests there; fix what breaks.
    Cap 3h.
    DONE 2026-12-05, 70ce275: Reed_API26 AVD (Android 8.0; `export REED_AVD=Reed_API26 && tools/emulator.sh light`,
    starts empty); all 242 on-phone tests there: 227 passed, 15 skipped, 0 failed. Fixed a real Android 8.0 bug (the
    comic helper was killed too early, Android counted a crash and delayed its next start 1 s, 4 s…, "looks damaged")
    and a lying check (device-test.sh passed runs and reruns whose test app couldn't install). docs/results-w9c.md.
W9d. [night] Baseline Profile (include the :archive helper's start path), R8 for the release build if the tests pass with
    it (docs/decisions.md "release build isn't shrunk"). Cap 4h.
    DONE 2026-12-05, 32f912c: Baseline Profile as package rules (app, data, the :archive helper's start path; 10,348 of
    Reed's methods compiled ahead of time on the emulator) and the release shrunk by R8 (80.7 → 70.9 MB); the on-phone
    suite against the R8 build 97 run / 0 failed, R8SmokeTest strict 2 / 0; release.sh keeps the mapping file;
    device-test.sh no longer passes a crashed test run. docs/results-w9d.md.
W10. [night] Sync problem reports inside Reed (Terry, 5 Dec): write docs/plan-sync-reports.md first (parts a–f of the
    weekend brief, copied into the plan), then build it in parts. Cap 6h. Add "Try Report a sync problem on the phone" to
    Needs Terry.
    Brief and design arrived 6 Dec 2026 from the Reed chat: docs/inbox/2026-12-06-design-sync-reports.md (parts a-f
    word for word + the look); apply it first (night.md step 2), replace the DRAFT plan, then build in parts. DB v33.
    DONE 2026-12-06, 2ae3e3b: report a sync problem (Aa / Chapters), Try a fix, per-book detailed logging (numbers
    only), Settings → Sync reports + Export, tools/fetch-reports.sh; DB v33. docs/results-w10.md.
W10b. [night] (added by 2026-12-05, flaky-test rule) TitleBreakRun is in docs/flaky-tests.md three times this week, and
    PicturePassRun twice. Likely not flaky tests: tools/device-test.sh's rerun passes only `-P…class=<failed>` and drops the
    other runner arguments, so an on-request run (needs its argument) just skips on the rerun and counts as "passed on its
    rerun" (W7's run saw the same with ImportTestBookRun). Fix: the rerun keeps the original runner arguments, and a rerun
    where every test was skipped counts as "failed again", not a pass; test it with a fake on-request failure; mark the
    old lines in docs/flaky-tests.md. Cap 1h.
    Note from W9c (5 Dec): a rerun whose test app couldn't be INSTALLED now counts as failed (device-test.sh); the
    dropped runner arguments and the all-skipped rerun are still W10b's.
    DONE 2026-12-05, 699f086: the rerun keeps the first run's options and is judged by its result files (≥ 1 test
    really ran, none failed; all skipped = failed again), on the Mac and in the GitHub emulator job
    (tools/rerun-check.py); tools/test/test-rerun-check.sh (14 checks, a fake on-request failure included) runs in CI;
    the TitleBreakRun / PicturePassRun lines in docs/flaky-tests.md marked "NOT flaky".
W11. [night] Final re-test on main: all tests; all six books (Razorblade: every chapter paired correctly and the credits
    caught; the other five at or above their floors); the 16 KB check; the GitHub emulator job once; CI green. Update the
    docs (progress, CLAUDE.md, todo). Leave a release ready for Terry (version + notes; no APK). Cap 4h.
    DONE 2026-12-06, a3f3718: main re-tested: computer tests 637 run, 0 failed (5 floor books ran, all above their
    floors); Razorblade 47 of 47 paired, both credit tracks caught; 16 KB OK (debug + R8 release); GitHub emulator job
    app 82 + data 147 passed, 0 failed (run 47553828133); Mac emulator the same, Reed's data intact; CI green. Release
    ready: 0.52.1 with its notes widened to the whole weekend (CHOICE; no APK).
W11b. [night] (added by 2026-12-06) check-test-minimums.py phone counts every results folder, so an old one (W9d's
    benchmark run) is added to tonight's debug run (phone:app said 164 instead of 82). Count only result files written
    by the current run (newer than its start), or only the build type that ran. Cap 1h.
    DONE 2026-12-05 (night run 7), 7f67b6b: per module only the build type written last counts; `--since
    build/device-test-start` (device-test.sh touches it) counts only that run's files; 8 checks on CI.
W12. [night] (added 6 Dec 2026 by the Reed chat) Final re-test again after W8 and W10, exactly as W11 (all tests;
    all six books with Razorblade 47 of 47; the 16 KB check; the GitHub emulator job once; CI green). Update the docs
    (progress, CLAUDE.md, todo). Release 0.52.2 ready for Terry (version + notes covering W8 and W10; no APK). If W8 or
    W10 ended BLOCKED or unmerged, re-test what is on main and say so. Cap 4h.
    DONE 2026-12-06, 8f14a86: main (W8 + W10 merged) re-tested: computer tests 667 run, 0 failed (5 floor books
    ran, identical to W11); Razorblade 47 of 47 paired, both credit tracks caught; 16 KB OK (debug + R8 release); GitHub
    emulator job app 88 + data 154 passed, 0 failed, no reruns (run 47644013725); Mac emulator the same, Reed's data
    intact. Release ready: 0.52.2 (code 5202), docs/releases/v0.52.2.md (no APK).

Done before:
0. [night] This setup (night shift). DONE 27 Nov 2026 (docs/reports/2026-11-27-setup.md).
1. [terry] Reed folder connected to the Reed chat. DONE 27 Nov 2026.
52d part 2 (spoken chapter titles): folded into R3 (5 Dec 2026).

Not in the weekend run (needs Terry or a design round in the chat; also on the weekend issue's "Needs Terry"):
2. [terry] GitHub notifications on your phone for the reed repo (the GitHub mobile app; the repo set to "Watching").
8. [chat][terry] ON HOLD (Terry, 7 Dec 2026). Fold8 big-screen layouts mockup (the wide inside screen, the cover screen = the phone layout, tabletop
   posture, comics' two-page spreads, any size, orientation and split screen); then the build on the foldable emulator.
10. [chat][terry] Polish mockup round for what needs a look decision (a Credits and licences screen; the default for "How
    should Reed prepare your books?").
15. [terry] Whole-app timing session (Terry restarts the Mac before it).
16. [terry] Phone round: the Redmi and the Fold8, docs/phone-checklist.md item by item; fix what it finds.
17. [terry][chat] Experiment 4 and the sync-route decision; Play Store work.
18. [terry] Blood Meridian (Cormac McCarthy) doesn't sync on a friend's Google Pixel 8 (Terry, 8 Dec 2026). Waiting for:
    the friend's Reed version (0.52.0 had the Razorblade bugs), what the player shows (PREPARING SYNC / SYNC UNSURE /
    nothing), App battery usage set to Unrestricted, the audiobook's length (a full reading is roughly 12-14 hours; much
    shorter = abridged), and with 0.52.2 or later an exported sync report zip (no book text). The friend's book files
    are theirs: never copied to this Mac. When the zip arrives, Terry puts it in local/reports/ and a night item
    diagnoses it. The Mac emulator is a Pixel 8 AVD and the tests pass there, so the phone model alone is unlikely to be
    the cause. Book-style risks to check then: no quotation marks, very long sentences, contractions without
    apostrophes ("dont").
19. [terry] (small; P1 follow-up, added by 2026-12-08) tools/night.sh's start message names `tools/night-watch.sh`,
    and night.sh clears the old step file (`$STATE/step`) when an item starts. Only while NO run is going (editing
    night.sh during a run can break it), e.g. at the start of a day session Terry is at. Today night-watch.sh already
    ignores a step written before the current item began, so nothing is wrong meanwhile.

Optional, for Terry to decide later: onnxruntime memory trim.
