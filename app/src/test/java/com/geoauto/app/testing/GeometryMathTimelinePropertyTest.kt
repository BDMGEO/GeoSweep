package com.geoauto.app.testing

import com.geoauto.app.config.PhysicalUnit
import com.geoauto.app.config.UnitConverter
import com.geoauto.app.data.SixHourTimeline
import com.geoauto.app.map.RangeRingGeometryBuilder
import com.geoauto.app.ogc.AntimeridianRingSplitter
import com.geoauto.app.ogc.LonLat
import com.geoauto.app.temporal.StaleDataPolicy
import com.geoauto.app.ui.map.resolveFrameIndexForTimelinePosition
import com.geoauto.app.ui.map.resolveTimelinePosition
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import kotlin.math.abs

class GeometryMathTimelinePropertyTest {

    @Test
    fun antimeridianSplitterNeverLeavesCrossJumpAndAlwaysClampsFiniteLat() {
        val edges = listOf(
            listOf(LonLat(179.9, 10.0), LonLat(-179.9, 12.0)),
            listOf(LonLat(180.0, 89.9), LonLat(-180.0, -89.9)),
            listOf(LonLat(-180.0, 0.0), LonLat(180.0, 0.0)),
            listOf(LonLat(179.5, 95.0), LonLat(-179.5, -95.0)),
            listOf(LonLat(179.0, 10.0), LonLat(-179.0, 10.0), LonLat(179.0, 10.0)),
        )
        PropertyCheck.forAllEdgeAndRandom(
            name = "AntimeridianRingSplitter invariants",
            edgeCases = edges,
            generator = { rng ->
                val n = rng.nextInt(2, 40)
                List(n) {
                    LonLat(
                        lon = rng.nextDouble(-180.0, 180.0),
                        lat = rng.nextDouble(-100.0, 100.0),
                    )
                }
            },
        ) { vertices ->
            val segments = AntimeridianRingSplitter.splitAtAntimeridian(vertices)
            assertTrue("Must emit at least one segment", segments.isNotEmpty())
            for (segment in segments) {
                assertTrue("No segment may be empty", segment.isNotEmpty())
                for (pt in segment) {
                    assertTrue("lon must be finite: ${pt.lon}", pt.lon.isFinite())
                    assertTrue("lat must be finite: ${pt.lat}", pt.lat.isFinite())
                    assertTrue("lat must be clamped on split points or finite", pt.lat in -100.0..100.0)
                }
                segment.zipWithNext().forEach { (a, b) ->
                    assertTrue(
                        "Segment step must not jump > 180 deg: $a -> $b",
                        abs(b.lon - a.lon) <= 180.0 + 1e-9
                    )
                }
            }
            // Any interpolated boundary point added at ±180 must have lat clamped to [-90, 90].
            if (segments.size > 1) {
                for (i in 0 until segments.lastIndex) {
                    val tail = segments[i].last()
                    val head = segments[i + 1].first()
                    assertTrue("Boundary tail lon must be ±180", abs(tail.lon) == 180.0)
                    assertTrue("Boundary head lon must be ±180", abs(head.lon) == 180.0)
                    assertTrue("Interpolated lat must be in [-90, 90]: ${tail.lat}", tail.lat in -90.0..90.0)
                    assertEquals("Split latitudes must match", tail.lat, head.lat, 1e-12)
                }
            }
        }
    }

    @Test
    fun destinationPointStaysFiniteAndInBoundsIncludingPolesAndAntimeridian() {
        data class DestCase(val lat: Double, val lon: Double, val dist: Double, val bearing: Double)

        val edges = listOf(
            DestCase(90.0, 0.0, 5_000.0, 0.0),
            DestCase(90.0, 179.9, 10_000.0, 270.0),
            DestCase(-90.0, -179.9, 10_000.0, -45.0),
            DestCase(0.0, 180.0, 1_609.344, 90.0),
            DestCase(0.0, -180.0, 1_609.344, 270.0),
            DestCase(89.999999999, -179.999, 50_000.0, 359.0),
        )
        PropertyCheck.forAllEdgeAndRandom(
            name = "RangeRingGeometryBuilder.destinationPoint bounds",
            edgeCases = edges,
            generator = { rng ->
                DestCase(
                    lat = rng.nextDouble(-90.0, 90.0),
                    lon = rng.nextDouble(-180.0, 180.0),
                    dist = rng.nextDouble(0.0, 250_000.0),
                    bearing = rng.nextDouble(-720.0, 720.0),
                )
            },
        ) { c ->
            val (lat, lon) = RangeRingGeometryBuilder.destinationPoint(c.lat, c.lon, c.dist, c.bearing)
            assertTrue("lat must be finite: $lat", lat.isFinite())
            assertTrue("lon must be finite: $lon", lon.isFinite())
            assertTrue("lat out of range: $lat", lat in -90.0..90.0)
            assertTrue("lon out of range: $lon", lon in -180.0..180.0)
        }
    }

