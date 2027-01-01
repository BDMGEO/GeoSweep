package com.geoauto.app.policy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import java.io.StringReader
import java.util.concurrent.ConcurrentHashMap
import javax.xml.parsers.DocumentBuilderFactory
import org.xml.sax.InputSource

/**
 * Executable architecture, security, packaging, and scope contracts replacing
 * repetitive prose rules in AGENTS.md and .agents/02..06.
 */
class RepoPolicyContractTest {

    companion object {
        private val repoRoot: File by lazy {
            val cwd = File(System.getProperty("user.dir") ?: ".").canonicalFile
            generateSequence(cwd) { it.parentFile }
                .firstOrNull { File(it, "settings.gradle.kts").isFile && File(it, "app/build.gradle.kts").isFile }
                ?: error("Could not locate repository root from $cwd")
        }

        private val fileContentsCache = ConcurrentHashMap<String, String>()

        private val mainKtSourceFiles: List<Pair<String, String>> by lazy {
            listOf("app/src/main/java", "core/src/main/java")
                .map { File(repoRoot, it) }
                .filter { it.isDirectory }
                .flatMap { mainDir ->
                    mainDir.walkTopDown()
                        .filter { it.isFile && it.extension == "kt" }
                        .toList()
                }
                .map { file ->
                    val relPath = file.relativeTo(repoRoot).invariantSeparatorsPath
                    val content = fileContentsCache.computeIfAbsent(relPath) {
                        file.readText(Charsets.UTF_8)
                    }
                    relPath to content
                }
        }

        private fun readRepoFile(relativePath: String): String {
            return fileContentsCache.computeIfAbsent(relativePath) { key ->
                val file = File(repoRoot, key)
                assertTrue("Missing expected repo file: $key", file.isFile)
                file.readText(Charsets.UTF_8)
            }
        }
    }

