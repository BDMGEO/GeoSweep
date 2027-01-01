package com.geoauto.app.testing

import com.geoauto.app.car.CarPlaybackPolicy
import com.geoauto.app.catalog.CatalogLayer
import com.geoauto.app.catalog.CatalogLayerMapper
import com.geoauto.app.config.ThresholdAlertTracker
import com.geoauto.app.config.ThresholdDirection
import com.geoauto.app.config.ThresholdRule
import com.geoauto.app.data.EdrEndpointResolverAndFallback
import com.geoauto.app.location.HeadingFusionState
import com.geoauto.app.location.HeadingMode
import com.geoauto.app.offline.CachePolicy
import com.geoauto.app.offline.MapLayerConfig
import com.geoauto.app.offline.MapLayerType
import com.geoauto.app.temporal.SliceErrorCategory
import com.geoauto.app.temporal.TimeSliceHealthTracker
import com.geoauto.app.temporal.TimeSliceStatus
import com.geoauto.app.testing.PropertyCheck.nextLat
import com.geoauto.app.testing.PropertyCheck.nextLon
import com.geoauto.app.testing.PropertyCheck.nextNonFiniteOrWeirdFloat
import com.geoauto.app.ui.map.overlays.HudFeedAlertResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StatePolicyValidationPropertyTest {

    @Test
    fun carPlaybackPolicyFailsSafeOnUnsafeSpeedsEvenWhenParkGearEngaged() {
        val unsafeSpeeds = listOf(
            Float.NaN,
            Float.POSITIVE_INFINITY,
            Float.NEGATIVE_INFINITY,
            -0.001f,
            -10f,
            CarPlaybackPolicy.STATIONARY_SPEED_THRESHOLD_MPS,
            1.0f,
            50.0f,
        )
        for (speed in unsafeSpeeds) {
            val decision = CarPlaybackPolicy.evaluate(
                speedMps = speed,
                isParkGearEngaged = true,
                enforceParkGate = true,
            )
            assertFalse(
                "Unsafe speed $speed must block animated radar even with park gear engaged",
                decision.allowAnimatedRadar
            )
        }

        PropertyCheck.forAll(
            name = "CarPlaybackPolicy fail-safe invariant",
            generator = { rng ->
                rng.nextNonFiniteOrWeirdFloat() to rng.nextBoolean()
            },
        ) { (speed, parkGear) ->
            val decision = CarPlaybackPolicy.evaluate(
                speedMps = speed,
                isParkGearEngaged = parkGear,
                enforceParkGate = true,
            )
            val isSafeStationary = speed.isFinite() &&
                speed >= 0f &&
                speed < CarPlaybackPolicy.STATIONARY_SPEED_THRESHOLD_MPS
            assertEquals(
                "Unexpected decision for speed=$speed parkGear=$parkGear",
                isSafeStationary,
                decision.allowAnimatedRadar
            )
        }
    }

    @Test
    fun headingFusionStateNeverPoisonsHeadingWithNonFiniteInputs() {
        val state = HeadingFusionState()
        state.onLocationUpdate(
            hasBearing = true,
            hasSpeed = true,
            speedMetersPerSecond = 10f,
            bearingDegrees = 90f,
            mode = HeadingMode.AUTO,
            nowMs = 1_000L,
        )

        PropertyCheck.forAll(
            name = "HeadingFusionState finite heading invariant",
            generator = { rng ->
                Triple(
                    rng.nextNonFiniteOrWeirdFloat(),
                    rng.nextNonFiniteOrWeirdFloat(),
                    rng.nextLong(0L, 10_000L),
                )
            },
        ) { (speed, bearing, nowMs) ->
            state.onLocationUpdate(
                hasBearing = true,
                hasSpeed = true,
                speedMetersPerSecond = speed,
                bearingDegrees = bearing,
                mode = HeadingMode.AUTO,
                nowMs = nowMs,
            )
            state.onCompassHeading(bearing)
            val heading = state.heading.value.trueHeadingDegrees
            assertTrue("Heading must stay finite: $heading", heading.isFinite())
            assertTrue("Heading must stay in [0, 360): $heading", heading in 0f..<360f)
        }

        // Clock moving backwards relative to last GPS fix must not report GPS course as fresh.
        state.onLocationUpdate(
            hasBearing = true,
            hasSpeed = true,
            speedMetersPerSecond = 15f,
            bearingDegrees = 180f,
            mode = HeadingMode.AUTO,
            nowMs = 50_000L,
        )
        assertTrue(
            "Compass should be allowed when nowMs < lastGpsCourseTimeMs",
            state.shouldProcessCompass(HeadingMode.AUTO, nowMs = 49_000L)
        )
    }

    @Test
    fun edrEndpointResolverNeverRoutesToLegacyBrokenDefaultsAndIgnoresTrailingSlashes() {
        PropertyCheck.forAll(
            name = "EdrEndpointResolverAndFallback global safety",
            generator = { rng ->
                Triple(
                    rng.nextLat(),
                    rng.nextLon(),
                    when (rng.nextInt(5)) {
                        0 -> null
                        1 -> EdrEndpointResolverAndFallback.NOAA_NWS_BASE_URL + "/"
                        2 -> EdrEndpointResolverAndFallback.NOAA_NWS_BASE_URL + "///"
                        3 -> "https://edr.geosweep.app/collections/surface-weather"
                        else -> "https://demo.pygeoapi.io/master/collections/icoads-sst"
                    }
                )
            },
        ) { (lat, lon, configured) ->
            val plan = EdrEndpointResolverAndFallback.resolvePlan(configured, lon, lat)
            val baseline = EdrEndpointResolverAndFallback.resolvePlan(null, lon, lat)
            assertEquals("Trailing slashes / legacy defaults must match default plan", baseline.strategy, plan.strategy)
            if (plan.strategy == EdrEndpointResolverAndFallback.IdentifyStrategy.UNSUPPORTED_REGION) {
                assertTrue(plan.primaryUrl.isEmpty())
            } else {
                assertTrue(plan.primaryUrl.startsWith("https://api.weather.gov/points/"))
                assertFalse(EdrEndpointResolverAndFallback.isLegacyBrokenDefault(plan.primaryUrl))
            }
            assertTrue("WKT must use Locale.US dot decimal: ${plan.normalizedCoordsWkt}", !plan.normalizedCoordsWkt.contains(','))
        }
    }

    @Test
    fun mapLayerConfigEnforcesExactOnceOgcTileOrderingAndCatalogBlocksTraversal() {
        val badTemplates = listOf(
            "https://tiles.example.com/{z}/{x}/{y}.png",
            "https://tiles.example.com/{z}/{y}/{x}/{z}.png",
            "https://tiles.example.com/{z}/{y}{x}.png",
            "https://tiles.example.com/{z}/{y}.png",
            "http://evil.example.com/{z}/{y}/{x}.png",
            "ftp://tiles.example.com/{z}/{y}/{x}.png",
        )
        for (tpl in badTemplates) {
            val result = runCatching {
                MapLayerConfig(
                    id = "test-layer",
                    name = "Test",
                    urlTemplate = tpl,
                    type = MapLayerType.RASTER,
                    cachePolicy = CachePolicy.OFFLINE_CACHEABLE,
                )
            }
            assertTrue("Bad tile template must be rejected: $tpl", result.isFailure)
        }

        val unsafeMatrixSets = listOf("", ".", "..", "../etc", "a/b", "a\\b", "{z}", "set?x=1", "set#frag")
        for (tms in unsafeMatrixSets) {
            val layer = CatalogLayer(
                id = "safe-id",
                title = "Layer",
                protocol = "ogc_tiles",
                baseCollectionUrl = "https://ogc.example.com/collections/test",
                tileUrlTemplate = null,
                tileMatrixSet = tms,
                tileIndexOrder = "ZYX",
                offlineCacheable = true,
                defaultOpacity = 0.8f,
                attribution = "Test",
            )
            assertNull("Unsafe tileMatrixSet must be rejected: '$tms'", CatalogLayerMapper.toMapLayerConfig(layer, emptyList()))
        }
    }

    @Test
    fun timeSliceHealthTrackerHandlesInvalidCadenceAndCancelsWithoutStuckLoading() {
        val tracker = TimeSliceHealthTracker(clockMillisProvider = { 10_000L })
        val epochs = listOf(1_000_000L, 1_300_000L, 1_600_000L)

        // Non-positive cadence values must coerce cleanly and never crash.
        for (cadence in listOf(Int.MIN_VALUE, -5, 0, 1, 5)) {
            tracker.configureTimeline("NEXRAD", cadence, epochs, epochs)
            assertTrue(tracker.state.value.cadenceMinutes >= 1)
        }

        // Starting and canceling any subset of tiles must never leave the slice stuck in LOADING.
        PropertyCheck.forAll(
            name = "TimeSliceHealthTracker cancel cleans LOADING",
            trials = 50,
            generator = { rng ->
                val count = rng.nextInt(1, 8)
                List(count) { "tile-$it" }
            },
        ) { keys ->
            tracker.configureTimeline("NEXRAD", 5, epochs, epochs)
            val epoch = epochs.last()
            keys.forEach { tracker.onTileRequestStarted(epoch, it) }
            keys.forEach { tracker.onTileRequestCanceled(epoch, it) }
            val slice = tracker.state.value.activeWindowSlices.last()
            assertEquals("Slice must return to QUEUED after all in-flight tiles cancel", TimeSliceStatus.QUEUED, slice.status)
            assertEquals(0, slice.inFlightTiles)
        }

        // Extreme epoch drift values must not throw / overflow.
        tracker.onTileRequestFailed(Long.MIN_VALUE, "overflow-tile", SliceErrorCategory.NETWORK_ERROR)
        tracker.onTileRequestFailed(Long.MAX_VALUE, "overflow-tile-2", SliceErrorCategory.NETWORK_ERROR)
        assertNotNull(tracker.state.value)
    }

    @Test
    fun hudFeedAlertResolverDoesNotMislabelUnparsedNonUtcStringsAsUtc() {
        val unparsedNonUtc = listOf(
            "12:30 EST",
            "2026-12-27 12:30 PDT",
            "14:00+05",
            "not-a-timestamp",
            "",
            "   ",
        )
        for (raw in unparsedNonUtc) {
            val formatted = HudFeedAlertResolver.formatShortUtcTime(raw)
            assertTrue(
                "Unparsed non-UTC '$raw' must not be mislabeled as UTC, got '$formatted'",
                formatted == null || (!formatted.contains("UTC") && !formatted.endsWith("Z"))
            )
        }
        assertEquals("17:55Z", HudFeedAlertResolver.formatShortUtcTime("2026-12-27T17:55:00Z"))
        assertEquals("17:55Z", HudFeedAlertResolver.formatShortUtcTime("2026-12-27T12:55:00-05:00"))
    }

    @Test
    fun thresholdAlertTrackerFiresOnlyOnTransitionIntoCondition() {
        val rule = ThresholdRule("wind", threshold = 20.0, direction = ThresholdDirection.AT_OR_ABOVE)
        val tracker = ThresholdAlertTracker(listOf(rule))
        var wasActive = false

        PropertyCheck.forAll(
            name = "ThresholdAlertTracker edge-triggered alerts",
            generator = { rng ->
                when (rng.nextInt(10)) {
                    0 -> Double.NaN
                    1 -> Double.POSITIVE_INFINITY
                    else -> rng.nextDouble(0.0, 40.0)
                }
            },
        ) { reading ->
            val fired = tracker.update(mapOf("wind" to reading)).isNotEmpty()
            if (reading.isFinite()) {
                val nowActive = reading >= 20.0
                val expectedFired = nowActive && !wasActive
                assertEquals("Alert edge mismatch at reading=$reading", expectedFired, fired)
                wasActive = nowActive
            } else {
                assertFalse("Non-finite reading must never trigger alert", fired)
            }
        }
    }
}
