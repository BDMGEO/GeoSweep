package com.geoauto.app.networking

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

import android.content.Context
import com.geoauto.app.ogc.FairUseBackoffInterceptor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.Cache
import okhttp3.Interceptor
import okhttp3.MediaType
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.ForwardingSource
import okio.buffer
import java.util.LinkedHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

enum class CachePolicy {
    OFFLINE_CACHEABLE,
    REALTIME_NETWORK_ONLY
}

data class LayerCacheStats(
    val layerId: String,
    val layerName: String,
    val cachePolicy: CachePolicy,
    val diskSizeMb: Double = 0.0,
    val cachedTileCount: Long = 0L,
    val sessionHits: Int = 0,
    val sessionNetworkFetches: Int = 0,
    val lastUpdatedEpochMs: Long = 0L
) {
    val hitRatePercent: Int
        get() {
            val total = sessionHits + sessionNetworkFetches
            return if (total == 0) 0 else (sessionHits * 100) / total
        }
}

data class CacheClearResult(
    val success: Boolean,
    val message: String
)

class CacheStatsTracker internal constructor(
    private val cacheProvider: () -> Cache,
    private val publicationScope: CoroutineScope? = null,
    private val onCacheCleared: (() -> Unit)? = null
) {
    constructor(
        context: Context,
        publicationScope: CoroutineScope? = null,
        onCacheCleared: (() -> Unit)? = null
    ) : this(
        cacheProvider = { SharedOkHttpFactory.sharedCache(context.applicationContext) },
        publicationScope = publicationScope,
        onCacheCleared = onCacheCleared
    )

    private val lock = Any()
    private var clearGeneration: Long = 0L
    private val perLayerBytes = LinkedHashMap<String, Long>()
    private val perLayerTiles = LinkedHashMap<String, Long>()
    private val stats = sortedMapOf<String, LayerCacheStats>()
    private var pending = false
    private val _state = MutableStateFlow<Map<String, LayerCacheStats>>(emptyMap())
    val state: StateFlow<Map<String, LayerCacheStats>> = _state.asStateFlow()

    internal fun currentClearGeneration(): Long = synchronized(lock) { clearGeneration }

    fun registerLayer(
        layerId: String,
        layerName: String,
        cachePolicy: CachePolicy
    ) {
        synchronized(lock) {
            val old = stats[layerId]
            stats[layerId] = LayerCacheStats(
                layerId = layerId,
                layerName = layerName,
                cachePolicy = cachePolicy,
                diskSizeMb = old?.diskSizeMb ?: 0.0,
                cachedTileCount = old?.cachedTileCount ?: 0L,
                sessionHits = old?.sessionHits ?: 0,
                sessionNetworkFetches = old?.sessionNetworkFetches ?: 0,
                lastUpdatedEpochMs = old?.lastUpdatedEpochMs ?: 0L
            )
            publishLocked()
        }
    }

    fun recordResponse(
        layerId: String,
        response: Response,
        success: Boolean,
        bytesOverride: Long? = null,
        expectedGeneration: Long? = null
    ) {
        if (layerId.isBlank()) return
        synchronized(lock) {
            if (expectedGeneration != null && expectedGeneration != clearGeneration) return
            val old = stats[layerId] ?: LayerCacheStats(
                layerId = layerId,
                layerName = formatLayerDisplayName(layerId),
                cachePolicy = CachePolicy.REALTIME_NETWORK_ONLY
            )
            val isHit = response.isPureCacheHit()
            val bytes = (bytesOverride ?: extractKnownContentLength(response) ?: 0L).coerceAtLeast(0L)
            if (isHit || success) {
                perLayerBytes[layerId] = (perLayerBytes[layerId] ?: 0L) + bytes
                perLayerTiles[layerId] = (perLayerTiles[layerId] ?: 0L) + 1L
            }
            stats[layerId] = old.copy(
                diskSizeMb = ((perLayerBytes[layerId] ?: 0L) / (1024.0 * 1024.0)),
                cachedTileCount = perLayerTiles[layerId] ?: 0L,
                sessionHits = old.sessionHits + if (isHit) 1 else 0,
                sessionNetworkFetches = old.sessionNetworkFetches + if (!isHit) 1 else 0,
                lastUpdatedEpochMs = System.currentTimeMillis()
            )
            schedulePublicationLocked()
        }
    }

    fun addLayerBytes(
        layerId: String,
        bytes: Long,
        expectedGeneration: Long? = null
    ) {
        if (layerId.isBlank() || bytes <= 0L) return
        synchronized(lock) {
            if (expectedGeneration != null && expectedGeneration != clearGeneration) return
            val old = stats[layerId] ?: return
            val updatedBytes = (perLayerBytes[layerId] ?: 0L) + bytes
            perLayerBytes[layerId] = updatedBytes
            stats[layerId] = old.copy(
                diskSizeMb = updatedBytes / (1024.0 * 1024.0),
                lastUpdatedEpochMs = System.currentTimeMillis()
            )
            schedulePublicationLocked()
        }
    }

    fun resetSessionCounters(layerId: String? = null) {
        synchronized(lock) {
            if (layerId == null) {
                stats.replaceAll { _, value ->
                    value.copy(
                        sessionHits = 0,
                        sessionNetworkFetches = 0,
                        lastUpdatedEpochMs = System.currentTimeMillis()
                    )
                }
            } else {
                stats[layerId]?.let {
                    stats[layerId] = it.copy(
                        sessionHits = 0,
                        sessionNetworkFetches = 0,
                        lastUpdatedEpochMs = System.currentTimeMillis()
                    )
                }
            }
            publishLocked()
        }
    }

    fun clearLayerCache(layerId: String): CacheClearResult {
        // OkHttp exposes eviction only as a whole HTTP cache operation; URL-level eviction
        // is not public API. Evicting it does not delete saved MapLibre offline regions.
        return try {
            val cache: Cache = cacheProvider()
            cache.evictAll()
            onCacheCleared?.invoke()
            synchronized(lock) {
                clearGeneration += 1L
                perLayerBytes.clear()
                perLayerTiles.clear()
                val now = System.currentTimeMillis()
                stats.replaceAll { key, value ->
                    if (key == layerId) {
                        value.copy(
                            diskSizeMb = 0.0,
                            cachedTileCount = 0L,
                            sessionHits = 0,
                            sessionNetworkFetches = 0,
                            lastUpdatedEpochMs = now
                        )
                    } else {
                        value.copy(
                            diskSizeMb = 0.0,
                            cachedTileCount = 0L,
                            lastUpdatedEpochMs = now
                        )
                    }
                }
                publishLocked()
            }
            CacheClearResult(
                true,
                "HTTP tile cache evicted; saved MapLibre offline regions were preserved"
            )
        } catch (error: Exception) {
            CacheClearResult(false, "Unable to evict HTTP cache: ${error::class.java.simpleName}")
        }
    }

    fun clearAllLayerCaches(): CacheClearResult {
        return try {
            val cache: Cache = cacheProvider()
            cache.evictAll()
            onCacheCleared?.invoke()
            synchronized(lock) {
                clearGeneration += 1L
                perLayerBytes.clear()
                perLayerTiles.clear()
                val now = System.currentTimeMillis()
                stats.replaceAll { _, value ->
                    value.copy(
                        diskSizeMb = 0.0,
                        cachedTileCount = 0L,
                        sessionHits = 0,
                        sessionNetworkFetches = 0,
                        lastUpdatedEpochMs = now
                    )
                }
                publishLocked()
            }
            CacheClearResult(
                true,
                "All layer tile caches cleared; saved MapLibre offline regions were preserved"
            )
        } catch (error: Exception) {
            CacheClearResult(false, "Unable to evict HTTP cache: ${error::class.java.simpleName}")
        }
    }

    fun actualCacheSizeMb(cache: Cache): Double =
        cache.size().coerceAtLeast(0L) / (1024.0 * 1024.0)

    private fun schedulePublicationLocked() {
        val scope = publicationScope ?: return publishLocked()
        if (pending) return
        pending = true
        scope.launch {
            delay(50)
            synchronized(lock) {
                pending = false
                // Always snapshot current counters, including any intervening reset or clear.
                publishLocked()
            }
        }
    }

    private fun publishLocked() {
        _state.value = LinkedHashMap(stats)
    }
}

