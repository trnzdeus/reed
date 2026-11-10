// :app — the Android app itself: screens (Compose), audio player (Media3), and Android glue.
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.trnzdeus.reed"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.trnzdeus.reed"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "0.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner" // on-phone tests
    }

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
    debugImplementation(libs.androidx.compose.ui.tooling)
    // Compose UI tests on the phone (test-only; the manifest part adds an empty test screen to debug builds)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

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
