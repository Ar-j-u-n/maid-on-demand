import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidMultiplatformLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.kotlinxSerialization)
    alias(libs.plugins.kover)
}

// The built-in backend: the maid-booking server's customer API, in process, so the customer app works with no server
// (a reviewer's build, a demo, a flight). It answers through the same interfaces as the HTTP clients, with the
// developer menu's latency and failures. The server's content (words, catalogue, help, photos) is a snapshot in
// composeResources/files, refreshed from ../maid-booking by syncServerContent whenever that folder is there.
kotlin {
    iosArm64()
    iosSimulatorArm64()
    jvm()
    // Only so the tests of :core, which also build for the browser, can use it.
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs { browser() }

    androidLibrary {
        namespace = "com.maidondemand.builtin"
        compileSdk {
            version = release(libs.versions.android.compileSdk.get().toInt()) {
                minorApiLevel = libs.versions.android.compileSdkMinor.get().toInt()
            }
        }
        minSdk = libs.versions.android.minSdk.get().toInt()
        compilerOptions { jvmTarget = JvmTarget.JVM_11 }
        // Packages the content snapshot and photos (composeResources/files) into the app.
        androidResources { enable = true }
    }

    compilerOptions {
        optIn.addAll("kotlin.time.ExperimentalTime", "kotlin.uuid.ExperimentalUuidApi", "kotlinx.coroutines.ExperimentalCoroutinesApi")
    }

    sourceSets {
        commonMain.dependencies {
            api(project(":core"))
            implementation(libs.compose.runtime)
            implementation(libs.compose.components.resources)
            implementation(libs.kotlinx.serialization.json)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}

compose.resources {
    packageOfResClass = "com.maidondemand.builtin.resources"
}

// One source of truth: the server's own files. The snapshot here is what a build without ../maid-booking (a project
// unzipped on its own) ships; with the server next to it, every build first copies the server's current files in.
val serverResources = rootProject.layout.projectDirectory.dir("../maid-booking/src/main/resources")
val snapshot = layout.projectDirectory.dir("src/commonMain/composeResources/files")
val syncServerContent by tasks.registering(Sync::class) {
    group = "build"
    description = "Copies the maid-booking server's words, catalogue, help and photos into the built-in backend's snapshot."
    val server = serverResources.asFile
    onlyIf("../maid-booking is next to this project") { server.isDirectory }
    from(serverResources.dir("content")) {
        // Laid out as on the server: content/catalogue.json, content/help.json, content/copy/customer.en.json.
        include("catalogue.json", "help.json", "copy/customer.en.json")
        into("content")
    }
    from(serverResources.dir("static/media")) { into("media") }
    includeEmptyDirs = false
    into(snapshot)
}
// Every task that reads composeResources (prepare, copy, convert, generate accessors) runs after the copy.
tasks.matching { it.name != "syncServerContent" && it.name.contains("Resource") }.configureEach {
    dependsOn(syncServerContent)
}

// The contract tests (src/jvmTest/.../contract) run against the built-in backend always, and against a maid-booking
// server too when MAID_CONTRACT_SERVER names one (scripts/contract-test.sh). The address is an input, so a cached
// result of a run without a server never stands in for one with it; skipped tests are listed so a skip is seen.
tasks.named<Test>("jvmTest") {
    val contractServer = providers.environmentVariable("MAID_CONTRACT_SERVER").orElse("")
    inputs.property("contractServer", contractServer)
    testLogging { events("skipped", "failed") }
    doFirst {
        if (contractServer.get().isBlank()) {
            logger.lifecycle("Contract tests against a real server are skipped: set MAID_CONTRACT_SERVER or run scripts/contract-test.sh.")
        }
    }
}
