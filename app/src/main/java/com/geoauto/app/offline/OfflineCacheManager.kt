package com.geoauto.app.offline

import android.content.Context
import android.os.StatFs
import android.util.Log
import com.geoauto.app.diagnostics.DiagnosticsLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.offline.OfflineRegion
import org.maplibre.android.offline.OfflineRegionStatus
import org.maplibre.android.offline.OfflineTilePyramidRegionDefinition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.URLDecoder
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.sqrt
import kotlin.math.tan

data class OfflineBounds(
    val south: Double,
    val west: Double,
    val north: Double,
    val east: Double
) {
    init {
        require(south in -85.051129..85.051129 && north in -85.051129..85.051129 && south < north) {
            "Bounds must have valid Web Mercator latitudes and south < north."
        }
        require(west in -180.0..180.0 && east in -180.0..180.0 && west < east) {
            "Bounds must have west < east and cannot cross the antimeridian."
        }
    }

    internal fun toMapLibreBounds(): LatLngBounds =
        LatLngBounds.Builder()
            .include(LatLng(north, west))
            .include(LatLng(south, east))
            .build()
}

data class OfflineRegionRequest(
    val name: String,
    val bounds: OfflineBounds,
    val baseStyleJson: String,
    val baseStyleUrl: String,
    val cacheableLayers: List<MapLayerConfig> = emptyList(),
    val minZoom: Double = 6.0,
    val maxZoom: Double = 14.0,
    val pixelRatio: Float = 1f,
    /** Enables MapLibre's additional CJK glyph requests; the default keeps region downloads smaller. */
    val includeIdeographs: Boolean = false,
    /** Keep the transfer queued until Android reports an unmetered network. */
    val wifiUnmeteredOnly: Boolean = true
) {
    init {
        require(name.isNotBlank()) { "Region name cannot be blank." }
        require(baseStyleJson.length <= OfflineStyleComposer.MAX_BASE_STYLE_JSON_CHARS) {
            "Base style JSON exceeds maximum allowed size."
        }
        require(minZoom >= 0.0 && maxZoom <= 18.0 && minZoom <= maxZoom) {
            "Offline zoom range must be within 0..18."
        }
        require(pixelRatio > 0f) { "Pixel ratio must be greater than zero." }
    }
}

data class OfflineCacheLimits(
    val maxRegions: Int = 8,
    val maxStoredBytes: Long = 256L * 1024L * 1024L,
    val maxEstimatedTiles: Long = 20_000L,
    val maxMapLibreTileCount: Long = 60_000L,
    val estimatedBytesPerTile: Long = 24L * 1024L
) {
    init {
        require(maxRegions > 0)
        require(maxStoredBytes > 0)
        require(maxEstimatedTiles > 0)
        require(maxMapLibreTileCount > 0)
        require(estimatedBytesPerTile > 0)
    }
}

sealed interface OfflineRegionPhase {
    data object Idle : OfflineRegionPhase
    data class Downloading(val lastError: String? = null) : OfflineRegionPhase
    data object Complete : OfflineRegionPhase
    data class Failed(val error: String) : OfflineRegionPhase
}

data class OfflineRegionSummary(
    val id: Long,
    val name: String,
    val styleUrl: String? = null,
    val bounds: OfflineBounds? = null,
    val completedResources: Long = 0L,
    val requiredResources: Long = 0L,
    val completedTiles: Long = 0L,
    val completedBytes: Long = 0L,
    val phase: OfflineRegionPhase = OfflineRegionPhase.Idle,
) {
    val isComplete: Boolean
        get() = phase is OfflineRegionPhase.Complete

    val isActive: Boolean
        get() = phase is OfflineRegionPhase.Downloading

    val error: String?
        get() = when (val p = phase) {
            is OfflineRegionPhase.Downloading -> p.lastError
            is OfflineRegionPhase.Failed -> p.error
            OfflineRegionPhase.Idle,
            OfflineRegionPhase.Complete -> null
        }

    val progress: Float
        get() = if (requiredResources <= 0L) 0f
        else (completedResources.toFloat() / requiredResources).coerceIn(0f, 1f)
}

