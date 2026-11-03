// :data — Android library. Will hold the Room database: library, bookmarks, sync maps, settings.
plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.trnzdeus.reed.data"
    compileSdk = 37

    defaultConfig {
        minSdk = 26
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
