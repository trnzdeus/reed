// Experiment 2 (Step 44): a stand-alone bench app, NOT part of Reed's build. Package com.trnzdeus.reed.speechbench, its
// own data; it never replaces Reed. Build: ../../../gradlew -p tools/experiment-2/speechbench :app:assembleRelease
pluginManagement {
    repositories {
        google()
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        mavenCentral()
        gradlePluginPortal()
    }
    plugins { id("com.android.application") version "9.5.0" }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        mavenCentral()
    }
}
rootProject.name = "SpeechBench"
include(":app")
