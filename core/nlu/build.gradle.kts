plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

// Hebrew NLU, stage 1 (rules). Spec: docs/nlu/stage1-rules.md. No Android dependencies (ADR-0003).
dependencies {
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kaml) // lexicon files: nlu-data/he/*.yaml and pack `lexicon:` sections
}
