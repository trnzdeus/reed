// Experiment 2 bench app. Engines: Vosk (Maven) and sherpa-onnx v2.0.1 (the official release AAR in ../libs, git-ignored).
plugins { id("com.android.application") }

android {
    namespace = "com.trnzdeus.reed.speechbench"
    compileSdk = 37
    defaultConfig {
        applicationId = "com.trnzdeus.reed.speechbench"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "44"
        ndk { abiFilters += "arm64-v8a" }  // the phones' only ABI; sizes are measured for arm64
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")  // a local bench, never published
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    packaging { jniLibs { useLegacyPackaging = false } }  // stored uncompressed + 16 KB aligned, as Reed would ship
}

dependencies {
    implementation(files("../libs/sherpa-onnx-2.0.1.aar"))
    implementation("com.alphacephei:vosk-android:0.3.75") { exclude(group = "net.java.dev.jna") }  // JNA comes as its AAR below
    implementation("net.java.dev.jna:jna:5.18.1@aar")
}
