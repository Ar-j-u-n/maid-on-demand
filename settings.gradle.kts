rootProject.name = "maid-on-demand"
enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

pluginManagement {
    repositories {
        google {
            mavenContent {
                includeGroupAndSubgroups("androidx")
                includeGroupAndSubgroups("com.android")
                includeGroupAndSubgroups("com.google")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        google {
            mavenContent {
                includeGroupAndSubgroups("androidx")
                includeGroupAndSubgroups("com.android")
                includeGroupAndSubgroups("com.google")
            }
        }
        mavenCentral()
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

// core:      domain + data + fake backend. No UI, no Android/iOS APIs beyond a key-value store.
// shared:    Compose Multiplatform UI, navigation and ViewModels; builds the iOS framework "Shared".
// androidApp: thin Android entry point (Application + Activity).
include(":core")
include(":shared")
include(":androidApp")