class OfflineCacheManager(
    context: Context,
    private val limits: OfflineCacheLimits = OfflineCacheLimits(),
    private val diskSpaceChecker: (requiredBytes: Long) -> Boolean = { required ->
        hasSufficientDiskSpace(context, required)
    }
) {
    private val appContext = context.applicationContext
    private val mutex = Mutex()
    private val _regions = MutableStateFlow<List<OfflineRegionSummary>>(emptyList())
    private val _lastError = MutableStateFlow<String?>(null)
    private val _storageUsedBytes = MutableStateFlow(0L)
    val regions: StateFlow<List<OfflineRegionSummary>> = _regions.asStateFlow()
    val lastError: StateFlow<String?> = _lastError.asStateFlow()
    /** Sum of MapLibre's per-region resource sizes; overlapping tiles can be counted more than once. */
    val storageUsedBytes: StateFlow<Long> = _storageUsedBytes.asStateFlow()
    val storageLimitBytes: Long get() = limits.maxStoredBytes
    val regionLimit: Int get() = limits.maxRegions

    private var offlineManager: OfflineManager? = null
    private val nativeRegions = ConcurrentHashMap<Long, OfflineRegion>()
    private val observers = ConcurrentHashMap<Long, OfflineRegion.OfflineRegionObserver>()
    private val regionErrors = ConcurrentHashMap<Long, String>()
    private val regionControlLock = Any()
    private val controlEpochGuard = RegionControlEpochGuard()

    suspend fun createRegion(request: OfflineRegionRequest): Long = mutex.withLock {
        _lastError.value = null
        val estimatedTilesPerSource = estimateTileCount(request.bounds, request.minZoom, request.maxZoom)
        val sourceCount = withContext(Dispatchers.IO) {
            require(request.baseStyleJson.length <= OfflineStyleComposer.MAX_BASE_STYLE_JSON_CHARS) {
                "Base style JSON exceeds maximum allowed size."
            }
            val baseSources = JSONObject(request.baseStyleJson).optJSONObject("sources")
                ?.let { sources ->
                    val keys = sources.keys()
                    var count = 0
                    while (keys.hasNext()) {
                        val source = sources.optJSONObject(keys.next())
                        if (source?.has("url") == true || source?.has("tiles") == true) count++
                    }
                    count
                } ?: 0
            val offlineSources = request.cacheableLayers.count {
                it.enabled && it.cachePolicy == CachePolicy.OFFLINE_CACHEABLE
            }
            maxOf(1, baseSources + offlineSources).toLong()
        }
        val estimatedTiles = estimatedTilesPerSource * sourceCount
        require(estimatedTiles <= limits.maxEstimatedTiles) {
            "Region is too large: estimated $estimatedTiles tiles exceeds the ${limits.maxEstimatedTiles} tile limit."
        }
        val estimatedBytes = estimatedTiles * limits.estimatedBytesPerTile
        require(estimatedBytes <= limits.maxStoredBytes) {
            "Region exceeds the configured offline storage budget."
        }
        if (!withContext(Dispatchers.IO) { diskSpaceChecker(estimatedBytes) }) {
            val requiredMb = (estimatedBytes + DEFAULT_DISK_HEADROOM_BYTES + (1024L * 1024L) - 1L) / (1024L * 1024L)
            val message = "Insufficient disk space for offline download. At least $requiredMb MB free (including 150 MB headroom) is required."
            _lastError.value = message
            throw IllegalStateException(message)
        }

        val styleName = "${UUID.randomUUID()}.json"
        val stylesDir = offlineStylesDir(appContext)
        val styleFile = File(stylesDir, styleName)
        var createdRegion: OfflineRegion? = null
        try {
            val composedStyle = withContext(Dispatchers.IO) {
                OfflineStyleComposer.compose(
                    baseStyleJson = request.baseStyleJson,
                    baseStyleUrl = request.baseStyleUrl,
                    cacheableLayers = request.cacheableLayers
                ).also {
                    check(persistentBasemapsDir(appContext).let { dir -> dir.mkdirs() || dir.isDirectory }) {
                        "Unable to create persistent basemaps directory."
                    }
                    check(styleFile.parentFile?.mkdirs() == true || styleFile.parentFile?.isDirectory == true) {
                        "Unable to create offline style directory."
                    }
                    writeTextAtomically(styleFile, it)
                }
            }
            check(composedStyle.isNotBlank())
            check(OfflineStyleFileServer.start(stylesDir, legacyStylesDir(appContext))) {
                OfflineStyleFileServer.lastStartError
                    ?: "Offline style server could not bind 127.0.0.1:${OfflineStyleFileServer.PORT}."
            }
            withContext(Dispatchers.Main.immediate) {
                val manager = manager()
                val existingRegions = listOfflineRegions(manager)
                existingRegions.forEach { listedRegion ->
                    val region = nativeRegions[listedRegion.id] ?: listedRegion
                    nativeRegions[region.id] = region
                    installObserver(region)
                }
                val existingSummaries = existingRegions.map { readSummary(it) }
                publish(existingSummaries)
                val storedEstimate = existingRegions.sumOf { metadataLong(it, META_ESTIMATED_BYTES) }
                require(existingRegions.size < limits.maxRegions) {
                    "Offline region limit reached (${limits.maxRegions}). Delete a region before creating another."
                }
                require(storedEstimate + estimatedBytes <= limits.maxStoredBytes) {
                    "Offline region storage budget reached. Delete an existing region to free space."
                }
                require(existingSummaries.sumOf { it.completedBytes } + estimatedBytes <= limits.maxStoredBytes) {
                    "Offline storage budget reached. Delete an existing region to free space."
                }
                val existingTiles = existingRegions.sumOf { metadataLong(it, META_ESTIMATED_TILES) }
                require(maxOf(existingTiles, existingSummaries.sumOf { it.completedTiles }) + estimatedTiles <= limits.maxEstimatedTiles) {
                    "Offline tile budget reached. Delete an existing region to continue."
                }

                manager.setOfflineMapboxTileCountLimit(limits.maxMapLibreTileCount)
                val definition = OfflineTilePyramidRegionDefinition(
                    localOfflineStyleUrl(styleFile.name),
                    request.bounds.toMapLibreBounds(),
                    request.minZoom,
                    request.maxZoom,
                    request.pixelRatio,
                    request.includeIdeographs
                )
                val metadata = JSONObject()
                    .put(META_NAME, request.name.trim())
                    .put(META_STYLE_FILE, styleFile.absolutePath)
                    .put(META_STYLE_URL, localOfflineStyleUrl(styleFile.name))
                    .put(META_ESTIMATED_TILES, estimatedTiles)
                    .put(META_ESTIMATED_BYTES, estimatedBytes)
                    .put(META_WIFI_UNMETERED_ONLY, request.wifiUnmeteredOnly)
                    .toString()
                    .toByteArray(Charsets.UTF_8)
                val region = withContext(NonCancellable) {
                    createNativeRegion(manager, definition, metadata).also { createdRegion = it }
                }
                currentCoroutineContext().ensureActive()
                nativeRegions[region.id] = region
                installObserver(region)
                // JobScheduler owns the start point so the persisted network constraint applies
                // before MapLibre begins issuing tile requests.
                region.setDownloadState(OfflineRegion.STATE_INACTIVE)
                check(
                    OfflineDownloadScheduler.scheduleDownload(
                        context = appContext,
                        regionId = region.id,
                        regionName = request.name.trim(),
                        estimatedBytes = estimatedBytes,
                        wifiUnmeteredOnly = request.wifiUnmeteredOnly
                    )
                ) { "Offline download could not be scheduled." }
                refreshOnMain(manager)
                region.id
            }
        } catch (error: Throwable) {
            var deleteStyleFile = true
            createdRegion?.let { region ->
                runCatching { OfflineDownloadScheduler.cancelDownload(appContext, region.id) }
                try {
                    withContext(NonCancellable + Dispatchers.Main.immediate) {
                        region.setDownloadState(OfflineRegion.STATE_INACTIVE)
                        deleteNativeRegion(region)
                        nativeRegions.remove(region.id)
                        observers.remove(region.id)
                        regionErrors.remove(region.id)
                        if (listOfflineRegions(manager()).isEmpty()) OfflineStyleFileServer.stop()
                    }
                } catch (cleanupError: Exception) {
                    deleteStyleFile = false
                    Log.w(TAG, "Could not remove unscheduled offline region ${region.id}", cleanupError)
                }
            }
            if (deleteStyleFile) withContext(NonCancellable + Dispatchers.IO) { styleFile.delete() }
            val sanitized = DiagnosticsLogger.sanitizeSensitiveText(
                error.message ?: error.javaClass.simpleName
            )
            Log.e(TAG, "Could not create offline region: $sanitized")
            _lastError.value = describeFailure(error, "Offline region could not be created")
            throw error
        }
    }

    suspend fun refresh(): List<OfflineRegionSummary> = try {
        mutex.withLock {
            withContext(Dispatchers.Main.immediate) {
                refreshOnMain(manager())
            }
        }
    } catch (error: Throwable) {
        val sanitized = DiagnosticsLogger.sanitizeSensitiveText(
            error.message ?: error.javaClass.simpleName
        )
        Log.e(TAG, "Could not list saved offline regions: $sanitized")
        val description = describeFailure(error, "Saved offline regions could not be loaded")
        _lastError.value = description
        throw IllegalStateException(description, error)
    }

    suspend fun pause(regionId: Long) = mutex.withLock {
        withContext(Dispatchers.Main.immediate) {
            val region = requireRegion(regionId)
            synchronized(regionControlLock) {
                controlEpochGuard.advance(regionId)
                region.setDownloadState(OfflineRegion.STATE_INACTIVE)
            }
            runCatching { OfflineDownloadScheduler.cancelDownload(appContext, regionId) }
            refreshOnMain(manager())
        }
    }

    /** Pause native MapLibre work synchronously from JobService's main-thread stop callback. */
    fun pauseFromDownloadJob(regionId: Long) {
        synchronized(regionControlLock) {
            controlEpochGuard.advance(regionId)
            nativeRegions[regionId]?.setDownloadState(OfflineRegion.STATE_INACTIVE)
        }
    }

    suspend fun failDownloadFromJob(regionId: Long, message: String) = mutex.withLock {
        withContext(Dispatchers.Main.immediate) {
            val region = nativeRegions[regionId] ?: return@withContext
            synchronized(regionControlLock) {
                controlEpochGuard.advance(regionId)
                region.setDownloadState(OfflineRegion.STATE_INACTIVE)
            }
            regionErrors[regionId] = message
            refreshOnMain(manager())
        }
    }

    suspend fun resume(regionId: Long, scheduleJob: Boolean = true) {
        val resumeEpoch = controlEpochGuard.currentEpoch(regionId)
        mutex.withLock {
            val estimatedBytes = withContext(Dispatchers.Main.immediate) {
                metadataLong(requireRegion(regionId), META_ESTIMATED_BYTES)
            }
            val wifiUnmeteredOnly = withContext(Dispatchers.Main.immediate) {
                metadataBoolean(requireRegion(regionId), META_WIFI_UNMETERED_ONLY, true)
            }
            if (!withContext(Dispatchers.IO) { diskSpaceChecker(estimatedBytes) }) {
                val requiredMb = (estimatedBytes + DEFAULT_DISK_HEADROOM_BYTES + (1024L * 1024L) - 1L) / (1024L * 1024L)
                val message = "Insufficient disk space to resume download. At least $requiredMb MB free (including 150 MB headroom) is required."
                _lastError.value = message
                throw IllegalStateException(message)
            }
            withContext(Dispatchers.Main.immediate) {
                val region = requireRegion(regionId)
                normalizeRegionMetadataIfNeeded(region)
                if (scheduleJob) {
                    regionErrors.remove(regionId)
                    // Stay inactive until the scheduler confirms the required network is available.
                    synchronized(regionControlLock) {
                        controlEpochGuard.advance(regionId)
                        region.setDownloadState(OfflineRegion.STATE_INACTIVE)
                    }
                    check(
                        OfflineDownloadScheduler.scheduleDownload(
                            context = appContext,
                            regionId = regionId,
                            regionName = metadataString(region, META_NAME).ifBlank { "Offline region $regionId" },
                            estimatedBytes = estimatedBytes,
                            wifiUnmeteredOnly = wifiUnmeteredOnly
                        )
                    ) { "Offline download could not be scheduled." }
                } else {
                    val activated = synchronized(regionControlLock) {
                        if (controlEpochGuard.shouldActivate(regionId, resumeEpoch)) {
                            region.setDownloadState(OfflineRegion.STATE_ACTIVE)
                            true
                        } else {
                            false
                        }
                    }
                    if (activated) {
                        regionErrors.remove(regionId)
                    }
                }
                refreshOnMain(manager())
            }
        }
    }

    /**
     * Recovery helper for a corrupted `mbgl-offline.db`. Deletes all saved offline regions
     * and resets MapLibre's offline database without touching credentials or Keystore keys.
     */
    suspend fun resetOfflineDatabase() = mutex.withLock {
        withContext(Dispatchers.Main.immediate) {
            val mgr = manager()
            suspendCancellableCoroutine<Unit> { continuation ->
                mgr.resetDatabase(object : OfflineManager.FileSourceCallback {
                    override fun onSuccess() {
                        synchronized(regionControlLock) {
                            controlEpochGuard.clear()
                            nativeRegions.clear()
                            observers.clear()
                            regionErrors.clear()
                        }
                        _lastError.value = null
                        if (continuation.isActive) continuation.resume(Unit)
                    }

                    override fun onError(message: String) {
                        if (continuation.isActive) {
                            continuation.resumeWithException(IllegalStateException(message))
                        }
                    }
                })
            }
            sweepOrphanedStyleFiles(emptySet())
            OfflineStyleFileServer.stop()
            publish(emptyList())
        }
    }

    internal fun sweepOrphanedStyleFiles(referencedStylePaths: Set<String>) {
        val canonicalReferenced = referencedStylePaths.mapNotNull { path ->
            runCatching { File(path).canonicalPath }.getOrNull()
        }.toSet()
        listOf(offlineStylesDir(appContext), legacyStylesDir(appContext)).forEach { dir ->
            if (!dir.isDirectory) return@forEach
            dir.listFiles { file ->
                file.isFile && file.name.endsWith(".json")
            }?.forEach { file ->
                val canonical = runCatching { file.canonicalPath }.getOrNull() ?: return@forEach
                if (canonical !in canonicalReferenced) {
                    runCatching { file.delete() }
                }
            }
        }
    }

    suspend fun cancel(regionId: Long) = deleteRegion(regionId)

    suspend fun deleteRegion(regionId: Long) = mutex.withLock {
        withContext(Dispatchers.Main.immediate) {
            val region = requireRegion(regionId)
            val stylePath = metadataString(region, META_STYLE_FILE)
            region.setDownloadState(OfflineRegion.STATE_INACTIVE)
            runCatching { OfflineDownloadScheduler.cancelDownload(appContext, regionId) }
            deleteNativeRegion(region)
            synchronized(regionControlLock) {
                controlEpochGuard.advance(regionId)
                nativeRegions.remove(regionId)
                observers.remove(regionId)
                regionErrors.remove(regionId)
            }
            if (stylePath.isNotBlank()) {
                deleteOfflineStyleFileIfContained(
                    stylePath = stylePath,
                    allowedDirs = listOf(offlineStylesDir(appContext), legacyStylesDir(appContext))
                )
            }
            val remaining = refreshOnMain(manager())
            if (remaining.isEmpty()) OfflineStyleFileServer.stop()
        }
    }

    private fun manager(): OfflineManager {
        return offlineManager ?: OfflineManager.getInstance(appContext).also { offlineManager = it }
    }

    private suspend fun refreshOnMain(manager: OfflineManager): List<OfflineRegionSummary> {
        val listedRegions = listOfflineRegions(manager)
        val regions = listedRegions.map { listedRegion ->
            val region = nativeRegions[listedRegion.id] ?: listedRegion
            nativeRegions[region.id] = region
            installObserver(region)
            region
        }
        if (regions.isNotEmpty()) {
            OfflineStyleFileServer.start(offlineStylesDir(appContext), legacyStylesDir(appContext))
        }
        val summaries = regions.map { region -> readSummary(region) }
        publish(summaries)
        return summaries
    }

    private suspend fun readSummary(region: OfflineRegion): OfflineRegionSummary =
        suspendCancellableCoroutine { continuation ->
            region.getStatus(object : OfflineRegion.OfflineRegionStatusCallback {
                override fun onStatus(status: OfflineRegionStatus?) {
                    if (continuation.isActive) {
                        if (status == null) {
                            continuation.resume(summaryFromMetadata(region))
                        } else {
                            continuation.resume(summaryFromStatus(region, status))
                        }
                    }
                }

                override fun onError(error: String?) {
                    if (continuation.isActive) continuation.resume(summaryFromMetadata(region))
                }
            })
        }

    private fun summaryFromStatus(region: OfflineRegion, status: OfflineRegionStatus): OfflineRegionSummary {
        val error = regionErrors[region.id]
        val phase = when {
            status.isComplete -> OfflineRegionPhase.Complete
            status.downloadState == OfflineRegion.STATE_ACTIVE -> OfflineRegionPhase.Downloading(lastError = error)
            error != null -> OfflineRegionPhase.Failed(error)
            else -> OfflineRegionPhase.Idle
        }
        return OfflineRegionSummary(
            id = region.id,
            name = metadataString(region, META_NAME).ifBlank { "Offline region ${region.id}" },
            styleUrl = metadataString(region, META_STYLE_FILE)
                .takeIf { it.isNotBlank() }
                ?.let {
                    val stored = metadataString(region, META_STYLE_URL)
                    val resolved = if (stored.isBlank()) localOfflineStyleUrl(File(it).name) else stored
                    normalizeLoopbackStyleUrl(resolved)
                },
            bounds = extractBounds(region),
            completedResources = status.completedResourceCount,
            requiredResources = status.requiredResourceCount,
            completedTiles = status.completedTileCount,
            completedBytes = status.completedResourceSize,
            phase = phase,
        )
    }

    private fun summaryFromMetadata(region: OfflineRegion): OfflineRegionSummary {
        val error = regionErrors[region.id]
        return OfflineRegionSummary(
            id = region.id,
            name = metadataString(region, META_NAME).ifBlank { "Offline region ${region.id}" },
            styleUrl = metadataString(region, META_STYLE_FILE)
                .takeIf { it.isNotBlank() }
                ?.let {
                    val stored = metadataString(region, META_STYLE_URL)
                    val resolved = if (stored.isBlank()) localOfflineStyleUrl(File(it).name) else stored
                    normalizeLoopbackStyleUrl(resolved)
                },
            bounds = extractBounds(region),
            phase = if (error != null) OfflineRegionPhase.Failed(error) else OfflineRegionPhase.Idle,
        )
    }

    private fun extractBounds(region: OfflineRegion): OfflineBounds? = runCatching {
        val llBounds = (region.definition as? OfflineTilePyramidRegionDefinition)?.bounds
            ?: region.definition.bounds
            ?: return@runCatching null
        val south = llBounds.latitudeSouth.coerceIn(-85.051129, 85.051129)
        val north = llBounds.latitudeNorth.coerceIn(-85.051129, 85.051129)
        val west = llBounds.longitudeWest.coerceIn(-180.0, 180.0)
        val east = llBounds.longitudeEast.coerceIn(-180.0, 180.0)
        if (south < north && west < east) {
            OfflineBounds(south = south, west = west, north = north, east = east)
        } else {
            null
        }
    }.getOrNull()

    private fun normalizeRegionMetadataIfNeeded(region: OfflineRegion) {
        val raw = runCatching { JSONObject(String(region.metadata, Charsets.UTF_8)) }.getOrNull() ?: return
        val currentUrl = raw.optString(META_STYLE_URL)
        if (currentUrl.isBlank()) return
        val normalized = normalizeLoopbackStyleUrl(currentUrl)
        if (normalized != currentUrl) {
            raw.put(META_STYLE_URL, normalized)
            region.updateMetadata(
                raw.toString().toByteArray(Charsets.UTF_8),
                object : OfflineRegion.OfflineRegionUpdateMetadataCallback {
                    override fun onUpdate(metadata: ByteArray) = Unit
                    override fun onError(error: String) = Unit
                }
            )
        }
    }

    private fun publish(summaries: List<OfflineRegionSummary>) {
        val completedBytes = summaries.sumOf { it.completedBytes }
        _storageUsedBytes.value = completedBytes
        if (completedBytes >= limits.maxStoredBytes) {
            _lastError.value = "Offline storage budget reached; active downloads are being paused."
            val boundedSummaries = summaries.map { summary ->
                if (!summary.isActive) {
                    summary
                } else {
                    synchronized(regionControlLock) {
                        controlEpochGuard.advance(summary.id)
                        nativeRegions[summary.id]?.setDownloadState(OfflineRegion.STATE_INACTIVE)
                    }
                    runCatching { OfflineDownloadScheduler.cancelDownload(appContext, summary.id) }
                    regionErrors[summary.id] = STORAGE_LIMIT_PAUSED_MESSAGE
                    summary.copy(phase = OfflineRegionPhase.Failed(STORAGE_LIMIT_PAUSED_MESSAGE))
                }
            }
            _regions.value = boundedSummaries.sortedBy { it.name.lowercase() }
        } else {
            _regions.value = summaries.sortedBy { it.name.lowercase() }
        }
    }

    private fun installObserver(region: OfflineRegion) {
        if (observers.containsKey(region.id)) return
        val observer = object : OfflineRegion.OfflineRegionObserver {
            override fun onStatusChanged(status: OfflineRegionStatus) {
                if (!nativeRegions.containsKey(region.id)) return
                val summary = summaryFromStatus(region, status)
                val newList = _regions.updateAndGet { current ->
                    if (!nativeRegions.containsKey(region.id)) return@updateAndGet current
                    val updated = current
                        .filterNot { it.id == region.id }
                        .plus(summary)
                    val completedBytes = updated.sumOf { it.completedBytes }
                    if (completedBytes >= limits.maxStoredBytes) {
                        updated.map { item ->
                            if (!item.isActive) {
                                item
                            } else {
                                item.copy(phase = OfflineRegionPhase.Failed(STORAGE_LIMIT_PAUSED_MESSAGE))
                            }
                        }.sortedBy { it.name.lowercase() }
                    } else {
                        updated.sortedBy { it.name.lowercase() }
                    }
                }
                if (!nativeRegions.containsKey(region.id)) return
                val completedBytes = newList.sumOf { it.completedBytes }
                _storageUsedBytes.value = completedBytes
                if (completedBytes >= limits.maxStoredBytes) {
                    _lastError.value = "Offline storage budget reached; active downloads are being paused."
                    newList.forEach { item ->
                        if (item.error == STORAGE_LIMIT_PAUSED_MESSAGE) {
                            regionErrors[item.id] = STORAGE_LIMIT_PAUSED_MESSAGE
                            synchronized(regionControlLock) {
                                controlEpochGuard.advance(item.id)
                                nativeRegions[item.id]?.setDownloadState(OfflineRegion.STATE_INACTIVE)
                            }
                            runCatching { OfflineDownloadScheduler.cancelDownload(appContext, item.id) }
                        }
                    }
                }
            }

            override fun onError(error: org.maplibre.android.offline.OfflineRegionError) {
                if (!nativeRegions.containsKey(region.id)) return
                regionErrors[region.id] = error.message
                _regions.update { current ->
                    if (!nativeRegions.containsKey(region.id)) return@update current
                    current.map {
                        if (it.id == region.id) {
                            val nextPhase = when (it.phase) {
                                is OfflineRegionPhase.Downloading -> OfflineRegionPhase.Downloading(lastError = error.message)
                                OfflineRegionPhase.Complete -> OfflineRegionPhase.Complete
                                OfflineRegionPhase.Idle,
                                is OfflineRegionPhase.Failed -> OfflineRegionPhase.Failed(error.message)
                            }
                            it.copy(phase = nextPhase)
                        } else {
                            it
                        }
                    }
                }
            }

            override fun mapboxTileCountLimitExceeded(limit: Long) {
                if (!nativeRegions.containsKey(region.id)) return
                val message = "MapLibre offline tile limit reached ($limit)."
                regionErrors[region.id] = message
                synchronized(regionControlLock) {
                    controlEpochGuard.advance(region.id)
                    if (nativeRegions.containsKey(region.id)) {
                        region.setDownloadState(OfflineRegion.STATE_INACTIVE)
                    }
                }
                _regions.update { current ->
                    if (!nativeRegions.containsKey(region.id)) return@update current
                    current.map {
                        if (it.id == region.id) it.copy(phase = OfflineRegionPhase.Failed(message)) else it
                    }
                }
            }
        }
        if (observers.putIfAbsent(region.id, observer) == null) {
            region.setObserver(observer)
        }
    }

    private suspend fun listOfflineRegions(manager: OfflineManager): List<OfflineRegion> =
        suspendCancellableCoroutine { continuation ->
            manager.listOfflineRegions(object : OfflineManager.ListOfflineRegionsCallback {
                override fun onList(offlineRegions: Array<OfflineRegion>?) {
                    if (continuation.isActive) continuation.resume(offlineRegions?.toList().orEmpty())
                }

                override fun onError(error: String) {
                    val description = error.takeIf { it.isNotBlank() }
                        ?: "MapLibre returned no details while listing offline regions."
                    Log.e(TAG, description)
                    if (continuation.isActive) continuation.resumeWithException(IllegalStateException(description))
                }
            })
        }

    private suspend fun createNativeRegion(
        manager: OfflineManager,
        definition: OfflineTilePyramidRegionDefinition,
        metadata: ByteArray
    ): OfflineRegion = suspendCancellableCoroutine { continuation ->
        manager.createOfflineRegion(
            definition,
            metadata,
            object : OfflineManager.CreateOfflineRegionCallback {
                override fun onCreate(offlineRegion: OfflineRegion) {
                    if (continuation.isActive) {
                        continuation.resume(offlineRegion)
                    } else {
                        offlineRegion.delete(object : OfflineRegion.OfflineRegionDeleteCallback {
                            override fun onDelete() = Unit
                            override fun onError(error: String) = Unit
                        })
                    }
                }

                override fun onError(error: String) {
                    val description = error.takeIf { it.isNotBlank() }
                        ?: "MapLibre returned no details while creating the offline region."
                    Log.e(TAG, description)
                    if (continuation.isActive) continuation.resumeWithException(IllegalStateException(description))
                }
            }
        )
    }

    private suspend fun deleteNativeRegion(region: OfflineRegion) =
        suspendCancellableCoroutine<Unit> { continuation ->
            region.delete(object : OfflineRegion.OfflineRegionDeleteCallback {
                override fun onDelete() {
                    if (continuation.isActive) continuation.resume(Unit)
                }

                override fun onError(error: String) {
                    if (continuation.isActive) continuation.resumeWithException(IllegalStateException(error))
                }
            })
        }

    private fun requireRegion(regionId: Long): OfflineRegion =
        nativeRegions[regionId] ?: error("Offline region $regionId was not found. Refresh the region list.")

    private fun metadataString(region: OfflineRegion, key: String): String =
        runCatching { JSONObject(String(region.metadata, Charsets.UTF_8)).optString(key).takeIf { it != "null" }.orEmpty() }
            .getOrDefault("")

    private fun metadataLong(region: OfflineRegion, key: String): Long =
        runCatching { JSONObject(String(region.metadata, Charsets.UTF_8)).optLong(key, 0L) }.getOrDefault(0L)

    private fun metadataBoolean(region: OfflineRegion, key: String, default: Boolean): Boolean =
        runCatching { JSONObject(String(region.metadata, Charsets.UTF_8)).optBoolean(key, default) }.getOrDefault(default)

    private fun estimateTileCount(bounds: OfflineBounds, minZoom: Double, maxZoom: Double): Long {
        return estimateTileCount(bounds, floor(minZoom).toInt(), ceil(maxZoom).toInt())
    }

    companion object {
        private const val TAG = "OfflineCacheManager"
        private const val STORAGE_LIMIT_PAUSED_MESSAGE = "Paused at the configured offline storage limit."
        const val BASEMAPS_DIRECTORY = "basemaps"
        const val EPHEMERAL_TILES_DIRECTORY = "ogc_tiles"
        const val DEFAULT_DISK_HEADROOM_BYTES = 150L * 1024L * 1024L

        private fun describeFailure(error: Throwable, fallback: String): String =
            error.message?.takeIf { it.isNotBlank() }?.let(DiagnosticsLogger::sanitizeSensitiveText)
                ?: "$fallback (${error.javaClass.simpleName})"

        internal fun writeTextAtomically(targetFile: File, content: String) {
            val parent = targetFile.parentFile
            check(parent != null && (parent.mkdirs() || parent.isDirectory)) {
                "Unable to create offline style directory."
            }
            val tmpFile = File(parent, "${targetFile.name}.tmp")
            try {
                tmpFile.writeText(content, Charsets.UTF_8)
                if (!tmpFile.renameTo(targetFile)) {
                    if (targetFile.exists()) {
                        targetFile.delete()
                    }
                    check(tmpFile.renameTo(targetFile)) {
                        "Unable to atomically persist offline style."
                    }
                }
            } catch (error: Throwable) {
                runCatching { tmpFile.delete() }
                throw error
            }
        }

        internal fun deleteOfflineStyleFileIfContained(
            stylePath: String,
            allowedDirs: List<File>
        ): Boolean {
            if (stylePath.isBlank()) return false
            val candidate = runCatching { File(stylePath).canonicalFile }.getOrNull() ?: return false
            val isContained = allowedDirs.any { dir ->
                val canonicalDir = runCatching { dir.canonicalFile }.getOrNull() ?: return@any false
                val dirPrefix = canonicalDir.path.trimEnd(File.separatorChar) + File.separatorChar
                candidate.path.startsWith(dirPrefix) && candidate.parentFile == canonicalDir
            }
            if (!isContained) return false
            return candidate.isFile && candidate.delete()
        }
        private const val STYLE_DIRECTORY = "offline_styles"
        private const val META_NAME = "name"
        private const val META_STYLE_FILE = "styleFile"
        private const val META_STYLE_URL = "styleUrl"
        private const val META_ESTIMATED_TILES = "estimatedTiles"
        private const val META_ESTIMATED_BYTES = "estimatedBytes"
        private const val META_WIFI_UNMETERED_ONLY = "wifiUnmeteredOnly"

        fun persistentBasemapsDir(context: Context): File =
            File(context.applicationContext.filesDir, BASEMAPS_DIRECTORY)

        fun offlineStylesDir(context: Context): File =
            File(persistentBasemapsDir(context), STYLE_DIRECTORY)

        private fun legacyStylesDir(context: Context): File =
            File(context.applicationContext.filesDir, STYLE_DIRECTORY)

        fun ephemeralTileCacheDir(context: Context): File =
            File(context.applicationContext.cacheDir, EPHEMERAL_TILES_DIRECTORY)

        fun clearEphemeralTileCache(context: Context): Boolean {
            val dir = ephemeralTileCacheDir(context)
            return if (!dir.exists()) true else dir.deleteRecursively()
        }

        fun hasSufficientDiskSpace(
            context: Context,
            requiredBytes: Long,
            headroomBytes: Long = DEFAULT_DISK_HEADROOM_BYTES
        ): Boolean {
            val targetDir = persistentBasemapsDir(context).apply { mkdirs() }
                .takeIf { it.exists() } ?: context.applicationContext.filesDir
            val availableBytes = runCatching { StatFs(targetDir.path).availableBytes }.getOrDefault(0L)
            return hasSufficientDiskSpace(availableBytes, requiredBytes, headroomBytes)
        }

        internal fun hasSufficientDiskSpace(
            availableBytes: Long,
            requiredBytes: Long,
            headroomBytes: Long = DEFAULT_DISK_HEADROOM_BYTES
        ): Boolean {
            val safeRequired = requiredBytes.coerceAtLeast(0L)
            val safeHeadroom = headroomBytes.coerceAtLeast(0L)
            if (safeRequired > Long.MAX_VALUE - safeHeadroom) return false
            return availableBytes >= safeRequired + safeHeadroom
        }

        internal fun normalizeLoopbackStyleUrl(url: String): String =
            url.replace(Regex("^http://localhost(:\\d+)?(?=/|$)", RegexOption.IGNORE_CASE)) { match ->
                "http://127.0.0.1${match.groupValues[1]}"
            }

        internal fun localOfflineStyleUrl(fileName: String): String {
            require(fileName.matches(Regex("[a-fA-F0-9-]+\\.json"))) { "Invalid offline style filename." }
            return "http://127.0.0.1:${OfflineStyleFileServer.PORT}/$STYLE_DIRECTORY/$fileName"
        }

        internal fun estimateTileCount(
            bounds: OfflineBounds,
            minZoom: Int,
            maxZoom: Int
        ): Long {
            var total = 0L
            for (zoom in minZoom..maxZoom) {
                val tilesPerSide = 1L shl zoom
                val westX = tileX(bounds.west, tilesPerSide)
                val eastX = tileX(bounds.east, tilesPerSide)
                val northY = tileY(bounds.north, tilesPerSide)
                val southY = tileY(bounds.south, tilesPerSide)
                total += (eastX - westX + 1L) * (southY - northY + 1L)
            }
            return total
        }

        private fun tileX(longitude: Double, tilesPerSide: Long): Long =
            floor(((longitude + 180.0) / 360.0) * tilesPerSide)
                .toLong()
                .coerceIn(0L, tilesPerSide - 1L)

        private fun tileY(latitude: Double, tilesPerSide: Long): Long {
            val radians = Math.toRadians(latitude)
            val tangent = tan(radians)
            val asinh = ln(tangent + sqrt(tangent * tangent + 1.0))
            val mercator = (1.0 - asinh / PI) / 2.0
            return floor(mercator * tilesPerSide)
                .toLong()
                .coerceIn(0L, tilesPerSide - 1L)
        }
    }
}

