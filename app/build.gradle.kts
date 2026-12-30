import java.io.ByteArrayOutputStream
import java.util.zip.ZipFile
import javax.inject.Inject

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

/** This release's version code; CI debug builds build on it (see androidComponents). */
val BASE_VERSION_CODE = 34
/** The run number of an optimised build from main (android-ci.yml), else null. */
val plusBuild: Int? = System.getenv("PLUS_BUILD")?.toIntOrNull()

// The native library (Rust, in native/): the number crunching for the haptics heard from a song's
// own audio and for the background blur. Built for each phone ABI into build/rust/jniLibs and
// packed into the APK; every function has a Kotlin twin, so a build without Rust (no cargo or
// no NDK on this computer) still works, only slower. CI builds must include it.
val rustJniLibs = layout.buildDirectory.dir("rust/jniLibs")
val rustRequired = System.getenv("CI") != null

/** Builds `native/` with Cargo: for each phone ABI, or for this computer (the unit tests). */
abstract class CargoBuild @Inject constructor(private val exec: ExecOperations) : DefaultTask() {
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) abstract val sources: ConfigurableFileCollection
    @get:Internal abstract val crateDir: DirectoryProperty
    @get:Internal abstract val targetDir: DirectoryProperty
    @get:OutputDirectory abstract val outputDir: DirectoryProperty
    /** Android ABI to Rust target; empty builds for this computer (and runs the Rust tests). */
    @get:Input abstract val abis: MapProperty<String, String>
    @get:Input abstract val minSdk: Property<Int>
    @get:Input abstract val required: Property<Boolean>
    @get:Internal abstract val sdkDir: Property<String>

    private fun fail(message: String) {
        if (required.get()) throw GradleException("$message (needed for CI builds)")
        logger.warn("Spicy native library skipped: $message. The app uses its Kotlin versions instead.")
    }

    private fun tool(name: String): String? {
        val exe = if (System.getProperty("os.name").startsWith("Windows")) "$name.exe" else name
        val home = File(System.getProperty("user.home"), ".cargo/bin/$exe")
        if (home.isFile) return home.path
        return System.getenv("PATH").orEmpty().split(File.pathSeparator).map { File(it, exe) }.firstOrNull { it.isFile }?.path
    }

    /** The NDK: the environment's (CI images set these), else the newest under the SDK. */
    private fun ndk(): File? {
        listOf("ANDROID_NDK_HOME", "ANDROID_NDK_ROOT", "ANDROID_NDK_LATEST_HOME", "ANDROID_NDK")
            .mapNotNull { System.getenv(it)?.takeIf(String::isNotBlank) }.map(::File).firstOrNull { it.isDirectory }?.let { return it }
        return File(sdkDir.get(), "ndk").listFiles()?.filter { it.isDirectory }
            ?.maxByOrNull { dir -> dir.name.split('.').map { it.toIntOrNull() ?: 0 }.fold(0L) { acc, part -> acc * 100_000 + part } }
    }

    @TaskAction fun build() {
        val out = outputDir.get().asFile
        out.deleteRecursively()
        out.mkdirs()
        val cargo = tool("cargo") ?: return fail("cargo not found")
        val manifest = crateDir.file("Cargo.toml").get().asFile.path
        val target = targetDir.get().asFile.path
        if (abis.get().isEmpty()) {
            // This computer: the Rust tests, then the library the Kotlin tests compare against.
            for (args in listOf(listOf("test"), listOf("build"))) {
                exec.exec { commandLine(listOf(cargo) + args + listOf("--release", "--locked", "--manifest-path", manifest, "--target-dir", target)) }
            }
            val name = System.mapLibraryName("spicy_native")
            File(target, "release/$name").copyTo(File(out, name), overwrite = true)
            return
        }
        val ndk = ndk() ?: return fail("Android NDK not found (install it from the SDK Manager)")
        val host = when {
            System.getProperty("os.name").startsWith("Windows") -> "windows-x86_64"
            System.getProperty("os.name").startsWith("Mac") -> "darwin-x86_64"
            else -> "linux-x86_64"
        }
        val bin = File(ndk, "toolchains/llvm/prebuilt/$host/bin")
        if (!bin.isDirectory) return fail("no LLVM toolchain in ${ndk.path}")
        // Rust's Android targets, added once.
        tool("rustup")?.let { rustup ->
            val installed = ByteArrayOutputStream()
            exec.exec { commandLine(rustup, "target", "list", "--installed"); standardOutput = installed }
            val missing = abis.get().values.filter { it !in installed.toString().lines() }
            if (missing.isNotEmpty()) exec.exec { commandLine(listOf(rustup, "target", "add") + missing) }
        }
        for ((abi, triple) in abis.get()) {
            val clangTriple = if (triple.startsWith("armv7")) "armv7a-linux-androideabi" else triple
            val suffix = if (host.startsWith("windows")) ".cmd" else ""
            val linker = File(bin, "$clangTriple${minSdk.get()}-clang$suffix")
            if (!linker.isFile) return fail("no ${linker.name} in the NDK")
            val key = triple.uppercase().replace('-', '_')
            exec.exec {
                commandLine(cargo, "build", "--release", "--locked", "--manifest-path", manifest, "--target-dir", target, "--target", triple)
                environment("CARGO_TARGET_${key}_LINKER", linker.path)
                // 16 KB pages: Android 15+ phones may use them, and a library aligned for 4 KB won't load there.
                environment("CARGO_TARGET_${key}_RUSTFLAGS", "-C link-arg=-Wl,-z,max-page-size=16384")
            }
            File(target, "$triple/release/libspicy_native.so").copyTo(File(out, "$abi/libspicy_native.so"), overwrite = true)
        }
    }
}

