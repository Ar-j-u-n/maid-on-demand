import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidMultiplatformLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

// The design system shared by the customer app and the partner app: tokens, glass surfaces and every
// reusable component. It knows nothing about bookings; screens pass it plain values.
kotlin {
    iosArm64()
    iosSimulatorArm64()
    jvm()
    // The admin portal runs in the browser (Kotlin/Wasm).
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs { browser() }

    androidLibrary {
        namespace = "com.maidondemand.design"
        compileSdk {
            version = release(libs.versions.android.compileSdk.get().toInt()) {
                minorApiLevel = libs.versions.android.compileSdkMinor.get().toInt()
            }
        }
        minSdk = libs.versions.android.minSdk.get().toInt()
        compilerOptions { jvmTarget = JvmTarget.JVM_11 }
        // Packages the Compose resources (the Lexend font and the photos) into the apps.
        androidResources { enable = true }
    }

    sourceSets {
        commonMain.dependencies {
            api(libs.compose.runtime)
            api(libs.compose.foundation)
            api(libs.compose.material3)
            api(libs.compose.material.icons.core)
            api(libs.compose.ui)
            // System back inside a page of steps (StepPager), on every platform.
            implementation(libs.compose.ui.backhandler)
            // Fonts and photos ship with the design system (composeResources), so every client gets them.
            api(libs.compose.components.resources)
            implementation(libs.haze.glass)
            implementation(libs.androidx.lifecycle.runtimeCompose)
            // Photos and map tiles from the server.
            implementation(libs.coil.compose)
            implementation(libs.coil.network.ktor3)
            implementation(libs.ktor.client.core)
        }
        androidMain.dependencies {
            // The phone's own numbers at sign-in (Phone Number Hint). No sign-in with Google is used.
            implementation(libs.play.services.auth)
            implementation(libs.androidx.activity.compose)
            implementation(libs.media3.exoplayer)
            implementation(libs.media3.ui)
            implementation(libs.ktor.client.okhttp)
        }
        jvmMain.dependencies { implementation(libs.ktor.client.okhttp) }
        iosMain.dependencies { implementation(libs.ktor.client.darwin) }
        wasmJsMain.dependencies { implementation(libs.ktor.client.js) }
    }
}

compose.resources {
    publicResClass = true
    packageOfResClass = "com.maidondemand.design.resources"
}
