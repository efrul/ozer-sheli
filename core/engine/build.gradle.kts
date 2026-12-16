plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

// Plan IR, PlanRunner, text templates, safe expressions. Spec: docs/skills-system/plan-ir.md.
dependencies {
    api(project(":core:skills"))
    api(libs.kotlinx.coroutines.core)
    testImplementation(libs.kotlinx.coroutines.test)
}
