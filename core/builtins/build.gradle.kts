plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

// Pure builtins: calc, units, text matching, dates, Hebrew calendar and zmanim. Spec: docs/skills-system/builtins.md.
dependencies {
    api(project(":core:engine"))
    implementation(libs.zmanim)
    testImplementation(libs.kotlinx.coroutines.test)
}
