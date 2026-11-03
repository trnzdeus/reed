# Decisions log

One short entry per big decision: date, what we decided, and why. Newest at the bottom.

## 2026-11-01: Logo and "Oxblood & Cream" palette
A row of books that turns into sound-wave bars, on oxblood #5A1E24 with cream #E9D8B4.
Why: it shows the idea of the app (reading and listening as one) and feels warm and bookish.

## 2026-11-02: Android only, Kotlin + Jetpack Compose (Material 3), minSdk 26
Why: Kotlin and Compose are Google's current standard for Android, so the whole app uses one language.
minSdk 26 still covers almost all phones in use.

## 2026-11-02: Everything on the phone, DRM-free files only
No cloud, server, accounts or companion computer. No Audible/Kindle files.
Why: privacy, no running costs, works offline. DRM files can't legally be read by our own code.

## 2026-11-02: Media3 (ExoPlayer + MediaSessionService) for audio
Why: it handles background play, lock-screen/notification controls and pitch-preserving speed out of the box.

## 2026-11-02: Parse EPUBs ourselves with jsoup and render text natively (no WebView)
Why: we need full control over every sentence to highlight it and scroll to it.

## 2026-11-02: Sync map stores audio time, never real-world time
Why: the player also reports audio time, so changing playback speed can never break sync.

## 2026-11-02: Pause-rhythm alignment as the main sync method (no AI needed)
Match pauses in the audio to sentence boundaries with dynamic programming.
Why: Experiment 1 (46 min) aligned in ~3 s with 84–95% of sentences within 1 s, all on-device.

## 2026-11-02: Speech-recognition landmarks must be filtered before use
Why: unfiltered landmarks matched repeated phrases in the wrong place and made results worse.

## 2026-11-02: Git and a private GitHub repo from day one
Commit after every working step with a plain-English message. Test books/audio live in /testdata and are git-ignored.
Why: every step can be undone, the work is backed up, and copyrighted files never leave the computer.

## 2026-11-02: Four Gradle modules: :sync-engine, :epub, :data, :app
:sync-engine is pure Kotlin with no Android imports.
Why: the hardest logic can be tested quickly on the computer without a phone, and each part stays small.

## 2026-11-02: Unit tests from the start + GitHub Actions CI
Tests for :sync-engine and :epub, with Experiment 1 as a regression test. CI builds and tests on every push.
Why: catches it right away if a later change makes sync worse.

## 2026-11-02: Keep this decisions log
Why: months from now, the "why" is easy to forget. This file remembers it.

## 2026-11-03: App ID `com.trnzdeus.reed`
Why: Android needs a unique reverse-domain style ID. Based on the GitHub username, so it can't clash.

## 2026-11-03: Build tools: AGP 9.5.0, Gradle 9.8.2, Kotlin 2.4.21, compileSdk/targetSdk 37, Java 17 bytecode
Why: matches Android Studio 2026.2 and the SDK already installed. AGP 9 has Kotlin built in (one less plugin).
Java 17 output runs everywhere Android and GitHub's servers need it to.

## 2026-11-03: `:epub` is pure Kotlin too (no Android), like `:sync-engine`
Why: it only unzips files and reads XHTML with jsoup, which needs no Android. Its tests then run fast on the computer.

## 2026-11-03: Download libraries from Google's Maven Central mirror first
Why: Maven Central rate-limited this network (HTTP 404 + "retry-after"). Google's official mirror has the
same files. Maven Central stays as the backup. The company proxy is set in `~/.gradle/gradle.properties`
(this Mac only), not in the project, so other computers aren't affected.

## 2026-11-03: Launcher icon = PNG layers at every screen density
Foreground and monochrome PNGs are scaled from the 432 px source to 108/162/216/324/432 px (mdpi→xxxhdpi).
Why: the fine page lines stay sharper than if the phone shrinks one big image. Not converted to a vector (too many paths).

## 2026-11-03: Theme follows the phone's light/dark setting, with fixed brand colours
Light = Paper #F6ECD8 background, oxblood accent, dark-brown text #2B1A1A. Dark = near-black oxblood #1F0F11
background, cream accent and text. No "Material You" wallpaper colours.
Why: reading stays comfortable in both modes, and Reed always looks like Reed.

## 2026-11-03: Screens get books through a repository (`LibraryRepository` in `:data`)
The Library screen only receives a plain `List<Book>`. Today `FakeLibraryRepository` supplies made-up books.
In Milestone 2 a Room-backed repository replaces it with a one-line change in `MainActivity`.
Why: screen code and data code can change independently, and screens can be designed and previewed with fake data.

## 2026-11-03: Generated covers until real cover images are imported
Coloured block + spine + serif title. The colour is picked from the book's id (stable), from 6 brand-friendly
colours, each paired with a readable text colour. Library grid: 3 columns on a phone.
Why: looks bookish with no image files. Real EPUB covers can replace it later without changing the card layout.

## 2026-11-03: Milestone 1 done
Skeleton, icon, theme and Library screen with fake data all run on the emulator.
