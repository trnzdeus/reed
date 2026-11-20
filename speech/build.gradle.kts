// :speech — the on-device speech model (Step 45: landmarks; Step 46: word timings; CLAUDE.md "Step 4" and "Step 5").
// Step 46: runs NVIDIA's Conformer-CTC small, int8 (CC-BY-4.0, credited in Settings), with Microsoft's onnxruntime
// (MIT, from Maven Central, 16 KB-aligned). Until Step 45 it ran through sherpa-onnx, whose Android library gives back only
// the words it heard; word timings need the model's scores for every 40 ms, which onnxruntime gives. The model's input
// (Fbank) and both readings (CtcGreedy for landmarks, CtcAligner for words) are plain Kotlin in :sync-engine.
// Nothing is downloaded at run time. The build fetches the model from its official release, checks it against fixed
// SHA-256s and keeps it out of git:
//   src/main/assets/speech/model.int8.onnx, tokens.txt   (from the model's release archive)
import java.net.URI
import java.security.MessageDigest

plugins {
    alias(libs.plugins.android.library)
}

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

// Fetched while Gradle configures the project, once; afterwards only a marker is read.
val assets = file("src/main/assets/speech")
val marker = layout.buildDirectory.file("speech-model.verified").get().asFile
if (!marker.exists() || modelFiles.keys.any { !assets.resolve(it).exists() }) {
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
    marker.parentFile.mkdirs()
    marker.writeText("verified\n")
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
    // The model stays COMPRESSED in the APK (19 MB instead of 46 MB). Step 45 meant to store it uncompressed, but a library
    // module's noCompress never reaches the app's packaging (found in Step 46); onnxruntime copies the weights into its
    // own memory anyway, so there is nothing to gain from mapping it.
}

dependencies {
    implementation(libs.onnxruntime.android)
    api(project(":sync-engine")) // Fbank, CtcGreedy, CtcAligner, Scores: the speech maths, plain Kotlin
}
