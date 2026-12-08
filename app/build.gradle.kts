// :app — the Android app itself: screens (Compose), audio player (Media3), and Android glue.
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    // Step 46: onnxruntime's two native libraries (the engine and its Java bridge) stay uncompressed and 16 KB-aligned
    // in the APK (loaded straight from it)
    packaging {
        jniLibs {
            useLegacyPackaging = false
        }
    }
    namespace = "com.trnzdeus.reed"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.trnzdeus.reed"
        minSdk = 26
        targetSdk = 37
        // Versions (27 Nov 2026, docs/decisions.md): versionName X.Y.Z (Y = the last merged step: 0.52.0 after Step 52),
        // versionCode = X*10000 + Y*100 + Z, so it only ever goes up; tools/release.sh refuses a code that isn't higher
        // than the last release's.
        versionCode = 5204
        versionName = "0.52.4"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner" // on-phone tests
        // The speech model's native libraries: arm64 only (both phones and the emulator are arm64)
        ndk {
            abiFilters += "arm64-v8a"
            // -Preed.allAbis=true (GitHub's emulator job only, .github/workflows/emulator.yml): also x86_64, because
            // GitHub's fast emulators are x86_64. The APK Reed ships stays arm64 only.
            if (providers.gradleProperty("reed.allAbis").orNull == "true") abiFilters += "x86_64"
        }
    }

    // Release signing (27 Nov 2026): the key stays on this Mac (~/.reed-keys/reed-release.jks); its password is in the
    // macOS Keychain and reaches Gradle only through tools/release.sh's environment (REED_KEYSTORE_PASSWORD). Without it
    // the release build is left unsigned (and release.sh refuses it). Never in the repo, never on GitHub.
    signingConfigs {
        create("release") {
            val ks = file(System.getProperty("user.home") + "/.reed-keys/reed-release.jks")
            val pw = providers.environmentVariable("REED_KEYSTORE_PASSWORD").orNull
            if (ks.exists() && pw != null) {
                storeFile = ks
                storePassword = pw
                keyAlias = "reed"
                keyPassword = pw
            }
        }
    }

    buildTypes {
        // the real Reed for the phones: shrunk and optimised by R8 since W9d (5 Dec 2026), with the same rules the
        // "benchmark" build has used since Step 34b; the on-phone tests run against that R8 build with
        // -Preed.testBuildType=benchmark (docs/results-w9d.md). The Baseline Profile's names are rewritten by R8.
        getByName("release") {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            isDebuggable = false
            val rel = signingConfigs.getByName("release")
            if (rel.storeFile != null) signingConfig = rel
        }
        // "benchmark" (Step 34b): built like a release (shrunk and optimised by R8, not debuggable) so speed can be
        // measured as a real user would feel it, but installed as a SEPARATE app, "Reed Bench"
        // (com.trnzdeus.reed.bench), with its own data, so the real Reed and its books are never touched.
        // Signed with the debug key only so it can be installed on the emulator; it's never published.
        create("benchmark") {
            initWith(getByName("release"))
            isMinifyEnabled = true
            isDebuggable = false
            signingConfig = signingConfigs.getByName("debug")
            applicationIdSuffix = ".bench"
            matchingFallbacks += listOf("release")
            // W9d: only while the on-phone tests run against this build: keep what the tests use (proguard-test-rules.pro:
            // the shared libraries; proguard-test-keep-reed.pro: Reed's own classes, left out with -Preed.r8Strict=true
            // so R8SmokeTest sees Reed shrunk exactly as released)
            if (providers.gradleProperty("reed.testBuildType").orNull == "benchmark") {
                proguardFile("proguard-test-rules.pro")
                if (providers.gradleProperty("reed.r8Strict").orNull != "true") proguardFile("proguard-test-keep-reed.pro")
            }
        }
    }

    // W9d: the on-phone tests normally run against the debug build. -Preed.testBuildType=benchmark runs them against
    // the R8 build ("Reed Bench", com.trnzdeus.reed.bench, its own data: the real Reed on the emulator is never touched),
    // to prove the shrunk code still works.
    testBuildType = providers.gradleProperty("reed.testBuildType").orNull ?: "debug"

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true // gives the code BuildConfig.DEBUG, so test-only tools stay out of real releases
    }
}

dependencies {
    // Our own modules
    implementation(project(":sync-engine"))
    implementation(project(":epub"))
    implementation(project(":data"))
    implementation(project(":archive")) // Step 49: the comic-archive helper process (ArchiveProcess)
    implementation(project(":speech")) // the on-device speech model (Step 45 landmarks, Step 46 word timings)

    // Jetpack Compose (Material 3)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)

    // Loads book cover pictures from files (resized to fit, kept in memory for smooth scrolling)
    implementation(libs.coil.compose)

    // Plays the audiobook (Media3 ExoPlayer) inside a background service with a media session
    // (notification, lock screen, headphone buttons). coroutines-guava lets us answer Media3's "futures" with coroutines.
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.session)
    implementation(libs.kotlinx.coroutines.guava)
    implementation(libs.androidx.work.runtime)
    // W9d: installs the Baseline Profile (src/main/baseline-prof.txt) on a sideloaded Reed; Compose already pulled it in,
    // named here so it can't disappear unnoticed
    implementation(libs.androidx.profileinstaller)
    debugImplementation(libs.androidx.compose.ui.tooling)
    // Compose UI tests on the phone (test-only; the manifest part adds an empty test screen to debug builds)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    // W9d: the same empty test screen in "Reed Bench" (never published), so the screen tests can run against the R8 build
    "benchmarkImplementation"(libs.androidx.compose.ui.test.manifest)

    // Tests in src/test: run on the Mac, for plain logic (no phone needed)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.espresso.core)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.androidx.work.testing)
}
