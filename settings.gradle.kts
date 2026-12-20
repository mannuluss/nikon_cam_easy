pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
    // Versions declared here so they only resolve when a module applies them
    // (lets :ptp build in sandboxes that can't reach Google's Maven).
    plugins {
        id("com.android.application") version "8.7.3"
        id("org.jetbrains.kotlin.android") version "2.1.0"
        id("org.jetbrains.kotlin.jvm") version "2.1.0"
        id("org.jetbrains.kotlin.plugin.compose") version "2.1.0"
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "NikonCamEasy"

// Pure-Kotlin PTP/IP engine (no Android deps) — compiles anywhere.
include(":ptp")

// The Android app needs the Android SDK; only include it when one is available
// (GitHub Actions). Locally (cloud sandbox without SDK) use :ptp-cli + tools/mock_camera.py.
val hasAndroidSdk = System.getenv("ANDROID_HOME") != null ||
    System.getenv("ANDROID_SDK_ROOT") != null ||
    file("local.properties").exists()
if (hasAndroidSdk) include(":app") else include(":ptp-cli")
