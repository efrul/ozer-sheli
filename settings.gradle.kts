pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "ozer-sheli"

// Pure Kotlin/JVM core (ADR-0003). Keep docs/PROJECT_MAP.md in sync with this list.
include(":core:nlu", ":core:skills", ":core:engine", ":core:builtins", ":core:zim")
include(":tools:cli")
// Android
include(":android:designsystem", ":android:data", ":android:widgets", ":android:app")
