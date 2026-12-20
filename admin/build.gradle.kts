plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.kover)
}

// The admin portal for the operations team: Compose Multiplatform in the browser (Kotlin/Wasm), on the same
// core and design system as the two phone apps. The maid-booking server serves the built files at /admin/
// (see scripts/admin.sh), so the portal calls the API on its own origin.
kotlin {
    // JVM target only for running the portal's state-holder tests on the host.
    jvm()

    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs {
        outputModuleName.set("admin")
        browser {
            commonWebpackConfig { outputFileName = "admin.js" }
        }
        binaries.executable()
    }

    compilerOptions {
        optIn.addAll("kotlin.time.ExperimentalTime")
    }

    sourceSets {
        commonMain.dependencies {
            implementation(projects.core)
            implementation(projects.designsystem)
            implementation(libs.androidx.lifecycle.runtimeCompose)
        }
        wasmJsMain.dependencies {
            // kotlinx-datetime in the browser reads time zones (Asia/Kolkata) from js-joda's database.
            implementation(npm("@js-joda/timezone", "2.22.0"))
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}
