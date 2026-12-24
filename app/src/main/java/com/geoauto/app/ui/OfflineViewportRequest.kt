package com.geoauto.app.ui

import com.geoauto.app.AppServicesContainer
import com.geoauto.app.offline.CachePolicy
import com.geoauto.app.offline.MapLayerConfig
import com.geoauto.app.offline.OfflineBounds
import com.geoauto.app.offline.OfflineRegionRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Request
import okhttp3.Response
import org.maplibre.android.maps.MapLibreMap
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.charset.StandardCharsets
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal fun captureCurrentMapOfflineBounds(
    map: MapLibreMap?,
    fallbackLat: Double,
    fallbackLon: Double,
): OfflineBounds {
    val projected = runCatching {
        val b = map?.projection?.visibleRegion?.latLngBounds ?: return@runCatching null
        if (b.latitudeSouth < b.latitudeNorth && b.longitudeWest < b.longitudeEast) {
            OfflineBounds(
                south = b.latitudeSouth.coerceIn(-85.0, 85.0),
                west = b.longitudeWest.coerceIn(-180.0, 180.0),
                north = b.latitudeNorth.coerceIn(-85.0, 85.0),
                east = b.longitudeEast.coerceIn(-180.0, 180.0),
            )
        } else {
            null
        }
    }.getOrNull()
    if (projected != null) return projected

    val safeLat = fallbackLat.takeIf { it.isFinite() }?.coerceIn(-80.0, 80.0) ?: 39.0707
    val safeLon = fallbackLon.takeIf { it.isFinite() }?.coerceIn(-179.5, 179.5) ?: -75.5602
    val latHalfSpan = 0.12
    val lonHalfSpan = 0.15
    return OfflineBounds(
        south = (safeLat - latHalfSpan).coerceIn(-85.0, 85.0),
        west = (safeLon - lonHalfSpan).coerceIn(-180.0, 180.0),
        north = (safeLat + latHalfSpan).coerceIn(-85.0, 85.0),
        east = (safeLon + lonHalfSpan).coerceIn(-180.0, 180.0),
    )
}

internal suspend fun createCurrentViewportOfflineRequest(
    name: String,
    explicitBounds: OfflineBounds?,
    map: MapLibreMap?,
    styleUrl: String,
    minZoom: Double,
    maxZoom: Double,
    cacheableLayers: List<MapLayerConfig>,
): OfflineRegionRequest? {
    val resolvedBounds = explicitBounds ?: runCatching {
        val b = map?.projection?.visibleRegion?.latLngBounds ?: return@runCatching null
        OfflineBounds(
            south = b.latitudeSouth.coerceIn(-85.0, 85.0),
            west = b.longitudeWest.coerceIn(-180.0, 180.0),
            north = b.latitudeNorth.coerceIn(-85.0, 85.0),
            east = b.longitudeEast.coerceIn(-180.0, 180.0),
        )
    }.getOrNull() ?: return null

    val styleJson = withContext(Dispatchers.IO) {
        val call = AppServicesContainer.httpClient.newCall(
            Request.Builder().url(styleUrl).header("Accept", "application/json").build(),
        )
        val response = suspendCancellableCoroutine<Response> { cont ->
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    if (cont.isActive) {
                        cont.resume(response)
                    } else {
                        response.close()
                    }
                }
            })
        }
        response.use { res ->
            check(res.isSuccessful) {
                "Could not load map style for offline download: HTTP ${res.code}"
            }
            val body = res.body ?: error("Map style response was empty.")
            val maxBytes = 2 * 1024 * 1024
            val buffer = ByteArrayOutputStream()
            val chunk = ByteArray(8 * 1024)
            body.byteStream().use { input ->
                var total = 0
                while (true) {
                    val read = input.read(chunk)
                    if (read == -1) break
                    total += read
                    check(total <= maxBytes) {
                        "Map style response exceeded 2 MiB size limit."
                    }
                    buffer.write(chunk, 0, read)
                }
            }
            buffer.toString(StandardCharsets.UTF_8.name())
        }
    }

    return OfflineRegionRequest(
        name = name,
        bounds = resolvedBounds,
        baseStyleJson = styleJson,
        baseStyleUrl = styleUrl,
        cacheableLayers = cacheableLayers.filter {
            it.enabled && it.cachePolicy == CachePolicy.OFFLINE_CACHEABLE
        },
        minZoom = minZoom,
        maxZoom = maxZoom,
    )
}