/** MapLibre's Android request parser accepts HTTP(S), not app-private file: URLs. */
internal object OfflineStyleFileServer {
    private val logger = java.util.logging.Logger.getLogger("OfflineStyleFileServer")
    const val PORT = 8765
    internal const val MAX_REQUEST_LINE_BYTES = 2048
    internal const val MAX_HEADER_LINE_BYTES = 2048
    internal const val MAX_HEADER_LINES = 32
    internal const val MAX_STYLE_FILE_BYTES = 5 * 1024 * 1024L
    internal const val MAX_CONCURRENT_CLIENTS = 2
    internal const val MAX_QUEUED_CLIENTS = 8
    private val clientLock = Any()
    @Volatile private var server: ServerSocket? = null
    private var acceptThread: Thread? = null
    @Volatile private var clientExecutor: java.util.concurrent.ThreadPoolExecutor? = null
    private val activeClients = java.util.concurrent.ConcurrentHashMap.newKeySet<java.net.Socket>()
    @Volatile var lastStartError: String? = null
        private set

    val isRunning: Boolean get() = server?.isClosed == false
    val localPort: Int get() = server?.takeIf { !it.isClosed }?.localPort ?: -1
    val activeClientCount: Int get() = synchronized(clientLock) { activeClients.size }

    @Synchronized fun stop() {
        synchronized(clientLock) {
            val active = server
            server = null
            active?.let { runCatching { it.close() } }
            clientExecutor?.shutdownNow()
            clientExecutor = null
            activeClients.forEach { runCatching { it.close() } }
            activeClients.clear()
        }
        // Wait for the closed listener's pending accept to unwind before rebinding.
        acceptThread?.join()
        acceptThread = null
    }

