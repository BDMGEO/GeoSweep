package com.geoauto.app.geo

import kotlin.math.PI
import kotlin.math.asinh
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.sin
import kotlin.math.sinh
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Pure-JVM Web Mercator (EPSG:3857), spherical distance, and viewport-fit math shared
 * across phone UI, Android Auto, offline tile estimation, and temporal probes.
 */
object WebMercator {
    const val EARTH_RADIUS_METERS = 6_371_000.0
    const val EARTH_CIRCUMFERENCE_METERS = 40_075_016.686
    const val HALF_WORLD_METERS = 20_037_508.342789244
    const val MAX_MERCATOR_LAT = 85.05112878
    const val DEFAULT_PROBE_BBOX_EPSG3857 = "-9800000,4700000,-9700000,4800000"

    data class TileCoord(val z: Int, val x: Int, val y: Int) {
        init {
            require(z >= 0 && x >= 0 && y >= 0) { "tile coordinates must be non-negative" }
        }
    }

    /** Normalized longitude in `[-180, 180)`. */
    fun wrapLongitude(longitude: Double): Double =
        ((longitude + 180.0) % 360.0 + 360.0) % 360.0 - 180.0

    /** Continuous Web Mercator X coordinate in `[0, scale]` for a given longitude. */
    fun lonToWorld(longitude: Double, scale: Double): Double =
        ((longitude + 180.0) / 360.0) * scale

    /** Inverse Web Mercator X coordinate from `[0, scale]` back to longitude degrees. */
    fun worldToLon(worldX: Double, scale: Double): Double =
        (worldX / scale) * 360.0 - 180.0

    /** Continuous Web Mercator Y coordinate in `[0, scale]` for a given latitude. */
    fun latToWorld(latitude: Double, scale: Double, maxLat: Double = MAX_MERCATOR_LAT): Double {
        val latRad = Math.toRadians(latitude.coerceIn(-maxLat, maxLat))
        return (1.0 - asinh(tan(latRad)) / PI) / 2.0 * scale
    }

    /** Inverse Web Mercator Y coordinate from `[0, scale]` back to latitude degrees. */
    fun worldToLat(worldY: Double, scale: Double): Double {
        val n = PI - 2.0 * PI * worldY / scale
        return Math.toDegrees(atan(sinh(n)))
    }

    /** Tile column index in `[0, tilesPerSide - 1]` for a given longitude. */
    fun tileX(longitude: Double, tilesPerSide: Long): Long =
        floor(((longitude + 180.0) / 360.0) * tilesPerSide)
            .toLong()
            .coerceIn(0L, tilesPerSide - 1L)

    /** Tile row index in `[0, tilesPerSide - 1]` for a given latitude. */
    fun tileY(latitude: Double, tilesPerSide: Long): Long {
        val clamped = latitude.coerceIn(-MAX_MERCATOR_LAT, MAX_MERCATOR_LAT)
        val radians = Math.toRadians(clamped)
        val tangent = tan(radians)
        val asinh = ln(tangent + sqrt(tangent * tangent + 1.0))
        val mercator = (1.0 - asinh / PI) / 2.0
        return floor(mercator * tilesPerSide)
            .toLong()
            .coerceIn(0L, tilesPerSide - 1L)
    }

    /** Converts `(latitude, longitude, zoom)` to a Web Mercator XYZ tile coordinate. */
    fun latLonToTile(latitude: Double, longitude: Double, zoom: Int, maxZoom: Int = 18): TileCoord {
        val z = zoom.coerceIn(0, maxZoom)
        val n = 1L shl z
        val clampedLon = wrapLongitude(longitude)
        val x = tileX(clampedLon, n).toInt()
        val y = tileY(latitude, n).toInt()
        return TileCoord(z = z, x = x, y = y)
    }

    /**
     * Builds a compact EPSG:3857 bbox string centered on `(latitude, longitude)`.
     * Returns [DEFAULT_PROBE_BBOX_EPSG3857] for non-finite or degenerate inputs.
     */
    fun bboxForLatLonEpsg3857(
        latitude: Double,
        longitude: Double,
        halfSpanMeters: Double = 50_000.0
    ): String {
        if (!latitude.isFinite() || !longitude.isFinite() || !halfSpanMeters.isFinite() || halfSpanMeters <= 0.0) {
            return DEFAULT_PROBE_BBOX_EPSG3857
        }
        val clampedLat = latitude.coerceIn(-MAX_MERCATOR_LAT, MAX_MERCATOR_LAT)
        val clampedLon = longitude.coerceIn(-180.0, 180.0)
        val x = clampedLon * HALF_WORLD_METERS / 180.0
        val sinLat = sin(Math.toRadians(clampedLat))
        val y = ln((1.0 + sinLat) / (1.0 - sinLat)) * (HALF_WORLD_METERS / (2.0 * PI))
        val minX = (x - halfSpanMeters).coerceIn(-HALF_WORLD_METERS, HALF_WORLD_METERS).toLong()
        val maxX = (x + halfSpanMeters).coerceIn(-HALF_WORLD_METERS, HALF_WORLD_METERS).toLong()
        val minY = (y - halfSpanMeters).coerceIn(-HALF_WORLD_METERS, HALF_WORLD_METERS).toLong()
        val maxY = (y + halfSpanMeters).coerceIn(-HALF_WORLD_METERS, HALF_WORLD_METERS).toLong()
        if (minX >= maxX || minY >= maxY) return DEFAULT_PROBE_BBOX_EPSG3857
        return "$minX,$minY,$maxX,$maxY"
    }

    /** Great-circle distance in meters using the haversine formula. */
    fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2) * sin(dLon / 2)
        return EARTH_RADIUS_METERS * 2 * atan2(sqrt(a), sqrt((1 - a).coerceAtLeast(0.0)))
    }

    /**
     * Zoom level at which a circular range ring of [outerRadiusMeters] fits inside a viewport
     * whose shortest clear dimension is [minDimensionDp] at [latitude].
     */
    fun ringsFitZoom(
        minDimensionDp: Double,
        latitude: Double,
        outerRadiusMeters: Double,
        margin: Double,
        minZoom: Double,
        maxZoom: Double,
        defaultZoom: Double
    ): Double {
        val requiredMeters = outerRadiusMeters * 2.0 * margin
        val cosLat = cos(Math.toRadians(latitude.coerceIn(-85.0, 85.0)))
        val zoom = log2(EARTH_CIRCUMFERENCE_METERS * cosLat * minDimensionDp / (512.0 * requiredMeters))
        return zoom.takeIf { it.isFinite() }?.coerceIn(minZoom, maxZoom) ?: defaultZoom
    }
}
