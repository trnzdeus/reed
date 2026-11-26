// Experiment 3 bench app. A = Google ML Kit text recognition v2, Latin model bundled; B = PaddleOCR PP-OCRv5 mobile on
// onnxruntime-android 1.28.0 (Reed's own version). Models for B go in src/paddle/assets/ (git-ignored; copied from
// tools/experiment-3/models by the copyPaddleModels task).
plugins { id("com.android.application") }

android {
    namespace = "com.trnzdeus.reed.ocrbench"
    compileSdk = 37
    defaultConfig {
        applicationId = "com.trnzdeus.reed.ocrbench"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "exp3"
        ndk { abiFilters += "arm64-v8a" }  // the phones' only ABI; sizes are measured for arm64
    }
    flavorDimensions += "engine"
    productFlavors {
        create("none") { dimension = "engine"; applicationIdSuffix = ".none" }
        create("mlkit") { dimension = "engine"; applicationIdSuffix = ".mlkit" }
        create("paddle") { dimension = "engine"; applicationIdSuffix = ".paddle" }
    }
    buildTypes {
        release {
            isMinifyEnabled = true  // as Reed ships: unused code removed, so "size added" is fair
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("debug")  // a local bench, never published
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    packaging { jniLibs { useLegacyPackaging = false } }  // stored uncompressed + 16 KB aligned, as Reed ships
    androidResources { noCompress += "onnx" }
}

dependencies {
    "mlkitImplementation"("com.google.mlkit:text-recognition:16.0.1")
    "paddleImplementation"("com.microsoft.onnxruntime:onnxruntime-android:1.28.0")
}

val copyPaddleModels by tasks.registering(Copy::class) {
    val m = rootDir.resolve("../models")
    from(m.resolve("PP-OCRv5_mobile_det_onnx/inference.onnx")) { rename { "det.onnx" } }
    from(m.resolve("en_PP-OCRv5_mobile_rec_onnx/inference.onnx")) { rename { "rec.onnx" } }
    from(m.resolve("en_PP-OCRv5_mobile_rec_onnx/dict.txt")) { rename { "rec_dict.txt" } }  // made from inference.yml
    into(projectDir.resolve("src/paddle/assets"))
}
tasks.named("preBuild") { dependsOn(copyPaddleModels) }
