// :speech — the on-device speech model (Step 45: landmarks; CLAUDE.md "Step 4"). The ONLY module with native code:
// sherpa-onnx (Apache-2.0) running NVIDIA's Conformer-CTC small, int8 (CC-BY-4.0, credited in Settings).
// Nothing is downloaded at run time. The build fetches two files from their official releases, checks each against a fixed
// SHA-256 and keeps them out of git:
//   libs/sherpa-onnx-2.0.1.aar                  (the release's Android library, 16 KB-aligned)
//   src/main/assets/speech/model.int8.onnx, tokens.txt   (from the model's release archive)
import java.net.URI
import java.security.MessageDigest

plugins {
    alias(libs.plugins.android.library)
}

val sherpaVersion = "2.0.1"
val aarUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/v$sherpaVersion/sherpa-onnx-$sherpaVersion.aar"
val aarSha256 = "a8d09d1d32f3eb8520482c6d3d43fae674681c5b050385967c70a3c2c9bf0ee7"
val modelUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-nemo-ctc-en-conformer-small.tar.bz2"
val modelArchiveSha256 = "83dcb462aece5bef4e8072c267419389f0b8d1f91152d8851765f284ff664caa"
val modelFiles = mapOf(
    "model.int8.onnx" to "66cfde4ce0b6da9e1a4352e58f0c968f87da23070cf229c81ae0d520cddad2a2",
    "tokens.txt" to "1adce7866285e6a4aac6208b120d5b8e4302b7cae5f2ae541c343097773fd988",
)

fun sha256(f: File): String = f.inputStream().use { input ->
    val md = MessageDigest.getInstance("SHA-256")
    val buf = ByteArray(1 shl 20)
    while (true) { val n = input.read(buf); if (n < 0) break; md.update(buf, 0, n) }
    md.digest().joinToString("") { "%02x".format(it) }
}

fun download(url: String, to: File, sha: String) {
    to.parentFile.mkdirs()
    val part = File(to.path + ".part")
    logger.lifecycle("Downloading ${to.name} from its official release…")
    URI(url).toURL().openStream().use { input -> part.outputStream().use { input.copyTo(it) } }
    val got = sha256(part)
    if (got != sha) { part.delete(); throw GradleException("${to.name}: checksum $got, expected $sha (not using it)") }
    part.renameTo(to)
}

// Fetched while Gradle configures the project (before anything resolves the library), once; afterwards only a marker is read.
val aar = file("libs/sherpa-onnx-$sherpaVersion.aar")
val assets = file("src/main/assets/speech")
val marker = file("libs/.verified-$sherpaVersion")
if (!marker.exists() || modelFiles.keys.any { !assets.resolve(it).exists() } || !aar.exists()) {
    if (!aar.exists() || sha256(aar) != aarSha256) download(aarUrl, aar, aarSha256)
    if (modelFiles.any { (name, sha) -> !assets.resolve(name).exists() || sha256(assets.resolve(name)) != sha }) {
        val archive = layout.buildDirectory.file("speech-model.tar.bz2").get().asFile
        download(modelUrl, archive, modelArchiveSha256)
        copy {
            from(tarTree(resources.bzip2(archive))) { include(modelFiles.keys.map { "*/$it" }); eachFile { path = name } }
            into(assets)
            includeEmptyDirs = false
        }
        archive.delete()
        for ((name, sha) in modelFiles) {
            val got = sha256(assets.resolve(name))
            if (got != sha) throw GradleException("$name: checksum $got, expected $sha")
        }
    }
    marker.writeText("verified $sherpaVersion\n")
}

android {
    namespace = "com.trnzdeus.reed.speech"
    compileSdk = 37
    defaultConfig {
        minSdk = 26
        consumerProguardFiles("consumer-rules.pro")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    androidResources { noCompress += "onnx" } // stored as-is in the APK: read straight from it
}

dependencies {
    api(":sherpa-onnx-$sherpaVersion@aar") // from libs/ (the flatDir in settings.gradle.kts)
}
