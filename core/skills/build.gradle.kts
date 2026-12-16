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
