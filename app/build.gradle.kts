import java.io.StringReader
import java.util.Properties

buildscript {
    if (providers.gradleProperty("guardDependencies").orNull == "true") {
        repositories { mavenCentral() }
        dependencies { classpath(libs.dependencyGuard) }
    }
    if (providers.gradleProperty("visualTests").orNull == "true") {
        repositories { gradlePluginPortal(); google(); mavenCentral() }
        dependencies {
            classpath(libs.roborazziPlugin)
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
        // API 36 is required by RepoPolicyContractTest until API 37 compatibility testing.
        //noinspection OldTargetApi
        targetSdk = 36
        versionCode = 10102
        versionName = "1.1.2"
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
    val composeBom = platform(libs.composeBom)
    implementation(composeBom)
    implementation(libs.composeUi)
    implementation(libs.material3)
    implementation(libs.toolingPreview)
    implementation(libs.activityCompose)
    implementation(libs.lifecycleRuntime)
    implementation(libs.lifecycleCompose)
    implementation(libs.lifecycleViewmodel)

    // Home-screen widget
    implementation(libs.glanceWidget)
    implementation(libs.workRuntime)
    implementation(libs.datastorePreferences)

    // MapLibre Native for Android
    implementation(libs.maplibre)

    // Android for Cars App Library (Android Auto)
    implementation(libs.carApp)
    implementation(libs.carProjected)

    // Location & Networking
    implementation(libs.okhttp)
    implementation(libs.timber)
    implementation(libs.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.json)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.mockwebserver)
    testImplementation(libs.glanceTesting)
    testImplementation(composeBom)
    testImplementation(libs.composeTest)
    if (visualTests) {
        testImplementation(libs.roborazziCore)
        testImplementation(libs.roborazziCompose)
    }
    androidTestImplementation(libs.androidJunit)
    androidTestImplementation(composeBom)
    androidTestImplementation(libs.composeTest)
    debugImplementation(libs.composeManifest)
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
