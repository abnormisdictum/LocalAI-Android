import java.net.URI
import java.security.MessageDigest
import java.util.Properties
import java.util.zip.ZipInputStream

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
        versionCode = providers.gradleProperty("versionCode").orNull?.toInt() ?: 1
        versionName = providers.gradleProperty("versionName").orNull ?: "1.0"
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

    // Android's default skips asset folders whose names start with "_", which drops the browser
    // extensions' _locales folders and makes the engine reject them. Keep everything but hidden and VCS files.
    androidResources {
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
        resources.excludes += setOf("META-INF/*.version", "META-INF/*.kotlin_module", "kotlin/**", "DebugProbesKt.bin")
    }
}

kotlin { jvmToolchain(21) }

/**
 * Downloads the browser's ad-blocking extensions at build time, checks each against its pinned SHA-256,
 * and unpacks it into the app's assets, so the phone never downloads an extension.
 */
abstract class BundleExtensions : DefaultTask() {
    @get:Input abstract val sources: MapProperty<String, String>
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction
    fun bundle() = sources.get().forEach { (name, spec) ->
        val (url, sha256) = spec.split(" ")
        val bytes = URI(url).toURL().readBytes()
        val actual = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        check(actual == sha256) { "$name: expected SHA-256 $sha256, got $actual" }
        val target = outputDir.dir("extensions/$name").get().asFile.apply { deleteRecursively(); mkdirs() }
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

val bundleExtensions = tasks.register<BundleExtensions>("bundleExtensions") {
    sources.put("ublock", "https://github.com/gorhill/uBlock/releases/download/1.77.4/uBlock0_1.77.4.firefox.signed.xpi 5ffd52b863d5a02a639423e90252f7a7f8866c5599e360970f4d1f69dfc4b74a")
    sources.put("decentraleyes", "https://addons.mozilla.org/firefox/downloads/file/5366947/decentraleyes-3.0.3.xpi 08e61692f6efa3cbaa786c87f47e3c0633ccc68b8bc36999ae2dc77545bacca0")
    outputDir.set(layout.buildDirectory.dir("generated/browserExtensions"))
}

/**
 * Downloads LocalAI's logo from its GitHub repository (pinned to one commit and checked against its
 * SHA-256) and puts it in the app's resources, where the launcher icon and the screens use it.
 */
abstract class BundleBranding : DefaultTask() {
    @get:Input abstract val source: Property<String>
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction
    fun bundle() {
        val (url, sha256) = source.get().split(" ")
        val bytes = URI(url).toURL().readBytes()
        val actual = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        check(actual == sha256) { "LocalAI logo: expected SHA-256 $sha256, got $actual" }
        outputDir.file("drawable-nodpi/brand_logo.png").get().asFile.apply { parentFile.mkdirs(); writeBytes(bytes) }
    }
}

val bundleBranding = tasks.register<BundleBranding>("bundleBranding") {
    source.set("https://raw.githubusercontent.com/mudler/LocalAI/b231ec0ec3618ffc32981df1731eefc9628cae5c/core/http/static/logo.png 37a6fee1f472d71ff53aa04acbf621e805c89ab179933c1015663a5af84ebe19")
    outputDir.set(layout.buildDirectory.dir("generated/branding"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(bundleExtensions, BundleExtensions::outputDir)
        variant.sources.res?.addGeneratedSourceDirectory(bundleBranding, BundleBranding::outputDir)
    }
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
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    // Firefox's engine for the in-chat browser (arm64 phones only, to keep the app small).
    // Google Play services (used only for passkeys) is left out: the browser never talks to Google's services.
    implementation("org.mozilla.geckoview:geckoview-arm64-v8a:162.0.20261214154921") {
        exclude(group = "com.google.android.gms")
    }

    // Tests only (never packaged): a real org.json for the JVM, since Android's copy is a stub off-device.
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20261213")
}
