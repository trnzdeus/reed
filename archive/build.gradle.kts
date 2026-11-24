// :archive — opens CBR (RAR 4 and 5), CB7 (7-Zip) and CBT (tar) comics (Step 49, docs/decisions.md).
// libarchive (BSD-2) + liblzma (0BSD) + bzip2 (bzip2 licence), read side only, built from the source in
// src/main/cpp/third_party with the NDK (16 KB pages). All of it runs in the ":archive" helper process
// (ArchiveService), never in Reed's own process: a crash or a hang in the C code ends only the helper.
plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.trnzdeus.reed.archive"
    compileSdk = 37
    // On GitHub's runner image already (no 1 GB download on CI); r28 links 16 KB-aligned by default
    ndkVersion = "28.2.13676358"
    defaultConfig {
        minSdk = 26
        ndk {
            // Reed ships arm64 only (Step 46). -Preed.allAbis=true also builds x86_64, to check it builds.
            abiFilters += "arm64-v8a"
            if (providers.gradleProperty("reed.allAbis").orNull == "true") abiFilters += "x86_64"
        }
        externalNativeBuild { cmake { arguments += listOf("-DANDROID_STL=none") } }
    }
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(libs.kotlinx.coroutines.core)
    testImplementation(libs.junit)
}
