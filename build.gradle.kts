plugins {
    alias(libs.plugins.androidApplication) apply false
    alias(libs.plugins.androidMultiplatformLibrary) apply false
    alias(libs.plugins.composeCompiler) apply false
    alias(libs.plugins.composeMultiplatform) apply false
    alias(libs.plugins.kotlinMultiplatform) apply false
    alias(libs.plugins.kotlinxSerialization) apply false
    alias(libs.plugins.kover)
}

// Test coverage of the JVM unit tests, merged across the modules that have them (see README):
//   ./gradlew koverHtmlReport  - runs the tests, report at build/reports/kover/html/index.html
//   ./gradlew koverLog         - the totals in the console
dependencies {
    listOf(":core", ":builtin", ":shared", ":partner", ":admin").forEach { kover(project(it)) }
}

kover {
    reports {
        filters {
            excludes {
                // Generated code: Compose resource accessors, lambdas the Compose compiler hoists, build constants.
                packages("*.generated.resources")
                classes("*ComposableSingletons*", "*.BuildBackend*")
            }
        }
    }
}

// Shortcuts (see README):
//   ./gradlew unitTests   - every unit test on the JVM (fast)
//   ./gradlew runAndroid  - build, install and launch on a connected device/emulator
//   ./gradlew runIos      - build and launch on an iOS simulator (macOS with Xcode)
//   ./gradlew runPartnerAndroid / runPartnerIos - the same for the partner app
//   ./gradlew runAdmin    - build the admin portal and serve it from ../maid-booking at localhost:8080/admin/
tasks.register("unitTests") {
    group = "verification"
    description = "Runs the core, built-in backend, customer-app, partner-app and admin-portal unit tests on the JVM."
    dependsOn(":core:jvmTest", ":builtin:jvmTest", ":shared:jvmTest", ":partner:jvmTest", ":admin:jvmTest")
}

tasks.register("runAndroid") {
    group = "application"
    description = "Builds, installs and launches the Android app."
    dependsOn(":androidApp:runAndroid")
}

tasks.register("runPartnerAndroid") {
    group = "application"
    description = "Builds, installs and launches the partner Android app."
    dependsOn(":partnerAndroidApp:runPartnerAndroid")
}

tasks.register<Exec>("runPartnerIos") {
    group = "application"
    description = "Builds the partner iOS app with xcodebuild and launches it on an iPhone simulator."
    workingDir = rootDir
    commandLine("bash", "scripts/run-ios.sh", "partner")
}

tasks.register<Exec>("runIos") {
    group = "application"
    description = "Builds the iOS app with xcodebuild and launches it on an iPhone simulator."
    workingDir = rootDir
    commandLine("bash", "scripts/run-ios.sh")
}

tasks.register<Exec>("runAdmin") {
    group = "application"
    description = "Builds the admin portal and serves it from the maid-booking server at http://localhost:8080/admin/."
    workingDir = rootDir
    commandLine("bash", "scripts/run-admin.sh")
}
