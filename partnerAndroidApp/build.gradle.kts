import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.composeCompiler)
}

dependencies {
    implementation(projects.partner)
    implementation(libs.androidx.activity.compose)
    implementation(libs.compose.runtime)
    implementation(libs.compose.ui)
}

// The server this build talks to. Debug builds leave it empty: the app then uses the developer's computer (the
// emulator's 10.0.2.2, or localhost on a phone after `adb reverse tcp:8080 tcp:8080`). Release builds have no default:
// give an HTTPS address with -Pmaidondemand.serverUrl=https://api.example.com or MAIDONDEMAND_SERVER_URL, or the
// build stops (checkReleaseServerUrl).
val releaseServerUrl: Provider<String> = providers.gradleProperty("maidondemand.serverUrl")
    .orElse(providers.environmentVariable("MAIDONDEMAND_SERVER_URL"))
    .orElse("")

// Debug builds show the developer tools (server switch, component catalogue, pretend update, photo library) unless
// built with -Pmaid.developerTools=false, as for recording the walkthrough (maestro/run-walkthrough.sh). Release
// builds never show them.
val developerTools: Provider<String> = providers.gradleProperty("maid.developerTools").orElse("true")

android {
    namespace = "com.maidondemand.partner.android"
    compileSdk {
        version = release(libs.versions.android.compileSdk.get().toInt()) {
            minorApiLevel = libs.versions.android.compileSdkMinor.get().toInt()
        }
    }

    defaultConfig {
        applicationId = "com.maidondemand.partner"
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        versionCode = 1
        versionName = "1.0"
    }
    packaging {
        resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    }
    buildFeatures { buildConfig = true }
    buildTypes {
        getByName("debug") {
            buildConfigField("String", "SERVER_URL", "\"\"")
            val tools = developerTools.get().trim()
            if (tools != "true" && tools != "false") throw GradleException("maid.developerTools must be true or false, not \"$tools\"")
            buildConfigField("boolean", "DEVELOPER_TOOLS", tools)
        }
        getByName("release") {
            // R8: shrinks, optimises and obfuscates the code, then drops resources nothing uses. The libraries bring
            // their own keep rules (kotlinx.serialization, Ktor, coroutines, Compose, Coil, Media3); ours are in
            // proguard-rules.pro.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            buildConfigField("String", "SERVER_URL", "\"${releaseServerUrl.get().trim()}\"")
            buildConfigField("boolean", "DEVELOPER_TOOLS", "false")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

kotlin {
    compilerOptions { jvmTarget = JvmTarget.JVM_11 }
}

// One command to build, install and open the app on the connected device or running emulator:
//   ./gradlew runPartnerAndroid
val adbExecutable = androidComponents.sdkComponents.adb
tasks.register<Exec>("runPartnerAndroid") {
    group = "application"
    description = "Builds and installs the debug partner app on the connected device/emulator, then launches it."
    dependsOn("installDebug")
    executable(adbExecutable.get().asFile.absolutePath)
    args("shell", "am", "start", "-W", "-n", "com.maidondemand.partner/com.maidondemand.partner.android.MainActivity")
}

// A release build without a real server address would ship pointing nowhere: refuse to build it.
val checkReleaseServerUrl by tasks.registering {
    group = "verification"
    description = "Fails unless the release server address (maidondemand.serverUrl) is an HTTPS URL."
    val url = releaseServerUrl
    doLast {
        val value = url.get().trim()
        if (!Regex("https://[A-Za-z0-9.-]+(:[0-9]+)?(/[A-Za-z0-9._~/-]*)?").matches(value)) {
            throw GradleException(
                "The partner app's release build needs its server address: add -Pmaidondemand.serverUrl=https://… " +
                    "(or set MAIDONDEMAND_SERVER_URL). Got: '" + value + "'",
            )
        }
    }
}
tasks.matching { it.name == "preReleaseBuild" || it.name == "generateReleaseBuildConfig" }.configureEach {
    dependsOn(checkReleaseServerUrl)
}
