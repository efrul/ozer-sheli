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
