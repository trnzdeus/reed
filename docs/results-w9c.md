# W9c: Reed on older Android (Android 8.0, API 26) (night 5 Dec 2026)

## What was checked
Reed's minimum is Android 8.0 (minSdk 26), but every emulator test so far ran on Android 17 (the Pixel_8 AVD and
GitHub's emulator). W9c adds a second Mac AVD, **Reed_API26** (Android 8.0, google_apis arm64-v8a, a Pixel 2 screen,
made with avdmanager; Pixel_8 untouched) and runs all of Reed's on-phone tests there.

Start it: `export REED_AVD=Reed_API26 && tools/emulator.sh light` (stop: `tools/emulator.sh stop`). It boots cold in
~13 s and starts EMPTY every time (see "Test tooling" below). Then `tools/device-test.sh --continue connectedDebugAndroidTest`.

## Result
Final run (after the fixes): **242 on-phone tests, 227 passed, 15 skipped (on-request runs that need their argument or
testdata), 0 failed** (app 95, data 147; :archive and :speech have computer tests only). Every screen test (Library,
Book screen, panels, word card, player pill, comics reader, the open transition) passed on Android 8.0 unchanged.

## What broke, and the fixes
1. **The comic helper (CBR/CB7/CBT/PDF) on Android 8.0: a real bug.** After each job Reed unbinds the ":archive"
   helper and kills its process. Android 8.0 had not finished letting go of the service yet, so it logged
   "Scheduling restart of crashed service … in 1000ms / 4000ms" and made the NEXT helper start wait 1 s, 4 s, and longer
   after more "crashes". In the test `aHelperThatStopsAnsweringIsEndedByTheStallWatch` (2 s stall limit) the helper's
   start waited 4 s and the comic counted as "looks damaged"; on a real Android 8 phone a few imports in a row could reach
   the real 10 s limit the same way. Two races, two fixes (`ArchiveClient`, `ArchiveService`):
   - the helper posts a BYE message from `onDestroy` to run just AFTER Android's own bookkeeping (Android 8.0 forgets the
     service only after `onDestroy` has returned); Reed waits for it (≤ 1 s; a frozen helper never says it and is killed
     after the second, as before);
   - after the kill, Reed waits (≤ 2 s, polling every 10 ms) until Android has seen the process die: a next job bound
     sooner was put into the dying process (DeadObjectException in scheduleCreateService) = another "crash".
   Result: crash restarts in the 17 archive + PDF import tests 60 → 4 (the 4 are the two tests that kill the helper
   mid-job on purpose); `:data`'s run 2 min → 28 s; all 17 pass. Android 17 (Pixel_8) checked with the full suite too.
2. **Test tooling (no app change):**
   - On Android 8.0, AGP 9.5's test installer can't replace a test app that is already installed
     (INSTALL_FAILED_ALREADY_EXISTS; `installation.installOptions "-r"`, `builtin_test_platform=false` and
     `useUnifiedTestPlatform=false` were all tried and ignored). It then runs NO tests and still says BUILD SUCCESSFUL.
     tools/device-test.sh now counts that as a failure (also for its one rerun, which had the same hole: a rerun that
     installed nothing counted as "passed on its rerun"; W10b's flaky-test item is likely partly this).
   - So Reed_API26 starts with `-wipe-data` (a fresh throwaway test phone each start, like GitHub's emulator; nothing
     of Terry's is on it). Pixel_8 is never wiped.
   - Its first boot hung with the default graphics (adb connected, `adb shell` never answered): it uses
     `-gpu swiftshader_indirect -no-snapshot`. tools/emulator.sh's boot wait could hang forever on such a system (its
     5-minute limit never came): every adb call there now gives up after 10 s. `tools/emulator.sh light` also ended with
     exit code 1 after a good start (its last line was a timing-only test); fixed.

## Not covered
- Only the emulator: real Android 8 phones may differ (the item on docs/phone-checklist.md checks comics in a row on both
  phones; neither of Terry's phones runs Android 8).
- Android 9–16 weren't run (8.0 and 17 are the ends of the range).
