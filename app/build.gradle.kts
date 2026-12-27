import java.io.File
import java.net.URI
import java.security.MessageDigest
import java.util.Properties
import java.util.zip.ZipInputStream
import javax.inject.Inject

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Optional release key: create keystore.properties (storeFile, storePassword, keyAlias, keyPassword).
// Without it, release builds are signed with the local debug key so they can still be sideloaded.
val keystoreProps = rootProject.file("keystore.properties")
    .takeIf { it.exists() }
    ?.let { file -> Properties().apply { file.inputStream().use(::load) } }

android {
    namespace = "app.localchat"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "app.localchat"
        minSdk = 26
        targetSdk = 37
        // 2.3.6 -> 20306: one number to raise for a release, and Android sees each one as newer than the last.
        versionName = providers.gradleProperty("appVersion").get()
        versionCode = versionName!!.split(".").map(String::toInt).let { (major, minor, patch) -> major * 10_000 + minor * 100 + patch }
        // The browser engine and the speech engine are built for 64-bit ARM phones only, to keep the app small.
        ndk { abiFilters += "arm64-v8a" }
    }

    lint {
        // ChromeOS would need x86_64 builds of both engines, roughly doubling the app's size: phones only, on purpose.
        disable += "ChromeOsAbiSupport"
    }

    signingConfigs {
        keystoreProps?.let { props ->
            create("release") {
                storeFile = rootProject.file(props.getProperty("storeFile"))
                storePassword = props.getProperty("storePassword")
                keyAlias = props.getProperty("keyAlias")
                keyPassword = props.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    buildFeatures { compose = true }

    // The screen tests run the real app in Robolectric, which reads its manifest and resources.
    testOptions { unitTests.isIncludeAndroidResources = true }

    // Android's default skips asset folders whose names start with "_", which drops the browser
    // extensions' _locales folders and makes the engine reject them. Keep everything but hidden and VCS files.
    androidResources {
        generateLocaleConfig = true
        ignoreAssetsPattern = "!.svn:!.git:!.ds_store:!*.scc:.*:!CVS:!thumbs.db:!picasa.ini:!*~"
    }

    // Do not embed the Google-encrypted dependency report in the APK.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    packaging {
        // Compress the browser engine's native code: the download is about a third the size.
        jniLibs.useLegacyPackaging = true
        // The speech engine's C and C++ interfaces, for other languages; the app uses its Java one only.
        jniLibs.excludes += setOf("**/libsherpa-onnx-c-api.so", "**/libsherpa-onnx-cxx-api.so")
        // Every native library comes prebuilt and already stripped (GeckoView, sherpa-onnx, AndroidX), so there is
        // nothing left to strip: package them as they are, without needing the NDK's strip tool.
        jniLibs.keepDebugSymbols += "**/*.so"
        resources.excludes += setOf("META-INF/*.version", "META-INF/*.kotlin_module", "kotlin/**", "DebugProbesKt.bin")
    }
}

kotlin { jvmToolchain(21) }

/**
 * Everything the app needs from outside, fetched at build time, never on the phone: each file is
 * downloaded, checked against its pinned SHA-256, and put in the app. The target says where:
 * "extension" unpacks a browser extension (.xpi) into assets/extensions/<name>; "assets/<folder>"
 * copies the file there, or for a .tar.bz2 only the listed members; "libs/<file>" is a library the
 * app is compiled with; anything else is a path under res/.
 */
abstract class BundlePinned : DefaultTask() {
    /** name to "url sha256 target [member ...]". */
    @get:Input abstract val files: MapProperty<String, String>
    @get:OutputDirectory abstract val assetsDir: DirectoryProperty
    @get:OutputDirectory abstract val resDir: DirectoryProperty
    @get:OutputDirectory abstract val libsDir: DirectoryProperty
    @get:Inject abstract val archives: ArchiveOperations
    @get:Inject abstract val fileSystem: FileSystemOperations

    @TaskAction
    fun bundle() = files.get().forEach { (name, spec) ->
        val (url, sha256, target) = spec.split(" ")
        val bytes = URI(url).toURL().readBytes()
        val actual = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        check(actual == sha256) { "$name: expected SHA-256 $sha256, got $actual" }
        when {
            target == "extension" -> unzip(name, bytes, assetsDir.dir("extensions/$name").get().asFile)
            target.startsWith("assets/") && url.endsWith(".tar.bz2") -> untar(bytes, spec.split(" ").drop(3), assetsDir.dir(target.removePrefix("assets/")).get().asFile)
            target.startsWith("assets/") -> write(bytes, assetsDir.file(target.removePrefix("assets/") + "/" + url.substringAfterLast('/')).get().asFile)
            target.startsWith("libs/") -> write(bytes, libsDir.file(target.removePrefix("libs/")).get().asFile)
            else -> write(bytes, resDir.file(target).get().asFile)
        }
    }

    private fun write(bytes: ByteArray, file: File) = file.apply { parentFile.mkdirs(); writeBytes(bytes) }

    /** Copies only the [members] named (by file name) out of a .tar.bz2, flat into [target]. */
    private fun untar(bytes: ByteArray, members: List<String>, target: File) {
        val archive = write(bytes, temporaryDir.resolve("archive.tar.bz2"))
        fileSystem.copy {
            from(archives.tarTree(archives.bzip2(archive)))
            include(members.map { "**/$it" })
            eachFile { path = name }
            includeEmptyDirs = false
            into(target)
        }
        members.forEach { check(target.resolve(it).isFile) { "${archive.name}: $it missing" } }
    }

    private fun unzip(name: String, bytes: ByteArray, target: File) {
        target.deleteRecursively()
        target.mkdirs()
        ZipInputStream(bytes.inputStream()).use { zip ->
            generateSequence { zip.nextEntry }.filterNot { it.isDirectory }.forEach { entry ->
                val file = target.resolve(entry.name).normalize()
                check(file.startsWith(target)) { "$name: bad path ${entry.name}" }
                file.parentFile.mkdirs()
                file.writeBytes(zip.readBytes())
            }
        }
    }
}

val bundlePinned = tasks.register<BundlePinned>("bundlePinned") {
    // The in-chat browser's ad blockers.
    files.put("ublock", "https://github.com/gorhill/uBlock/releases/download/1.78.2/uBlock0_1.78.2.firefox.signed.xpi 8e2ab7a53250b3543318fe5bf98c5017333296b5d24d6070add67142818d10fe extension")
    files.put("decentraleyes", "https://addons.mozilla.org/firefox/downloads/file/5366947/decentraleyes-3.0.3.xpi 08e61692f6efa3cbaa786c87f47e3c0633ccc68b8bc36999ae2dc77545bacca0 extension")
    // LocalAI's logo from its repository, pinned to one commit: the launcher icon and the fallback logo in the app.
    files.put("logo", "https://raw.githubusercontent.com/mudler/LocalAI/b231ec0ec3618ffc32981df1731eefc9628cae5c/core/http/static/logo.png 37a6fee1f472d71ff53aa04acbf621e805c89ab179933c1015663a5af84ebe19 drawable-nodpi/brand_logo.png")
    // Talk mode's speech engine (sherpa-onnx) and its on-phone models, all from the engine's own releases.
    val sherpa = "https://github.com/k2-fsa/sherpa-onnx/releases/download"
    files.put("sherpa-onnx", "$sherpa/v2.0.4/sherpa-onnx-2.0.4.aar 1a0408dd0b315e20c2f7a340476c56e5581e923f44e0dc38e9f7750640905efc libs/sherpa-onnx.aar")
    // Wake phrase: an open-vocabulary keyword spotter (English, 3.3M parameters, int8).
    files.put("wake", "$sherpa/kws-models/sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01.tar.bz2 f170013b4716e41b62b9bfd809687c207cef798ef9bc6534d524e17af9b6561a assets/voice/wake " +
        "encoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx decoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx joiner-epoch-12-avg-2-chunk-16-left-64.int8.onnx tokens.txt bpe.model keywords.txt")
    // Voice detection: Silero VAD.
    files.put("vad", "$sherpa/asr-models/silero_vad.onnx 9e2449e1087496d8d4caba907f23e0bd3f78d91fa552479bb9c23ac09cbb1fd6 assets/voice/vad")
    // Telling the person's voice from others ("Only my voice"): WeSpeaker ResNet34, trained on VoxCeleb.
    files.put("speaker", "$sherpa/speaker-recongition-models/wespeaker_en_voxceleb_resnet34_LM.onnx ce2c5db3fb2c438f1d58de35577c951bc27ea0d41ef74968de4a480a1a59e39b assets/voice/speaker")
    // Speech to text: Moonshine v2 tiny, English.
    files.put("stt", "$sherpa/asr-models/sherpa-onnx-moonshine-tiny-en-quantized-2026-02-27.tar.bz2 9ec31b342d8fa3240c3b81b8f82e1cf7e3ac467c93ca5a999b741d5887164f8d assets/voice/stt " +
        "encoder_model.ort decoder_model_merged.ort tokens.txt")
    // Voice: KittenTTS nano v0.8 (int8), with the English pronunciation lexicon and number reading rules.
    files.put("tts", "$sherpa/tts-models/kitten-nano-en-v0_8-int8.tar.bz2 6fa5be852612ce761094ba74ee6123b4fc4acfefa79bf64dc63acae4a83af2fd assets/voice/tts model.int8.onnx voices.bin tokens.txt")
    files.put("lexicon", "$sherpa/tts-models/lexicon-en-us.txt 8b67ae549a465eee78f92ecb74644ad90c3c58ce65f19c68baf85878a10ef73a assets/voice/tts")
    files.put("numbers", "$sherpa/tts-models/english-tn.tar.bz2 d8155f6f4ce83840b740061691594beff9d2d6513e254c727022152457b8d3d0 assets/voice/tts english_tn.fst")
    // ONNX Runtime's own third-party notices (it is inside sherpa-onnx), shown on the open-source licenses page.
    files.put("onnxruntime-notices", "https://raw.githubusercontent.com/microsoft/onnxruntime/v1.28.2/ThirdPartyNotices.txt 0e07b95f3a8d6230037707c5c4a2b554d12c4cb67369669ac255635528ffcee2 assets/licenses/onnxruntime")
    assetsDir.set(layout.buildDirectory.dir("generated/pinned/assets"))
    resDir.set(layout.buildDirectory.dir("generated/pinned/res"))
    libsDir.set(layout.buildDirectory.dir("generated/pinned/libs"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(bundlePinned, BundlePinned::assetsDir)
        variant.sources.res?.addGeneratedSourceDirectory(bundlePinned, BundlePinned::resDir)
    }
}

// The assistant wiring test reads the manifest and res/xml as files: a change to them runs it again.
tasks.withType<Test>().configureEach {
    inputs.file("src/main/AndroidManifest.xml")
    inputs.dir("src/main/res/xml")
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.material3:material3")
    // Google's Material Design icons, compiled into the app (R8 keeps only the ones used).
    implementation("androidx.compose.material:material-icons-extended")
    // CommonMark parser (plus GitHub tables and strikethrough) for Markdown replies; rendering is ours, with Compose.
    implementation("org.commonmark:commonmark:0.33.0")
    implementation("org.commonmark:commonmark-ext-gfm-tables:0.33.0")
    implementation("org.commonmark:commonmark-ext-gfm-strikethrough:0.33.0")
    // Draws LaTeX formulas in replies, with KaTeX's fonts; no web page, nothing fetched.
    implementation("io.github.huarangmeng:latex-renderer:1.9.1")
    implementation("io.github.huarangmeng:latex-fonts-katex:1.9.1")
    // Draws the QR code that pairs a device.
    implementation("com.google.zxing:core:3.6.0")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    // Firefox's engine for the in-chat browser (arm64 phones only, to keep the app small).
    // Google Play services (used only for passkeys) is left out: the browser never talks to Google's services.
    // The speech engine for talk mode (wake phrase, voice detection, speech to text, voice), fetched and pinned by bundlePinned.
    implementation(files(bundlePinned.flatMap { it.libsDir.file("sherpa-onnx.aar") }))
    implementation("org.mozilla.geckoview:geckoview-arm64-v8a:162.0.20261218144139") {
        exclude(group = "com.google.android.gms")
    }

    // Tests only (never packaged): a real org.json for the JVM, since Android's copy is a stub off-device.
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20261213")
    // The screen tests: Android simulated on the JVM, and Compose's own test tools.
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation(platform("androidx.compose:compose-bom:2026.12.00"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
}