    private fun parseXml(relativePath: String): Element {
        val xmlText = readRepoFile(relativePath)
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
        }
        return factory.newDocumentBuilder().parse(InputSource(StringReader(xmlText))).documentElement
    }

    @Test
    fun mainNetworkSecurityConfigAllowsCleartextOnlyForNumericLoopback() {
        val root = parseXml("app/src/main/res/xml/network_security_config.xml")

        val baseConfigs = root.getElementsByTagName("base-config")
        assertEquals("Expected exactly one <base-config>", 1, baseConfigs.length)
        val baseConfig = baseConfigs.item(0) as Element
        assertEquals("false", baseConfig.getAttribute("cleartextTrafficPermitted"))

        val certs = baseConfig.getElementsByTagName("certificates")
        for (i in 0 until certs.length) {
            val src = (certs.item(i) as Element).getAttribute("src")
            assertFalse("main network_security_config.xml must not trust user CAs", src == "user")
        }

        val domains = root.getElementsByTagName("domain")
        val domainValues = mutableListOf<String>()
        for (i in 0 until domains.length) {
            val el = domains.item(i) as Element
            assertEquals(
                "Scoped cleartext domain '${el.textContent.trim()}' must set includeSubdomains=\"false\"",
                "false",
                el.getAttribute("includeSubdomains")
            )
            domainValues += el.textContent.trim()
        }
        assertEquals("main network_security_config.xml must allow cleartext only for 127.0.0.1", listOf("127.0.0.1"), domainValues)
    }

    @Test
    fun debugNetworkSecurityConfigSetsIncludeSubdomainsFalse() {
        val root = parseXml("app/src/debug/res/xml/network_security_config.xml")
        val baseConfig = root.getElementsByTagName("base-config").item(0) as Element
        assertEquals("false", baseConfig.getAttribute("cleartextTrafficPermitted"))

        val domains = root.getElementsByTagName("domain")
        val domainValues = mutableListOf<String>()
        for (i in 0 until domains.length) {
            val el = domains.item(i) as Element
            assertEquals(
                "debug cleartext domain '${el.textContent.trim()}' must set includeSubdomains=\"false\"",
                "false",
                el.getAttribute("includeSubdomains")
            )
            domainValues += el.textContent.trim()
        }
        assertTrue(domainValues.contains("127.0.0.1"))
        assertTrue(domainValues.contains("10.0.2.2"))
    }

    @Test
    fun backupAndDataExtractionRulesExcludeSensitiveAndBulkPaths() {
        val requiredExclusions = setOf(
            "file:drive_tracks/",
            "file:widget_frames/",
            "sharedpref:geoauto_drive_track_prefs.xml",
            "sharedpref:geosweep_last_location.xml",
            "sharedpref:geoauto_boot_health.xml",
            "sharedpref:ogc_credentials.xml",
            "file:datastore/ogc_map_configuration.preferences_pb",
            "file:datastore/geoauto_widget_viewport.preferences_pb",
            "database:mbgl-offline.db",
            "file:basemaps/",
            "root:cache/"
        )

        fun collectExclusions(parent: Element): Set<String> {
            val nodes = parent.getElementsByTagName("exclude")
            return buildSet {
                for (i in 0 until nodes.length) {
                    val el = nodes.item(i) as Element
                    add("${el.getAttribute("domain")}:${el.getAttribute("path")}")
                }
            }
        }

        val backupRules = collectExclusions(parseXml("app/src/main/res/xml/backup_rules.xml"))
        assertTrue(
            "backup_rules.xml missing exclusions: ${requiredExclusions - backupRules}",
            backupRules.containsAll(requiredExclusions)
        )

        val extractionRoot = parseXml("app/src/main/res/xml/data_extraction_rules.xml")
        val cloudBackup = extractionRoot.getElementsByTagName("cloud-backup").item(0) as Element
        val deviceTransfer = extractionRoot.getElementsByTagName("device-transfer").item(0) as Element

        val cloudExclusions = collectExclusions(cloudBackup)
        val transferExclusions = collectExclusions(deviceTransfer)
        assertTrue(
            "data_extraction_rules.xml <cloud-backup> missing exclusions: ${requiredExclusions - cloudExclusions}",
            cloudExclusions.containsAll(requiredExclusions)
        )
        assertTrue(
            "data_extraction_rules.xml <device-transfer> missing exclusions: ${requiredExclusions - transferExclusions}",
            transferExclusions.containsAll(requiredExclusions)
        )
    }

    @Test
    fun androidManifestEnforcesPrivacyApi36AndAutoContracts() {
        val manifestText = readRepoFile("app/src/main/AndroidManifest.xml")
        assertFalse(
            "Manifest must never request ACCESS_BACKGROUND_LOCATION",
            manifestText.contains("ACCESS_BACKGROUND_LOCATION")
        )
        assertTrue(
            "Manifest must enable predictive back (android:enableOnBackInvokedCallback=\"true\")",
            manifestText.contains("android:enableOnBackInvokedCallback=\"true\"")
        )
        assertTrue(
            "Manifest must declare RUN_USER_INITIATED_JOBS for API 34+ offline downloads",
            manifestText.contains("android.permission.RUN_USER_INITIATED_JOBS")
        )
        assertTrue(
            "Manifest must declare androidx.car.app.category.WEATHER",
            manifestText.contains("androidx.car.app.category.WEATHER")
        )

        val root = parseXml("app/src/main/AndroidManifest.xml")
        val androidNs = "http://schemas.android.com/apk/res/android"

        val metaNodes = root.getElementsByTagName("meta-data")
        var minCarApiLevel: String? = null
        for (i in 0 until metaNodes.length) {
            val el = metaNodes.item(i) as Element
            if (el.getAttributeNS(androidNs, "name") == "androidx.car.app.minCarApiLevel") {
                minCarApiLevel = el.getAttributeNS(androidNs, "value")
            }
        }
        assertEquals("7", minCarApiLevel)

        val activityNodes = root.getElementsByTagName("activity")
        var mainActivityFound = false
        for (i in 0 until activityNodes.length) {
            val el = activityNodes.item(i) as Element
            if (el.getAttributeNS(androidNs, "name") == ".ui.MainActivity") {
                mainActivityFound = true
                assertEquals("true", el.getAttributeNS(androidNs, "resizeableActivity"))
            }
        }
        assertTrue("MainActivity not found in AndroidManifest.xml", mainActivityFound)

        val serviceNodes = root.getElementsByTagName("service")
        var locationServiceChecked = false
        var carServiceChecked = false
        for (i in 0 until serviceNodes.length) {
            val el = serviceNodes.item(i) as Element
            when (el.getAttributeNS(androidNs, "name")) {
                ".location.LocationForegroundService" -> {
                    locationServiceChecked = true
                    assertEquals("false", el.getAttributeNS(androidNs, "exported"))
                    assertEquals("location", el.getAttributeNS(androidNs, "foregroundServiceType"))
                }
                ".car.GeoCarAppService" -> {
                    carServiceChecked = true
                    assertEquals("true", el.getAttributeNS(androidNs, "exported"))
                }
            }
        }
        assertTrue("LocationForegroundService missing from AndroidManifest.xml", locationServiceChecked)
        assertTrue("GeoCarAppService missing from AndroidManifest.xml", carServiceChecked)
    }

    @Test
    fun appBuildGradleEnforcesSdkSigning16KbAndZeroTrackerDependencies() {
        val gradle = readRepoFile("app/build.gradle.kts")
        val requiredSnippets = listOf(
            "minorApiLevel = 2",
            "version = release(37)",
            "targetSdk = 36",
            "minSdk = 26",
            "applicationId = \"app.geosweep\"",
            "useLegacyPackaging = false",
            "enableV3Signing = true",
            "isDebuggable = false",
            "isMinifyEnabled = true",
            "isShrinkResources = true",
            "buildConfigField(\"boolean\", \"ENFORCE_CAR_PARK_GATE\", \"true\")",
            "buildConfigField(\"boolean\", \"ENFORCE_CAR_PARK_GATE\", \"false\")",
            "implementation(libs.maplibre)",
            "implementation(libs.carApp)",
            "implementation(libs.carProjected)",
            "includeInApk = false",
            "includeInBundle = false"
        )
        requiredSnippets.forEach { snippet ->
            assertTrue("app/build.gradle.kts missing required contract: $snippet", gradle.contains(snippet))
        }

        val catalog = readRepoFile("gradle/libs.versions.toml")
        assertTrue(catalog.contains("maplibre = \"org.maplibre.gl:android-sdk:13.9.0\""))
        assertTrue(catalog.contains("carApp = \"androidx.car.app:app:1.8.0\""))
        assertTrue(catalog.contains("carProjected = \"androidx.car.app:app-projected:1.8.0\""))
        val forbiddenSnippets = listOf(
            "com.google.firebase",
            "play-services-ads",
            "com.facebook.android",
            "io.sentry",
            "com.bugsnag",
            "androidx.security:security-crypto",
            "org.maplibre.gl:android-sdk:11.5.2",
            "androidx.car.app:app:1.4.0"
        )
        forbiddenSnippets.forEach { snippet ->
            assertFalse("Forbidden dependency: $snippet", gradle.contains(snippet) || catalog.contains(snippet))
        }
    }

    @Test
    fun proguardRulesKeepCoreRuntimesAndStripDebugLogging() {
        val proguard = readRepoFile("app/proguard-rules.pro")
        assertTrue(proguard.contains("org.maplibre.android.**"))
        assertTrue(proguard.contains("androidx.car.app.CarAppService"))
        assertTrue(proguard.contains("androidx.glance.appwidget.GlanceAppWidget"))
        assertTrue(proguard.contains("-assumenosideeffects class android.util.Log"))
        assertTrue(proguard.contains("public static int d(...);"))
        assertTrue(proguard.contains("public static int v(...);"))
    }

    @Test
    fun defaultOgcCatalogIsUtf8WithoutBomAndUsesJsonFormat() {
        val file = File(repoRoot, "app/src/main/assets/default_ogc_catalog.json")
        assertTrue("Missing default_ogc_catalog.json", file.isFile)
        val bytes = file.readBytes()
        val hasBom = bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() &&
            bytes[2] == 0xBF.toByte()
        assertFalse("default_ogc_catalog.json must be UTF-8 without BOM", hasBom)
        val text = String(bytes, Charsets.UTF_8)
        assertFalse("default_ogc_catalog.json must not request f=covjson", text.contains("f=covjson"))
        assertFalse("default_ogc_catalog.json must not reference undeployed edr.geosweep.app", text.contains("edr.geosweep.app"))
        assertTrue("default_ogc_catalog.json must start with '{'", text.trimStart().startsWith("{"))
    }

    @Test
    fun mainSourceCodePreservesSecurityAndLifecycleInvariants() {
        val ktFiles = mainKtSourceFiles
        assertTrue("Expected Kotlin source files under app/src/main/java", ktFiles.isNotEmpty())

        val forbiddenPatterns = listOf(
            "EncryptedSharedPreferences",
            "f=covjson",
            "KEYCODE_BACK",
            "override fun onBackPressed("
        )
        ktFiles.forEach { (relPath, content) ->
            forbiddenPatterns.forEach { pattern ->
                assertFalse(
                    "$relPath must not contain forbidden pattern: $pattern",
                    content.contains(pattern)
                )
            }
            if (relPath != "app/src/main/java/com/geoauto/app/car/CarHostValidators.kt") {
                assertFalse(
                    "$relPath must not reference ALLOW_ALL_HOSTS_VALIDATOR outside CarHostValidators.kt",
                    content.contains("ALLOW_ALL_HOSTS_VALIDATOR")
                )
            }
            if (relPath != "app/src/main/java/com/geoauto/app/data/EdrEndpointResolverAndFallback.kt") {
                assertFalse(
                    "$relPath must not reference demo.pygeoapi.io outside EdrEndpointResolverAndFallback.kt",
                    content.contains("demo.pygeoapi.io")
                )
            }
        }

        val carHostValidators = readRepoFile("app/src/main/java/com/geoauto/app/car/CarHostValidators.kt")
        assertTrue(carHostValidators.contains("FLAG_DEBUGGABLE"))
        assertTrue(carHostValidators.contains("hosts_allowlist_sample"))

        val appClass = readRepoFile("app/src/main/java/com/geoauto/app/GeoAutoApplication.kt")
        val mapLibreIdx = appClass.indexOf("MapLibre.getInstance(this)")
        val httpIdx = appClass.indexOf("HttpRequestUtil.setOkHttpClient(")
        assertTrue("GeoAutoApplication must call MapLibre.getInstance(this)", mapLibreIdx >= 0)
        assertTrue("GeoAutoApplication must call HttpRequestUtil.setOkHttpClient(...)", httpIdx >= 0)
        assertTrue(
            "MapLibre.getInstance(this) must precede HttpRequestUtil.setOkHttpClient(...) in GeoAutoApplication",
            mapLibreIdx < httpIdx
        )

        val ringBuilder = readRepoFile("core/src/main/java/com/geoauto/app/map/RangeRingGeometryBuilder.kt")
        assertTrue(
            "RangeRingGeometryBuilder must use AntimeridianRingSplitter",
            ringBuilder.contains("AntimeridianRingSplitter")
        )
    }

    @Test
    fun uiSourcesNeverNestSubcomposeLayoutInsideIntrinsicSize() {
        val subcomposeCallRegex = Regex("""\b(BoxWithConstraints|SubcomposeLayout|LazyColumn|LazyRow|LazyVerticalGrid|LazyHorizontalGrid|TabRow|ScrollableTabRow)\s*\(""")
        val intrinsicSizeRegex = Regex("""\bIntrinsicSize\.(Min|Max)\b""")

        val violations = mutableListOf<String>()
        mainKtSourceFiles
            .filter { (relPath, _) -> relPath.startsWith("app/src/main/java/com/geoauto/app/ui/") }
            .forEach { (relPath, content) ->
                val matches = intrinsicSizeRegex.findAll(content).toList()
                for (match in matches) {
                    // Walk forward from the IntrinsicSize call to the end of its enclosing modifier/composable body `{ ... }`.
                    val openBraceIdx = content.indexOf('{', startIndex = match.range.last)
                    if (openBraceIdx < 0) continue
                    var depth = 0
                    var closeBraceIdx = openBraceIdx
                    for (i in openBraceIdx until content.length) {
                        when (content[i]) {
                            '{' -> depth++
                            '}' -> {
                                depth--
                                if (depth == 0) {
                                    closeBraceIdx = i
                                    break
                                }
                            }
                        }
                    }
                    if (closeBraceIdx <= openBraceIdx) continue
                    val body = content.substring(openBraceIdx, closeBraceIdx + 1)
                    val nested = subcomposeCallRegex.find(body)
                    if (nested != null) {
                        val line = content.substring(0, match.range.first).count { it == '\n' } + 1
                        violations += "$relPath:$line nests ${nested.groupValues[1]} inside ${match.value}"
                    }
                }
            }

        assertTrue(
            "SubcomposeLayout-backed composables must never be nested inside IntrinsicSize.Min/Max:\n" +
                violations.joinToString("\n"),
            violations.isEmpty()
        )
    }

    @Test
    fun carWidgetAndStalePolicyInvariantsHold() {
        fun stripComments(source: String): String = source
            .replace(Regex("""/\*.*?\*/""", setOf(RegexOption.DOT_MATCHES_ALL)), "")
            .replace(Regex("""//[^\n]*"""), "")

        val widgetWorker = stripComments(readRepoFile("app/src/main/java/com/geoauto/app/widget/WidgetSnapshotWorker.kt"))
        assertFalse(
            "WidgetSnapshotWorker must never call setForeground()",
            widgetWorker.contains("setForeground(")
        )
        assertFalse(
            "WidgetSnapshotWorker must never call startForegroundService()",
            widgetWorker.contains("startForegroundService(")
        )

        val forbiddenCarSymbols = listOf(
            "NavigationTemplate",
            "NavigationManager",
            "RoutingInfo",
            "navigation.model.Step"
        )
        mainKtSourceFiles
            .filter { (relPath, _) -> relPath.startsWith("app/src/main/java/com/geoauto/app/car/") }
            .forEach { (relPath, rawContent) ->
                val code = stripComments(rawContent)
                forbiddenCarSymbols.forEach { symbol ->
                    assertFalse(
                        "$relPath must not use $symbol (Passive Coexistence contract)",
                        code.contains(symbol)
                    )
                }
            }

        val carRenderer = stripComments(readRepoFile("app/src/main/java/com/geoauto/app/car/CarMapRenderer.kt"))
        assertTrue(
            "CarMapRenderer must throttle under THERMAL_STATUS_SEVERE",
            carRenderer.contains("THERMAL_STATUS_SEVERE")
        )

        val stalePolicy = readRepoFile("core/src/main/java/com/geoauto/app/temporal/StaleDataPolicy.kt")
        assertTrue(
            "StaleDataPolicy.DEFAULT_THRESHOLD must remain Duration.ofMinutes(10)",
            stalePolicy.contains("Duration.ofMinutes(10)")
        )
    }
}