val nativeSources = rootProject.fileTree("native") { include("Cargo.toml", "Cargo.lock", "src/**") }
val sdkDirectory = providers.provider {
    val local = rootProject.file("local.properties")
    val fromFile = if (!local.isFile) null else local.readLines().firstOrNull { it.startsWith("sdk.dir=") }?.substringAfter('=')
    fromFile ?: System.getenv("ANDROID_HOME") ?: System.getenv("ANDROID_SDK_ROOT") ?: ""
}

val buildRustLibs = tasks.register<CargoBuild>("buildRustLibs") {
    description = "Builds the native library (native/) for each phone ABI."
    sources.from(nativeSources)
    crateDir.set(rootProject.layout.projectDirectory.dir("native"))
    targetDir.set(layout.buildDirectory.dir("rust/target"))
    outputDir.set(rustJniLibs)
    abis.set(mapOf("arm64-v8a" to "aarch64-linux-android", "armeabi-v7a" to "armv7-linux-androideabi", "x86_64" to "x86_64-linux-android"))
    minSdk.set(23)
    required.set(rustRequired)
    sdkDir.set(sdkDirectory)
}

val buildRustHost = tasks.register<CargoBuild>("buildRustHost") {
    description = "Runs the native library's tests and builds it for this computer, for the Kotlin tests."
    sources.from(nativeSources)
    crateDir.set(rootProject.layout.projectDirectory.dir("native"))
    targetDir.set(layout.buildDirectory.dir("rust/target"))
    outputDir.set(layout.buildDirectory.dir("rust/host"))
    abis.set(emptyMap())
    minSdk.set(23)
    required.set(rustRequired)
    sdkDir.set(sdkDirectory)
}

/**
 * Ships the compiled profile (baseline-prof.txt and the libraries' own) where Android 15 and later
 * look for one inside an app, so that every install and update is compiled there and then. Without
 * it the app runs interpreted until some night on the charger, and every update starts that over.
 * The build makes the file anyway, for the metadata an app store hands over with an app; this only
 * puts it into the APK. For Android 9 to 14 the updater takes it from there (InstallProfile.kt).
 */
abstract class EmbedProfile : DefaultTask() {
    /** The build's "dex metadata": a zip for each format, with the profile in it as "primary.prof". */
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE) abstract val dexMetadata: DirectoryProperty
    @get:OutputDirectory abstract val assets: DirectoryProperty

    @TaskAction fun embed() {
        val profile = dexMetadata.get().asFile.walk().filter { it.extension == "dm" }.firstNotNullOfOrNull { file ->
            val inside = ZipFile(file).use { zip -> zip.getEntry("primary.prof")?.let { zip.getInputStream(it).readBytes() } }
            inside?.takeIf { it.size > 8 && String(it, 0, 8, Charsets.ISO_8859_1) == "pro\u0000015\u0000" }
        } ?: throw GradleException("No profile for Android 12 and later in ${dexMetadata.get().asFile}")
        File(assets.get().asFile, "art-profile/baseline.prof").apply { parentFile.mkdirs() }.writeBytes(profile)
    }
}

