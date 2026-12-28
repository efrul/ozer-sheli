import javax.inject.Inject

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.roborazzi)
}

/*
 * Version (docs/dev/release.md §1, tools/release/version.py): versionName is VERSION plus the optional
 * -PversionSuffix (alpha.N, beta.N or rc.N; a leading "-" is accepted), and
 * versionCode = MAJOR×1,000,000 + MINOR×10,000 + PATCH×100 + (alpha N | beta 30+N | rc 60+N | final 99).
 * A build without a suffix is the final release's build, so it gets …99: release.yml builds the final APK
 * exactly that way and compares the APK's versionCode with version.py.
 */
val baseVersion = providers.fileContents(rootProject.layout.projectDirectory.file("VERSION")).asText.get().trim()
val versionSuffix = providers.gradleProperty("versionSuffix").orNull
    ?.trim()
    ?.removePrefix("-")
    ?.takeIf { it.isNotEmpty() }
val fullVersion = if (versionSuffix == null) baseVersion else "$baseVersion-$versionSuffix"

fun computeVersionCode(base: String, suffix: String?): Int {
    val match = Regex("""(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)""").matchEntire(base)
        ?: throw GradleException("VERSION must be MAJOR.MINOR.PATCH, found '$base'")
    val (major, minor, patch) = match.destructured.toList().map { it.toInt() }
    if (major > 2099 || minor > 99 || patch > 99) {
        throw GradleException("VERSION '$base': MINOR and PATCH must be 0-99 and MAJOR at most 2099")
    }
    val build = if (suffix == null) {
        99
    } else {
        val pre = Regex("""(alpha|beta|rc)\.([1-9]\d*)""").matchEntire(suffix)
            ?: throw GradleException("versionSuffix '$suffix' must be alpha.N, beta.N or rc.N")
        val (kind, number) = pre.destructured
        val n = number.toInt()
        val (offset, max) = when (kind) {
            "alpha" -> 0 to 29
            "beta" -> 30 to 29
            else -> 60 to 38
        }
        if (n > max) throw GradleException("versionSuffix '$suffix': $kind.N must be 1-$max")
        offset + n
    }
    return major * 1_000_000 + minor * 10_000 + patch * 100 + build
}

/*
 * Release signing (docs/dev/release.md §4, tools/release/README.md): the release build type is signed when all four
 * ozer.signing.* Gradle properties are set (release.yml passes them on the command line, with the configuration
 * cache off). With none of them, assembleRelease builds an unsigned APK. Keys never live in the repository.
 */
val signingPropertyNames = listOf(
    "ozer.signing.storeFile",
    "ozer.signing.storePassword",
    "ozer.signing.keyAlias",
    "ozer.signing.keyPassword",
)
val signingProperties = signingPropertyNames.associateWith { name ->
    providers.gradleProperty(name).orNull?.takeIf { it.isNotBlank() }
}
val releaseSigning: Map<String, String>? = when {
    signingProperties.values.all { it == null } -> null

    signingProperties.values.all { it != null } -> signingProperties.mapValues { it.value!! }

    else -> throw GradleException(
        "Release signing needs all of $signingPropertyNames; missing: " +
            signingProperties.filterValues { it == null }.keys.joinToString(),
    )
}

/*
 * -Pozer.beside=true builds an APK that installs beside the app in use, with a name, an id and data of its own, signed
 * with the debug key: to try a change on a phone before it is released (docs/dev/release.md).
 */
val beside = providers.gradleProperty("ozer.beside").orNull == "true"