    @Test
    fun headingArrowPolygonNeverJumpsAcrossAntimeridian() {
        data class ArrowCase(val lat: Double, val lon: Double, val heading: Float, val zoom: Double)

        val edges = listOf(
            ArrowCase(0.0, 180.0, 90f, 11.5),
            ArrowCase(0.0, -180.0, 270f, 11.5),
            ArrowCase(65.0, 179.999, 45f, 1.0),
            ArrowCase(-65.0, -179.999, 315f, 2.0),
            ArrowCase(85.0, 179.9999, 180f, 3.0),
        )
        PropertyCheck.forAllEdgeAndRandom(
            name = "RangeRingGeometryBuilder.buildHeadingArrowGeoJson continuous",
            edgeCases = edges,
            generator = { rng ->
                val nearAntimeridian = if (rng.nextBoolean()) {
                    180.0 - rng.nextDouble(0.0, 0.2)
                } else {
                    -180.0 + rng.nextDouble(0.0, 0.2)
                }
                ArrowCase(
                    lat = rng.nextDouble(-85.0, 85.0),
                    lon = nearAntimeridian,
                    heading = rng.nextFloat() * 360f,
                    zoom = rng.nextDouble(1.0, 18.0),
                )
            },
        ) { c ->
            val json = JSONObject(
                RangeRingGeometryBuilder.buildHeadingArrowGeoJson(c.lat, c.lon, c.heading, c.zoom)
            )
            val ring = json.getJSONArray("features")
                .getJSONObject(0)
                .getJSONObject("geometry")
                .getJSONArray("coordinates")
                .getJSONArray(0)
            assertEquals(5, ring.length())
            for (i in 0 until ring.length() - 1) {
                val a = ring.getJSONArray(i)
                val b = ring.getJSONArray(i + 1)
                val jump = abs(b.getDouble(0) - a.getDouble(0))
                assertTrue("Arrow polygon edge jump > 180 deg: $jump", jump <= 180.0)
            }
        }
    }

    @Test
    fun sixHourTimelineProgressIsBoundedMonotonicAndOverflowSafe() {
        val base = Instant.parse("2026-06-01T12:00:00Z")
        data class WindowCase(val start: Instant, val end: Instant, val t1: Instant, val t2: Instant)

        val edges = listOf(
            // Span > 292 years (would overflow Duration.toNanos())
            WindowCase(
                Instant.parse("1970-01-01T00:00:00Z"),
                Instant.parse("2400-01-01T00:00:00Z"),
                Instant.parse("1960-01-01T00:00:00Z"),
                Instant.parse("2185-01-01T00:00:00Z"),
            ),
            WindowCase(
                Instant.parse("1970-01-01T00:00:00Z"),
                Instant.parse("2400-01-01T00:00:00Z"),
                Instant.parse("2200-01-01T00:00:00Z"),
                Instant.parse("2600-01-01T00:00:00Z"),
            ),
        )
        PropertyCheck.forAllEdgeAndRandom(
            name = "SixHourTimeline.progressFraction monotonicity & overflow safety",
            edgeCases = edges,
            generator = { rng ->
                val spanSec = rng.nextLong(1L, 1_000_000L)
                val end = base.plusSeconds(spanSec)
                val a = rng.nextLong(-spanSec, spanSec * 2)
                val b = rng.nextLong(-spanSec, spanSec * 2)
                val low = minOf(a, b)
                val high = maxOf(a, b)
                WindowCase(base, end, base.plusSeconds(low), base.plusSeconds(high))
            },
        ) { c ->
            val p1 = SixHourTimeline.progressFraction(c.t1, c.start, c.end)
            val p2 = SixHourTimeline.progressFraction(c.t2, c.start, c.end)
            assertTrue("p1 finite in [0,1]: $p1", p1.isFinite() && p1 in 0f..1f)
            assertTrue("p2 finite in [0,1]: $p2", p2.isFinite() && p2 in 0f..1f)
            assertTrue("progressFraction must be monotonic: $p1 <= $p2", p1 <= p2)
        }
    }

