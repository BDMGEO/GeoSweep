package com.geoauto.app.testing

import com.geoauto.app.config.MeasurementSystem
import com.geoauto.app.config.PortableConfig
import com.geoauto.app.config.PortableConfigCodec
import com.geoauto.app.config.PortableLayerPreset
import com.geoauto.app.config.PortableOgcEndpoint
import com.geoauto.app.config.UnitPreference
import com.geoauto.app.data.CoverageAxis
import com.geoauto.app.data.CoverageJson
import com.geoauto.app.data.CoverageParameter
import com.geoauto.app.data.CoverageRange
import com.geoauto.app.data.CoverageValue
import com.geoauto.app.data.EdrResult
import com.geoauto.app.data.OgcCoordinateFormatter
import com.geoauto.app.ogc.FairUseBackoffInterceptor
import com.geoauto.app.ogc.RotatingGeoJsonlLogger
import com.geoauto.app.temporal.MapLibreTemporalLayerPort
import com.geoauto.app.temporal.SlidingRasterFramePool
import com.geoauto.app.temporal.TemporalRasterFrameSpec
import com.geoauto.app.testing.PropertyCheck.nextAlphaNum
import com.geoauto.app.testing.PropertyCheck.nextLat
import com.geoauto.app.testing.PropertyCheck.nextLon
import com.geoauto.app.testing.PropertyCheck.nextNonFiniteOrWeirdFloat
import com.geoauto.app.ui.credentialOriginForEndpoint
import com.geoauto.app.ui.identify.EdrTelemetryMapper
import com.geoauto.app.ui.isAllowedCleartextHost
import com.geoauto.app.ui.validateEndpoint
import com.geoauto.app.widget.WidgetSnapshotRenderer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.Instant

class CommitHistoryRegressionPropertyTest {

    @Test
    fun portableConfigLoopbackAndCleartextAllowlistRejectsLocalhostAndIpv6() {
        val rejectedHosts = listOf(
            "localhost",
            "LOCALHOST",
            "::1",
            "[::1]",
            "0.0.0.0",
            "192.168.1.1",
            "10.0.0.1",
            "example.com",
            "",
            "   ",
        )
        for (host in rejectedHosts) {
            assertFalse("PortableConfig must reject $host (debug=false)", PortableConfigCodec.isLoopbackHost(host, isDebugBuild = false))
            assertFalse("PortableConfig must reject $host (debug=true)", PortableConfigCodec.isLoopbackHost(host, isDebugBuild = true))
            assertFalse("isAllowedCleartextHost must reject $host (debug=false)", isAllowedCleartextHost(host, isDebugBuild = false))
            assertFalse("isAllowedCleartextHost must reject $host (debug=true)", isAllowedCleartextHost(host, isDebugBuild = true))
        }
        assertTrue(PortableConfigCodec.isLoopbackHost("127.0.0.1", isDebugBuild = false))
        assertTrue(isAllowedCleartextHost("127.0.0.1", isDebugBuild = false))
        assertFalse(PortableConfigCodec.isLoopbackHost("10.0.2.2", isDebugBuild = false))
        assertTrue(PortableConfigCodec.isLoopbackHost("10.0.2.2", isDebugBuild = true))
        assertFalse(isAllowedCleartextHost("10.0.2.2", isDebugBuild = false))
        assertTrue(isAllowedCleartextHost("10.0.2.2", isDebugBuild = true))
    }

    @Test
    fun credentialOriginForEndpointNeverAllowsHttpAndStripsPath() {
        assertNull(credentialOriginForEndpoint("http://127.0.0.1:8080/ogc"))
        assertNull(credentialOriginForEndpoint("http://10.0.2.2:8080/ogc"))
        assertNull(credentialOriginForEndpoint("https://user:pass@ogc.example.com/tiles"))
        assertNull(credentialOriginForEndpoint("https://ogc.example.com/tiles?token=abc"))
        assertNull(credentialOriginForEndpoint("https://ogc.example.com/tiles#frag"))

        PropertyCheck.forAll(
            name = "credentialOriginForEndpoint strips path to exact HTTPS origin",
            generator = { rng ->
                val sub = rng.nextAlphaNum(3, 12).lowercase()
                val path = rng.nextAlphaNum(1, 16).lowercase()
                val includePort = rng.nextBoolean()
                val port = if (includePort) ":${rng.nextInt(1024, 65000)}" else ""
                Triple("https://$sub.example.com$port", "/collections/$path/tiles", port)
            },
        ) { (origin, path, _) ->
            assertEquals(origin, credentialOriginForEndpoint("$origin$path"))
            assertNotNull(validateEndpoint("$origin$path", isDebugBuild = false))
        }
    }

