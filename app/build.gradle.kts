import java.io.StringReader
import java.util.Properties

buildscript {
    if (providers.gradleProperty("guardDependencies").orNull == "true") {
        repositories { mavenCentral() }
        dependencies { classpath("com.dropbox.dependency-guard:dependency-guard:0.5.0") }
    }
    if (providers.gradleProperty("visualTests").orNull == "true") {
        repositories { gradlePluginPortal(); google(); mavenCentral() }
        dependencies {
            classpath("io.github.takahirom.roborazzi:io.github.takahirom.roborazzi.gradle.plugin:1.84.0")
        }
    }
}

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    jacoco
}

val visualTests = providers.gradleProperty("visualTests").orNull == "true"
if (visualTests) apply(plugin = "io.github.takahirom.roborazzi")
if (providers.gradleProperty("guardDependencies").orNull == "true") {
    apply(plugin = "com.dropbox.dependency-guard")
    apply(from = rootProject.file("gradle/dependency-guard.gradle"))
}

val keystorePropertiesFile = rootProject.layout.projectDirectory.file("keystore.properties")
val keystorePropertiesText = providers.fileContents(keystorePropertiesFile).asText.orNull
val keystoreProperties = Properties().apply {
    if (!keystorePropertiesText.isNullOrEmpty()) {
        StringReader(keystorePropertiesText).use(::load)
    }
}

fun releaseSigningValue(propertyKey: String, envKey: String): String =
    keystoreProperties.getProperty(propertyKey)?.trim().orEmpty()
        .ifEmpty { providers.environmentVariable(envKey).orElse("").get().trim() }

val releaseStoreFile = releaseSigningValue("storeFile", "GEOSWEEP_STORE_FILE")
val releaseStorePassword = releaseSigningValue("storePassword", "GEOSWEEP_STORE_PASSWORD")
val releaseKeyAlias = releaseSigningValue("keyAlias", "GEOSWEEP_KEY_ALIAS")
val releaseKeyPassword = releaseSigningValue("keyPassword", "GEOSWEEP_KEY_PASSWORD")
val hasReleaseSigning = listOf(
    releaseStoreFile,
    releaseStorePassword,
    releaseKeyAlias,
    releaseKeyPassword
).all { it.isNotEmpty() }

val catalogPubKeyHex = providers.gradleProperty("GEOSWEEP_CATALOG_PUBKEY_HEX")
    .orElse(providers.environmentVariable("GEOSWEEP_CATALOG_PUBKEY_HEX"))
    .orElse("")
    .get()
    .trim()
require(catalogPubKeyHex.isEmpty() || catalogPubKeyHex.matches(Regex("^[0-9a-fA-F]{64}$"))) {
    "GEOSWEEP_CATALOG_PUBKEY_HEX must be empty or a 64-character hex string."
}

