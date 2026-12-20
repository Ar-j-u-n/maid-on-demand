import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidMultiplatformLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.kotlinxSerialization)
    alias(libs.plugins.kover)
}

// The partner app for professionals: Compose Multiplatform UI on the same core and design system as
// the customer app. Builds the iOS framework "Partner".
kotlin {
    listOf(iosArm64(), iosSimulatorArm64()).forEach { iosTarget ->
        iosTarget.binaries.framework {
            baseName = "Partner"
            isStatic = true
        }
    }

    // JVM target only for running ViewModel tests on the host.
    jvm()

    androidLibrary {
        namespace = "com.maidondemand.partner"
        compileSdk {
            version = release(libs.versions.android.compileSdk.get().toInt()) {
                minorApiLevel = libs.versions.android.compileSdkMinor.get().toInt()
            }
        }
        minSdk = libs.versions.android.minSdk.get().toInt()
        compilerOptions { jvmTarget = JvmTarget.JVM_11 }
        androidResources { enable = true }
    }

    compilerOptions {
        optIn.addAll("kotlin.time.ExperimentalTime")
    }

    sourceSets {
        commonMain.dependencies {
            api(projects.core)
            implementation(projects.designsystem)
            implementation(libs.compose.components.resources)
            implementation(libs.androidx.lifecycle.runtimeCompose)
            implementation(libs.androidx.lifecycle.viewmodel)
            implementation(libs.androidx.lifecycle.viewmodelCompose)
            implementation(libs.navigation.compose)
            implementation(libs.kotlinx.serialization.json)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
        }
        // The journey UI tests: the real screens on the desktop JVM, no device. The customer's booking comes from the
        // built-in backend (test only: the partner app itself never ships it).
        jvmTest.dependencies {
            implementation(projects.builtin)
            implementation(libs.compose.uiTest)
        }
    }
}

compose.resources {
    packageOfResClass = "com.maidondemand.partner.resources"
}