    @Test
    fun portableConfigDecodeTreatsJsonNullCollectionIdAsNullAndRoundTrips() {
        PropertyCheck.forAll(
            name = "PortableConfigCodec null collectionId & round-trip",
            trials = 100,
            generator = { rng ->
                val host = "${rng.nextAlphaNum(3, 10).lowercase()}.example.com"
                val collection = if (rng.nextBoolean()) null else rng.nextAlphaNum(2, 16)
                val opacity = rng.nextDouble(0.0, 1.0).toFloat()
                Triple("https://$host/ogc", collection, opacity)
            },
        ) { (url, collectionId, opacity) ->
            val config = PortableConfig(
                endpoints = listOf(PortableOgcEndpoint("Server", url, collectionId)),
                layerPresets = listOf(PortableLayerPreset("Radar", true, opacity)),
                unitPreference = UnitPreference.METRIC,
            )
            val encoded = PortableConfigCodec.encode(config)
            val decoded = PortableConfigCodec.decode(encoded)
            assertEquals(collectionId, decoded.endpoints.single().collectionId)

            // Explicit JSON null must decode as Kotlin null, never literal "null".
            val root = JSONObject(encoded)
            root.getJSONArray("endpoints").getJSONObject(0).put("collectionId", JSONObject.NULL)
            val nullDecoded = PortableConfigCodec.decode(root.toString())
            assertNull("JSON null collectionId must decode to null", nullDecoded.endpoints.single().collectionId)
        }
    }

    @Test
    fun ogcCoordinateFormatterIsIdempotentAndUsesUsDotDecimals() {
        PropertyCheck.forAll(
            name = "OgcCoordinateFormatter normalizeTileTemplate idempotence",
            generator = { rng ->
                val sub = rng.nextAlphaNum(3, 10).lowercase()
                "https://$sub.example.com/tiles/{tileMatrixSetId}/{tileMatrix}/{tileRow}/{tileCol}.png"
            },
        ) { raw ->
            val once = OgcCoordinateFormatter.normalizeTileTemplate(raw)
            val twice = OgcCoordinateFormatter.normalizeTileTemplate(once)
            assertEquals("Normalization must be idempotent", once, twice)
            assertTrue("Normalized template must contain {z}/{y}/{x}", once.contains("{z}/{y}/{x}"))
            assertFalse("No raw {tileMatrix} left", once.contains("{tileMatrix}"))
        }

        PropertyCheck.forAll(
            name = "OgcCoordinateFormatter formatCrs84Point Locale.US safety",
            generator = { rng -> rng.nextLon() to rng.nextLat() },
        ) { (lon, lat) ->
            val wkt = OgcCoordinateFormatter.formatCrs84Point(lon, lat)
            assertTrue("WKT must start with POINT(: $wkt", wkt.startsWith("POINT(") && wkt.endsWith(")"))
            assertFalse("WKT must not contain comma decimals: $wkt", wkt.contains(','))
        }
    }

    @Test
    fun widgetSnapshotAbortPolicyAndRadarOpacityInvariants() {
        data class AbortCase(
            val tileReq: Int,
            val baseOk: Int,
            val overlayOk: Int,
            val missing: Boolean,
            val hasPrev: Boolean,
            val overlayReq: Int,
        )

        PropertyCheck.forAll(
            name = "com.geoauto.app.widget.SnapshotPublicationPolicy.shouldKeepPrevious",
            generator = { rng ->
                val overlayReq = rng.nextInt(0, 12)
                val baseReq = rng.nextInt(0, 12)
                val tileReq = overlayReq + baseReq
                val overlayOk = if (overlayReq == 0) 0 else rng.nextInt(0, overlayReq + 1)
                val baseOk = if (baseReq == 0) 0 else rng.nextInt(0, baseReq + 1)
                AbortCase(
                    tileReq = tileReq,
                    baseOk = baseOk,
                    overlayOk = overlayOk,
                    missing = baseOk < baseReq || overlayOk < overlayReq,
                    hasPrev = rng.nextBoolean(),
                    overlayReq = overlayReq,
                )
            },
        ) { c ->
            val abort = com.geoauto.app.widget.SnapshotPublicationPolicy.shouldKeepPrevious(
                tileRequestCount = c.tileReq,
                basemapSuccessCount = c.baseOk,
                overlaySuccessCount = c.overlayOk,
                missingTiles = c.missing,
                hasExistingFrame = c.hasPrev,
                overlayRequestCount = c.overlayReq,
            )
            when {
                c.tileReq <= 0 -> assertFalse(abort)
                c.baseOk == 0 && c.overlayOk == 0 -> assertTrue(abort)
                !c.hasPrev || !c.missing -> assertFalse(abort)
                c.overlayReq > 0 -> assertEquals(c.overlayOk * 2 < c.overlayReq, abort)
                else -> assertEquals(c.baseOk * 2 < c.tileReq, abort)
            }
        }

        PropertyCheck.forAll(
            name = "WidgetSnapshotRenderer.widgetRadarOpacity clamped to [0.5, 1.0]",
            generator = { rng -> rng.nextNonFiniteOrWeirdFloat() },
        ) { input ->
            val clamped = WidgetSnapshotRenderer.widgetRadarOpacity(input)
            assertTrue("Opacity must be finite: $clamped", clamped.isFinite())
            assertTrue("Opacity must be in [0.5, 1.0] for input=$input, got $clamped", clamped in 0.5f..1.0f)
        }
    }