android {
    namespace = "io.github.efrul.ozersheli"
    // The Compose 1.13 / AndroidX libraries in the catalog need compileSdk 37.1 (their AAR metadata says so).
    // targetSdk, and so runtime behavior, stays at 36.
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "io.github.efrul.ozersheli"
        minSdk = 26
        targetSdk = 36
        versionName = fullVersion
        versionCode = computeVersionCode(baseVersion, versionSuffix)
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (releaseSigning != null) {
            create("release") {
                storeFile = rootProject.file(releaseSigning.getValue("ozer.signing.storeFile"))
                storePassword = releaseSigning.getValue("ozer.signing.storePassword")
                keyAlias = releaseSigning.getValue("ozer.signing.keyAlias")
                keyPassword = releaseSigning.getValue("ozer.signing.keyPassword")
            }
        }
    }

    buildTypes {
        release {
            // Unsigned without the ozer.signing.* properties; release.yml signs such a pre-release with a test key.
            signingConfig = if (releaseSigning != null) signingConfigs.getByName("release") else null
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        if (beside) {
            configureEach {
                applicationIdSuffix = ".beside"
                signingConfig = signingConfigs.getByName("debug")
                // The name of the app, and the package its shortcuts open.
                sourceSets.getByName(name).res.directories.add("src/beside/res")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
    }
    androidResources {
        // Hebrew is the only UI language (default locale, ADR-0011).
        localeFilters += listOf("iw", "he")
    }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                it.maxHeapSize = "2g"
                // A view model that a test makes by itself is never cleared: it goes on waiting for the settings, whose
                // store is static, and keeps its whole graph (about 30 MB). A new JVM for every 60 classes frees them.
                it.setForkEvery(60)
                it.systemProperty("user.timezone", "Asia/Jerusalem")
                it.systemProperty("robolectric.pixelCopyRenderMode", "hardware")
                // A dialog gets the size it asks for, as on a phone. Without this Robolectric gives it the whole width
                // of the screen, and one with a text field is laid out in the two widths in turn, without end
                // (https://github.com/robolectric/robolectric/issues/8460).
                it.systemProperty("robolectric.windowManager.useRequestedSize", "true")
                it.jvmArgs("-Duser.timezone=Asia/Jerusalem", "-Dfile.encoding=UTF-8")
                // The log says what failed and not only where, as in the JVM modules (the root build.gradle.kts).
                it.testLogging {
                    events("failed")
                    exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
                    showStackTraces = false
                }
            }
        }
    }
    lint {
        // Lint runs in CI (lintDebug in ci.yml) and in `check`; keep the build green on warnings, fail on errors.
        abortOnError = true
        checkDependencies = false
    }
}

/*
 * Reference images are committed under src/test/screenshots/ (re-record with recordRoborazziDebug). What a run
 * produces stays under build/ (Roborazzi's defaults): comparison images in outputs/roborazzi, the report in
 * reports/roborazzi and the results in test-results/roborazzi, which ci.yml uploads.
 */
roborazzi {
    outputDir.set(file("src/test/screenshots"))
}

/*
 * Bundled skill packs and the Hebrew lexicon as APK assets (docs/architecture.md §5), read and checked once, here, and
 * not at every start of the app (ADR-0022):
 *   skills/<id>/pack.yaml, skills/categories.yaml → assets/packs/<id>/pack.json, assets/packs/categories.json
 *   nlu-data/he/<name>.yaml                       → assets/nlu/he/<name>.json
 *   nlu-data/benchmark/he                         → assets/nlu/check.tsv
 */
@CacheableTask
abstract class PrepareOzerAssetsTask : DefaultTask() {
    /** `PrepareAssets` of tools:cli, which has the same core:skills and core:nlu as the app. */
    @get:Classpath
    abstract val tool: ConfigurableFileCollection

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @get:Internal
    abstract val skillsDir: DirectoryProperty

    @get:Internal
    abstract val lexiconDir: DirectoryProperty

    @get:Internal
    abstract val benchmarkDir: DirectoryProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @get:Inject
    abstract val processes: ExecOperations

    @get:Inject
    abstract val files: FileSystemOperations

    @TaskAction
    fun prepare() {
        files.delete { delete(outputDir) }
        processes.javaexec {
            classpath = tool
            mainClass.set("io.github.efrul.ozersheli.cli.PrepareAssets")
            args(skillsDir.get(), lexiconDir.get(), benchmarkDir.get(), outputDir.get())
        }
    }
}