android {
    namespace = "com.geoauto.app"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    defaultConfig {
        applicationId = "app.geosweep"
        minSdk = 26
        targetSdk = 36
        versionCode = 10101
        versionName = "1.1.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "CATALOG_ED25519_PUBKEY_HEX", "\"$catalogPubKeyHex\"")
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    flavorDimensions += "distribution"
    productFlavors {
        create("play") {
            dimension = "distribution"
            // Google Play Store compliant: enforces park-only radar animation gate
            buildConfigField("boolean", "ENFORCE_CAR_PARK_GATE", "true")
        }
        create("sideload") {
            dimension = "distribution"
            // Personal/sideload APK: allows continuous 6-hour radar loop while driving
            buildConfigField("boolean", "ENFORCE_CAR_PARK_GATE", "false")
        }
    }

    if (hasReleaseSigning) {
        signingConfigs {
            create("release") {
                storeFile = rootProject.file(releaseStoreFile)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        getByName("debug") {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            enableUnitTestCoverage = true
        }
        getByName("release") {
            isDebuggable = false
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        if (providers.gradleProperty("benchmarks").orNull == "true") {
            create("benchmark") {
                initWith(getByName("release"))
                signingConfig = signingConfigs.getByName("debug")
                matchingFallbacks += "release"
                applicationIdSuffix = ".benchmark"
            }
        }
    }

    androidResources { noCompress += "pmtiles" }

    packaging {
        jniLibs {
            useLegacyPackaging = false
        }
    }

    lint {
        abortOnError = true
        warningsAsErrors = false
        checkReleaseBuilds = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }
    if (visualTests) sourceSets.getByName("test").kotlin.directories += "src/visual/java"
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":core")) {
        // Android supplies org.json. Local JVM tests use JSON-java below.
        exclude(group = "org.json", module = "json")
    }
    val composeBom = platform("androidx.compose:compose-bom:2026.12.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")

    // Home-screen widget
    implementation("androidx.glance:glance-appwidget:1.1.1")
    implementation("androidx.work:work-runtime-ktx:2.12.0")
    implementation("androidx.datastore:datastore-preferences:1.1.1")

    // MapLibre Native for Android
    implementation("org.maplibre.gl:android-sdk:13.8.1")

    // Android for Cars App Library (Android Auto)
    implementation("androidx.car.app:app:1.7.0")
    implementation("androidx.car.app:app-projected:1.7.0")

    // Location & Networking
    implementation(libs.okhttp)
    implementation(libs.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.json)
    testImplementation(libs.coroutines.test)
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("com.squareup.okhttp3:mockwebserver3:5.5.1")
    testImplementation("androidx.glance:glance-appwidget-testing:1.1.1")
    testImplementation(composeBom)
    testImplementation("androidx.compose.ui:ui-test-junit4")
    if (visualTests) {
        testImplementation("io.github.takahirom.roborazzi:roborazzi:1.84.0")
        testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.84.0")
    }
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation(composeBom)
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

// Keep single fork per Test task: suite only runs ~3-5s total, so multi-forking
// multiplies cold JVM/OkHttp/JCE init overhead and saturates CPU across variants.
// OfflineStyleFileServer tests use OS-assigned ephemeral ports (port = 0), so no mustRunAfter is needed.
tasks.withType<Test>().configureEach {
    if (visualTests) {
        filter.includeTestsMatching("com.geoauto.app.ui.map.MainMapHudVisualTest")
        extensions.configure<org.gradle.testing.jacoco.plugins.JacocoTaskExtension> {
            isEnabled = false
        }
    } else {
        extensions.configure<org.gradle.testing.jacoco.plugins.JacocoTaskExtension> {
            isIncludeNoLocationClasses = true
            excludes = listOf("jdk.internal.*")
        }
    }
    jvmArgs("-XX:TieredStopAtLevel=1")
    maxParallelForks = 1
}

val jacocoClassExcludes = listOf(
    "**/R.class",
    "**/R$*.class",
    "**/BuildConfig.*",
    "**/Manifest*.*",
    "**/*Test*.*",
)

listOf("Play", "Sideload").forEach { flavor ->
    val flavorLower = flavor.lowercase()
    val testTaskName = "test${flavor}DebugUnitTest"
    tasks.register<org.gradle.testing.jacoco.tasks.JacocoReport>("jacoco${flavor}DebugReport") {
        group = "verification"
        description = "Generates JaCoCo XML and HTML unit-test coverage for ${flavorLower}Debug."
        mustRunAfter(testTaskName)

        executionData.from(
            layout.buildDirectory.file("outputs/unit_test_code_coverage/${flavorLower}DebugUnitTest/$testTaskName.exec")
        )
        sourceDirectories.from(files("src/main/java"))
        classDirectories.from(
            fileTree(layout.buildDirectory.dir("intermediates/built_in_kotlinc/${flavorLower}Debug/compile${flavor}DebugKotlin/classes")) {
                exclude(jacocoClassExcludes)
            },
            fileTree(layout.buildDirectory.dir("intermediates/javac/${flavorLower}Debug/compile${flavor}DebugJavaWithJavac/classes")) {
                exclude(jacocoClassExcludes)
            },
        )
        reports {
            xml.required.set(true)
            xml.outputLocation.set(layout.buildDirectory.file("reports/jacoco/jacoco${flavor}DebugReport/jacoco${flavor}DebugReport.xml"))
            html.required.set(true)
            html.outputLocation.set(layout.buildDirectory.dir("reports/jacoco/jacoco${flavor}DebugReport/html"))
            csv.required.set(false)
        }
    }
}