class CacheTrackingInterceptor(
    private val tracker: CacheStatsTracker
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val explicitLayerId = request.header("X-GeoAuto-Layer-Id").orEmpty()
        val generation = tracker.currentClearGeneration()
        return try {
            val response = chain.proceed(request)
            if (request.cacheControl.onlyIfCached && response.code == 504) return response
            if (response.header(FairUseBackoffInterceptor.HEADER_LOCAL_COOLDOWN) != null) return response
            val layerId = if (explicitLayerId.isNotBlank()) {
                explicitLayerId
            } else {
                inferLayerId(request, response)
            }
            if (layerId.isNotBlank()) {
                val knownBytes = extractKnownContentLength(response)
                val shouldCountBytes = response.cacheResponse != null || response.isSuccessful
                val body = response.body
                if (knownBytes != null || !shouldCountBytes) {
                    tracker.recordResponse(
                        layerId = layerId,
                        response = response,
                        success = response.isSuccessful,
                        bytesOverride = knownBytes ?: 0L,
                        expectedGeneration = generation
                    )
                    response
                } else {
                    // OkHttp reports contentLength == -1 for gzipped, chunked, and many HTTP/2 responses.
                    // Record tile/hit metadata immediately, then add exact bytes read when EOF/close occurs.
                    tracker.recordResponse(
                        layerId = layerId,
                        response = response,
                        success = response.isSuccessful,
                        bytesOverride = 0L,
                        expectedGeneration = generation
                    )
                    response.newBuilder()
                        .body(CountingResponseBody(body) { readBytes ->
                            tracker.addLayerBytes(layerId, readBytes, expectedGeneration = generation)
                        })
                        .build()
                }
            } else {
                response
            }
        } catch (error: Exception) {
            throw error
        }
    }

    private fun inferLayerId(request: okhttp3.Request, response: Response): String {
        val urlString = request.url.toString()
        if (urlString.contains("nexrad/n0q-t.cgi", ignoreCase = true) ||
            urlString.contains("nexrad-n0q", ignoreCase = true)
        ) {
            return "temporal-iem-nexrad-n0q"
        }
        if (SixHourImageryCachePolicy.isImageContentType(response) &&
            SixHourImageryCachePolicy.isActiveImageryTileUrl(request.url)
        ) {
            return "active-imagery-tiles"
        }
        return ""
    }

    private class CountingResponseBody(
        private val delegate: ResponseBody,
        private val onComplete: (Long) -> Unit
    ) : ResponseBody() {
        private val reported = AtomicBoolean(false)
        private val totalRead = AtomicLong(0L)

        private val countingSource: BufferedSource by lazy {
            object : ForwardingSource(delegate.source()) {
                override fun read(sink: Buffer, byteCount: Long): Long {
                    val read = super.read(sink, byteCount)
                    if (read > 0L) {
                        totalRead.addAndGet(read)
                    } else if (read == -1L) {
                        reportOnce()
                    }
                    return read
                }
            }.buffer()
        }

        override fun contentType(): MediaType? = delegate.contentType()
        override fun contentLength(): Long = delegate.contentLength()
        override fun source(): BufferedSource = countingSource

        override fun close() {
            reportOnce()
            delegate.close()
        }

        private fun reportOnce() {
            val bytes = totalRead.get()
            if (reported.compareAndSet(false, true) && bytes > 0L) {
                onComplete(bytes)
            }
        }
    }
}

