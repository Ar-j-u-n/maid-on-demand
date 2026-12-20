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

// designsystem: tokens, surfaces and reusable components shared by the apps and the admin portal.
// core:      domain + data. No UI, no Android/iOS APIs beyond a key-value store.
// builtin:   the built-in backend: the server's customer API in process, so the customer app runs with no server.
// shared:    Compose Multiplatform UI, navigation and ViewModels; builds the iOS framework "Shared".
// androidApp: thin Android entry point (Application + Activity).
// partner:   the partner app for professionals (Compose Multiplatform); builds the iOS framework "Partner".
// partnerAndroidApp: thin Android entry point of the partner app.
// admin:     the admin portal for the operations team, in the browser (Kotlin/Wasm).
include(":core")
include(":builtin")
include(":testing") // the names tests use for the built-in backend; test source sets only
include(":designsystem")
include(":shared")
include(":androidApp")
include(":partner")
include(":partnerAndroidApp")
include(":admin")
