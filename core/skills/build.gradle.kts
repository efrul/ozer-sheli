plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

// Skill packs: model, loading (YAML/JSON/.ozpack), validation, registry. Spec: docs/skills-system/pack-format.md.
dependencies {
    api(project(":core:nlu"))
    api(libs.kotlinx.serialization.json)
    implementation(libs.kaml)
}

// The engine version packs are checked against (`engine: ">=0.1.0"`) is the app version from the VERSION file.
tasks.processResources {
    val engineVersion = project.version.toString()
    inputs.property("engineVersion", engineVersion)
    filesMatching("**/engine.properties") { expand("version" to engineVersion) }
}

// SchemaFileTest compares the loader's closed schema with schemas/ozer-pack.schema.json.
tasks.test {
    val schemas = rootDir.resolve("schemas")
    inputs.dir(schemas).withPropertyName("schemas").withPathSensitivity(PathSensitivity.RELATIVE)
    systemProperty("ozer.schemas", schemas.absolutePath)
}