    @Synchronized fun start(directory: File, legacyDirectory: File? = null, port: Int = PORT): Boolean {
        if (server?.isClosed == false) return true
        stop()
        val socket = try {
            ServerSocket().apply {
                try {
                    // Permit restart while closed HTTP connections are still in TIME_WAIT.
                    reuseAddress = true
                    bind(InetSocketAddress(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)), port), 16)
                } catch (error: Exception) {
                    runCatching { close() }
                    throw error
                }
            }
        } catch (error: Exception) {
            lastStartError = "Offline style server could not bind 127.0.0.1:$port; saved regions remain available for management."
            logger.log(java.util.logging.Level.WARNING, lastStartError, error)
            return false
        }
        val maxTotalClients = MAX_CONCURRENT_CLIENTS + MAX_QUEUED_CLIENTS
        val executor = java.util.concurrent.ThreadPoolExecutor(
            MAX_CONCURRENT_CLIENTS,
            MAX_CONCURRENT_CLIENTS,
            0L,
            java.util.concurrent.TimeUnit.MILLISECONDS,
            java.util.concurrent.ArrayBlockingQueue(maxTotalClients),
            { runnable -> Thread(runnable, "offline-style-client").apply { isDaemon = true } },
            java.util.concurrent.ThreadPoolExecutor.AbortPolicy()
        )
        server = socket
        clientExecutor = executor
        lastStartError = null
        acceptThread = Thread({
            try {
                while (true) {
                    val client = socket.accept()
                    synchronized(clientLock) {
                        if (server !== socket || socket.isClosed || activeClients.size >= maxTotalClients) {
                            runCatching { client.close() }
                        } else {
                            activeClients.add(client)
                            try {
                                executor.execute { serveClient(client, directory, legacyDirectory) }
                            } catch (_: java.util.concurrent.RejectedExecutionException) {
                                activeClients.remove(client)
                                runCatching { client.close() }
                            }
                        }
                    }
                }
            } catch (error: Exception) {
                if (!socket.isClosed) {
                    logger.severe("Loopback style server stopped (${error.javaClass.simpleName})")
                }
            } finally {
                synchronized(clientLock) {
                    if (server === socket) {
                        runCatching { socket.close() }
                        server = null
                        clientExecutor = null
                        executor.shutdownNow()
                        activeClients.forEach { runCatching { it.close() } }
                        activeClients.clear()
                    }
                }
            }
        }, "offline-style-http").apply { isDaemon = true }
        acceptThread?.start()
        return true
    }

    private fun serveClient(client: java.net.Socket, directory: File, legacyDirectory: File?) {
        try {
            client.use {
                val parsedRequest = readBoundedHttpRequest(it)
                val output = it.getOutputStream()
                if (parsedRequest == null) {
                    logger.warning("Rejected malformed or oversized style request")
                    output.write("HTTP/1.1 400 Bad Request\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII))
                    output.flush()
                    return
                }
                val (method, rawTarget) = parsedRequest
                val fileName = rawTarget
                    .substringBefore('?')
                    .substringAfterLast('/')
                    .let { requested ->
                        runCatching { URLDecoder.decode(requested, Charsets.UTF_8.name()) }.getOrNull()
                    }
                val validName = fileName?.takeIf { it.matches(Regex("[a-fA-F0-9-]+\\.json")) }
                val file = validName?.let { name ->
                    listOfNotNull(directory, legacyDirectory)
                        .asSequence()
                        .map { dir -> File(dir, name) to dir }
                        .firstOrNull { (candidate, dir) ->
                            runCatching {
                                candidate.isFile && candidate.canonicalFile.parentFile == dir.canonicalFile
                            }.getOrDefault(false)
                        }
                        ?.first
                }
                val bytes = file
                    ?.takeIf { it.length() in 0L..MAX_STYLE_FILE_BYTES }
                    ?.readBytes()
                if (bytes == null) {
                    logger.warning("Style request was not found or exceeded size limit")
                } else {
                    logger.fine("Served offline style (${bytes.size} bytes)")
                }
                val isOk = method == "GET" && bytes != null
                val status = when {
                    method != "GET" -> "405 Method Not Allowed"
                    isOk -> "200 OK"
                    else -> "404 Not Found"
                }
                val body = if (isOk) bytes else ByteArray(0)
                output.write("HTTP/1.1 $status\r\nContent-Type: application/json\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII))
                output.write(body)
                output.flush()
            }
        } catch (error: Exception) {
            logger.warning("Ignoring failed style client request (${error.javaClass.simpleName})")
        } finally {
            activeClients.remove(client)
        }
    }

    internal fun readBoundedHttpRequest(input: InputStream): Pair<String, String>? {
        val requestLine = readBoundedLine(input, MAX_REQUEST_LINE_BYTES) ?: return null
        if (requestLine.isEmpty()) return null
        var headerCount = 0
        while (true) {
            val headerLine = readBoundedLine(input, MAX_HEADER_LINE_BYTES) ?: return null
            if (headerLine.isEmpty()) break
            headerCount++
            if (headerCount > MAX_HEADER_LINES) return null
        }
        val parts = requestLine.split(' ')
        if (parts.size < 2) return null
        return parts[0] to parts[1]
    }

    private fun readBoundedHttpRequest(client: Socket): Pair<String, String>? {
        val input = client.getInputStream()
        val deadlineNanos = System.nanoTime() + java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(CLIENT_READ_TIMEOUT_MS.toLong())
        val deadlineInput = object : InputStream() {
            override fun read(): Int {
                val remainingNanos = deadlineNanos - System.nanoTime()
                if (remainingNanos <= 0L) throw SocketTimeoutException("Offline style request timed out.")
                client.soTimeout = java.util.concurrent.TimeUnit.NANOSECONDS
                    .toMillis(remainingNanos)
                    .coerceIn(1L, Int.MAX_VALUE.toLong())
                    .toInt()
                return input.read()
            }
        }
        return readBoundedHttpRequest(deadlineInput)
    }

    private fun readBoundedLine(input: InputStream, maxBytes: Int): String? {
        val buffer = ByteArrayOutputStream(minOf(256, maxBytes))
        var count = 0
        while (true) {
            val next = input.read()
            if (next == -1) {
                return if (count == 0) null else String(buffer.toByteArray(), Charsets.US_ASCII)
            }
            if (next == '\n'.code) {
                return String(buffer.toByteArray(), Charsets.US_ASCII).removeSuffix("\r")
            }
            count++
            if (count > maxBytes) {
                return null
            }
            buffer.write(next)
        }
    }

    private const val CLIENT_READ_TIMEOUT_MS = 5_000
}

/**
 * Tracks a monotonic per-region control epoch so a synchronous pause/stop from
 * JobScheduler prevents an in-flight resume coroutine from reactivating the region.
 */
internal class RegionControlEpochGuard {
    private val epochs = ConcurrentHashMap<Long, Long>()

    fun currentEpoch(regionId: Long): Long = epochs[regionId] ?: 0L

    fun advance(regionId: Long): Long =
        epochs.compute(regionId) { _, current -> (current ?: 0L) + 1L } ?: 1L

    fun shouldActivate(regionId: Long, expectedEpoch: Long): Boolean =
        currentEpoch(regionId) == expectedEpoch

    fun clear() {
        epochs.clear()
    }
}