tasks.named("preBuild") { dependsOn(buildRustLibs) }
tasks.withType<Test>().configureEach {
    dependsOn(buildRustHost)
    // NativeParityTest loads it from here; without it (no cargo) that test skips.
    systemProperty("spicy.native.host", layout.buildDirectory.dir("rust/host").get().asFile.path)
}

android {
    namespace = "com.tx24.spicyplayer"
    compileSdk = 37

    /** A value from the git-ignored root `.env`, else the environment (CI). */
    fun localEnv(name: String): String {
        val dotEnv = rootProject.file(".env")
        val fromFile = if (!dotEnv.isFile) null else dotEnv.useLines { lines ->
            lines.map(String::trim)
                .firstOrNull { it.startsWith("$name=") }
                ?.substringAfter('=')?.trim()?.trim('"', '\'')
        }
        return fromFile ?: System.getenv(name).orEmpty()
    }

    defaultConfig {
        // Spicy Lyrics Plus has its own ID, so it installs beside the official Spicy Lyrics Mobile.
        applicationId = "com.behnoud.spicylyrics"
        minSdk = 23
        targetSdk = 36
        // CI debug builds count up by run: see androidComponents below.
        versionCode = BASE_VERSION_CODE
        versionName = "0.20.1"
        // A publishable (sl_pk_) key, made to ship in clients: SL rate-limits it per viewer IP.
        val clientKey = localEnv("SPICY_LYRICS_CLIENT_KEY")
        require(clientKey.isBlank() || Regex("sl_pk_[A-Za-z0-9_-]+").matches(clientKey)) {
            "SPICY_LYRICS_CLIENT_KEY must be a publishable sl_pk_ key (and nothing else on its line in .env)"
        }
        val key = clientKey.replace("\\", "\\\\").replace("\"", "\\\"")
        buildConfigField("String", "SPICY_LYRICS_CLIENT_KEY", "\"$key\"")
        // The project's own Umami site for anonymous usage stats. Blank (forks, local builds
        // without it) sends nothing.
        val umamiSite = localEnv("UMAMI_WEBSITE_ID")
        require(umamiSite.isBlank() || Regex("[0-9a-f-]{36}").matches(umamiSite)) { "UMAMI_WEBSITE_ID must be a UUID" }
        buildConfigField("String", "UMAMI_WEBSITE_ID", "\"$umamiSite\"")
        // Only release builds send; see the build types.
        buildConfigField("boolean", "USAGE_STATS", "false")
    }

    // CI debug builds share one fixed debug key, kept as the DEBUG_KEYSTORE_BASE64 repository
    // secret (the workflow writes it to DEBUG_KEYSTORE_FILE; standard "android" passwords), so
    // each new build installs over the last instead of needing an uninstall. Without the secret,
    // and on local builds, the machine's own debug key signs.
    val ciDebugStore = System.getenv("DEBUG_KEYSTORE_FILE")?.takeIf { it.isNotBlank() && file(it).isFile }
    if (ciDebugStore != null) {
        signingConfigs.getByName("debug") {
            storeFile = file(ciDebugStore)
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        getByName("debug") {
            // Its own app next to the release one, so testing never touches the installed release.
            applicationIdSuffix = ".debug"
            // Each CI build a higher version than the last, so it installs as an update.
            versionNameSuffix = System.getenv("GITHUB_RUN_NUMBER")?.let { "-debug.$it" } ?: "-debug"
            resValue("string", "app_name", "Spicy Lyrics Plus Debug")
        }
        getByName("release") {
            // Shrunk and optimised: Compose runs noticeably slower unoptimised (debug builds are
            // also interpreted at first), so judge smoothness on this build, not on debug.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Without the release keystore (a local build), sign with the debug key so it installs
            // over an earlier local release build. On CI only for the builds from main (PLUS_BUILD
            // set, with the shared debug key when the secret is there): a tagged release must
            // still fail unsigned.
            if (System.getenv("CI") == null || plusBuild != null) signingConfig = signingConfigs.getByName("debug")
            // A build from main counts up by run, so the app offers each one as an update.
            plusBuild?.let { versionNameSuffix = "-plus.$it" }
            // Off in this fork: the usage statistics went to the original app's own server.
            buildConfigField("boolean", "USAGE_STATS", "false")
        }
        // The release build as its own app, for measuring performance next to the installed release.
        create("profile") {
            initWith(getByName("release"))
            applicationIdSuffix = ".profile"
            versionNameSuffix = "-profile"
            buildConfigField("boolean", "USAGE_STATS", "false")
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
            resValue("string", "app_name", "Spicy Lyrics Plus Profile")
        }
    }

    val releaseStore = System.getenv("ANDROID_RELEASE_KEYSTORE")
    if (!releaseStore.isNullOrBlank()) {
        signingConfigs {
            create("release") {
                storeFile = file(releaseStore)
                storePassword = System.getenv("ANDROID_RELEASE_STORE_PASSWORD")
                keyAlias = System.getenv("ANDROID_RELEASE_KEY_ALIAS")
                keyPassword = System.getenv("ANDROID_RELEASE_KEY_PASSWORD")
            }
        }
        buildTypes.getByName("release").signingConfig = signingConfigs.getByName("release")
    }

    // Android logging/clock calls are no-ops in JVM tests, so provider code runs there unchanged.
    testOptions {
        unitTests.isReturnDefaultValues = true
        // PublicDocsTest reads these, so an edit to them must rerun the tests.
        unitTests.all {
            it.inputs.files(rootProject.file("CLAUDE.md"), rootProject.fileTree("docs"))
                .withPropertyName("publicDocs")
        }
    }

    buildFeatures {
        compose = true
        // The Essentials island's provider interface.
        aidl = true
        buildConfig = true
        resValues = true
    }

    packaging.resources.excludes += "/META-INF/{CONTRIBUTORS.md,LICENSE.md,NOTICE.md,README.md}"
    // The native library comes out of Cargo already stripped: nothing for the NDK to do.
    packaging.jniLibs.keepDebugSymbols += "**/libspicy_native.so"
    sourceSets.getByName("main").jniLibs.directories.add(rustJniLibs.get().asFile.path)

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":ivlyrics"))
    // Music Assistant (musicassistant/), opened from the lyrics screen and Settings.
    implementation(project(":musicassistant"))
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.activity:activity-compose:1.13.0")
    // Shizuku: grants the permission that hides the status bar clock behind the status bar lyrics.
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    // Backdrop blur for SL's glass controls (real blur on Android 12+, a tint below).
    implementation("dev.chrisbanes.haze:haze:1.7.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.0")
    implementation("com.google.code.gson:gson:2.14.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    // Animated covers: Apple Music's looping HLS artwork, muted, with a disk cache.
    implementation("androidx.media3:media3-exoplayer:1.11.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.11.1")
    implementation("androidx.media3:media3-database:1.11.1")
    implementation("com.jakewharton.timber:timber:5.0.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("com.squareup.retrofit2:retrofit:3.0.0")
    implementation("com.squareup.retrofit2:converter-gson:3.0.0")
    implementation("com.squareup.okhttp3:okhttp:5.5.0")
    // Finds a song's official audio on YouTube Music, for haptics heard from the song itself.
    implementation("com.github.teamnewpipe:NewPipeExtractor:v0.27.1")
    implementation("javax.inject:javax.inject:1")
    // On-device translation with Gemini Nano, where the phone has it (AICore, Android 8+).
    implementation("com.google.mlkit:genai-prompt:1.0.0-beta4")
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
    testImplementation("net.sf.kxml:kxml2:2.3.0")
}

// Every build but the debug one (whose compiled code Android ignores) brings its profile along.
androidComponents {
    onVariants { variant ->
        if (variant.debuggable) return@onVariants
        val name = variant.name.replaceFirstChar(Char::uppercase)
        val embed = tasks.register<EmbedProfile>("embed${name}Profile") {
            description = "Puts the $name build's compiled profile into its APK."
            dependsOn("compile${name}ArtProfile")
            dexMetadata.set(layout.buildDirectory.dir("intermediates/dex_metadata_directory/${variant.name}/compile${name}ArtProfile"))
        }
        variant.sources.assets?.addGeneratedSourceDirectory(embed, EmbedProfile::assets)
    }
}

// CI debug builds: this release's version code times 10,000 plus the run number, so every
// GitHub build is newer than the last and Android's installer offers it as an update.
androidComponents {
    onVariants(selector().withBuildType("debug")) { variant ->
        val run = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: return@onVariants
        variant.outputs.forEach { output ->
            output.versionCode.set(BASE_VERSION_CODE * 10_000 + run)
        }
    }
    // Optimised builds from main, the same way, so each installs over the last.
    onVariants(selector().withBuildType("release")) { variant ->
        val run = plusBuild ?: return@onVariants
        variant.outputs.forEach { output ->
            output.versionCode.set(BASE_VERSION_CODE * 10_000 + run)
        }
    }
}