val assetTool = configurations.dependencyScope("assetTool")
val assetToolClasspath = configurations.resolvable("assetToolClasspath") {
    extendsFrom(assetTool.get())
    attributes {
        attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
        attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
        attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.JAR))
        attribute(
            TargetJvmEnvironment.TARGET_JVM_ENVIRONMENT_ATTRIBUTE,
            objects.named(TargetJvmEnvironment.STANDARD_JVM),
        )
    }
}

val prepareOzerAssets = tasks.register<PrepareOzerAssetsTask>("prepareOzerAssets") {
    val root = rootProject.layout.projectDirectory
    skillsDir.set(root.dir("skills"))
    lexiconDir.set(root.dir("nlu-data/he"))
    benchmarkDir.set(root.dir("nlu-data/benchmark/he"))
    sources.from(
        root.dir("skills").asFileTree.matching { include("categories.yaml", "*/pack.yaml") },
        root.dir("nlu-data/he").asFileTree.matching { include("*.yaml") },
        root.dir("nlu-data/benchmark/he").asFileTree.matching { include("*.jsonl") },
    )
    tool.from(assetToolClasspath)
}

/*
 * The network of the learned layer as an APK asset (docs/nlu/learned-layer.md §3): `ozer learn` learns it here, from the
 * bundled packs and from nlu-data/phrasings, in half a minute → assets/nlu/learned/. It is learned again only when one
 * of them, the lexicon or the code changes.
 */
@CacheableTask
abstract class LearnToolsTask : DefaultTask() {
    @get:Classpath
    abstract val cli: ConfigurableFileCollection

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val material: ConfigurableFileCollection

    @get:Internal
    abstract val repository: DirectoryProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @get:Inject
    abstract val processes: ExecOperations

    @TaskAction
    fun learn() {
        processes.javaexec {
            classpath = cli
            mainClass.set("io.github.efrul.ozersheli.cli.MainKt")
            workingDir = repository.get().asFile
            args("learn", "--out-dir", outputDir.dir("nlu/learned").get().asFile.path)
        }.assertNormalExitValue()
    }
}

val learnTools = tasks.register<LearnToolsTask>("learnTools") {
    val root = rootProject.layout.projectDirectory
    cli.from(assetToolClasspath)
    material.from(
        root.dir("skills").asFileTree.matching { include("categories.yaml", "*/pack.yaml") },
        root.dir("nlu-data/he"),
        root.dir("nlu-data/phrasings"),
    )
    repository.set(root)
}

/** What changed in every version, for "מה חדש" in the app (docs/design/screens.md §12) → assets/changelog.md. */
@CacheableTask
abstract class BundleChangelogTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val changelog: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun bundle() {
        changelog.get().asFile.copyTo(outputDir.file("changelog.md").get().asFile, overwrite = true)
    }
}

val bundleChangelog = tasks.register<BundleChangelogTask>("bundleChangelog") {
    changelog.set(rootProject.layout.projectDirectory.file("CHANGELOG.md"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(prepareOzerAssets, PrepareOzerAssetsTask::outputDir)
        variant.sources.assets?.addGeneratedSourceDirectory(bundleChangelog, BundleChangelogTask::outputDir)
        variant.sources.assets?.addGeneratedSourceDirectory(learnTools, LearnToolsTask::outputDir)
    }
}

dependencies {
    implementation(project(":core:builtins")) // pure builtins; brings core:engine, core:skills and core:nlu
    implementation(project(":core:zim")) // Wikipedia from a file on the phone (ADR-0023)
    // The native code of zstd for Android is in the .aar; the .jar, for the tests, has that of computers.
    implementation(libs.zstd.jni) { artifact { type = "aar" } }
    testRuntimeOnly(libs.zstd.jni)
    implementation(project(":android:designsystem"))
    implementation(project(":android:data"))
    implementation(project(":android:widgets"))
    assetTool(project(":tools:cli"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.service)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kaml) // reads a pack.yaml for the import review; core:skills uses the same version
    implementation(libs.androidx.work.runtime.ktx) // the updater's daily check (docs/platform/updates.md §4)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    testImplementation(testFixtures(project(":core:zim")))
    testImplementation(libs.junit4)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.roborazzi.junit.rule)
    testImplementation(libs.androidx.glance.appwidget)
}
