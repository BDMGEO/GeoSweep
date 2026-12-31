package com.geoauto.app.data

import android.Manifest
import android.app.Application
import android.content.Context
import androidx.lifecycle.SavedStateHandle
import com.geoauto.app.catalog.CatalogLayer
import com.geoauto.app.catalog.CatalogLayerMapper
import com.geoauto.app.catalog.CatalogRateLimitPolicy
import com.geoauto.app.catalog.CatalogRepository
import com.geoauto.app.catalog.CatalogSignatureVerifier
import com.geoauto.app.catalog.CatalogSource
import com.geoauto.app.catalog.Ed25519CatalogSignatureVerifier
import com.geoauto.app.catalog.OgcCatalogParser
import com.geoauto.app.config.GeoSweepPreferencesStore
import com.geoauto.app.config.MeasurementSystem
import com.geoauto.app.config.NexradHistoryWindow
import com.geoauto.app.config.OgcMapConfiguration
import com.geoauto.app.config.OgcMapConfigurationCodec
import com.geoauto.app.config.PortableConfig
import com.geoauto.app.config.PortableConfigCodec
import com.geoauto.app.config.PortableLayerPreset
import com.geoauto.app.config.PortableOgcEndpoint
import com.geoauto.app.config.UnitPreference
import com.geoauto.app.data.network.OgcCollection
import com.geoauto.app.data.network.OgcCollectionLink
import com.geoauto.app.diagnostics.BootHealthStore
import com.geoauto.app.diagnostics.CrashLoopSafeModeGuard
import com.geoauto.app.diagnostics.SharedPreferencesBootHealthStore
import com.geoauto.app.map.RadarColorMode
import com.geoauto.app.networking.IemRequestPacer
import com.geoauto.app.networking.SafeRedirectAndSizeInterceptor
import com.geoauto.app.networking.SixHourImageryCachePolicy
import com.geoauto.app.networking.SixHourImageryRequestInterceptor
import com.geoauto.app.networking.SixHourImageryResponseInterceptor
import com.geoauto.app.networking.TileReuseInterceptor
import com.geoauto.app.networking.TileTraffic
import com.geoauto.app.offline.CachePolicy
import com.geoauto.app.offline.MapLayerConfig
import com.geoauto.app.offline.MapLayerType
import com.geoauto.app.offline.VectorStyleLayerType
import com.geoauto.app.ogc.FairUseBackoffInterceptor
import com.geoauto.app.ui.DeepLinkParser
import com.geoauto.app.ui.FtueEffect
import com.geoauto.app.ui.FtueStep
import com.geoauto.app.ui.GeoSweepFtueGate
import com.geoauto.app.ui.LocationResolution
import com.geoauto.app.ui.MainViewModel
import com.geoauto.app.ui.NotificationPrompt
import com.geoauto.app.ui.credentialOriginForEndpoint
import com.geoauto.app.ui.hasConfiguredOgcService
import com.geoauto.app.ui.inferTileTemplate
import com.geoauto.app.ui.isAllowedCleartextHost
import com.geoauto.app.ui.theme.ThemeMode
import com.geoauto.app.ui.validateEndpoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import okhttp3.Cache
import okhttp3.CacheControl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.BufferedSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.net.InetAddress
import java.net.ServerSocket
import java.security.KeyPairGenerator
import java.security.Signature
import java.time.Instant
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class RemainingCoreAndAppEdgeCasesTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun sampleCatalogJson(
        schemaVersion: Int = 2,
        minSupportedAppVersion: String? = "1.0.0",
        basemapAttribution: String = "OpenFreeMap",
        layerAttribution: String = "NOAA",
        edrAttribution: String = "NOAA"
    ): String {
        val minField = minSupportedAppVersion?.let { "\"minSupportedAppVersion\":\"$it\"," }.orEmpty()
        return """
            {
              "schemaVersion": $schemaVersion,
              "catalogVersion": "2026.12",
              "generatedAtUtc": "2026-12-05T00:00:00Z",
              $minField
              "defaultViewport": { "lat": 39.0, "lon": -75.5, "zoom": 8.0 },
              "basemaps": [
                {
                  "id": "dark",
                  "title": "Dark",
                  "theme": "dark",
                  "styleUrl": "https://tiles.openfreemap.org/styles/dark",
                  "attribution": "$basemapAttribution",
                  "offlineCacheable": true
                }
              ],
              "layers": [
                {
                  "id": "radar",
                  "title": "Radar",
                  "protocol": "ogc-tiles",
                  "tileUrlTemplate": "https://ogc.example.test/tiles/{z}/{y}/{x}.png",
                  "tileMatrixSet": "WebMercatorQuad",
                  "tileIndexOrder": "ZYX",
                  "temporalCadenceMinutes": 5,
                  "maxPlaybackHours": 6,
                  "defaultOpacity": 0.75,
                  "enabledByDefault": true,
                  "offlineCacheable": false,
                  "attribution": "$layerAttribution",
                  "legend": { "unit": "dBZ", "stops": [ { "value": 20.0, "color": "#00ff00" } ] },
                  "rateLimitPolicy": { "maxRequestsPerSecond": 4, "concurrencyCap": 2 }
                }
              ],
              "edrEndpoints": [
                {
                  "id": "nws",
                  "title": "NWS",
                  "baseCollectionUrl": "https://api.weather.gov",
                  "crs": "CRS84",
                  "format": "json",
                  "attribution": "$edrAttribution"
                }
              ]
            }
        """.trimIndent()
    }

    // region Catalog (Verifier, Repository, Parser, Mapper, Models)

    @Test
    fun ed25519CatalogSignatureVerifierCoversApiGateInvalidKeysAndVerification() {
        val kpg = KeyPairGenerator.getInstance("Ed25519")
        val kp = kpg.generateKeyPair()
        val rawPub = kp.public.encoded.takeLast(32).toByteArray()
        val pubHex = rawPub.joinToString("") { "%02x".format(it) }
        val payload = "geosweep-catalog-v2".encodeToByteArray()
        val sigBytes = Signature.getInstance("Ed25519").run {
            initSign(kp.private)
            update(payload)
            sign()
        }
        val sigBase64 = Base64.getEncoder().encodeToString(sigBytes)

        // API < 33 unsupported
        val lowApi = Ed25519CatalogSignatureVerifier(pubHex, apiLevelProvider = { 32 })
        assertFalse(lowApi.isSupported)
        assertTrue(lowApi.unavailableReason!!.contains("API 33"))
        assertFalse(lowApi.verify(payload, sigBase64))

        // Invalid hex key
        val badHex = Ed25519CatalogSignatureVerifier("zzzz", apiLevelProvider = { 35 })
        assertFalse(badHex.isSupported)
        assertTrue(badHex.unavailableReason!!.contains("public key"))
        assertFalse(badHex.verify(payload, sigBase64))
        assertNull(Ed25519CatalogSignatureVerifier.decodeRawEd25519Hex("g".repeat(64)))

        // Valid API & key
        val verifier = Ed25519CatalogSignatureVerifier(pubHex, apiLevelProvider = { 35 })
        assertTrue(verifier.isSupported)
        assertNull(verifier.unavailableReason)
        assertTrue(verifier.verify(payload, sigBase64))
        assertFalse(verifier.verify("tampered".encodeToByteArray(), sigBase64))
        assertFalse(verifier.verify(payload, "   "))
        assertFalse(verifier.verify(payload, "not-valid-base64!!!"))
        assertFalse(verifier.verify(payload, Base64.getEncoder().encodeToString(ByteArray(16))))
    }

    @Test
    fun catalogRepositoryCoversVerifierFallbackEtag304RetryCacheFallbackAndVersionCompare() {
        val bundledJson = sampleCatalogJson(minSupportedAppVersion = "1.0.0")
        val remoteJson = sampleCatalogJson(minSupportedAppVersion = "2.0.0")
        val cacheDir = tempFolder.newFolder("catalog_cache")

        // Version comparison edge cases
        assertFalse(CatalogRepository.isAppUpdateRequired("1.0.1-debug", "1.0.0"))
        assertTrue(CatalogRepository.isAppUpdateRequired("1.0.1", "1.1.0"))
        assertFalse(CatalogRepository.isAppUpdateRequired("1.2", "1.2.0"))
        assertFalse(CatalogRepository.isAppUpdateRequired("bad", "1.0.0"))
        assertFalse(CatalogRepository.isAppUpdateRequired("1.0.0", null))

        // 1. Unsupported verifier -> bundled fallback
        val unsupported = object : CatalogSignatureVerifier {
            override val isSupported = false
            override val unavailableReason = "disabled"
            override fun verify(payloadBytes: ByteArray, signatureBase64: String) = false
        }
        var resolvedCount = 0
        val unsupportedRepo = CatalogRepository(
            httpClient = OkHttpClient(),
            cacheDir = cacheDir,
            signatureVerifier = unsupported,
            readBundledAssetJson = { bundledJson },
            currentAppVersion = "1.0.0",
            onLayersResolved = { resolvedCount += it.size }
        )
        val bundledRes = unsupportedRepo.resolveCatalog()
        assertEquals(CatalogSource.BUNDLED_ASSET_FALLBACK, bundledRes.source)
        assertEquals("CATALOG_VERIFIER_UNAVAILABLE_USED_BUNDLED", bundledRes.diagnosticCode)
        assertEquals(1, resolvedCount)

        // 2. Supported verifier: remote verified with ETag -> 304 cached -> 304 with corrupt cache retries -> remote HTML falls back to cache
        val acceptVerifier = object : CatalogSignatureVerifier {
            override fun verify(payloadBytes: ByteArray, signatureBase64: String) = signatureBase64 == "GOODSIG"
        }
        var mode = "remote_ok_etag"
        val httpCalls = AtomicInteger(0)
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            httpCalls.incrementAndGet()
            val req = chain.request()
            if (req.url.encodedPath.endsWith(".sig")) {
                val sigText = if (mode == "bad_sig") "BADSIG" else "GOODSIG"
                val code = if (mode == "sig_500") 500 else 200
                return@addInterceptor Response.Builder().request(req).protocol(Protocol.HTTP_1_1)
                    .code(code).message("OK").body(sigText.toResponseBody("text/plain".toMediaType())).build()
            }
            when (mode) {
                "remote_ok_etag" -> Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .header("Content-Type", "application/json")
                    .header("ETag", "\"v2\"")
                    .body(remoteJson.toResponseBody("application/json".toMediaType())).build()
                "not_modified_then_ok" -> if (req.header("If-None-Match") != null) {
                    Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(304).message("Not Modified")
                        .body("".toResponseBody("text/plain".toMediaType())).build()
                } else {
                    Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .header("Content-Type", "application/json")
                        .body(remoteJson.toResponseBody("application/json".toMediaType())).build()
                }
                "html_portal" -> Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .header("Content-Type", "text/html")
                    .body("<html>portal</html>".toResponseBody("text/html".toMediaType())).build()
                else -> Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(500).message("Err")
                    .body("err".toResponseBody("text/plain".toMediaType())).build()
            }
        }.build()

        val repo = CatalogRepository(
            httpClient = http,
            cacheDir = cacheDir,
            signatureVerifier = acceptVerifier,
            readBundledAssetJson = { bundledJson },
            currentAppVersion = "1.0.1"
        )

        val remoteRes = repo.resolveCatalog()
        assertEquals(CatalogSource.REMOTE_VERIFIED, remoteRes.source)
        assertTrue(remoteRes.updateRequired)

        // 304 Not Modified returns cached catalog
        mode = "not_modified_then_ok"
        val cached304 = repo.resolveCatalog()
        assertEquals(CatalogSource.LOCAL_CACHE_NOT_MODIFIED, cached304.source)

        // Corrupt cached catalog while keeping ETag -> 304 deletes ETag and retries without If-None-Match (and deletes ETag since no response ETag)
        File(cacheDir, "cached_catalog_v1.json").writeText("{broken")
        val retried = repo.resolveCatalog()
        assertEquals(CatalogSource.REMOTE_VERIFIED, retried.source)
        assertFalse(File(cacheDir, "cached_catalog_v1.etag").exists())

        // Captive portal HTML -> falls back to valid local cache
        mode = "html_portal"
        val cacheFallback = repo.resolveCatalog()
        assertEquals(CatalogSource.LOCAL_CACHE_FALLBACK, cacheFallback.source)

        // Non-HTTPS remote URL with empty cache -> falls back to bundled
        val emptyCacheDir = tempFolder.newFolder("empty_catalog_cache")
        val insecureRepo = CatalogRepository(
            httpClient = http,
            cacheDir = emptyCacheDir,
            signatureVerifier = acceptVerifier,
            readBundledAssetJson = { bundledJson },
            remoteCatalogUrl = "http://insecure.example.test/v1.json",
            remoteSignatureUrl = "http://insecure.example.test/v1.json.sig"
        )
        assertEquals(CatalogSource.BUNDLED_ASSET_FALLBACK, insecureRepo.resolveCatalog().source)
    }

    @Test
    fun catalogParserAndLayerMapperEdgeCases() {
        assertThrows(IllegalArgumentException::class.java) { OgcCatalogParser.parseAndValidate(sampleCatalogJson(schemaVersion = 1)) }
        assertThrows(IllegalArgumentException::class.java) { OgcCatalogParser.parseAndValidate(sampleCatalogJson(basemapAttribution = "  ")) }
        assertThrows(IllegalArgumentException::class.java) { OgcCatalogParser.parseAndValidate(sampleCatalogJson(layerAttribution = "")) }
        assertThrows(IllegalArgumentException::class.java) { OgcCatalogParser.parseAndValidate(sampleCatalogJson(edrAttribution = "")) }

        val doc = OgcCatalogParser.parseAndValidate(sampleCatalogJson())
        assertEquals(1, doc.edrEndpoints.size)
        assertEquals(5, doc.layers.first().temporalCadenceMinutes)
        assertEquals("dBZ", doc.layers.first().legend!!.unit)

        // CatalogLayerMapper edge cases
        val nonZyx = CatalogLayer("id", "Title", "xyz", tileUrlTemplate = "https://t/{z}/{x}/{y}.png", tileIndexOrder = "ZXY", attribution = "A")
        assertNull(CatalogLayerMapper.toMapLayerConfig(nonZyx, emptyList()))

        val noUrl = CatalogLayer("id", "Title", "ogc", attribution = "A")
        assertNull(CatalogLayerMapper.toMapLayerConfig(noUrl, emptyList()))

        val unsafeTms = CatalogLayer("id", "Title", "ogc", baseCollectionUrl = "https://ogc.test/c", tileMatrixSet = "../bad", attribution = "A")
        assertNull(CatalogLayerMapper.toMapLayerConfig(unsafeTms, emptyList()))

        val baseUrlLayer = CatalogLayer(
            id = "bad id!",
            title = "  ",
            protocol = "ogc",
            baseCollectionUrl = "https://ogc.test/collections/radar",
            tileMatrixSet = "WebMercatorQuad",
            offlineCacheable = true,
            defaultOpacity = 1.5f,
            attribution = "NOAA"
        )
        val mapped1 = CatalogLayerMapper.toMapLayerConfig(baseUrlLayer, emptyList())!!
        assertEquals("bad-id-", mapped1.id)
        assertEquals("bad id!", mapped1.name)
        assertEquals(CachePolicy.OFFLINE_CACHEABLE, mapped1.cachePolicy)
        assertEquals(1f, mapped1.opacity, 0f)

        val mapped2 = CatalogLayerMapper.toMapLayerConfig(baseUrlLayer, listOf(mapped1))!!
        assertEquals("bad-id--2", mapped2.id)
    }

    // endregion

    // region Config (PortableConfig, GeoSweepPreferencesStore, OgcMapConfiguration)

    @Test
    fun portableConfigCodecValidationAndRoundTrip() {
        val opaqueUrl = "https://ogc.example.test/v1/abc123def456ghi789jkl012/tiles"
        assertTrue(PortableConfigCodec.requiresPathConfirmation(opaqueUrl))
        assertFalse(PortableConfigCodec.requiresPathConfirmation("https://ogc.example.test/collections/radar"))
        assertTrue(PortableConfigCodec.isLoopbackHost("127.0.0.1", isDebugBuild = false))
        assertTrue(PortableConfigCodec.isLoopbackHost("10.0.2.2", isDebugBuild = true))
        assertFalse(PortableConfigCodec.isLoopbackHost("10.0.2.2", isDebugBuild = false))
        assertFalse(PortableConfigCodec.isLoopbackHost("   ", isDebugBuild = true))

        val cfg = PortableConfig(
            endpoints = listOf(PortableOgcEndpoint("Primary", opaqueUrl, "radar")),
            layerPresets = listOf(PortableLayerPreset("NEXRAD", true, 0.72f)),
            unitPreference = UnitPreference.METRIC
        )
        // Requires confirmation for opaque path segment
        assertThrows(IllegalArgumentException::class.java) { PortableConfigCodec.encode(cfg) }
        val encoded = PortableConfigCodec.encode(cfg, confirmedOpaquePathUrls = setOf(opaqueUrl))
        assertEquals(cfg, PortableConfigCodec.decode(encoded))

        // Decode error paths
        assertThrows(IllegalArgumentException::class.java) { PortableConfigCodec.decode(" ".repeat(PortableConfigCodec.MAX_JSON_LENGTH + 1)) }
        assertThrows(IllegalArgumentException::class.java) { PortableConfigCodec.decode("""{"schemaVersion":1}""") }
        assertThrows(IllegalArgumentException::class.java) {
            PortableConfigCodec.decode("""{"schemaVersion":2,"endpoints":[],"layerPresets":[],"unitPreference":"METRIC"}""")
        }
        assertThrows(IllegalArgumentException::class.java) {
            PortableConfigCodec.decode("""{"schemaVersion":1,"endpoints":[{"name":"a","url":"https://a.test","extra":1}],"layerPresets":[],"unitPreference":"METRIC"}""")
        }
        assertThrows(IllegalArgumentException::class.java) {
            PortableConfigCodec.decode("""{"schemaVersion":1,"endpoints":[],"layerPresets":[{"name":"p","enabled":true,"opacity":1.5}],"unitPreference":"METRIC"}""")
        }
        assertThrows(IllegalArgumentException::class.java) {
            PortableConfigCodec.decode("""{"schemaVersion":1,"endpoints":[],"layerPresets":[],"unitPreference":"KELVIN"}""")
        }
        // Sensitive path marker & query param rejections
        assertThrows(IllegalArgumentException::class.java) {
            PortableConfigCodec.encode(cfg.copy(endpoints = listOf(PortableOgcEndpoint("Bad", "https://a.test/api_key/123"))))
        }
        assertThrows(IllegalArgumentException::class.java) {
            PortableConfigCodec.encode(cfg.copy(endpoints = listOf(PortableOgcEndpoint("Bad", "https://a.test/x?token=1"))))
        }
        assertThrows(IllegalArgumentException::class.java) {
            PortableConfigCodec.encode(cfg.copy(endpoints = listOf(PortableOgcEndpoint("Bad", "http://public.test/x"))))
        }
    }

    @Test
    fun geoSweepPreferencesStoreHandlesMutualExclusionDefaultsAndInvalidValues() {
        val app = RuntimeEnvironment.getApplication()
        val prefs = app.getSharedPreferences(GeoSweepPreferencesStore.PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .clear()
            .putString(GeoSweepPreferencesStore.KEY_THEME_MODE, "BOGUS")
            .putString(GeoSweepPreferencesStore.KEY_UNIT_SYSTEM, "BOGUS")
            .putString(GeoSweepPreferencesStore.KEY_ACTIVE_PLAYBACK_LAYER, "BOGUS")
            .putFloat(GeoSweepPreferencesStore.KEY_NEXRAD_OPACITY, Float.NaN)
            .putStringSet(GeoSweepPreferencesStore.KEY_ACTIVE_TEMPORAL_OVERLAY_IDS, setOf("goes-ir"))
            .putBoolean(GeoSweepPreferencesStore.KEY_NEXRAD_ENABLED, true)
            .commit()

        val store = GeoSweepPreferencesStore(app)
        assertEquals(ThemeMode.AUTO, store.themeMode.value)
        assertEquals(MeasurementSystem.IMPERIAL, store.unitSystem.value)
        assertEquals(GeoSweepPreferencesStore.PLAYBACK_LAYER_RADAR_LIVE, store.activePlaybackLayerName.value)
        assertEquals(GeoSweepPreferencesStore.DEFAULT_NEXRAD_OPACITY, store.nexradOpacity.value, 0f)
        // Startup mutual exclusion forced nexradEnabled = false because temporal overlays were active
        assertFalse(store.nexradEnabled.value)
        assertEquals(setOf("goes-ir"), store.activeTemporalOverlayIds.value)

        // Enabling NEXRAD clears temporal overlays
        store.setNexradEnabled(true)
        assertTrue(store.nexradEnabled.value)
        assertTrue(store.activeTemporalOverlayIds.value.isEmpty())

        // Enabling temporal overlays disables NEXRAD
        store.setActiveTemporalOverlayIds(setOf("clouds"))
        assertFalse(store.nexradEnabled.value)
        assertEquals(setOf("clouds"), store.activeTemporalOverlayIds.value)

        store.setThemeMode(ThemeMode.NIGHT_HUD)
        store.setUnitSystem(MeasurementSystem.METRIC)
        store.setNexradHistoryWindow(NexradHistoryWindow.TWO_HOURS)
        store.setNexradOpacity(2.5f)
        store.setBasemapEnabled(false)
        store.setBasemapOpacity(-1f)
        store.setActivePlaybackLayerName(GeoSweepPreferencesStore.PLAYBACK_LAYER_OBSERVATIONS)
        store.setTemporalOverlayOpacity(Float.POSITIVE_INFINITY)

        assertEquals(ThemeMode.NIGHT_HUD, store.themeMode.value)
        assertEquals(MeasurementSystem.METRIC, store.unitSystem.value)
        assertEquals(NexradHistoryWindow.TWO_HOURS, store.nexradHistoryWindow.value)
        assertEquals(1f, store.nexradOpacity.value, 0f)
        assertFalse(store.basemapEnabled.value)
        assertEquals(0f, store.basemapOpacity.value, 0f)
        assertEquals(GeoSweepPreferencesStore.PLAYBACK_LAYER_OBSERVATIONS, store.activePlaybackLayerName.value)
        assertEquals(GeoSweepPreferencesStore.DEFAULT_TEMPORAL_OVERLAY_OPACITY, store.temporalOverlayOpacity.value, 0f)
    }

    @Test
    fun ogcMapConfigurationCodecRoundTripsAndRejectsSecretsAndInvalidFields() {
        val raster = MapLayerConfig(
            id = "r1",
            name = "Raster",
            urlTemplate = "https://ogc.test/tiles/{z}/{y}/{x}.png",
            type = MapLayerType.RASTER,
            cachePolicy = CachePolicy.OFFLINE_CACHEABLE,
            opacity = 0.8f
        )
        val vector = MapLayerConfig(
            id = "v1",
            name = "Vector",
            urlTemplate = "https://ogc.test/vec/{z}/{y}/{x}.pbf",
            type = MapLayerType.VECTOR,
            sourceLayer = "roads",
            cachePolicy = CachePolicy.REALTIME_NETWORK_ONLY,
            vectorStyleLayerType = VectorStyleLayerType.FILL
        )
        val cfg = OgcMapConfiguration("https://ogc.test", listOf(raster, vector))
        val json = OgcMapConfigurationCodec.encode(cfg)
        assertEquals(cfg, OgcMapConfigurationCodec.decode(json))

        // Inline secret in tile URL rejected on encode & decode
        val secretLayer = raster.copy(urlTemplate = "https://ogc.test/tiles/{z}/{y}/{x}.png?api_key=leak")
        assertThrows(IllegalArgumentException::class.java) {
            OgcMapConfigurationCodec.encode(OgcMapConfiguration("https://ogc.test", listOf(secretLayer)))
        }
        assertThrows(IllegalArgumentException::class.java) {
            OgcMapConfigurationCodec.encode(OgcMapConfiguration("ftp://ogc.test", listOf(raster)))
        }
        assertThrows(IllegalArgumentException::class.java) {
            OgcMapConfigurationCodec.decode("""{"version":2,"endpoint":"https://ogc.test","layers":[]}""")
        }
        assertThrows(IllegalArgumentException::class.java) {
            OgcMapConfigurationCodec.decode("""{"version":1,"endpoint":"https://ogc.test","layers":[{"id":"a"}]}""")
        }
    }

    // endregion

    // region Data (LiveGeoModels, EdrEndpointResolverAndFallback, OgcConfigStore, UsIdentifyBoundary)

    @Test
    fun liveGeoModelsHelpersGnssTrackerStatePropertiesAndLocationStore() {
        assertFalse(shouldRetainPosition(fine = true, hasFix = true, accuracyMeters = null))
        assertTrue(shouldRetainPosition(fine = false, hasFix = false, accuracyMeters = Float.NaN))
        assertTrue(shouldRetainPosition(fine = false, hasFix = false, accuracyMeters = -1f))
        assertTrue(shouldRetainPosition(fine = true, hasFix = true, accuracyMeters = 300f))
        assertFalse(shouldRetainPosition(fine = false, hasFix = true, accuracyMeters = 300f))
        assertFalse(shouldRetainPosition(fine = true, hasFix = false, accuracyMeters = 300f))
        assertFalse(shouldRetainPosition(fine = true, hasFix = true, accuracyMeters = 100f))

        assertTrue(shouldStopForCallbackFailure(5L, 5L))
        assertFalse(shouldStopForCallbackFailure(4L, 5L))

        assertFalse(shouldClearIdentifyingOnFailure(null, 1L, 1L))
        assertFalse(shouldClearIdentifyingOnFailure(CancellationException("cancel"), 1L, 1L))
        assertFalse(shouldClearIdentifyingOnFailure(IOException(), 1L, 2L))
        assertTrue(shouldClearIdentifyingOnFailure(IOException(), 2L, 2L))

        assertFalse(isLocationSampleFresh(0L, 1000L))
        assertFalse(isLocationSampleFresh(1000L, -1L))
        assertTrue(isLocationSampleFresh(10_000L, 25_000L))
        assertFalse(isLocationSampleFresh(10_000L, 45_000L))
        assertFalse(isLocationSampleFresh(15_000L, 10_000L))

        assertFalse(isValidGeoCoordinate(0.0, 0.0))
        assertTrue(isValidGeoCoordinate(40.0, -105.0))
        assertTrue(haversineMeters(40.0, -105.0, 40.0, -104.0) > 80_000.0)

        // hasLocationPermission with Robolectric
        val app = RuntimeEnvironment.getApplication()
        assertFalse(hasLocationPermission(app))
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        assertTrue(hasLocationPermission(app))

        // GnssProfileTracker hysteresis
        val tracker = GnssProfileTracker()
        assertEquals(GnssProfile.DRIVING, tracker.update(0.5f, 1_000L))
        assertEquals(GnssProfile.DRIVING, tracker.update(0.5f, 20_000L))
        assertEquals(GnssProfile.DRIVING, tracker.update(2.0f, 25_000L)) // resets dwell
        assertEquals(GnssProfile.DRIVING, tracker.update(Float.NaN, 30_000L)) // NaN -> 0f starts dwell
        assertEquals(GnssProfile.STATIONARY, tracker.update(0.2f, 60_000L))
        assertEquals(GnssProfile.STATIONARY, tracker.update(1.4f, 65_000L))
        assertEquals(GnssProfile.DRIVING, tracker.update(1.6f, 70_000L))
        tracker.reset()
        assertEquals(GnssProfile.DRIVING, tracker.currentProfile)

        // LiveGeoState computed properties across all sealed variants
        val fallbackState = LiveGeoState()
        assertEquals(0f, fallbackState.bearing, 0f)
        assertEquals(0f, fallbackState.speedMps, 0f)
        assertFalse(fallbackState.hasGpsFix)
        assertFalse(fallbackState.hasCachedLocation)
        assertEquals(0L, fallbackState.lastFixTimestampMs)
        assertFalse(fallbackState.locationStale)
        assertEquals(GnssProfile.DRIVING, fallbackState.gnssProfile)
        assertFalse(fallbackState.isIdentifying)
        assertNull(fallbackState.lastIdentifyCoverage)
        assertNull(fallbackState.lastEdrResult)

        val cachedState = fallbackState.copy(location = LocationState.Cached(39.0, -75.0))
        assertTrue(cachedState.hasCachedLocation)
        assertFalse(cachedState.hasGpsFix)
        assertEquals(0f, cachedState.bearing, 0f)

        val liveState = fallbackState.copy(
            location = LocationState.Live(40.0, -105.0, bearing = 90f, speedMps = 12f, fixTimestampMs = 1234L, gnssProfile = GnssProfile.STATIONARY),
            identify = IdentifyState.Loading(7L, "NOAA", "Loading...")
        )
        assertTrue(liveState.hasGpsFix)
        assertEquals(90f, liveState.bearing, 0f)
        assertEquals(12f, liveState.speedMps, 0f)
        assertEquals(1234L, liveState.lastFixTimestampMs)
        assertEquals(GnssProfile.STATIONARY, liveState.gnssProfile)
        assertTrue(liveState.isIdentifying)
        assertEquals(7L, liveState.identifyRequestId)
        assertEquals("NOAA", liveState.identifyAttribution)
        assertEquals("Loading...", liveState.lastIdentifySummary)
        assertNull(liveState.lastEdrResult)

        val staleState = fallbackState.copy(
            location = LocationState.Stale(40.0, -105.0, bearing = 45f, speedMps = 3f, lastFixTimestampMs = 500L),
            identify = IdentifyState.Succeeded(8L, "NOAA", "20C", null, EdrResult.Success("20C", null, "{}"))
        )
        assertTrue(staleState.locationStale)
        assertEquals(45f, staleState.bearing, 0f)
        assertEquals(3f, staleState.speedMps, 0f)
        assertEquals(500L, staleState.lastFixTimestampMs)
        assertEquals(GnssProfile.DRIVING, staleState.gnssProfile)
        assertTrue(staleState.lastEdrResult is EdrResult.Success)

        val rlState = fallbackState.copy(identify = IdentifyState.RateLimited(9L, null, "429", EdrResult.RateLimited(10, "429")))
        assertTrue(rlState.lastEdrResult is EdrResult.RateLimited)
        val failState = fallbackState.copy(identify = IdentifyState.Failed(10L, null, "err", EdrResult.UpstreamError(500, "err", true)))
        assertTrue(failState.lastEdrResult is EdrResult.UpstreamError)
        val offState = fallbackState.copy(identify = IdentifyState.Offline(11L, null, "off", EdrResult.Offline("off")))
        assertTrue(offState.lastEdrResult is EdrResult.Offline)

        // SharedPreferencesLastKnownLocationStore
        val locStore = SharedPreferencesLastKnownLocationStore(app)
        locStore.clear()
        assertNull(locStore.load())
        locStore.save(39.123456, -75.654321)
        assertEquals(39.123456 to -75.654321, locStore.load())
        locStore.clear()
        assertNull(locStore.load())
    }

    @Test
    fun edrEndpointResolverOgcConfigStoreAndUsBoundaryEdgeCases() {
        assertTrue(EdrEndpointResolverAndFallback.isLegacyBrokenDefault(null))
        assertTrue(EdrEndpointResolverAndFallback.isLegacyBrokenDefault("https://edr.geosweep.app/collections/surface-weather"))
        assertTrue(EdrEndpointResolverAndFallback.isLegacyBrokenDefault("https://demo.pygeoapi.io/master/collections/icoads-sst"))
        assertTrue(EdrEndpointResolverAndFallback.isLegacyBrokenDefault("https://api.weather.gc.ca/collections/weather%3Ardpa%3A10km%3A24f"))
        assertFalse(EdrEndpointResolverAndFallback.isLegacyBrokenDefault("http://edr.geosweep.app/"))
        assertFalse(EdrEndpointResolverAndFallback.isLegacyBrokenDefault("https://custom.edr.test/collections/obs"))

        assertEquals("0.00", EdrEndpointResolverAndFallback.formatGridCoord(-0.0001))
        assertThrows(IllegalArgumentException::class.java) {
            EdrEndpointResolverAndFallback.buildOpenMeteoForecastUrl(200.0, 0.0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            EdrEndpointResolverAndFallback.formatCrs84PointWkt(0.0, 95.0)
        }

        val customPlan = EdrEndpointResolverAndFallback.resolvePlan("https://custom.edr.test/collections/obs", -105.0, 40.0)
        assertEquals(EdrEndpointResolverAndFallback.IdentifyStrategy.CUSTOM_OGC_EDR, customPlan.strategy)
        assertNull(customPlan.fallbackUrl)

        val openMeteoExplicit = EdrEndpointResolverAndFallback.resolvePlan(EdrEndpointResolverAndFallback.OPEN_METEO_BASE_URL, -98.0, 39.0)
        assertEquals(EdrEndpointResolverAndFallback.IdentifyStrategy.OPEN_METEO_DIRECT, openMeteoExplicit.strategy)

        val usPlan = EdrEndpointResolverAndFallback.resolvePlan(null, -98.0, 39.0)
        assertEquals(EdrEndpointResolverAndFallback.IdentifyStrategy.NWS_PRIMARY_THEN_OPEN_METEO, usPlan.strategy)
        assertNotNull(usPlan.fallbackUrl)

        val globalPlan = EdrEndpointResolverAndFallback.resolvePlan(null, -0.1, 51.5)
        assertEquals(EdrEndpointResolverAndFallback.IdentifyStrategy.OPEN_METEO_DIRECT, globalPlan.strategy)

        assertTrue(EdrEndpointResolverAndFallback.mapHttpFailure(404) is EdrEndpointResolverAndFallback.SafeIdentifyOutcome.OutOfCoverage)
        val rlWithSec = EdrEndpointResolverAndFallback.mapHttpFailure(429, 30L) as EdrEndpointResolverAndFallback.SafeIdentifyOutcome.UpstreamError
        assertTrue(rlWithSec.userMessage.contains("30s"))
        val rlNoSec = EdrEndpointResolverAndFallback.mapHttpFailure(503, null) as EdrEndpointResolverAndFallback.SafeIdentifyOutcome.UpstreamError
        assertTrue(rlNoSec.userMessage.contains("busy"))
        val badReq = EdrEndpointResolverAndFallback.mapHttpFailure(400) as EdrEndpointResolverAndFallback.SafeIdentifyOutcome.UpstreamError
        assertEquals(400, badReq.httpCode)
        val err500 = EdrEndpointResolverAndFallback.mapHttpFailure(500) as EdrEndpointResolverAndFallback.SafeIdentifyOutcome.UpstreamError
        assertTrue(err500.userMessage.contains("HTTP 500"))
        val okOutcome = EdrEndpointResolverAndFallback.SafeIdentifyOutcome.Success("NWS", listOf("72 F"), "2026-12-05T12:00:00Z")
        assertEquals("NWS", okOutcome.sourceLabel)

        // OgcConfigStore
        val store = OgcConfigStore()
        assertThrows(IllegalArgumentException::class.java) { store.configureEdrEndpoint(" ", "c") }
        assertThrows(IllegalArgumentException::class.java) { store.configureEdrEndpoint("https://a.test", " ") }
        assertThrows(IllegalArgumentException::class.java) { store.configureOgcLayers(" ", emptyList()) }
        store.configureEdrEndpoint(" https://edr.test ", " surf ")
        assertEquals("https://edr.test", store.state.value.edrBaseUrl)
        assertEquals("surf", store.state.value.edrCollectionId)
        store.configureOgcLayers("https://ogc.test", emptyList())
        assertEquals("https://ogc.test", store.state.value.ogcBaseUrl)
        store.reset()
        assertEquals(DEFAULT_OGC_BASE_URL, store.state.value.ogcBaseUrl)

        // UsIdentifyBoundary
        assertFalse(UsIdentifyBoundary.contains(Double.NaN, -98.0))
        assertFalse(UsIdentifyBoundary.contains(95.0, -98.0))
        assertTrue(UsIdentifyBoundary.contains(39.0, -98.0))
        assertFalse(UsIdentifyBoundary.contains(51.5, -0.1))
    }

    // endregion

    // region Diagnostics (CrashLoopSafeModeGuard)

    @Test
    fun crashLoopSafeModeGuardAndBootHealthStoreEdgeCases() {
        assertEquals(listOf(100L, 200L), SharedPreferencesBootHealthStore.parseTimestamps("100, -5, bad, 200, "))
        val app = RuntimeEnvironment.getApplication()
        val prefsStore = SharedPreferencesBootHealthStore(app)
        prefsStore.saveFailureTimestamps(listOf(10L, 20L))
        assertEquals(listOf(10L, 20L), prefsStore.loadFailureTimestamps())

        var stored = listOf<Long>()
        val memStore = object : BootHealthStore {
            override fun loadFailureTimestamps() = stored
            override fun saveFailureTimestamps(timestamps: List<Long>) { stored = timestamps }
        }
        var now = 100_000L
        val guard = CrashLoopSafeModeGuard(memStore, clock = { now }, threshold = 3, windowMs = 10_000L)
        assertFalse(guard.onAppStart())
        now += 1_000L
        assertFalse(guard.onAppStart())
        // Wall clock rollback resets cleanly
        now = 50_000L
        assertFalse(guard.onAppStart())
        assertEquals(listOf(50_000L), stored)
        // Old timestamp pruned when outside window
        now = 70_000L
        assertFalse(guard.onAppStart())
        now += 1_000L
        assertFalse(guard.onAppStart())
        now += 1_000L
        assertTrue(guard.onAppStart())
        guard.markBootHealthy()
        assertTrue(stored.isEmpty())
    }

    // endregion

    // region Networking (TileReuse, SixHourImageryCache, IemRequestPacer, SafeRedirectAndSize)

    @Test
    fun tileTrafficTileReuseSixHourPolicyPacerAndSafeRedirectEdgeCases() {
        // 1. TileTraffic all branches + summary()
        val traffic = TileTraffic()
        val req = Request.Builder().url("https://tiles.example.test/5/1/2.png").build()
        val local429 = Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(429).message("cool")
            .header(FairUseBackoffInterceptor.HEADER_LOCAL_COOLDOWN, "local")
            .body("".toResponseBody()).build()
        val upstream429 = Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(429).message("rl")
            .body("".toResponseBody()).build()
        val err500 = Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(500).message("err")
            .body("".toResponseBody()).build()
        val reval304 = Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(304).message("nm")
            .body("".toResponseBody()).build()
        val ok200 = Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("ok")
            .body("".toResponseBody()).build()
        val onlyCachedReq = req.newBuilder().cacheControl(CacheControl.FORCE_CACHE).build()
        val miss504 = Response.Builder().request(onlyCachedReq).protocol(Protocol.HTTP_1_1).code(504).message("miss")
            .body("".toResponseBody()).build()

        traffic.record(req, null, canceled = true)
        traffic.record(req, null)
        traffic.record(req, local429)
        traffic.record(req, upstream429)
        traffic.record(onlyCachedReq, miss504)
        traffic.record(req, reval304)
        traffic.record(req, err500)
        traffic.record(req, ok200)
        traffic.record(req, ok200) // repeat download
        val snap = traffic.state.value
        assertEquals(9, snap.requests)
        assertEquals(8, snap.repeatRequests)
        assertEquals(1, snap.canceled)
        assertEquals(2, snap.errors)
        assertEquals(1, snap.blocked)
        assertEquals(1, snap.rateLimited)
        assertEquals(1, snap.cacheOnlyMisses)
        assertEquals(1, snap.revalidated)
        assertEquals(2, snap.downloads)
        assertEquals(1, snap.repeats)
        assertTrue(snap.summary().contains("Tile requests this session 9"))
        traffic.reset()
        assertEquals(0, traffic.state.value.requests)

        // 2. SixHourImageryCachePolicy + Request/Response interceptors
        val fixedNow = Instant.parse("2026-12-05T18:00:00Z")
        val policy = SixHourImageryCachePolicy { fixedNow }
        assertTrue(policy.isExcludedRequest(Request.Builder().url("https://a.test/5/1/2.png").post("".toRequestBody()).build()))
        assertTrue(policy.isExcludedRequest(Request.Builder().url("https://127.0.0.1/5/1/2.png").build()))
        assertTrue(policy.isExcludedRequest(Request.Builder().url("https://a.test/collections/c/position").build()))
        assertTrue(policy.isExcludedRequest(Request.Builder().url("https://a.test/ogc_catalog.json").build()))
        assertTrue(policy.isExcludedRequest(Request.Builder().url("https://a.test/fonts/sans.pbf").build()))
        assertTrue(policy.isExcludedRequest(Request.Builder().url("https://a.test/sprite@2x.png").build()))
        assertTrue(policy.isActiveImageryTileRequest(Request.Builder().url("https://a.test/custom").header("X-GeoAuto-Layer-Id", "temporal-1").build()))
        assertFalse(policy.isActiveImageryTileRequest(Request.Builder().url("https://a.test/tiles/meta.json").build()))

        assertEquals(
            Instant.parse("2026-12-05T16:00:00Z"),
            SixHourImageryCachePolicy.extractFrameTimestamp("https://a.test/tile?datetime=2026-12-05T18:00:00%2B02:00".toHttpUrl())
        )
        assertNull(SixHourImageryCachePolicy.extractFrameTimestamp("https://a.test/tile?TIME=invalid".toHttpUrl()))

        val tileReq = Request.Builder().url("https://a.test/tiles/5/1/2.png").build()
        val privateResp = Response.Builder().request(tileReq).protocol(Protocol.HTTP_1_1).code(200).message("OK")
            .header("Content-Type", "image/png").header("Cache-Control", "private, max-age=60").body("x".toResponseBody()).build()
        assertNull(policy.computeRetentionTtlSeconds(tileReq, privateResp))

        val setCookieResp = Response.Builder().request(tileReq).protocol(Protocol.HTTP_1_1).code(200).message("OK")
            .header("Content-Type", "image/png").header("Set-Cookie", "id=1").body("x".toResponseBody()).build()
        assertNull(policy.computeRetentionTtlSeconds(tileReq, setCookieResp))

        // SixHourImageryRequestInterceptor & ResponseInterceptor
        var observedCacheControl: String? = null
        val sixHourClient = OkHttpClient.Builder()
            .addInterceptor(SixHourImageryRequestInterceptor())
            .addInterceptor(SixHourImageryResponseInterceptor(policy))
            .addInterceptor { chain ->
                observedCacheControl = chain.request().header("Cache-Control")
                val r = chain.request()
                when (r.url.encodedPath) {
                    "/tiles/private.png" -> Response.Builder().request(r).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .header("Content-Type", "image/png").header("Cache-Control", "private").body("x".toResponseBody()).build()
                    "/tiles/exact.png" -> Response.Builder().request(r).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .header("Content-Type", "image/png").header("Cache-Control", "public, max-age=300").body("x".toResponseBody()).build()
                    else -> Response.Builder().request(r).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .header("Content-Type", "image/png").header("Pragma", "no-cache")
                        .header("Cache-Control", "public, max-age=999999, must-revalidate").body("x".toResponseBody()).build()
                }
            }
            .build()

        sixHourClient.newCall(
            Request.Builder().url("https://a.test/tiles/private.png")
                .header(SixHourImageryCachePolicy.HEADER_FORCE_REFRESH, "true").build()
        ).execute().use { resp ->
            assertEquals("no-cache", observedCacheControl)
        }
        sixHourClient.newCall(
            Request.Builder().url("https://a.test/tiles/exact.png")
                .header(SixHourImageryCachePolicy.HEADER_FORCE_REFRESH, "false").build()
        ).execute().use { resp ->
            assertNull(observedCacheControl)
            assertNotNull(resp.header("Expires"))
        }
        sixHourClient.newCall(Request.Builder().url("https://a.test/tiles/capped.png").build()).execute().use { resp ->
            assertEquals("no-cache", resp.header("Pragma"))
            assertTrue(resp.header("Cache-Control")!!.contains("max-age=999999"))
            assertTrue(resp.header("Cache-Control")!!.contains("must-revalidate"))
        }

        // 3. IemRequestPacer configure, cancellation, and interrupt handling
        var fakeNano = 0L
        val pacer = IemRequestPacer { fakeNano }
        pacer.configure(
            listOf(
                CatalogLayer(
                    id = "iem",
                    title = "IEM",
                    protocol = "wms",
                    tileUrlTemplate = DefaultEndpoints.IEM_RADAR_WMS_ENDPOINT,
                    attribution = "IEM",
                    rateLimitPolicy = CatalogRateLimitPolicy(maxRequestsPerSecond = 2, concurrencyCap = 1)
                )
            )
        )
        val iemReq = Request.Builder().url(DefaultEndpoints.IEM_RADAR_METADATA).build()
        val nonIemReq = Request.Builder().url("https://other.example.test/tile").build()
        assertTrue(pacer.applies(iemReq))
        assertFalse(pacer.applies(nonIemReq))
        assertEquals("pass", pacer.runPaced(nonIemReq, { false }) { "pass" })
        assertThrows(IOException::class.java) { pacer.runPaced(iemReq, { true }) { "never" } }

        // Interrupted thread waiting on pacer throws InterruptedIOException and preserves interrupt status
        pacer.runPaced(iemReq, { false }) { "first" } // sets lastStart = 0L
        Thread.currentThread().interrupt()
        try {
            assertThrows(InterruptedIOException::class.java) {
                pacer.runPaced(iemReq, { false }) { "second" }
            }
            assertTrue(Thread.interrupted()) // clears interrupt flag
        } finally {
            Thread.interrupted()
        }

        // 4. TileReuseInterceptor: non-imagery passthrough, oversized network body rejected, concurrent coalescing
        val reuseTraffic = TileTraffic()
        val backoff = FairUseBackoffInterceptor()
        val reuseInterceptor = TileReuseInterceptor(policy, reuseTraffic, backoff, IemRequestPacer { 1_000_000_000L })
        val oversizedClient = OkHttpClient.Builder()
            .addInterceptor(reuseInterceptor)
            .addInterceptor { chain ->
                val big = object : ResponseBody() {
                    override fun contentType() = "image/png".toMediaType()
                    override fun contentLength() = -1L
                    override fun source(): BufferedSource =
                        Buffer().write(ByteArray(SafeRedirectAndSizeInterceptor.MAX_TILE_RESPONSE_BYTES.toInt() + 10))
                }
                val netResp = Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").build()
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .networkResponse(netResp).body(big).build()
            }
            .build()
        assertThrows(IOException::class.java) {
            oversizedClient.newCall(Request.Builder().url("https://tiles.example.test/5/1/2.png").build()).execute().close()
        }
        assertEquals(1, reuseTraffic.state.value.errors)

        // 5. SafeRedirectAndSizeInterceptor
        assertTrue(SafeRedirectAndSizeInterceptor.isLoopbackHost("localhost"))
        assertTrue(SafeRedirectAndSizeInterceptor.isLoopbackHost("[::1]"))
        assertTrue(SafeRedirectAndSizeInterceptor.isLoopbackHost("0.0.0.0"))
        assertTrue(SafeRedirectAndSizeInterceptor.isLoopbackHost("127.0.0.2"))
        assertTrue(SafeRedirectAndSizeInterceptor.isLoopbackHost("::ffff:127.0.0.1"))
        assertFalse(SafeRedirectAndSizeInterceptor.isLoopbackHost("api.weather.gov"))
        assertTrue(SafeRedirectAndSizeInterceptor.isLocalOrRestrictedTarget("192.168.1.5"))

        val safeClient = OkHttpClient.Builder()
            .followRedirects(false)
            .addInterceptor(SafeRedirectAndSizeInterceptor())
            .addInterceptor { chain ->
                val r = chain.request()
                when (r.url.encodedPath) {
                    "/redir-local" -> Response.Builder().request(r).protocol(Protocol.HTTP_1_1).code(302).message("Found")
                        .header("Location", "http://192.168.1.10/secret").body("".toResponseBody()).build()
                    "/collections/c/position" -> Response.Builder().request(r).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .header("Content-Length", (SafeRedirectAndSizeInterceptor.MAX_EDR_RESPONSE_BYTES + 1).toString())
                        .body("x".toResponseBody()).build()
                    else -> {
                        val streamTooBig = object : ResponseBody() {
                            override fun contentType() = "application/json".toMediaType()
                            override fun contentLength() = -1L
                            override fun source(): BufferedSource =
                                Buffer().write(ByteArray(SafeRedirectAndSizeInterceptor.MAX_EDR_RESPONSE_BYTES.toInt() + 10))
                        }
                        Response.Builder().request(r).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(streamTooBig).build()
                    }
                }
            }
            .build()

        assertThrows(IOException::class.java) {
            safeClient.newCall(Request.Builder().url("https://public.example.test/redir-local").build()).execute().close()
        }
        assertThrows(IOException::class.java) {
            safeClient.newCall(Request.Builder().url("https://public.example.test/collections/c/position").build()).execute().close()
        }
        safeClient.newCall(
            Request.Builder().url("https://public.example.test/stream").header("X-GeoAuto-Layer-Id", "edr-identify").build()
        ).execute().use { resp ->
            assertThrows(IOException::class.java) { resp.body.bytes() }
        }
    }

    // endregion

    // region UI (MainViewModel, GeoSweepFtueGate, OgcLayerValidation, DeepLinkParser)

    @Test
    fun mainViewModelValidatesCameraAndPersistsAllStateFlows() {
        val vm = MainViewModel(SavedStateHandle())
        assertNull(vm.cameraLat.value)
        assertEquals(MainViewModel.DEFAULT_FOLLOW_MODE, vm.followMode.value)
        assertFalse(vm.keepScreenOn.value)
        assertEquals(ThemeMode.AUTO.name, vm.themeModeName.value)
        assertEquals(MeasurementSystem.IMPERIAL.name, vm.unitSystemName.value)
        assertEquals(NexradHistoryWindow.DEFAULT.name, vm.nexradHistoryWindowName.value)
        assertFalse(vm.isIdentifyModeActive.value)
        assertEquals(0L, vm.dismissedBackoffUntilMs.value)
        assertTrue(vm.dismissedFeedAlertKeys.value.isEmpty())

        // Invalid camera updates ignored
        vm.updateCamera(Double.NaN, -75.0, 10.0)
        vm.updateCamera(95.0, -75.0, 10.0)
        vm.updateCamera(39.0, -75.0, 25.0)
        assertNull(vm.cameraLat.value)

        // Valid camera update persisted
        vm.updateCamera(39.5, -75.5, 11.0)
        assertEquals(39.5, vm.cameraLat.value!!, 0.0)
        assertEquals(-75.5, vm.cameraLon.value!!, 0.0)
        assertEquals(11.0, vm.cameraZoom.value!!, 0.0)

        vm.updateFollowMode("NORTH_UP")
        vm.updateSelectedTimestampIso("2026-12-05T18:00:00Z")
        vm.setKeepScreenOn(true)
        vm.setThemeMode(ThemeMode.DAYLIGHT)
        vm.setUnitSystem(MeasurementSystem.METRIC)
        vm.setNexradHistoryWindow(NexradHistoryWindow.ONE_HOUR)
        vm.setIdentifyModeActive(true)
        vm.dismissBackoffUntil(999_000L)
        vm.dismissFeedAlertKeys(emptySet())
        vm.dismissFeedAlertKeys(setOf("a", "b"))
        vm.dismissFeedAlertKeys(setOf("b", "c"))
        assertEquals(listOf("a", "b", "c"), vm.dismissedFeedAlertKeys.value)
        vm.setDismissedFeedAlertKeys(setOf("only"))
        assertEquals(listOf("only"), vm.dismissedFeedAlertKeys.value)
        assertEquals("NORTH_UP", vm.followMode.value)
        assertEquals("2026-12-05T18:00:00Z", vm.selectedTimestampIso.value)
        assertTrue(vm.keepScreenOn.value)
        assertEquals(ThemeMode.DAYLIGHT.name, vm.themeModeName.value)
        assertEquals(MeasurementSystem.METRIC.name, vm.unitSystemName.value)
        assertEquals(NexradHistoryWindow.ONE_HOUR.name, vm.nexradHistoryWindowName.value)
        assertTrue(vm.isIdentifyModeActive.value)
        assertEquals(999_000L, vm.dismissedBackoffUntilMs.value)
    }

    @Test
    fun geoSweepFtueGateCoversAllTransitionsEffectsAndSharedPrefsStorage() = runTest {
        val app = RuntimeEnvironment.getApplication()
        app.getSharedPreferences(GeoSweepFtueGate.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        assertTrue(GeoSweepFtueGate.hasAcceptedSafetyNoticeOrUnset(app))

        val gate = GeoSweepFtueGate(app)
        assertFalse(gate.hasAcceptedSafetyNotice())
        assertFalse(gate.state.value.hasAcceptedSafetyNotice)
        assertFalse(gate.hasPromptedWidgetPin())
        gate.markWidgetPinPrompted()
        assertTrue(gate.hasPromptedWidgetPin())

        val effects = mutableListOf<FtueEffect>()
        val collectJob = launch(UnconfinedTestDispatcher(testScheduler)) {
            gate.effects.collect { effects += it }
        }
        try {
            // Unaccepted sync keeps AwaitingSafetyNotice; permission result ignored while awaiting
            gate.syncInitialState(hasLocationPermission = true, autoSetupHandoff = false)
            gate.onLocationPermissionResult(granted = true, shouldShowRequestRationale = false)
            assertEquals(FtueStep.AwaitingSafetyNotice, gate.state.value.step)

            // Foreground tracking blocked while awaiting safety
            assertFalse(gate.onStartForegroundTrackingRequested(needsNotificationPermission = true))
            assertEquals(NotificationPrompt.IDLE, gate.state.value.notificationPrompt)

            // Accept safety without location -> LocationRationale(CAN_RETRY)
            gate.onSafetyAccepted(hasLocationPermission = false)
            assertTrue(gate.state.value.hasAcceptedSafetyNotice)
            assertEquals(FtueStep.LocationRationale(LocationResolution.CAN_RETRY), gate.state.value.step)

            // Dismiss -> GpsOff(CAN_RETRY), tap Enable GPS -> back to LocationRationale
            gate.onLocationRationaleDismissed()
            assertEquals(FtueStep.GpsOff(LocationResolution.CAN_RETRY), gate.state.value.step)
            gate.onEnableGpsTapped(hasLocationPermission = false)
            assertEquals(FtueStep.LocationRationale(LocationResolution.CAN_RETRY), gate.state.value.step)

            // Confirm rationale -> emits RequestLocationPermission
            gate.onLocationRationaleConfirmed()
            assertEquals(FtueStep.RequestingLocationPermission(LocationResolution.CAN_RETRY), gate.state.value.step)
            assertEquals(FtueEffect.RequestLocationPermission, effects.last())

            // Deny permanently -> GpsOff(OPEN_SETTINGS)
            gate.onLocationPermissionResult(granted = false, shouldShowRequestRationale = false)
            assertEquals(FtueStep.GpsOff(LocationResolution.OPEN_SETTINGS), gate.state.value.step)

            // Auto setup handoff preserves OPEN_SETTINGS resolution
            gate.onAutoSetupHandoff(hasLocationPermission = false)
            assertEquals(FtueStep.LocationRationale(LocationResolution.OPEN_SETTINGS), gate.state.value.step)
            gate.onLocationRationaleDismissed()

            // Tap Enable GPS in OPEN_SETTINGS -> emits OpenAppSettings
            gate.onEnableGpsTapped(hasLocationPermission = false)
            assertEquals(FtueEffect.OpenAppSettings, effects.last())

            // Notification rationale flow from GpsOff / LocationGranted
            assertFalse(gate.onStartForegroundTrackingRequested(needsNotificationPermission = true))
            assertEquals(NotificationPrompt.SHOWING_RATIONALE, gate.state.value.notificationPrompt)
            gate.onNotificationRationaleDismissed()
            assertEquals(NotificationPrompt.IDLE, gate.state.value.notificationPrompt)
            assertFalse(gate.onStartForegroundTrackingRequested(needsNotificationPermission = true))
            gate.onNotificationRationaleConfirmed()
            assertEquals(FtueEffect.RequestNotificationPermission, effects.last())
            assertTrue(gate.onStartForegroundTrackingRequested(needsNotificationPermission = false))

            // Grant via Enable GPS when permission already granted
            gate.onEnableGpsTapped(hasLocationPermission = true)
            assertEquals(FtueStep.LocationGranted, gate.state.value.step)
        } finally {
            collectJob.cancel()
        }
    }

    @Test
    fun ogcLayerValidationAndDeepLinkParserEdgeCases() {
        // OgcLayerValidation
        assertFalse(isAllowedCleartextHost(null))
        assertTrue(isAllowedCleartextHost("127.0.0.1", isDebugBuild = false))
        assertTrue(isAllowedCleartextHost("10.0.2.2", isDebugBuild = true))
        assertFalse(isAllowedCleartextHost("10.0.2.2", isDebugBuild = false))
        assertFalse(isAllowedCleartextHost("example.com", isDebugBuild = true))

        assertEquals("https://ogc.test/api", validateEndpoint("https://ogc.test/api/"))
        assertNull(validateEndpoint("http://ogc.test/api", isDebugBuild = false))
        assertNull(validateEndpoint("https://user:pass@ogc.test/api"))
        assertNull(validateEndpoint("https://ogc.test/api?x=1"))
        assertNull(validateEndpoint("https://ogc.test/api#frag"))

        assertFalse(hasConfiguredOgcService(DEFAULT_OGC_BASE_URL))
        assertTrue(hasConfiguredOgcService("https://custom.ogc.test"))
        assertFalse(hasConfiguredOgcService("not-a-url"))

        assertEquals("https://custom.ogc.test", credentialOriginForEndpoint("https://custom.ogc.test/api/v1"))
        assertNull(credentialOriginForEndpoint("http://127.0.0.1:8080/api"))

        val base = "https://ogc.example.test/api"
        val colSlash = OgcCollection("c1", null, null, listOf(OgcCollectionLink("collections/c1/tiles/", "tiles", null)))
        assertEquals(
            "https://ogc.example.test/api/collections/c1/tiles/WebMercatorQuad/{z}/{y}/{x}",
            inferTileTemplate(colSlash, base)
        )
        val colTiles = OgcCollection("c2", null, null, listOf(OgcCollectionLink("/tiles", "http://www.opengis.net/def/rel/ogc/1.0/tilesets-map", null)))
        assertEquals(
            "https://ogc.example.test/tiles/WebMercatorQuad/{z}/{y}/{x}",
            inferTileTemplate(colTiles, base)
        )
        val colTms = OgcCollection("c3", null, null, listOf(OgcCollectionLink("https://ogc.example.test/tiles/{tileMatrixSetId}", "tiles", null)))
        assertEquals(
            "https://ogc.example.test/tiles/WebMercatorQuad/{z}/{y}/{x}",
            inferTileTemplate(colTms, base)
        )
        val colBadHref = OgcCollection("c4", null, null, listOf(OgcCollectionLink("https://ogc.example.test/tiles/info.json", "tiles", null)))
        assertNull(inferTileTemplate(colBadHref, base))
        val colNoTile = OgcCollection("c5", null, null, listOf(OgcCollectionLink("https://ogc.example.test/items", "items", null)))
        assertNull(inferTileTemplate(colNoTile, base))

        // DeepLinkParser
        assertNull(DeepLinkParser.parse(null))
        assertNull(DeepLinkParser.parse("   "))
        assertNull(DeepLinkParser.parse("https://geosweep.app/open?" + "a=1&".repeat(600)))
        assertNull(DeepLinkParser.parse("http://geosweep.app/open?lat=40&lon=-105"))
        assertNull(DeepLinkParser.parse("https://evil.test/open?lat=40&lon=-105"))
        assertNull(DeepLinkParser.parse("https://user:pass@geosweep.app/open?lat=40&lon=-105"))
        assertNull(DeepLinkParser.parse("geosweep://unknown?lat=40&lon=-105"))
        assertNull(DeepLinkParser.parse("geosweep://open?lat=40")) // missing lon -> no valid target

        val parsed = DeepLinkParser.parse(
            "https://geosweep.app/open/map?lat=39.5&lon=-105.2&zoom=10.5&layer=nexrad.n0q&mode=RADAR_HISTORICAL&cud=true&endpoint=https%3A%2F%2Fogc.example.test%2F&lat=99"
        )!!
        assertEquals(39.5, parsed.latitude!!, 0.0)
        assertEquals(-105.2, parsed.longitude!!, 0.0)
        assertEquals(10.5, parsed.zoom!!, 0.0)
        assertEquals("nexrad.n0q", parsed.presetId)
        assertEquals("radar_historical", parsed.playbackMode)
        assertEquals("https://ogc.example.test", parsed.ogcEndpoint)
        assertEquals(RadarColorMode.CUD_COLORBLIND_SAFE, parsed.radarColorMode)

        val standardCud = DeepLinkParser.parse("geosweep://preset?cud=standard&endpoint=https%3A%2F%2F127.0.0.1%2Fogc")!!
        assertEquals(RadarColorMode.STANDARD_NEXRAD, standardCud.radarColorMode)
        assertNull(standardCud.ogcEndpoint) // loopback endpoint rejected

        val lanRejected = DeepLinkParser.parse("geosweep://open?mode=observations&endpoint=https%3A%2F%2F192.168.1.5%2Fogc")!!
        assertEquals("observations", lanRejected.playbackMode)
        assertNull(lanRejected.ogcEndpoint)
    }

    // endregion
}
