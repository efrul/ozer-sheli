// Root build: plugin versions come from gradle/libs.versions.toml. Modules apply what they need.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.room) apply false
    alias(libs.plugins.roborazzi) apply false
    alias(libs.plugins.ktlint) apply false
}

/** App version from the VERSION file plus an optional pre-release suffix (-PversionSuffix=alpha.1). See docs/dev/release.md. */
val baseVersion = rootProject.file("VERSION").readText().trim()
val versionSuffix = (findProperty("versionSuffix") as String?)?.trim()?.takeIf { it.isNotEmpty() }
allprojects {
    group = "io.github.efrul.ozersheli"
    version = if (versionSuffix == null) baseVersion else "$baseVersion-$versionSuffix"
}

subprojects {
    pluginManager.withPlugin("org.jetbrains.kotlin.jvm") {
        apply(plugin = "org.jlleitschuh.gradle.ktlint")
    }
    pluginManager.withPlugin("com.android.base") {
        apply(plugin = "org.jlleitschuh.gradle.ktlint")
    }
    pluginManager.withPlugin("org.jlleitschuh.gradle.ktlint") {
        extensions.configure<org.jlleitschuh.gradle.ktlint.KtlintExtension> {
            version.set(rootProject.extensions.getByType<VersionCatalogsExtension>().named("libs").findVersion("ktlint").get().requiredVersion)
        }
    }
}

// Conventions for pure Kotlin/JVM modules (core:*, tools:cli). Bytecode targets Java 17 so Android (D8) can consume it.
subprojects {
    pluginManager.withPlugin("org.jetbrains.kotlin.jvm") {
        extensions.configure<org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension> {
            compilerOptions {
                jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
                allWarningsAsErrors.set(false)
            }
            explicitApi = org.jetbrains.kotlin.gradle.dsl.ExplicitApiMode.Disabled
        }
        extensions.configure<JavaPluginExtension> {
            sourceCompatibility = JavaVersion.VERSION_17
            targetCompatibility = JavaVersion.VERSION_17
        }
        dependencies {
            "testImplementation"(platform(rootProject.libs.junit.bom))
            "testImplementation"(rootProject.libs.junit.jupiter)
            "testRuntimeOnly"(rootProject.libs.junit.platform.launcher)
        }
        tasks.withType<Test>().configureEach {
            useJUnitPlatform()
            systemProperty("user.timezone", "Asia/Jerusalem")
            jvmArgs("-Duser.timezone=Asia/Jerusalem", "-Dfile.encoding=UTF-8")
            testLogging { events("failed"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
        }
    }
}
