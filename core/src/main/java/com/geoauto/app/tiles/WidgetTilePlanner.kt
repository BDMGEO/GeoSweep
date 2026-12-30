package com.geoauto.app.tiles

import com.geoauto.app.geo.WebMercator
import kotlin.math.ceil
import kotlin.math.floor

object WidgetTilePlanner {
    const val TILE_SIZE = 256
    const val MAX_TILES_PER_RENDER = 36

    data class Crop(val left: Float, val top: Float, val right: Float, val bottom: Float)

    fun lonToTileX(lon: Double, zoom: Int) = WebMercator.lonToWorld(lon, (1 shl zoom).toDouble())

    fun latToTileY(lat: Double, zoom: Int) =
        WebMercator.latToWorld(lat, (1 shl zoom).toDouble(), maxLat = 85.0511)

    // Preserve center-first priority even when multiple crops share a parent.
    fun sources(placements: List<TileRequest>): List<String> =
        placements.mapNotNullTo(linkedSetOf()) { it.overlayUrl }.toList()

    data class TileRequest(
        val leftPx: Float,
        val topPx: Float,
        val basemapUrl: String,
        val overlayUrl: String?,
        val overlayCrop: Crop? = null
    )

    fun plan(
        width: Int,
        height: Int,
        longitude: Double,
        latitude: Double,
        zoom: Int,
        basemapTemplate: String,
        overlayTemplate: String,
        overlayMaxZoom: Int = zoom,
        overlayMinZoom: Int = 2
    ): List<TileRequest> {
        val base = TileTemplate.normalize(basemapTemplate)
        val overlay = TileTemplate.normalize(overlayTemplate)
        val boundedZoom = zoom.coerceIn(2, 17)
        val boundedWidth = width.coerceIn(240, 720)
        val boundedHeight = height.coerceIn(180, 540)
        val centerTileX = lonToTileX(longitude, boundedZoom)
        val centerTileY = latToTileY(latitude, boundedZoom)
        // A snapshot never pans. Exclude tiles that only touch the right or bottom edge.
        val halfTilesX = boundedWidth / (2.0 * TILE_SIZE)
        val halfTilesY = boundedHeight / (2.0 * TILE_SIZE)
        val minTileX = floor(centerTileX - halfTilesX).toInt()
        val maxTileX = ceil(centerTileX + halfTilesX).toInt() - 1
        val minTileY = floor(centerTileY - halfTilesY).toInt()
        val maxTileY = ceil(centerTileY + halfTilesY).toInt() - 1
        val maxIndex = (1 shl boundedZoom) - 1
        val overlayEnabledAtZoom = overlayTemplate.isNotBlank() && boundedZoom >= overlayMinZoom
        val overlayZoom = overlayMaxZoom.coerceIn(2, boundedZoom)
        val overlayScale = 1 shl (boundedZoom - overlayZoom)

        return buildList {
            for (tx in minTileX..maxTileX) {
                for (ty in minTileY..maxTileY) {
                    if (ty < 0 || ty > maxIndex) continue
                    val wrappedX = tx.mod(maxIndex + 1)
                    val left = ((tx - centerTileX) * TILE_SIZE + boundedWidth / 2.0).toFloat()
                    val top = ((ty - centerTileY) * TILE_SIZE + boundedHeight / 2.0).toFloat()
                    val overlayUrl = if (overlayEnabledAtZoom) {
                        TileTemplate.expand(overlay, overlayZoom, wrappedX / overlayScale, ty / overlayScale)
                    } else {
                        null
                    }
                    add(
                        TileRequest(
                            leftPx = left,
                            topPx = top,
                            basemapUrl = TileTemplate.expand(
                                base,
                                boundedZoom,
                                wrappedX,
                                ty
                            ),
                            overlayUrl = overlayUrl,
                            overlayCrop = if (overlayEnabledAtZoom && overlayScale > 1) Crop(
                                (wrappedX % overlayScale).toFloat() / overlayScale,
                                (ty % overlayScale).toFloat() / overlayScale,
                                ((wrappedX % overlayScale) + 1f) / overlayScale,
                                ((ty % overlayScale) + 1f) / overlayScale
                            ) else null
                        )
                    )
                }
            }
        }.sortedBy { tile ->
            val centerX = tile.leftPx + TILE_SIZE / 2f - boundedWidth / 2f
            val centerY = tile.topPx + TILE_SIZE / 2f - boundedHeight / 2f
            centerX * centerX + centerY * centerY
        }.take(MAX_TILES_PER_RENDER)
    }
}
