// :sync-engine — pure Kotlin, no Android. Lines up the book text with the audio.
// Because it has no Android parts, its tests run in seconds on the Mac.
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    testImplementation(kotlin("test"))
    // Step 46: the Mac tests run the speech model with onnxruntime's desktop build (the same version the app uses);
    // only the tests, so :sync-engine itself stays pure Kotlin
    testImplementation(libs.onnxruntime.jvm)
}

tasks.test {
    useJUnitPlatform()
}
