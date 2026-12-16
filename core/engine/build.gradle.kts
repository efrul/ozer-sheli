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

// PlanTest checks that schemas/ozer-plan.schema.json accepts the plans the engine writes.
tasks.test {
    val schemas = rootDir.resolve("schemas")
    inputs.dir(schemas).withPropertyName("schemas").withPathSensitivity(PathSensitivity.RELATIVE)
    systemProperty("ozer.schemas", schemas.absolutePath)
}