private fun extractKnownContentLength(response: Response): Long? =
    response.body.contentLength().takeIf { it > 0L }
        ?: response.header("Content-Length")?.toLongOrNull()?.takeIf { it > 0L }
        ?: response.cacheResponse?.header("Content-Length")?.toLongOrNull()?.takeIf { it > 0L }
        ?: response.networkResponse?.header("Content-Length")?.toLongOrNull()?.takeIf { it > 0L }

internal fun formatLayerDisplayName(layerId: String): String {
    val trimmed = layerId.trim()
    return when (trimmed) {
        "temporal-iem-nexrad-n0q", "iem-nexrad-n0q" -> "NEXRAD Base Reflectivity"
        "temporal-iem-goes-east-ir", "iem-goes-east-ir" -> "GOES-East IR Satellite"
        "edr-identify" -> "Surface Weather Identify"
        "temporal-metadata" -> "Radar Timeline Metadata"
        "active-imagery-tiles" -> "Active Map Imagery"
        "widget-basemap" -> "Widget Basemap"
        "widget-ogc-overlay" -> "Widget OGC Overlay"
        else -> {
            val withoutPrefix = trimmed.removePrefix("temporal-")
            if (withoutPrefix != trimmed && withoutPrefix.isNotBlank()) {
                withoutPrefix.replace('-', ' ').replace('_', ' ').split(' ')
                    .filter { it.isNotBlank() }
                    .joinToString(" ") { word ->
                        word.replaceFirstChar { ch ->
                            if (ch.isLowerCase()) ch.titlecase(java.util.Locale.US) else ch.toString()
                        }
                    }
            } else {
                trimmed
            }
        }
    }
}
