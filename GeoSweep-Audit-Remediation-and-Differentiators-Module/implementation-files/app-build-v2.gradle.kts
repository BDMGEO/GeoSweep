/**
 * ==============================================================================
 * GeoSweep (app.geosweep) — App Module Gradle Configuration
 * ==============================================================================
 * AGENT NOTES & CRITICAL DECISIONS:
 * 1. API 36 Alignment: compileSdk = 36 & targetSdk = 36 meet Google Play's 2026
 *    Android 16 target requirement while minSdk = 26 covers legacy devices.
 *    (Note: Android Auto host projection requires Android 11+ / API 30 on phone.)
 * 2. BuildConfig Enabled: AGP 8+ disables BuildConfig generation by default.
 *    We explicitly enable `buildConfig = true` because GeoCarAppService.kt uses
 *    `BuildConfig.DEBUG` to gate `HostValidator.ALLOW_ALL_HOSTS_VALIDATOR`.
 * 3. Side-by-Side Dev/Release Installs: The `debug` buildType appends `.debug`
 *    to applicationId and sets app_name = "GeoSweep Dev". This lets you keep a
 *    stable release build with offline maps & saved servers on your S22 Ultra or
 *    Pixel while actively sideloading debug builds from VS Code / Android Studio.
 * 4. MapLibre Native 11.8.0: Required for native `pmtiles://` protocol support.
 * ==============================================================================
 */
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "app.geosweep"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.geosweep"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildFeatures {
        compose = true
        // REQUIRED for BuildConfig.DEBUG gating in GeoCarAppService.kt
        buildConfig = true
    }

    buildTypes {
        debug {
            // Side-by-side install: app.geosweep.debug ("GeoSweep Dev")
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            resValue("string", "app_name", "GeoSweep Dev")
        }
        release {
            // Enable R8 shrinking & resource stripping; keep proguard-rules.pro in sync
            isMinifyEnabled = true
            isShrinkResources = true
            resValue("string", "app_name", "GeoSweep")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    // --- Jetpack Compose & Lifecycle ---
    val composeBom = platform("androidx.compose:compose-bom:2025.05.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.0")

    // --- MapLibre Native 11.8.0 (Native pmtiles:// + Raster/Vector/GeoJSON) ---
    implementation("org.maplibre.gl:android-sdk:11.8.0")

    // --- Android for Cars App Library (Android Auto Projected ONLY for v1.0) ---
    implementation("androidx.car.app:app:1.4.0")
    implementation("androidx.car.app:app-projected:1.4.0")

    // --- Location, Networking, Serialization & Encrypted Keystore ---
    implementation("com.google.android.gms:play-services-location:21.3.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")

    // --- Deterministic JVM Unit Testing (Zero Network / Emulator Required) ---
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
}
