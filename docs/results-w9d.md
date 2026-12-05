# W9d: Baseline Profile and R8 for the release build (night 5 Dec 2026)

## What changed
1. **A Baseline Profile** (a list of Reed's code that Android compiles to fast machine code when Reed is installed,
   instead of interpreting it the first few times): `app/src/main/baseline-prof.txt`, `data/src/main/baseline-prof.txt`,
   `archive/src/main/baseline-prof.txt`. Written as rules (whole packages with wildcards), not recorded:
   - in: start-up (Application, MainActivity, theme), the Library, the Book screen and its panels, the reader, the player
     pill, playing a book (the player and its service, not the sync passes), the comic reader, reading an EPUB, the
     database side, and **the comic helper's whole start path** (`:archive`: `ArchiveService`, `ArchiveProcess`,
     `ArchiveClient`, the native bridge's Kotlin side);
   - out on purpose: the background maths (sync engine, audio analysis, speech/OCR passes; they run for minutes, and the
     just-in-time compiler takes over after seconds) and the developer screens.
   - The libraries (Compose, Media3, Room, WorkManager…) bring their own profiles; AGP merges all of them.
   - `androidx.profileinstaller` (1.4.1, already pulled in by Compose, now named) hands the profile to Android after a
     sideload install (Reed isn't on the Play Store, which would otherwise do it).
2. **R8 for the release build** (R8 = the tool that removes unused code and renames and optimises the rest): the same
   rules the "benchmark" build has used since Step 34b. APK 80.7 MB → 70.9 MB (the code itself: one 5.6 MB dex file).
   No new keep rules were needed for Reed itself (no reflection; the native bridges are kept by the standard rules and
   onnxruntime's own consumer rule).
3. **tools/release.sh** keeps R8's mapping file with each release (`Reed-X.Y.Z-mapping.txt.gz`, uploaded with the APK):
   it turns a crash report's renamed code back into Reed's real names. Not run tonight (releases only with Terry).
4. **tools/device-test.sh** found lying once more: when the test app crashes at start, AGP 9.5 writes one made-up test
   "testRunFailed", runs nothing and says BUILD SUCCESSFUL, and the script said "passed". Now: "FAILED: the test run
   crashed before finishing", no rerun.

## How it was tested
On-phone tests against the R8 build: `-Preed.testBuildType=benchmark` makes Gradle test "Reed Bench"
(com.trnzdeus.reed.bench: built exactly like the release, its own data; the real Reed on the emulator is never touched).

| Run (Pixel_8 emulator, Android 17) | Ran | Passed | Skipped | Failed |
|---|---|---|---|---|
| Full app suite on the R8 build (Reed's classes kept, below) | 97 | 82 | 15 | 0 |
| R8SmokeTest on the strict R8 build (Reed shrunk exactly as released) | 2 | 2 | 0 | 0 |
| Full app suite, normal debug build | 97 | 82 | 15 | 0 |
| Computer tests (app 288, archive 15, data 68, epub 64, sync-engine 202) | 637 | 637 | 12 | 0 |

Five-book floors: all 5 ran (Dawnshard, Jekyll, The Call of the Wild, A Christmas Carol, Pride and Prejudice). The 15
skipped phone tests are the on-request runs that need their argument. No sync data touched (no Dawnshard byte check
needed). 16 KB check on the R8 release APK: all four native libraries aligned.

Why two R8 runs: most of Reed's tests call Reed's own functions directly. In a shrunk build R8 has renamed or removed
those, so the tests can't find them (first try: 80 of 82 failed with "no such method"). So:
- the **full suite** runs with a test-only keep file (`app/proguard-test-keep-reed.pro` + `proguard-test-rules.pro` for
  the libraries the test runner shares). It proves everything R8 can break from outside still works: Room's generated
  database, WorkManager's workers, Media3's service, Compose, the speech engine's and the comic helper's native code;
- **R8SmokeTest** (`-Preed.r8Strict=true`) runs against Reed shrunk exactly as released and uses only the screen
  (start-up with database and workers, the Library, Settings, the "Add a book" panel).
The real release build never gets either keep file.

## The profile on the emulator
After installing Reed Bench, ProfileInstaller logged "Installing profile for com.trnzdeus.reed.bench"; compiled with it,
Android reports `status=speed-profile`. The compiled profile marks **10,348 of Reed's methods** hot (Book screen 2,805,
comic helper 258) next to 33,188 of Compose's; the sync engine 1 (left to the just-in-time compiler as planned). (Read
on the full-suite R8 build, where Reed's names are readable; in the strict build R8 rewrites the profile's names along
with the code.) Speed wasn't timed: that's for the phones (docs/phone-checklist.md) or the next timing session.

## Commands
- R8 build tests: `tools/device-test.sh :app:connectedBenchmarkAndroidTest -Preed.testBuildType=benchmark`
- Strict: add `-Preed.r8Strict=true -Pandroid.testInstrumentationRunnerArguments.class=com.trnzdeus.reed.R8SmokeTest`
- Note: device-test.sh's rerun of failed tests drops extra `-P` arguments (W10b), so a failing R8 run's rerun fails at
  once ("BUILD FAILED in 1s"); that counts as failed, never as a false pass.

## How to undo
R8: `isMinifyEnabled = false` in app/build.gradle.kts's release block (and drop the mapping lines in release.sh). The
profile: delete the three baseline-prof.txt files.