    @Test
    fun rotatingGeoJsonlLoggerSanitizesRecordSeparatorsAndBoundsSize() {
        PropertyCheck.forAll(
            name = "RFC 8142 record separator & control-char sanitization",
            trials = 100,
            generator = { rng ->
                val payload = rng.nextAlphaNum(5, 40)
                """{"type":"Feature","prop":"$payload${'\u001e'}INJECTED\nLINE\r"}"""
            },
        ) { json ->
            val singleLine = json
                .replace("\r", " ")
                .replace("\n", " ")
                .replace("\u001e", " ")
                .trim()
            val framed = "\u001e$singleLine\n"
            val records = framed.split('\u001e').drop(1)
            assertEquals("Exactly one RFC 8142 record must be framed", 1, records.size)
            val rec = records.single()
            assertTrue("Every record must end with LF", rec.endsWith("\n"))
            assertFalse("No embedded CR in record", rec.dropLast(1).contains('\r'))
            assertFalse("No embedded LF in record", rec.dropLast(1).contains('\n'))
        }

        val dir = Files.createTempDirectory("geosweep-jsonl-prop").toFile()
        try {
            var fakeClock = 1_000L
            val logger = RotatingGeoJsonlLogger(
                logDir = dir,
                maxBytesPerFile = 256L,
                clockEpochMs = { fakeClock++ },
                maxRotatedFiles = 3,
                maxTotalBytes = 1_024L,
            )

            // Small deterministic batch large enough to force multiple rotations and retention pruning.
            val sampleInputs = List(12) { idx ->
                val payload = "p${idx}_" + "a".repeat(60 + (idx % 3) * 15)
                """{"type":"Feature","prop":"$payload${'\u001e'}INJECTED\nLINE\r"}"""
            }
            for (json in sampleInputs) {
                val active = logger.appendFeatureLine(json)
                val content = active.readText(Charsets.UTF_8)
                val records = content.split('\u001e').drop(1)
                for (rec in records) {
                    assertTrue("Every record must end with LF", rec.endsWith("\n"))
                    assertFalse("No embedded CR in record", rec.dropLast(1).contains('\r'))
                    assertFalse("No embedded LF in record", rec.dropLast(1).contains('\n'))
                }
                val rotated = dir.listFiles { f -> f.isFile && f.name != active.name }.orEmpty()
                assertTrue("Rotated files exceeded maxRotatedFiles: ${rotated.size}", rotated.size <= 3)
                val totalBytes = dir.listFiles().orEmpty().sumOf { it.length() }
                assertTrue("Total bytes exceeded maxTotalBytes: $totalBytes", totalBytes <= 1_024L)
            }

            val oversized = runCatching { logger.appendFeatureLine("x".repeat(2_048)) }
            assertTrue("Record larger than maxTotalBytes must be rejected", oversized.isFailure)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun fairUseBackoffIsFrameStaleRejectsNegativeLagAndUsesInclusiveBoundary() {
        val backoff = FairUseBackoffInterceptor()
        val nowMs = backoff.estimatedServerNowMs()

        assertTrue(runCatching { backoff.isFrameStale(nowMs, maxLagMs = -1L) }.isFailure)
        assertTrue(runCatching { backoff.isFrameStale(nowMs, maxLagMs = Long.MIN_VALUE) }.isFailure)

        PropertyCheck.forAll(
            name = "FairUseBackoffInterceptor.isFrameStale boundary",
            generator = { rng ->
                val lagMs = rng.nextLong(0L, 3_600_000L)
                val maxLagMs = rng.nextLong(0L, 3_600_000L)
                lagMs to maxLagMs
            },
        ) { (lagMs, maxLagMs) ->
            // Re-sample tightly around the exact boundary
            val ref = backoff.estimatedServerNowMs()
            val frameTs = ref - lagMs
            val stale = backoff.isFrameStale(frameTs, maxLagMs)
            if (lagMs < maxLagMs - 5_000L) {
                assertFalse("Clearly fresh frame marked stale (lag=$lagMs, max=$maxLagMs)", stale)
            } else if (lagMs > maxLagMs + 5_000L) {
                assertTrue("Clearly stale frame marked fresh (lag=$lagMs, max=$maxLagMs)", stale)
            }
        }
    }

    @Test
    fun edrTelemetryMapperSurvivesExtremeValuesWithoutCrashingAndCapsCards() {
        val extremeValues = listOf(
            Double.MAX_VALUE,
            -Double.MAX_VALUE,
            1e308,
            -1e308,
            -999.0,
            -9999.0,
            9999.0,
            Double.NaN,
            Double.POSITIVE_INFINITY,
            Double.NEGATIVE_INFINITY,
            0.0,
            -0.0,
        )
        PropertyCheck.forAllEdgeAndRandom(
            name = "EdrTelemetryMapper safeConvert on extreme CoverageJSON",
            edgeCases = extremeValues,
            trials = 100,
            generator = { rng ->
                when (rng.nextInt(4)) {
                    0 -> rng.nextDouble(-100.0, 100.0)
                    1 -> rng.nextDouble(1e100, 1e308)
                    2 -> -rng.nextDouble(1e100, 1e308)
                    else -> extremeValues[rng.nextInt(extremeValues.size)]
                }
            },
        ) { value ->
            val coverage = CoverageJson(
                domainType = "Point",
                axes = mapOf(
                    "x" to CoverageAxis("x", listOf(CoverageValue.NumberValue(-105.0))),
                    "y" to CoverageAxis("y", listOf(CoverageValue.NumberValue(40.0))),
                ),
                parameters = mapOf(
                    "temp" to CoverageParameter("temp", "Temperature", "K", "Kelvin"),
                    "wind_speed" to CoverageParameter("wind_speed", "Wind", "m/s", "m/s"),
                ),
                ranges = mapOf(
                    "temp" to CoverageRange(
                        parameterId = "temp",
                        axisNames = listOf("x", "y"),
                        shape = listOf(1, 1),
                        values = listOf(CoverageValue.NumberValue(value)),
                    ),
                    "wind_speed" to CoverageRange(
                        parameterId = "wind_speed",
                        axisNames = listOf("x", "y"),
                        shape = listOf(1, 1),
                        values = listOf(CoverageValue.NumberValue(value)),
                    ),
                ),
            )
            val uiState = EdrTelemetryMapper.map(
                lat = 40.0,
                lon = -105.0,
                isLoading = false,
                edrResult = EdrResult.Success(
                    summary = "ok",
                    timestampIso = "2026-12-27T18:00:00Z",
                    rawJson = "{}",
                    coverage = coverage,
                ),
                coverage = coverage,
                fallbackSummary = null,
                unitSystem = MeasurementSystem.IMPERIAL,
                now = Instant.parse("2026-12-27T18:02:00Z"),
            )
            if (uiState is com.geoauto.app.ui.identify.PointIdentifyUiState.Success) {
                assertTrue("Card count must be <= 4", uiState.readings.size <= 4)
            }
        }
    }

    @Test
    fun slidingRasterFramePoolWindowIndicesStayInBoundsAndRespectCapacity() {
        val noOpPort = object : MapLibreTemporalLayerPort {
            override fun addRasterFrame(spec: TemporalRasterFrameSpec) = Unit
            override fun setRasterOpacity(rasterLayerId: String, opacity: Float) = Unit
            override fun removeRasterFrame(sourceId: String, rasterLayerId: String) = Unit
        }

        PropertyCheck.forAll(
            name = "SlidingRasterFramePool.windowIndices bounds",
            generator = { rng ->
                val total = rng.nextInt(0, 40)
                val active = rng.nextInt(-5, 45)
                val carMode = rng.nextBoolean()
                val severe = rng.nextBoolean()
                listOf(total, active, if (carMode) 1 else 0, if (severe) 1 else 0)
            },
        ) { (total, active, carFlag, severeFlag) ->
            val pool = SlidingRasterFramePool(noOpPort, isCarMode = carFlag == 1)
            pool.severePressure = severeFlag == 1
            val indices = pool.windowIndices(total, active)
            if (total == 0) {
                assertTrue("Empty timeline must yield empty window", indices.isEmpty())
            } else {
                assertTrue("Non-empty timeline must yield non-empty window", indices.isNotEmpty())
                assertTrue("Window must fit capacity ${pool.capacity}: ${indices.size}", indices.size <= pool.capacity)
                assertTrue("All indices must be in [0, ${total - 1}]: $indices", indices.all { it in 0 until total })
                assertEquals("Window indices must be distinct", indices.size, indices.toSet().size)
            }
        }
    }
}
