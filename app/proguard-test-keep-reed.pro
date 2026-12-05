# W9d: for the FULL on-phone suite against the R8 build only (-Preed.testBuildType=benchmark, without
# -Preed.r8Strict=true). Most of Reed's tests call Reed's own classes and functions directly; R8 renames, merges or
# removes those in a shrunk build, so the tests couldn't find them. Kept whole here, the suite proves that everything R8
# can break from the outside still works after shrinking: the libraries' own rules (Room's generated database,
# WorkManager's workers, Media3's service, Compose), the speech engine's and the comic helper's native code, the
# resources. Reed shrunk exactly as released is checked by R8SmokeTest (-Preed.r8Strict=true), which only uses the screen.
-keep class com.trnzdeus.reed.** { *; }
