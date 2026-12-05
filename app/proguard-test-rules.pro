# Keep rules used ONLY when the on-phone tests run against the R8 build (W9d: -Preed.testBuildType=benchmark).
# The test app shares the classes of the app it tests, so a library the tests use but Reed itself doesn't (or a function
# only tests call) must not be shrunk away, or the test run crashes before it starts. These rules only stop R8 from
# REMOVING code; they don't change how the kept code behaves. The real release build never gets this file.

# The libraries the test runner and the tests share with Reed (androidx.test calls androidx.tracing and Kotlin's own
# library; the Compose test rule calls Compose's internals) are kept whole. Reed's own code: see
# proguard-test-keep-reed.pro (the full suite) and R8SmokeTest (-Preed.r8Strict=true: Reed shrunk exactly as released).
-keep class androidx.** { *; }
-keep class kotlin.** { *; }
-keep class kotlinx.** { *; }
-dontwarn **
