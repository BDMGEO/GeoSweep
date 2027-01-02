package com.geoauto.app.offline

import android.content.Context
import android.os.StatFs
import com.geoauto.app.diagnostics.DiagnosticsLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.URLDecoder
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import timber.log.Timber
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.ceil
import kotlin.math.floor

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
    private var ledger = OfflineRegionLedger.from(emptyList())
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
                    sources.keys().asSequence().count { key ->
                        val source = sources.optJSONObject(key)
                        source?.has("url") == true || source?.has("tiles") == true
                    }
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
                val existingMetadata = existingRegions.map(::parseMetadata)
                val storedEstimate = existingMetadata.sumOf { it.estimatedBytes }
                require(existingRegions.size < limits.maxRegions) {
                    "Offline region limit reached (${limits.maxRegions}). Delete a region before creating another."
                }
                require(storedEstimate + estimatedBytes <= limits.maxStoredBytes) {
                    "Offline region storage budget reached. Delete an existing region to free space."
                }
                require(existingSummaries.sumOf { it.completedBytes } + estimatedBytes <= limits.maxStoredBytes) {
                    "Offline storage budget reached. Delete an existing region to free space."
                }
                val existingTiles = existingMetadata.sumOf { it.estimatedTiles }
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
                val metadata = OfflineRegionMetadata.encode(
                    name = request.name.trim(),
                    styleFile = styleFile.absolutePath,
                    styleUrl = localOfflineStyleUrl(styleFile.name),
                    estimatedTiles = estimatedTiles,
                    estimatedBytes = estimatedBytes,
                    wifiOnly = request.wifiUnmeteredOnly,
                )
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
                    Timber.tag(TAG).w(cleanupError, "Could not remove unscheduled offline region %s", region.id)
                }
            }
            if (deleteStyleFile) withContext(NonCancellable + Dispatchers.IO) { styleFile.delete() }
            val sanitized = DiagnosticsLogger.sanitizeSensitiveText(
                error.message ?: error.javaClass.simpleName
            )
            Timber.tag(TAG).e("Could not create offline region: %s", sanitized)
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
        Timber.tag(TAG).e("Could not list saved offline regions: %s", sanitized)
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
            val metadata = withContext(Dispatchers.Main.immediate) {
                parseMetadata(requireRegion(regionId))
            }
            val estimatedBytes = metadata.estimatedBytes
            val wifiUnmeteredOnly = metadata.wifiOnly
            if (!withContext(Dispatchers.IO) { diskSpaceChecker(estimatedBytes) }) {
                val requiredMb = (estimatedBytes + DEFAULT_DISK_HEADROOM_BYTES + (1024L * 1024L) - 1L) / (1024L * 1024L)
                val message = "Insufficient disk space to resume download. At least $requiredMb MB free (including 150 MB headroom) is required."
                _lastError.value = message
                throw IllegalStateException(message)
            }
            withContext(Dispatchers.Main.immediate) {
                val region = requireRegion(regionId)
                normalizeRegionMetadataIfNeeded(region, metadata)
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
                            regionName = metadata.name,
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
        val canonicalReferenced = referencedStylePaths.mapNotNullTo(mutableSetOf()) { path ->
            runCatching { File(path).canonicalPath }.getOrNull()
        }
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
            val stylePath = parseMetadata(region).styleFile.orEmpty()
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

    private fun summaryFromStatus(
        region: OfflineRegion,
        status: OfflineRegionStatus,
        identity: OfflineRegionSummary = summaryFromMetadata(region),
    ): OfflineRegionSummary {
        val error = regionErrors[region.id]
        val phase = when {
            status.isComplete -> OfflineRegionPhase.Complete
            status.downloadState == OfflineRegion.STATE_ACTIVE -> OfflineRegionPhase.Downloading(lastError = error)
            error != null -> OfflineRegionPhase.Failed(error)
            else -> OfflineRegionPhase.Idle
        }
        return identity.copy(
            completedResources = status.completedResourceCount,
            requiredResources = status.requiredResourceCount,
            completedTiles = status.completedTileCount,
            completedBytes = status.completedResourceSize,
            phase = phase,
        )
    }

    private fun summaryFromMetadata(region: OfflineRegion): OfflineRegionSummary {
        val error = regionErrors[region.id]
        val meta = parseMetadata(region)
        return OfflineRegionSummary(
            id = region.id,
            name = meta.name,
            styleUrl = meta.styleFile?.let {
                normalizeLoopbackStyleUrl(meta.styleUrl ?: localOfflineStyleUrl(File(it).name))
            },
            bounds = extractBounds(region),
            minZoom = region.definition.minZoom,
            maxZoom = region.definition.maxZoom,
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

    private fun normalizeRegionMetadataIfNeeded(region: OfflineRegion, metadata: OfflineRegionMetadata) {
        val currentUrl = metadata.styleUrl ?: return
        val normalized = normalizeLoopbackStyleUrl(currentUrl)
        if (normalized != currentUrl) {
            region.updateMetadata(
                metadata.withStyleUrl(normalized),
                object : OfflineRegion.OfflineRegionUpdateMetadataCallback {
                    override fun onUpdate(metadata: ByteArray) = Unit
                    override fun onError(error: String) = Unit
                }
            )
        }
    }

    private fun publish(summaries: List<OfflineRegionSummary>) {
        applyProgress { OfflineRegionLedger.from(summaries) }
    }

    private inline fun applyProgress(transform: (OfflineRegionLedger) -> OfflineRegionLedger) {
        val paused = synchronized(regionControlLock) {
            val result = transform(ledger).enforceBudget(limits.maxStoredBytes, STORAGE_LIMIT_PAUSED_MESSAGE)
            ledger = result.ledger
            _storageUsedBytes.value = ledger.bytes
            _regions.value = ledger.rows
            if (ledger.bytes >= limits.maxStoredBytes) {
                _lastError.value = "Offline storage budget reached; active downloads are being paused."
            }
            result.pause.forEach { id ->
                regionErrors[id] = STORAGE_LIMIT_PAUSED_MESSAGE
                controlEpochGuard.advance(id)
                nativeRegions[id]?.setDownloadState(OfflineRegion.STATE_INACTIVE)
            }
            result.pause
        }
        paused.forEach { id -> runCatching { OfflineDownloadScheduler.cancelDownload(appContext, id) } }
    }

    private fun installObserver(region: OfflineRegion) {
        if (observers.containsKey(region.id)) return
        // Only a local style server restart can change the region's style URL.
        var identity = summaryFromMetadata(region)
        var stylePort = OfflineStyleFileServer.activePort
        val observer = object : OfflineRegion.OfflineRegionObserver {
            override fun onStatusChanged(status: OfflineRegionStatus) {
                applyProgress { current ->
                    if (nativeRegions[region.id] !== region) return
                    if (stylePort != OfflineStyleFileServer.activePort) {
                        stylePort = OfflineStyleFileServer.activePort
                        identity = summaryFromMetadata(region)
                    }
                    current.update(summaryFromStatus(region, status, identity))
                }
            }

            override fun onError(error: org.maplibre.android.offline.OfflineRegionError) {
                if (nativeRegions[region.id] !== region) return
                regionErrors[region.id] = error.message
                applyProgress { current ->
                    if (nativeRegions[region.id] !== region) return
                    val row = current.rows.firstOrNull { it.id == region.id } ?: return
                    val phase = when (row.phase) {
                        is OfflineRegionPhase.Downloading -> OfflineRegionPhase.Downloading(error.message)
                        OfflineRegionPhase.Complete -> OfflineRegionPhase.Complete
                        else -> OfflineRegionPhase.Failed(error.message)
                    }
                    current.update(row.copy(phase = phase))
                }
            }

            override fun mapboxTileCountLimitExceeded(limit: Long) {
                if (nativeRegions[region.id] !== region) return
                val message = "MapLibre offline tile limit reached ($limit)."
                regionErrors[region.id] = message
                synchronized(regionControlLock) {
                    controlEpochGuard.advance(region.id)
                    if (nativeRegions[region.id] === region) {
                        region.setDownloadState(OfflineRegion.STATE_INACTIVE)
                    }
                }
                applyProgress { current ->
                    if (nativeRegions[region.id] !== region) return
                    val row = current.rows.firstOrNull { it.id == region.id } ?: return
                    current.update(row.copy(phase = OfflineRegionPhase.Failed(message)))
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
                    Timber.tag(TAG).e(description)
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
                    Timber.tag(TAG).e(description)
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

    private fun parseMetadata(region: OfflineRegion): OfflineRegionMetadata =
        OfflineRegionMetadata.decode(region.id, region.metadata)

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
            val tmpFile = File.createTempFile("${targetFile.name}.", ".tmp", parent)
            try {
                tmpFile.writeText(content, Charsets.UTF_8)
                try {
                    Files.move(
                        tmpFile.toPath(),
                        targetFile.toPath(),
                        StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE,
                    )
                } catch (_: AtomicMoveNotSupportedException) {
                    Files.move(
                        tmpFile.toPath(),
                        targetFile.toPath(),
                        StandardCopyOption.REPLACE_EXISTING,
                    )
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
                candidate.parentFile == canonicalDir
            }
            if (!isContained) return false
            return candidate.isFile && candidate.delete()
        }
        private const val STYLE_DIRECTORY = "offline_styles"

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

        internal fun normalizeLoopbackStyleUrl(url: String): String {
            val activePort = OfflineStyleFileServer.activePort
            return url.replace(Regex("^http://(?:localhost|127\\.0\\.0\\.1)(:\\d+)?(?=/offline_styles/|$)", RegexOption.IGNORE_CASE)) { match ->
                val portPart = if (OfflineStyleFileServer.isRunning) ":$activePort" else match.groupValues[1]
                "http://127.0.0.1$portPart"
            }
        }

        internal fun localOfflineStyleUrl(fileName: String): String {
            require(fileName.matches(Regex("[a-fA-F0-9-]+\\.json"))) { "Invalid offline style filename." }
            return "http://127.0.0.1:${OfflineStyleFileServer.activePort}/$STYLE_DIRECTORY/$fileName"
        }

        internal fun estimateTileCount(
            bounds: OfflineBounds,
            minZoom: Int,
            maxZoom: Int
        ): Long {
            var total = 0L
            for (zoom in minZoom..maxZoom) {
                val tilesPerSide = 1L shl zoom
                val westX = com.geoauto.app.geo.WebMercator.tileX(bounds.west, tilesPerSide)
                val eastX = com.geoauto.app.geo.WebMercator.tileX(bounds.east, tilesPerSide)
                val northY = com.geoauto.app.geo.WebMercator.tileY(bounds.north, tilesPerSide)
                val southY = com.geoauto.app.geo.WebMercator.tileY(bounds.south, tilesPerSide)
                total += (eastX - westX + 1L) * (southY - northY + 1L)
            }
            return total
        }
    }
}
