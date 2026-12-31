package com.geoauto.app.map

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import com.geoauto.app.config.MeasurementSystem
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidgetDrawersBehaviorTest {

    private data class BoundaryRecord(
        val tier: Int,
        val lonLatPoints: List<Pair<Double, Double>>,
        val overridePointCount: Int? = null,
    )

    private fun buildGswbBytes(
        records: List<BoundaryRecord>,
        magic: String = "GSWB",
        version: Int = 1,
        overrideRecordCount: Int? = null,
    ): ByteArray {
        val baos = ByteArrayOutputStream()
        val dos = DataOutputStream(baos)
        dos.write(magic.toByteArray(Charsets.US_ASCII))
        dos.writeByte(version)
        dos.writeInt(overrideRecordCount ?: records.size)
        for (rec in records) {
            val lons = rec.lonLatPoints.map { it.first }
            val lats = rec.lonLatPoints.map { it.second }
            val minLonCDeg = floor(lons.min() * 100.0).toInt().coerceIn(-18000, 18000)
            val minLatCDeg = floor(lats.min() * 100.0).toInt().coerceIn(-9000, 9000)
            val maxLonCDeg = ceil(lons.max() * 100.0).toInt().coerceIn(-18000, 18000)
            val maxLatCDeg = ceil(lats.max() * 100.0).toInt().coerceIn(-9000, 9000)
            dos.writeByte(rec.tier)
            dos.writeShort(minLonCDeg)
            dos.writeShort(minLatCDeg)
            dos.writeShort(maxLonCDeg)
            dos.writeShort(maxLatCDeg)
            dos.writeShort(rec.overridePointCount ?: rec.lonLatPoints.size)

            if (rec.lonLatPoints.isNotEmpty()) {
                var prevLonE4 = Math.round(rec.lonLatPoints[0].first * 10_000.0).toInt()
                var prevLatE4 = Math.round(rec.lonLatPoints[0].second * 10_000.0).toInt()
                dos.writeInt(prevLonE4)
                dos.writeInt(prevLatE4)
                for (i in 1 until rec.lonLatPoints.size) {
                    val lonE4 = Math.round(rec.lonLatPoints[i].first * 10_000.0).toInt()
                    val latE4 = Math.round(rec.lonLatPoints[i].second * 10_000.0).toInt()
                    dos.writeShort(lonE4 - prevLonE4)
                    dos.writeShort(latE4 - prevLatE4)
                    prevLonE4 = lonE4
                    prevLatE4 = latE4
                }
            }
        }
        dos.flush()
        return baos.toByteArray()
    }

    private fun countNonTransparentPixels(
        bitmap: Bitmap,
        left: Int = 0,
        top: Int = 0,
        right: Int = bitmap.width,
        bottom: Int = bitmap.height,
    ): Int {
        var count = 0
        for (y in top.coerceAtLeast(0) until bottom.coerceAtMost(bitmap.height)) {
            for (x in left.coerceAtLeast(0) until right.coerceAtMost(bitmap.width)) {
                if (Color.alpha(bitmap.getPixel(x, y)) > 0) count++
            }
        }
        return count
    }

    // --- WidgetBoundaryOverlayDrawer ---

    @Test
    fun projectVisiblePolylines_rejectsMalformedHeaderAndDimensions() {
        val valid = buildGswbBytes(
            listOf(
                BoundaryRecord(
                    tier = WidgetBoundaryOverlayDrawer.TIER_COAST_AND_LAKES,
                    lonLatPoints = listOf(-105.0 to 39.7, -104.9 to 39.8),
                )
            )
        )

        assertTrue(WidgetBoundaryOverlayDrawer.projectVisiblePolylines(ByteArray(0), 256, 256, 39.7, -105.0, 8).isEmpty())
        assertTrue(WidgetBoundaryOverlayDrawer.projectVisiblePolylines(ByteArray(8), 256, 256, 39.7, -105.0, 8).isEmpty())
        assertTrue(WidgetBoundaryOverlayDrawer.projectVisiblePolylines(valid, 0, 256, 39.7, -105.0, 8).isEmpty())
        assertTrue(WidgetBoundaryOverlayDrawer.projectVisiblePolylines(valid, 256, -1, 39.7, -105.0, 8).isEmpty())

        for (badMagic in listOf("XSWB", "GXWB", "GSXB", "GSWX")) {
            val bad = buildGswbBytes(emptyList(), magic = badMagic, overrideRecordCount = 1)
            assertTrue(
                "Bad magic $badMagic should return empty",
                WidgetBoundaryOverlayDrawer.projectVisiblePolylines(bad, 256, 256, 39.7, -105.0, 8).isEmpty()
            )
        }

        val badVersion0 = buildGswbBytes(emptyList(), version = 0, overrideRecordCount = 1)
        val badVersion2 = buildGswbBytes(emptyList(), version = 2, overrideRecordCount = 1)
        assertTrue(WidgetBoundaryOverlayDrawer.projectVisiblePolylines(badVersion0, 256, 256, 39.7, -105.0, 8).isEmpty())
        assertTrue(WidgetBoundaryOverlayDrawer.projectVisiblePolylines(badVersion2, 256, 256, 39.7, -105.0, 8).isEmpty())

        val zeroCount = buildGswbBytes(emptyList(), overrideRecordCount = 0)
        val negativeCount = buildGswbBytes(emptyList(), overrideRecordCount = -5)
        val hugeCount = buildGswbBytes(emptyList(), overrideRecordCount = 100_001)
        assertTrue(WidgetBoundaryOverlayDrawer.projectVisiblePolylines(zeroCount, 256, 256, 39.7, -105.0, 8).isEmpty())
        assertTrue(WidgetBoundaryOverlayDrawer.projectVisiblePolylines(negativeCount, 256, 256, 39.7, -105.0, 8).isEmpty())
        assertTrue(WidgetBoundaryOverlayDrawer.projectVisiblePolylines(hugeCount, 256, 256, 39.7, -105.0, 8).isEmpty())
    }

    @Test
    fun projectVisiblePolylines_stopsCleanlyOnTruncatedHeaderPayloadOrSinglePointRecord() {
        val validRecord = BoundaryRecord(
            tier = WidgetBoundaryOverlayDrawer.TIER_COAST_AND_LAKES,
            lonLatPoints = listOf(-105.0 to 39.7, -104.8 to 39.8),
        )
        // Claims 2 records but second header is missing
        val missingSecondHeader = buildGswbBytes(listOf(validRecord), overrideRecordCount = 2)
        assertEquals(
            1,
            WidgetBoundaryOverlayDrawer.projectVisiblePolylines(missingSecondHeader, 256, 256, 39.75, -104.9, 8).size
        )

        // pointCount < 2 stops cleanly without crashing
        val singlePoint = buildGswbBytes(
            listOf(
                BoundaryRecord(
                    tier = WidgetBoundaryOverlayDrawer.TIER_COAST_AND_LAKES,
                    lonLatPoints = listOf(-105.0 to 39.7),
                    overridePointCount = 1,
                )
            )
        )
        assertTrue(WidgetBoundaryOverlayDrawer.projectVisiblePolylines(singlePoint, 256, 256, 39.7, -105.0, 8).isEmpty())

        // Payload shorter than declared pointCount
        val truncatedPayload = buildGswbBytes(
            listOf(
                BoundaryRecord(
                    tier = WidgetBoundaryOverlayDrawer.TIER_COAST_AND_LAKES,
                    lonLatPoints = listOf(-105.0 to 39.7, -104.8 to 39.8),
                    overridePointCount = 10,
                )
            )
        )
        assertTrue(WidgetBoundaryOverlayDrawer.projectVisiblePolylines(truncatedPayload, 256, 256, 39.75, -104.9, 8).isEmpty())
    }

    @Test
    fun projectVisiblePolylines_filtersTiersByZoomLevelAndClampsExtremeZooms() {
        val allTiersBytes = buildGswbBytes(
            listOf(
                BoundaryRecord(WidgetBoundaryOverlayDrawer.TIER_COAST_AND_LAKES, listOf(-105.05 to 39.70, -104.95 to 39.70)),
                BoundaryRecord(WidgetBoundaryOverlayDrawer.TIER_COUNTRY_BORDER, listOf(-105.05 to 39.73, -104.95 to 39.73)),
                BoundaryRecord(WidgetBoundaryOverlayDrawer.TIER_STATE_PROVINCE_BORDER, listOf(-105.05 to 39.76, -104.95 to 39.76)),
                BoundaryRecord(WidgetBoundaryOverlayDrawer.TIER_COUNTY_BORDER, listOf(-105.05 to 39.79, -104.95 to 39.79)),
            )
        )

        val z2Tiers = WidgetBoundaryOverlayDrawer.projectVisiblePolylines(
            allTiersBytes, 512, 512, 39.74, -105.0, zoom = 2
        ).map { it.tier }.toSet()
        assertEquals(
            setOf(
                WidgetBoundaryOverlayDrawer.TIER_COAST_AND_LAKES,
                WidgetBoundaryOverlayDrawer.TIER_COUNTRY_BORDER,
            ),
            z2Tiers
        )

        // Zoom < 2 clamps to 2
        val z0Tiers = WidgetBoundaryOverlayDrawer.projectVisiblePolylines(
            allTiersBytes, 512, 512, 39.74, -105.0, zoom = 0
        ).map { it.tier }.toSet()
        assertEquals(z2Tiers, z0Tiers)

        // Zoom 3..6 includes state/province but not county
        val z4Tiers = WidgetBoundaryOverlayDrawer.projectVisiblePolylines(
            allTiersBytes, 512, 512, 39.74, -105.0, zoom = 4
        ).map { it.tier }.toSet()
        assertEquals(
            setOf(
                WidgetBoundaryOverlayDrawer.TIER_COAST_AND_LAKES,
                WidgetBoundaryOverlayDrawer.TIER_COUNTRY_BORDER,
                WidgetBoundaryOverlayDrawer.TIER_STATE_PROVINCE_BORDER,
            ),
            z4Tiers
        )

        // Zoom >= 7 includes all four tiers
        val z7Tiers = WidgetBoundaryOverlayDrawer.projectVisiblePolylines(
            allTiersBytes, 512, 512, 39.74, -105.0, zoom = 7
        ).map { it.tier }.toSet()
        assertEquals(
            setOf(
                WidgetBoundaryOverlayDrawer.TIER_COAST_AND_LAKES,
                WidgetBoundaryOverlayDrawer.TIER_COUNTRY_BORDER,
                WidgetBoundaryOverlayDrawer.TIER_STATE_PROVINCE_BORDER,
                WidgetBoundaryOverlayDrawer.TIER_COUNTY_BORDER,
            ),
            z7Tiers
        )

        // Zoom > 17 clamps to 17 without crashing
        val z22 = WidgetBoundaryOverlayDrawer.projectVisiblePolylines(
            allTiersBytes, 512, 512, 39.74, -105.0, zoom = 22
        )
        assertTrue(z22.isNotEmpty())
    }

    @Test
    fun projectVisiblePolylines_clipsRecordsOutsideLatitudeAndLongitudeViewport() {
        val bytes = buildGswbBytes(
            listOf(
                // Inside Denver viewport
                BoundaryRecord(WidgetBoundaryOverlayDrawer.TIER_COAST_AND_LAKES, listOf(-105.1 to 39.7, -104.9 to 39.8)),
                // Far south (outside lat bounds)
                BoundaryRecord(WidgetBoundaryOverlayDrawer.TIER_COAST_AND_LAKES, listOf(-105.1 to -35.0, -104.9 to -34.9)),
                // Far north (outside lat bounds)
                BoundaryRecord(WidgetBoundaryOverlayDrawer.TIER_COAST_AND_LAKES, listOf(-105.1 to 70.0, -104.9 to 70.1)),
                // Same lat, far east (outside lon bounds)
                BoundaryRecord(WidgetBoundaryOverlayDrawer.TIER_COAST_AND_LAKES, listOf(10.0 to 39.7, 10.2 to 39.8)),
            )
        )

        val visible = WidgetBoundaryOverlayDrawer.projectVisiblePolylines(
            bytes, width = 256, height = 256, centerLatitude = 39.75, centerLongitude = -105.0, zoom = 9
        )
        assertEquals(1, visible.size)
        assertEquals(WidgetBoundaryOverlayDrawer.TIER_COAST_AND_LAKES, visible.single().tier)
    }

    @Test
    fun projectVisiblePolylines_wrapsAcrossAntimeridianFromBothEastAndWestCenters() {
        val westSideFeature = buildGswbBytes(
            listOf(
                BoundaryRecord(
                    WidgetBoundaryOverlayDrawer.TIER_COAST_AND_LAKES,
                    listOf(-179.6 to -0.5, -179.4 to 0.5),
                )
            )
        )
        // Center just west of +180 -> viewport crosses +180 into Western hemisphere (-179.x)
        val projectedFromEast = WidgetBoundaryOverlayDrawer.projectVisiblePolylines(
            westSideFeature, width = 512, height = 512, centerLatitude = 0.0, centerLongitude = 179.5, zoom = 6
        )
        assertEquals(1, projectedFromEast.size)
        val eastPts = projectedFromEast.single().screenPointsXY
        // Feature at -179.5 is +1.0 deg east of +179.5 -> must land on right half of 512px canvas
        assertTrue("Expected wrapped X > 256, was ${eastPts[0]}", eastPts[0] > 256f && eastPts[0] < 512f)

        val eastSideFeature = buildGswbBytes(
            listOf(
                BoundaryRecord(
                    WidgetBoundaryOverlayDrawer.TIER_COAST_AND_LAKES,
                    listOf(179.4 to -0.5, 179.6 to 0.5),
                )
            )
        )
        // Center just east of -180 -> viewport crosses -180 into Eastern hemisphere (+179.x)
        val projectedFromWest = WidgetBoundaryOverlayDrawer.projectVisiblePolylines(
            eastSideFeature, width = 512, height = 512, centerLatitude = 0.0, centerLongitude = -179.5, zoom = 6
        )
        assertEquals(1, projectedFromWest.size)
        val westPts = projectedFromWest.single().screenPointsXY
        // Feature at +179.5 is -1.0 deg west of -179.5 -> must land on left half of 512px canvas
        assertTrue("Expected wrapped X < 256, was ${westPts[0]}", westPts[0] in 0f..256f)

        // Wide low-zoom viewport wraps the globe so a single feature projects across multiple windows
        val multiWrap = WidgetBoundaryOverlayDrawer.projectVisiblePolylines(
            eastSideFeature, width = 2048, height = 512, centerLatitude = 0.0, centerLongitude = 0.0, zoom = 2
        )
        assertTrue("Expected feature wrapped across >= 2 world windows, got ${multiWrap.size}", multiWrap.size >= 2)
    }

    @Test
    fun projectVisiblePolylines_decimatesSubPixelVerticesWhilePreservingEndpoints() {
        val denseLine = buildGswbBytes(
            listOf(
                BoundaryRecord(
                    tier = WidgetBoundaryOverlayDrawer.TIER_COAST_AND_LAKES,
                    lonLatPoints = listOf(
                        -105.0000 to 39.7000,
                        -104.9999 to 39.7000,
                        -104.9998 to 39.7000,
                        -104.9997 to 39.7000,
                        -100.0000 to 39.7000,
                    ),
                )
            )
        )

        val projected = WidgetBoundaryOverlayDrawer.projectVisiblePolylines(
            denseLine, width = 512, height = 512, centerLatitude = 39.7, centerLongitude = -102.5, zoom = 4
        )
        assertEquals(1, projected.size)
        val pts = projected.single().screenPointsXY
        // 5 input points = 10 floats; sub-pixel intermediate vertices decimated to 2 points (4 floats)
        assertEquals(4, pts.size)
        assertTrue("Endpoints should remain separated", abs(pts[2] - pts[0]) > 5f)
    }

    @Test
    fun drawBoundariesFromBytes_drawsAllTiersWithDistinctColorsAndReturnsZeroWhenEmpty() {
        val blankBitmap = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        val blankCount = WidgetBoundaryOverlayDrawer.drawBoundariesFromBytes(
            bytes = ByteArray(0),
            canvas = Canvas(blankBitmap),
            width = 256,
            height = 256,
            centerLatitude = 39.75,
            centerLongitude = -105.0,
            zoom = 8,
        )
        assertEquals(0, blankCount)
        assertEquals(0, countNonTransparentPixels(blankBitmap))

        // Place three non-overlapping horizontal lines (county, state, coast) inside 256x256 at zoom 8
        val multiTierBytes = buildGswbBytes(
            listOf(
                BoundaryRecord(WidgetBoundaryOverlayDrawer.TIER_COUNTY_BORDER, listOf(-105.4 to 39.95, -104.6 to 39.95)),
                BoundaryRecord(WidgetBoundaryOverlayDrawer.TIER_STATE_PROVINCE_BORDER, listOf(-105.4 to 39.75, -104.6 to 39.75)),
                BoundaryRecord(WidgetBoundaryOverlayDrawer.TIER_COAST_AND_LAKES, listOf(-105.4 to 39.55, -104.6 to 39.55)),
            )
        )
        val bitmap = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        val drawnCount = WidgetBoundaryOverlayDrawer.drawBoundariesFromBytes(
            bytes = multiTierBytes,
            canvas = Canvas(bitmap),
            width = 256,
            height = 256,
            centerLatitude = 39.75,
            centerLongitude = -105.0,
            zoom = 8,
        )
        assertEquals(3, drawnCount)
        // Top band (county), middle band (state), bottom band (coast) all have drawn pixels
        assertTrue(countNonTransparentPixels(bitmap, 64, 0, 192, 95) > 0)
        assertTrue(countNonTransparentPixels(bitmap, 64, 100, 192, 160) > 0)
        assertTrue(countNonTransparentPixels(bitmap, 64, 165, 192, 256) > 0)
    }

    @Test
    fun drawBoundaries_loadsBundledAssetAndDrawsVisibleBoundaries() {
        val context = RuntimeEnvironment.getApplication()
        val bitmapZoom8 = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        WidgetBoundaryOverlayDrawer.drawBoundaries(
            context = context,
            canvas = Canvas(bitmapZoom8),
            width = 512,
            height = 512,
            centerLatitude = 39.7392,
            centerLongitude = -104.9903,
            zoom = 8,
        )
        assertTrue(
            "Expected bundled widget_boundaries.bin to draw visible pixels over Colorado at zoom 8",
            countNonTransparentPixels(bitmapZoom8) > 100
        )

        // Second invocation hits the cached asset byte array and exercises low-zoom tier filtering
        val bitmapZoom2 = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        WidgetBoundaryOverlayDrawer.drawBoundaries(
            context = context,
            canvas = Canvas(bitmapZoom2),
            width = 512,
            height = 512,
            centerLatitude = 39.7392,
            centerLongitude = -104.9903,
            zoom = 2,
        )
        assertTrue(
            "Expected bundled widget_boundaries.bin to draw coastlines/borders at zoom 2",
            countNonTransparentPixels(bitmapZoom2) > 100
        )
    }

    @Test
    fun projectVisiblePolylines_and_drawBoundariesFromBytes_skipLeadingHiddenRecordsAndDrawNonPrimaryTiersOnly() {
        val singleStateBytes = buildGswbBytes(
            listOf(
                // Skipped by tier at zoom 4
                BoundaryRecord(
                    WidgetBoundaryOverlayDrawer.TIER_COUNTY_BORDER,
                    listOf(-105.5 to 39.7, -104.5 to 39.8),
                ),
                // Skipped by latitude viewport clip
                BoundaryRecord(
                    WidgetBoundaryOverlayDrawer.TIER_COAST_AND_LAKES,
                    listOf(-105.5 to -60.0, -104.5 to -59.9),
                ),
                // Skipped by longitude viewport clip
                BoundaryRecord(
                    WidgetBoundaryOverlayDrawer.TIER_COAST_AND_LAKES,
                    listOf(20.0 to 39.7, 20.5 to 39.8),
                ),
                // Trailing visible multi-point state border with negative deltas and X-only / Y-only >= 0.6px steps
                BoundaryRecord(
                    WidgetBoundaryOverlayDrawer.TIER_STATE_PROVINCE_BORDER,
                    listOf(
                        -105.0 to 40.0,
                        -105.5 to 39.5,
                        -104.5 to 39.5,
                        -104.5 to 39.0,
                    ),
                ),
            )
        )

        // Out-of-range centerLongitude leaves all world-wrap lonWindows empty
        assertTrue(
            WidgetBoundaryOverlayDrawer.projectVisiblePolylines(
                singleStateBytes, width = 256, height = 256, centerLatitude = 39.75, centerLongitude = 1000.0, zoom = 4
            ).isEmpty()
        )

        val projected = WidgetBoundaryOverlayDrawer.projectVisiblePolylines(
            singleStateBytes, width = 256, height = 256, centerLatitude = 39.75, centerLongitude = -105.0, zoom = 4
        )
        assertEquals(1, projected.size)
        assertEquals(WidgetBoundaryOverlayDrawer.TIER_STATE_PROVINCE_BORDER, projected.single().tier)
        // All 4 vertices preserved (outLen == coords.size, 8 floats)
        assertEquals(8, projected.single().screenPointsXY.size)

        // State-only draw (hasState=true, hasCounty=false, hasPrimary=false)
        val stateOnlyBitmap = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        val stateDrawn = WidgetBoundaryOverlayDrawer.drawBoundariesFromBytes(
            bytes = singleStateBytes,
            canvas = Canvas(stateOnlyBitmap),
            width = 256,
            height = 256,
            centerLatitude = 39.75,
            centerLongitude = -105.0,
            zoom = 4,
        )
        assertEquals(1, stateDrawn)
        assertTrue(countNonTransparentPixels(stateOnlyBitmap) > 0)

        // County-only draw at zoom 7 (hasCounty=true, hasState=false, hasPrimary=false)
        val countyOnlyBytes = buildGswbBytes(
            listOf(
                BoundaryRecord(
                    WidgetBoundaryOverlayDrawer.TIER_COUNTY_BORDER,
                    listOf(-105.2 to 39.75, -104.8 to 39.75),
                )
            )
        )
        val countyOnlyBitmap = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        val countyDrawn = WidgetBoundaryOverlayDrawer.drawBoundariesFromBytes(
            bytes = countyOnlyBytes,
            canvas = Canvas(countyOnlyBitmap),
            width = 256,
            height = 256,
            centerLatitude = 39.75,
            centerLongitude = -105.0,
            zoom = 7,
        )
        assertEquals(1, countyDrawn)
        assertTrue(countNonTransparentPixels(countyOnlyBitmap) > 0)
    }

    // --- WidgetLocationAndRingsDrawer ---

    @Test
    fun buildRingDrawingInputs_validatesArgumentsAndScalesAcrossZoomLatitudeAndUnits() {
        assertThrowsIllegalArgument { WidgetLocationAndRingsDrawer.buildRingDrawingInputs(Double.NaN, 11) }
        assertThrowsIllegalArgument { WidgetLocationAndRingsDrawer.buildRingDrawingInputs(91.0, 11) }
        assertThrowsIllegalArgument { WidgetLocationAndRingsDrawer.buildRingDrawingInputs(-91.0, 11) }
        assertThrowsIllegalArgument { WidgetLocationAndRingsDrawer.buildRingDrawingInputs(40.0, 11, tileSizePx = 0) }

        val imperialZ11 = WidgetLocationAndRingsDrawer.buildRingDrawingInputs(
            latitude = 40.0,
            zoom = 11,
            unitSystem = MeasurementSystem.IMPERIAL,
        )
        assertEquals(listOf("1 mi", "2.5 mi", "5 mi"), imperialZ11.map { it.ringLabel })

        val metricZ11 = WidgetLocationAndRingsDrawer.buildRingDrawingInputs(
            latitude = 40.0,
            zoom = 11,
            unitSystem = MeasurementSystem.METRIC,
        )
        assertEquals(listOf("1.6 km", "4.0 km", "8.0 km"), metricZ11.map { it.ringLabel })
        assertEquals(imperialZ11[0].radiusPx, metricZ11[0].radiusPx, 0.01f)

        // Zoom +1 doubles screen radius
        val imperialZ12 = WidgetLocationAndRingsDrawer.buildRingDrawingInputs(40.0, zoom = 12)
        assertEquals(imperialZ11[0].radiusPx * 2f, imperialZ12[0].radiusPx, 0.05f)

        // cos(60 deg) == 0.5 -> Mercator pixel radius doubles vs equator
        val equatorZ11 = WidgetLocationAndRingsDrawer.buildRingDrawingInputs(0.0, zoom = 11)
        val lat60Z11 = WidgetLocationAndRingsDrawer.buildRingDrawingInputs(60.0, zoom = 11)
        assertEquals(equatorZ11[0].radiusPx * 2f, lat60Z11[0].radiusPx, 0.05f)

        // Very low zoom filters rings with radiusPx < 10f
        assertTrue(WidgetLocationAndRingsDrawer.buildRingDrawingInputs(0.0, zoom = 4).isEmpty())
        assertTrue(WidgetLocationAndRingsDrawer.buildRingDrawingInputs(0.0, zoom = -3).isEmpty())
        assertEquals(3, WidgetLocationAndRingsDrawer.buildRingDrawingInputs(0.0, zoom = 35).size)
    }

    @Test
    fun buildProjectedRings_projectsContinuousScreenSegmentsAcrossAntimeridian() {
        assertThrowsIllegalArgument {
            WidgetLocationAndRingsDrawer.buildProjectedRings(256f, 256f, 95.0, 0.0, 11)
        }
        assertThrowsIllegalArgument {
            WidgetLocationAndRingsDrawer.buildProjectedRings(256f, 256f, 0.0, 185.0, 11)
        }
        assertThrowsIllegalArgument {
            WidgetLocationAndRingsDrawer.buildProjectedRings(256f, 256f, 0.0, 0.0, 11, tileSizePx = 0)
        }

        // Low zoom omits all rings
        assertTrue(
            WidgetLocationAndRingsDrawer.buildProjectedRings(256f, 256f, 40.0, -105.0, zoom = 3).isEmpty()
        )

        // Mid-latitude projection places labels NW (300 deg bearing) of center
        val midLatRings = WidgetLocationAndRingsDrawer.buildProjectedRings(
            centerPxX = 256f,
            centerPxY = 256f,
            latitude = 40.0,
            longitude = -105.0,
            zoom = 11,
            rings = RangeRingGeometryBuilder.ringsFor(MeasurementSystem.METRIC),
        )
        assertEquals(listOf("1.6 km", "4.0 km", "8.0 km"), midLatRings.map { it.ringLabel })
        midLatRings.forEach { ring ->
            assertTrue(ring.segments.isNotEmpty())
            assertTrue("Expected labelX < centerX", ring.labelX < 256f)
            assertTrue("Expected labelY < centerY", ring.labelY < 256f)
        }

        // Crossing antimeridian from both +179.98 and -179.98 keeps all projected points near center
        for (edgeLon in listOf(179.98, -179.98)) {
            val edgeRings = WidgetLocationAndRingsDrawer.buildProjectedRings(
                centerPxX = 256f,
                centerPxY = 256f,
                latitude = 0.0,
                longitude = edgeLon,
                zoom = 11,
            )
            assertEquals(3, edgeRings.size)
            assertTrue(
                "Expected outer ring at lon=$edgeLon to split into multiple antimeridian segments",
                edgeRings.last().segments.size >= 2
            )
            edgeRings.forEach { ring ->
                assertTrue(
                    "Label jumped across world at lon=$edgeLon: (${ring.labelX}, ${ring.labelY})",
                    hypot(ring.labelX - 256f, ring.labelY - 256f) < 250f
                )
                ring.segments.forEach { seg ->
                    seg.points.forEach { (px, py) ->
                        assertTrue(
                            "Vertex jumped across world at lon=$edgeLon: ($px, $py)",
                            hypot(px - 256f, py - 256f) < 250f
                        )
                    }
                }
            }
        }
    }

    @Test
    fun drawRingsAndLocationPuck_drawsBlueDotRotatedHeadingArrowAndRangeRings() {
        val dummyCanvas = Canvas(Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888))
        assertThrowsIllegalArgument {
            WidgetLocationAndRingsDrawer.drawRingsAndLocationPuck(dummyCanvas, 32f, 32f, 95.0, 11, 0f)
        }
        assertThrowsIllegalArgument {
            WidgetLocationAndRingsDrawer.drawRingsAndLocationPuck(dummyCanvas, 32f, 32f, 40.0, 11, Float.NaN)
        }
        assertThrowsIllegalArgument {
            WidgetLocationAndRingsDrawer.drawRingsAndLocationPuck(dummyCanvas, 32f, 32f, 40.0, 11, 0f, tileSizePx = 0)
        }

        // Heading 0 deg (North) at zoom 4 (rings hidden so arrow direction is cleanly isolated)
        val northBitmap = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        WidgetLocationAndRingsDrawer.drawRingsAndLocationPuck(
            canvas = Canvas(northBitmap),
            centerPxX = 128f,
            centerPxY = 128f,
            latitude = 40.0,
            zoom = 4,
            headingDegrees = 0f,
            longitude = -105.0,
            unitSystem = MeasurementSystem.IMPERIAL,
        )
        assertEquals(Color.rgb(2, 132, 199), northBitmap.getPixel(128, 128))
        val northArrowPixels = countNonTransparentPixels(northBitmap, 116, 96, 140, 108)
        val southArrowPixelsWhenNorth = countNonTransparentPixels(northBitmap, 116, 148, 140, 160)
        assertTrue("Expected heading arrow drawn north of puck", northArrowPixels > 0)
        assertEquals("Expected no arrow pixels south of puck when heading North", 0, southArrowPixelsWhenNorth)

        // Heading 180 deg (South) flips arrow to south of center
        val southBitmap = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        WidgetLocationAndRingsDrawer.drawRingsAndLocationPuck(
            canvas = Canvas(southBitmap),
            centerPxX = 128f,
            centerPxY = 128f,
            latitude = 40.0,
            zoom = 4,
            headingDegrees = 180f,
            longitude = -105.0,
            unitSystem = MeasurementSystem.METRIC,
        )
        assertEquals(Color.rgb(2, 132, 199), southBitmap.getPixel(128, 128))
        assertEquals(0, countNonTransparentPixels(southBitmap, 116, 96, 140, 108))
        assertTrue(countNonTransparentPixels(southBitmap, 116, 148, 140, 160) > 0)

        // Full zoom 12 render draws both center puck AND outer rings
        val withRingsBitmap = Bitmap.createBitmap(640, 640, Bitmap.Config.ARGB_8888)
        WidgetLocationAndRingsDrawer.drawRingsAndLocationPuck(
            canvas = Canvas(withRingsBitmap),
            centerPxX = 320f,
            centerPxY = 320f,
            latitude = 40.0,
            zoom = 12,
            headingDegrees = 45f,
            longitude = -105.0,
            unitSystem = MeasurementSystem.IMPERIAL,
        )
        assertEquals(Color.rgb(2, 132, 199), withRingsBitmap.getPixel(320, 320))
        // Ring 0 (~55px) and Ring 1 (~137px) draw pixels well outside the 29px puck/arrow radius
        assertTrue(countNonTransparentPixels(withRingsBitmap, 365, 310, 390, 330) > 0)
        assertTrue(countNonTransparentPixels(withRingsBitmap, 445, 310, 470, 330) > 0)
    }

    @Test
    fun drawRingsOnly_drawsRingsAndLabelsWithoutCenterLocationPuck() {
        val dummyCanvas = Canvas(Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888))
        assertThrowsIllegalArgument {
            WidgetLocationAndRingsDrawer.drawRingsOnly(dummyCanvas, 32f, 32f, -95.0, 11)
        }
        assertThrowsIllegalArgument {
            WidgetLocationAndRingsDrawer.drawRingsOnly(dummyCanvas, 32f, 32f, 40.0, 11, tileSizePx = -1)
        }

        val ringsOnlyBitmap = Bitmap.createBitmap(640, 640, Bitmap.Config.ARGB_8888)
        WidgetLocationAndRingsDrawer.drawRingsOnly(
            canvas = Canvas(ringsOnlyBitmap),
            centerPxX = 320f,
            centerPxY = 320f,
            latitude = 40.0,
            zoom = 12,
            longitude = -105.0,
            unitSystem = MeasurementSystem.METRIC,
        )
        // Center stays completely transparent (no blue dot/halo)
        assertEquals(0, ringsOnlyBitmap.getPixel(320, 320))
        assertEquals(0, countNonTransparentPixels(ringsOnlyBitmap, 305, 305, 335, 335))
        // Rings are drawn at expected radii
        assertTrue(countNonTransparentPixels(ringsOnlyBitmap, 365, 310, 390, 330) > 0)
        assertNotEquals(0, countNonTransparentPixels(ringsOnlyBitmap))

        // Low zoom leaves bitmap completely blank
        val lowZoomBitmap = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        WidgetLocationAndRingsDrawer.drawRingsOnly(
            canvas = Canvas(lowZoomBitmap),
            centerPxX = 128f,
            centerPxY = 128f,
            latitude = 40.0,
            zoom = 2,
            longitude = -105.0,
        )
        assertEquals(0, countNonTransparentPixels(lowZoomBitmap))
        assertFalse(countNonTransparentPixels(lowZoomBitmap) > 0)
    }

    @Test
    fun buildRingDrawingInputs_and_buildProjectedRings_handlePartialVisibilityPolesAndCustomTileSize() {
        // At equator zoom 8 (tileSizePx=256), only the outer 5 mi / 8.0 km ring exceeds 10 px
        val z8Imperial = WidgetLocationAndRingsDrawer.buildRingDrawingInputs(
            latitude = 0.0,
            zoom = 8,
            unitSystem = MeasurementSystem.IMPERIAL,
        )
        assertEquals(listOf("5 mi"), z8Imperial.map { it.ringLabel })

        val z8Metric = WidgetLocationAndRingsDrawer.buildRingDrawingInputs(
            latitude = 0.0,
            zoom = 8,
            unitSystem = MeasurementSystem.METRIC,
        )
        assertEquals(listOf("8.0 km"), z8Metric.map { it.ringLabel })

        // At equator zoom 9 (or zoom 8 with tileSizePx=512), 2.5 mi and 5 mi exceed 10 px while 1 mi is omitted
        val z9Imperial = WidgetLocationAndRingsDrawer.buildRingDrawingInputs(
            latitude = 0.0,
            zoom = 9,
            unitSystem = MeasurementSystem.IMPERIAL,
        )
        assertEquals(listOf("2.5 mi", "5 mi"), z9Imperial.map { it.ringLabel })

        val z8Tile512 = WidgetLocationAndRingsDrawer.buildRingDrawingInputs(
            latitude = 0.0,
            zoom = 8,
            tileSizePx = 512,
            unitSystem = MeasurementSystem.IMPERIAL,
        )
        assertEquals(listOf("2.5 mi", "5 mi"), z8Tile512.map { it.ringLabel })
        assertEquals(z8Imperial.single().radiusPx * 2f, z8Tile512.last().radiusPx, 0.01f)

        // Polar latitudes clamp symmetrically to MAX_MERCATOR_LAT without non-finite radii
        val northPole = WidgetLocationAndRingsDrawer.buildRingDrawingInputs(90.0, zoom = 11)
        val southPole = WidgetLocationAndRingsDrawer.buildRingDrawingInputs(-90.0, zoom = 11)
        val clampedLat = WidgetLocationAndRingsDrawer.buildRingDrawingInputs(85.05112878, zoom = 11)
        assertEquals(3, northPole.size)
        assertEquals(clampedLat.map { it.radiusPx }, northPole.map { it.radiusPx })
        assertEquals(clampedLat.map { it.radiusPx }, southPole.map { it.radiusPx })

        // buildProjectedRings mirrors partial-visibility filtering and empty ring specs
        val projectedZ9 = WidgetLocationAndRingsDrawer.buildProjectedRings(
            centerPxX = 256f,
            centerPxY = 256f,
            latitude = 0.0,
            longitude = -105.0,
            zoom = 9,
        )
        assertEquals(listOf("2.5 mi", "5 mi"), projectedZ9.map { it.ringLabel })
        assertTrue(
            WidgetLocationAndRingsDrawer.buildProjectedRings(
                centerPxX = 256f,
                centerPxY = 256f,
                latitude = 40.0,
                longitude = -105.0,
                zoom = 11,
                rings = emptyList(),
            ).isEmpty()
        )
    }

    @Test
    fun drawRingsAndLocationPuck_and_drawRingsOnly_renderMetricAndAntimeridianRings() {
        // Heading 90 deg (East) with metric rings split across the antimeridian (-179.98) at zoom 12
        val metricEdgeBitmap = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        WidgetLocationAndRingsDrawer.drawRingsAndLocationPuck(
            canvas = Canvas(metricEdgeBitmap),
            centerPxX = 256f,
            centerPxY = 256f,
            latitude = 0.0,
            zoom = 12,
            headingDegrees = 90f,
            longitude = -179.98,
            unitSystem = MeasurementSystem.METRIC,
        )
        assertEquals(Color.rgb(2, 132, 199), metricEdgeBitmap.getPixel(256, 256))
        // East arrow tip extends to x=285 inside the ~42px inner ring; West at same offset is blank
        assertTrue(countNonTransparentPixels(metricEdgeBitmap, 278, 254, 287, 258) > 0)
        assertEquals(0, countNonTransparentPixels(metricEdgeBitmap, 225, 254, 231, 258))
        // Outer 8.0 km ring (~210.5px) renders on both East and West sides across -180 deg
        assertTrue(countNonTransparentPixels(metricEdgeBitmap, 460, 250, 472, 262) > 0)
        assertTrue(countNonTransparentPixels(metricEdgeBitmap, 40, 250, 52, 262) > 0)

        // drawRingsOnly at zoom 12 near +180 renders split outer rings without puck or center halo
        val ringsOnlyEdgeBitmap = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        WidgetLocationAndRingsDrawer.drawRingsOnly(
            canvas = Canvas(ringsOnlyEdgeBitmap),
            centerPxX = 256f,
            centerPxY = 256f,
            latitude = 0.0,
            zoom = 12,
            longitude = 179.98,
            unitSystem = MeasurementSystem.IMPERIAL,
        )
        assertEquals(0, countNonTransparentPixels(ringsOnlyEdgeBitmap, 246, 246, 266, 266))
        assertTrue(countNonTransparentPixels(ringsOnlyEdgeBitmap, 460, 250, 472, 262) > 0)
        assertTrue(countNonTransparentPixels(ringsOnlyEdgeBitmap, 40, 250, 52, 262) > 0)

        // drawRingsOnly at zoom 9 renders partial rings (1 mi omitted, 2.5 mi and 5 mi visible)
        val ringsOnlyPartialBitmap = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        WidgetLocationAndRingsDrawer.drawRingsOnly(
            canvas = Canvas(ringsOnlyPartialBitmap),
            centerPxX = 128f,
            centerPxY = 128f,
            latitude = 0.0,
            zoom = 9,
            longitude = 179.98,
            unitSystem = MeasurementSystem.IMPERIAL,
        )
        assertTrue(countNonTransparentPixels(ringsOnlyPartialBitmap, 150, 124, 159, 132) > 0)
        assertTrue(countNonTransparentPixels(ringsOnlyPartialBitmap, 97, 124, 106, 132) > 0)
    }

    private fun assertThrowsIllegalArgument(block: () -> Unit) {
        try {
            block()
            throw AssertionError("Expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }
}
