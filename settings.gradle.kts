// Tells Gradle what this project is called, which modules it has,
// and where to download libraries from.

pluginManagement {
    repositories {
        google()
        // Google's official mirror of Maven Central (used first because Maven Central
        // sometimes rate-limits downloads). Maven Central itself is the backup.
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        mavenCentral()
        // Step 45: sherpa-onnx's Android library isn't on Maven Central; :speech's build fetches the official release
        // (checked by checksum) into speech/libs/
        flatDir { dirs("speech/libs") }
    }
}

rootProject.name = "Reed"

include(":app")          // the Android app: screens, audio player, Android glue
include(":sync-engine")  // pure Kotlin: lines up text with audio (no Android)
include(":epub")         // pure Kotlin: reads EPUB files and splits text into sentences
include(":data")         // Android library: the Room database (library, bookmarks, sync maps)
include(":speech")       // Android library: the on-device speech model (sherpa-onnx; the only native code)
