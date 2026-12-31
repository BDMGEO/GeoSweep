package com.geoauto.app.data

import java.io.DataInputStream
import java.util.zip.GZIPInputStream

/**
 * Approximate land boundary for deciding which default provider receives a point.
 * Derived from the U.S. Census Bureau 2024 1:500,000 cartographic state boundaries;
 * this is not a legal border or a representation of actual NWS marine coverage.
 * Missing or unreadable data fails closed without sending a request.
 */
internal object UsIdentifyBoundary {
    private data class Ring(val points: IntArray)
    private data class Polygon(
        val rings: List<Ring>, val minLon: Int, val minLat: Int, val maxLon: Int, val maxLat: Int,
    )

    private val polygons: List<Polygon> by lazy {
        runCatching {
            val resource = requireNotNull(UsIdentifyBoundary::class.java.getResourceAsStream("/us-identify-boundary.bin.gz"))
            DataInputStream(GZIPInputStream(resource)).use { input ->
                require(input.readInt() == 1)
                val count = input.readInt().also { require(it in 1..10_000) }
                List(count) {
                    val ringCount = input.readInt().also { require(it in 1..10_000) }
                    val rings = List(ringCount) {
                        val pointCount = input.readInt().also { require(it in 4..1_000_000) }
                        Ring(IntArray(pointCount * 2) { input.readInt() })
                    }
                    val exterior = rings.first().points
                    var minLon = Int.MAX_VALUE
                    var minLat = Int.MAX_VALUE
                    var maxLon = Int.MIN_VALUE
                    var maxLat = Int.MIN_VALUE
                    for (i in exterior.indices step 2) {
                        minLon = minOf(minLon, exterior[i]); maxLon = maxOf(maxLon, exterior[i])
                        minLat = minOf(minLat, exterior[i + 1]); maxLat = maxOf(maxLat, exterior[i + 1])
                    }
                    Polygon(rings, minLon, minLat, maxLon, maxLat)
                }
            }
        }.getOrDefault(emptyList())
    }

    fun contains(lat: Double, lon: Double): Boolean {
        if (!lat.isFinite() || !lon.isFinite() || lat !in -90.0..90.0 || lon !in -180.0..180.0) return false
        val x = lon * 1_000_000.0
        val y = lat * 1_000_000.0
        return polygons.any { polygon ->
            x >= polygon.minLon && x <= polygon.maxLon && y >= polygon.minLat && y <= polygon.maxLat &&
                inside(polygon.rings.first(), x, y) && polygon.rings.drop(1).none { inside(it, x, y) }
        }
    }

    fun isAvailable(): Boolean = polygons.isNotEmpty()

    private fun inside(ring: Ring, x: Double, y: Double): Boolean {
        val points = ring.points
        var previous = points.size - 2
        var inside = false
        for (i in points.indices step 2) {
            val xi = points[i].toDouble(); val yi = points[i + 1].toDouble()
            val xj = points[previous].toDouble(); val yj = points[previous + 1].toDouble()
            val cross = (x - xi) * (yj - yi) - (y - yi) * (xj - xi)
            if (kotlin.math.abs(cross) < 1e-6 && x >= minOf(xi, xj) && x <= maxOf(xi, xj) &&
                y >= minOf(yi, yj) && y <= maxOf(yi, yj)) return true
            if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi) inside = !inside
            previous = i
        }
        return inside
    }
}
