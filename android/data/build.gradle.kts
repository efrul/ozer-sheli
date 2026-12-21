import com.android.build.api.variant.HasUnitTest

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

// Room (notes, reminders, lists, history) and DataStore preferences. Spec: docs/architecture.md §5.
android {
    namespace = "io.github.efrul.ozersheli.data"
    // The Compose 1.13 / AndroidX libraries in the catalog need compileSdk 37.1 (their AAR metadata says so).
    // targetSdk, and so runtime behavior, stays at 36.
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        minSdk = 26
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.systemProperty("user.timezone", "Asia/Jerusalem")
            it.jvmArgs("-Duser.timezone=Asia/Jerusalem", "-Dfile.encoding=UTF-8")
            // Every test by name in the CI log, so a migration test that ran (or did not) can be seen there.
            it.testLogging { events("passed", "skipped", "failed") }
        }
    }
}

room {
    schemaDirectory("$projectDir/schemas")
}

// The Room plugin puts the schemas in the instrumented-test assets only; MigrationTest runs on Robolectric.
androidComponents {
    onVariants { variant ->
        (variant as? HasUnitTest)?.unitTest?.sources?.assets?.addStaticSourceDirectory("schemas")
    }
}

dependencies {
    api(libs.androidx.room.runtime)
    api(libs.androidx.datastore.preferences)
    api(libs.kotlinx.coroutines.core)
    implementation(libs.androidx.room.ktx)
    // The targets of personal actions are JSON (data/action/PersonalActions.kt); only the JsonElement API, no plugin.
    implementation(libs.kotlinx.serialization.json)
    ksp(libs.androidx.room.compiler)

    testImplementation(libs.junit4)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    // MigrationTestHelper; the Room plugin adds schemas/ to the test assets.
    testImplementation(libs.androidx.room.testing)
}
