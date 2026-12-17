plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    application
}

// The `ozer` command line tool: validate, test, run, pack, bench. Docs: docs/dev/setup.md.
dependencies {
    implementation(project(":core:builtins"))
    implementation(libs.kotlinx.coroutines.core)
}

application {
    mainClass.set("io.github.efrul.ozersheli.cli.MainKt")
    applicationName = "ozer"
}

// `ozer --version` reads it.
tasks.jar {
    manifest { attributes("Implementation-Title" to "ozer", "Implementation-Version" to project.version) }
}

// The JVM decodes command-line arguments with the locale's charset: under the C/POSIX locale of minimal containers,
// cron jobs and some CI images, Hebrew requests would arrive as U+FFFD. The start script switches to C.UTF-8 then.
tasks.startScripts {
    val utf8Locale =
        """
        |case "${'$'}{LC_ALL:-${'$'}{LC_CTYPE:-${'$'}LANG}}" in
        |    ""|C|POSIX) export LC_ALL=C.UTF-8 ;;
        |esac
        |
        """.trimMargin()
    doLast {
        val script = unixScript.readText()
        val marker = "# Determine the Java command to use to start the JVM."
        check(marker in script) { "the start script template changed: update tools/cli/build.gradle.kts" }
        unixScript.writeText(script.replace(marker, utf8Locale + "\n" + marker))
    }
}

// StartScriptTest runs the installed `ozer` script, the way CI and people run it.
tasks.test {
    inputs.files(tasks.installDist).withPropertyName("ozerInstall").withPathSensitivity(PathSensitivity.RELATIVE)
    systemProperty("ozer.home", layout.buildDirectory.dir("install/ozer").get().asFile.absolutePath)
}
