// :data — Android library. Holds the Room database: library, bookmarks, sync maps, settings.
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.ksp)   // generates Room's code from our @Entity / @Dao / @Database labels
    alias(libs.plugins.room)  // Room's Gradle helper (schema export)
}

android {
    namespace = "com.trnzdeus.reed.data"
    compileSdk = 37

    defaultConfig {
        minSdk = 26
        // Runs the tests in src/androidTest on a phone or emulator
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

room {
    // Room writes a description of the tables here (one JSON file per database version).
    // We commit these so future table changes (migrations) can be checked against them.
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    implementation(project(":archive")) // Step 49: CBR, CB7, CBT comics (libarchive, in the ":archive" helper process)
    // "api" (not "implementation") because our public LibraryRepository returns a Flow,
    // so modules using :data need to see the Flow type too.
    api(libs.kotlinx.coroutines.core)

    // Our own EPUB reader (title, author, cover). "api" because our public classes use its SentenceId.
    api(project(":epub"))

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    // Tests in src/test: run on the Mac, for plain logic (no phone needed)
    testImplementation(libs.junit)

    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.androidx.room.testing) // checks database upgrades (migrations)
}
