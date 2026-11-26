// Experiment 3 (OCR): a stand-alone bench app, NOT part of Reed's build. Package com.trnzdeus.reed.ocrbench, its own
// data; it never replaces Reed. Flavors: none (size baseline), mlkit (A), paddle (B).
// Build + install: tools/device-test.sh -p tools/experiment-3/ocrbench :app:installMlkitRelease :app:installPaddleRelease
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
rootProject.name = "OcrBench"
include(":app")
