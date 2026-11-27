// :speech — the on-device speech model (Step 45: landmarks; Step 46: word timings; CLAUDE.md "Step 4" and "Step 5").
// Step 46: runs NVIDIA's Conformer-CTC small, int8 (CC-BY-4.0, credited in Settings), with Microsoft's onnxruntime
// (MIT, from Maven Central, 16 KB-aligned). Until Step 45 it ran through sherpa-onnx, whose Android library gives back only
// the words it heard; word timings need the model's scores for every 40 ms, which onnxruntime gives. The model's input
// (Fbank) and both readings (CtcGreedy for landmarks, CtcAligner for words) are plain Kotlin in :sync-engine.
// Nothing is downloaded at run time. The build fetches the model from its official release, checks it against fixed
// SHA-256s and keeps it out of git:
//   src/main/assets/speech/model.int8.onnx, tokens.txt   (from the model's release archive)
// Step 52 adds the PaddleOCR models the same way (src/main/assets/ocr/, see below).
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

// Step 52: PaddleOCR PP-OCRv5 mobile (Apache 2.0, credited in Settings and assets/licenses/PaddleOCR-Apache-2.0.txt): the
// text detector and the English recogniser, ONNX, from PaddlePaddle's own Hugging Face pages, pinned to one commit each
// (never `main`). The SHA-256s are those of the copies Experiment 3 measured (tools/experiment-3/models, 26 Nov 2026).
// The recogniser's letters (rec_dict.txt) are its inference.yml's `character_dict`, one per line, checked by checksum too
// (the same list Experiment 3's engines.py read from that file).
//   src/main/assets/ocr/det.onnx, rec.onnx, rec_dict.txt
val ocrHub = "https://huggingface.co/PaddlePaddle"
val ocrDetUrl = "$ocrHub/PP-OCRv5_mobile_det_onnx/resolve/e6f4fa85f00e168c862bc462aebca69eef9b3d3d/inference.onnx"
val ocrRecUrl = "$ocrHub/en_PP-OCRv5_mobile_rec_onnx/resolve/3fafbc3b5dcf93dd72add9f48368be8a3a2cd33b/inference.onnx"
val ocrRecYmlUrl = "$ocrHub/en_PP-OCRv5_mobile_rec_onnx/resolve/3fafbc3b5dcf93dd72add9f48368be8a3a2cd33b/inference.yml"
val ocrRecYmlSha256 = "27e91d0582f40168aa218303c76e184bc78fa7a5d105aad0cfbad8458b441067"
val ocrFiles = mapOf(
    "det.onnx" to "a431985659dc921974177a95adcfbb90fd9e51989a5e04d70d0b75f597b6e61d",
    "rec.onnx" to "b5f833dfc5d0eb71da397b4efa06ebeee9b431b690a47d6af40d77d8eabc557f",
    "rec_dict.txt" to "e025a66d31f327ba0c232e03f407ae8d105e1e709e7ccb3f408aa778c24e70d6",
)

/** The `character_dict` list of a PaddleOCR inference.yml, one entry per line ('x' quotes removed, '' → '). */
fun characterDict(yml: File): String {
    val lines = yml.readLines(Charsets.UTF_8)
    val start = lines.indexOfFirst { it.trim() == "character_dict:" }
    if (start < 0) throw GradleException("${yml.name}: no character_dict")
    val out = StringBuilder()
    for (l in lines.drop(start + 1)) {
        if (!l.startsWith("  - ")) break
        var v = l.substring(4)
        if (v.length >= 2 && v.first() == '\'' && v.last() == '\'') v = v.substring(1, v.length - 1).replace("''", "'")
        out.append(v).append('\n')
    }
    return out.toString()
}

val ocrAssets = file("src/main/assets/ocr")
val ocrMarker = layout.buildDirectory.file("ocr-models.verified").get().asFile
if (!ocrMarker.exists() || ocrFiles.keys.any { !ocrAssets.resolve(it).exists() }) {
    fun ok(name: String) = ocrAssets.resolve(name).let { it.exists() && sha256(it) == ocrFiles.getValue(name) }
    if (!ok("det.onnx")) download(ocrDetUrl, ocrAssets.resolve("det.onnx"), ocrFiles.getValue("det.onnx"))
    if (!ok("rec.onnx")) download(ocrRecUrl, ocrAssets.resolve("rec.onnx"), ocrFiles.getValue("rec.onnx"))
    if (!ok("rec_dict.txt")) {
        val yml = layout.buildDirectory.file("ocr-rec-inference.yml").get().asFile
        download(ocrRecYmlUrl, yml, ocrRecYmlSha256)
        val dict = ocrAssets.resolve("rec_dict.txt")
        dict.writeText(characterDict(yml), Charsets.UTF_8)
        yml.delete()
        val got = sha256(dict)
        if (got != ocrFiles.getValue("rec_dict.txt")) {
            dict.delete()
            throw GradleException("rec_dict.txt: checksum $got, expected ${ocrFiles.getValue("rec_dict.txt")}")
        }
    }
    ocrMarker.parentFile.mkdirs()
    ocrMarker.writeText("verified\n")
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
    // own memory anyway, so there is nothing to gain from mapping it. Step 52: the OCR models (ocr/) likewise.
}

dependencies {
    implementation(libs.onnxruntime.android)
    api(project(":sync-engine")) // Fbank, CtcGreedy, CtcAligner, Scores: the speech maths, plain Kotlin
}