    @Test
    fun unitConverterRoundTripsWithinToleranceAndRejectsOverflow() {
        val speedUnits = PhysicalUnit.entries.filter { it.dimension == com.geoauto.app.config.Dimension.SPEED }
        val tempUnits = PhysicalUnit.entries.filter { it.dimension == com.geoauto.app.config.Dimension.TEMPERATURE }
        data class ConvCase(val value: Double, val from: PhysicalUnit, val to: PhysicalUnit)

        PropertyCheck.forAll(
            name = "UnitConverter round-trip",
            generator = { rng ->
                val group = if (rng.nextBoolean()) speedUnits else tempUnits
                val from = group[rng.nextInt(group.size)]
                val to = group[rng.nextInt(group.size)]
                ConvCase(rng.nextDouble(-1_000.0, 10_000.0), from, to)
            },
        ) { c ->
            val converted = UnitConverter.convert(c.value, c.from, c.to)
            assertTrue("Converted must be finite", converted.isFinite())
            val back = UnitConverter.convert(converted, c.to, c.from)
            assertEquals("Round-trip mismatch", c.value, back, 1e-7 * (1.0 + abs(c.value)))
        }

        // Extreme values that would overflow finite Double must throw, never return Infinity/NaN.
        val overflowResult = runCatching {
            UnitConverter.convert(Double.MAX_VALUE, PhysicalUnit.METERS_PER_SECOND, PhysicalUnit.KILOMETERS_PER_HOUR)
        }
        assertTrue("Overflow conversion must throw IllegalArgumentException", overflowResult.isFailure)
    }

    @Test
    fun liveTimelinePositionAndInverseStayBoundedAndMonotonic() {
        val anchor = Instant.parse("2026-12-27T18:00:00Z")
        val window = Duration.ofHours(6)
        PropertyCheck.forAll(
            name = "resolveTimelinePosition / resolveFrameIndexForTimelinePosition",
            generator = { rng ->
                val count = rng.nextInt(1, 30)
                val stepSec = rng.nextLong(60L, 1_800L)
                val startOffsetSec = rng.nextLong(0L, 25_000L)
                val start = anchor.minusSeconds(startOffsetSec)
                val timestamps = List(count) { i -> start.plusSeconds(i * stepSec) }
                val minPlayable = rng.nextInt(0, count)
                val scrubPos = rng.nextDouble(-0.5, 1.5).toFloat()
                Triple(timestamps, minPlayable, scrubPos)
            },
        ) { (timestamps, minPlayable, scrubPos) ->
            var prev = -1f
            for (i in timestamps.indices) {
                val p = resolveTimelinePosition(timestamps, i, anchor, window)
                assertTrue("position finite in [0,1]: $p", p.isFinite() && p in 0f..1f)
                assertTrue("position must be monotonic: $prev <= $p", p >= prev)
                prev = p
            }
            val resolved = resolveFrameIndexForTimelinePosition(scrubPos, timestamps, minPlayable, anchor, window)
            assertTrue(
                "resolved index $resolved out of [$minPlayable, ${timestamps.lastIndex}]",
                resolved in minPlayable..timestamps.lastIndex
            )
        }
    }

    @Test
    fun staleDataPolicyRespectsInclusiveTenMinuteThresholdAndServerClockOffset() {
        val base = Instant.parse("2026-12-27T12:00:00Z")
        PropertyCheck.forAll(
            name = "StaleDataPolicy threshold invariant",
            generator = { rng ->
                val ageMs = rng.nextLong(-60_000L, 1_800_000L)
                val offsetMs = rng.nextLong(-300_000L, 300_000L)
                ageMs to offsetMs
            },
        ) { (ageMs, offsetMs) ->
            val dataTs = base.minusMillis(ageMs)
            val deviceNow = base.minusMillis(offsetMs)
            val stale = StaleDataPolicy.isStale(dataTs, deviceNow, serverClockOffsetMs = offsetMs)
            val expectedStale = ageMs >= StaleDataPolicy.DEFAULT_THRESHOLD.toMillis()
            assertEquals("Stale mismatch for ageMs=$ageMs offsetMs=$offsetMs", expectedStale, stale)
        }
        assertTrue(StaleDataPolicy.isStale(null, base))
        assertFalse(StaleDataPolicy.isStale(base.minus(Duration.ofMinutes(10)).plusMillis(1), base))
        assertTrue(StaleDataPolicy.isStale(base.minus(Duration.ofMinutes(10)), base))
    }
}
