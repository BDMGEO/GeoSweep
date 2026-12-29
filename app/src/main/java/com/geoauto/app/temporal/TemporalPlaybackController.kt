package com.geoauto.app.temporal

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeParseException
import java.util.concurrent.atomic.AtomicInteger

private const val SIX_HOURS_SECONDS = 6L * 60L * 60L
private const val MAX_GENERATED_FRAMES = 36
private const val MAX_CONFIGURED_FRAMES = 73

/**
 * Configuration for one time-enabled raster layer. The URL must use OGC tile order:
 * `{z}/{y}/{x}` (matrix, row, column).
 */
data class TemporalLayerConfig(
    val layerId: String,
    val layerName: String,
    val tileUrlTemplate: String,
    val collectionId: String? = null,
    val cadence: Duration = Duration.ofMinutes(10),
    val maxFrames: Int = MAX_GENERATED_FRAMES,
    val tileSize: Int = 256,
    val opacity: Float = 1f,
    val probeTile: TemporalTileCoordinate = TemporalTileCoordinate(0, 0, 0),
    val wmsTimeParameter: Boolean = false
) {
    init {
        require(layerId.isNotBlank()) { "layerId must not be blank" }
        require(wmsTimeParameter || (tileUrlTemplate.contains("{z}") &&
            tileUrlTemplate.contains("{y}") &&
            tileUrlTemplate.contains("{x}"))) {
            "OGC tile URL must contain {z}/{y}/{x} placeholders"
        }
        require(!cadence.isZero && !cadence.isNegative) { "cadence must be positive" }
        require(tileSize > 0) { "tileSize must be positive" }
        require(opacity in 0f..1f) { "opacity must be between 0 and 1" }
    }

    internal val boundedFrameCount: Int
        get() = maxFrames.coerceIn(1, MAX_CONFIGURED_FRAMES)
}

data class TemporalTileCoordinate(val z: Int, val x: Int, val y: Int) {
    init {
        require(z >= 0 && x >= 0 && y >= 0) { "tile coordinates must be non-negative" }
    }
}

data class TemporalExtent(
    val start: Instant?,
    val end: Instant?
)

data class TemporalFrame(
    val timestamp: Instant,
    val sourceId: String,
    val rasterLayerId: String,
    val tileUrlTemplate: String
)

data class TemporalRasterFrameSpec(
    val sourceId: String,
    val rasterLayerId: String,
    val tileUrlTemplate: String,
    val tileSize: Int,
    val maxZoom: Float = SlidingRasterFramePool.RADAR_MAX_ZOOM,
    val rasterFadeDurationMs: Long = 0L
)

/**
 * Implement with MapLibre Style operations: add a RasterSource and RasterLayer for each
 * spec, update raster-opacity to swap frames, and remove the layer before its source.
 * Calls are marshalled through [TemporalPlaybackController]'s map dispatcher.
 */
interface MapLibreTemporalLayerPort {
    fun addRasterFrame(spec: TemporalRasterFrameSpec)
    fun setRasterOpacity(rasterLayerId: String, opacity: Float)
    fun removeRasterFrame(sourceId: String, rasterLayerId: String)
}

enum class FrameAvailability {
    AVAILABLE,
    MISSING,
    FAILED
}

fun interface TemporalFramePreloader {
    suspend fun preload(layer: TemporalLayerConfig, frame: TemporalFrame): FrameAvailability
}

enum class PlaybackSpeed(val multiplier: Float) {
    ONE(1f),
    TWO(2f),
    FOUR(4f)
}

sealed interface PlaybackPhase {
    data object Empty : PlaybackPhase
    data object Paused : PlaybackPhase
    data object Seeking : PlaybackPhase
    data object Playing : PlaybackPhase
    data object Buffering : PlaybackPhase
}

data class PlaybackState(
    val phase: PlaybackPhase = PlaybackPhase.Empty,
    val currentFrameIndex: Int = 0,
    val timestamps: List<Instant> = emptyList(),
    val playbackSpeed: PlaybackSpeed = PlaybackSpeed.ONE,
    val loopPauseMs: Long = 1_200L,
    val framesLoaded: Int = 0,
    val totalFrames: Int = 0,
    val missingFrameIndices: Set<Int> = emptySet(),
    val firstPlayableFrameIndex: Int? = null,
    val latestPlayableFrameIndex: Int? = null,
    val hasMissingLatestData: Boolean = false
) {
    val isPlaying: Boolean
        get() = phase is PlaybackPhase.Playing || phase is PlaybackPhase.Buffering

    val isBuffering: Boolean
        get() = phase is PlaybackPhase.Buffering || phase is PlaybackPhase.Seeking

    val currentTimestamp: Instant?
        get() = timestamps.getOrNull(currentFrameIndex)

    val latestAvailableTimestamp: Instant?
        get() = latestPlayableFrameIndex?.let { timestamps.getOrNull(it) }

    val loadProgress: Float
        get() = if (totalFrames == 0) 0f else framesLoaded.toFloat() / totalFrames
}

/**
 * Bounded playback engine using [SlidingRasterFramePool]. Standard timelines use up to 36
 * logical frames and five-minute radar windows up to 73, while mounted MapLibre raster
 * sources/layers remain capped at <= 6 on phone or <= 3 in car mode / under memory/thermal pressure.
 */
class TemporalPlaybackController(
    private val scope: CoroutineScope,
    private val layerPort: MapLibreTemporalLayerPort,
    private val preloader: TemporalFramePreloader? = null,
    private val mapDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
    private val frameDurationMs: Long = 400L,
    private val maxConcurrentPreloads: Int = 3,
    private val lazyRetryInitialDelayMs: Long = 15_000L,
    private val frameCacheIndex: TemporalFrameCacheIndex? = null
) {
    constructor(
        scope: CoroutineScope,
        layerPort: MapLibreTemporalLayerPort,
        preloader: TemporalFramePreloader? = null,
        mapDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
        frameDurationMs: Long = 400L,
        maxConcurrentPreloads: Int = 3,
        isCarMode: Boolean,
        frameCacheIndex: TemporalFrameCacheIndex? = null
    ) : this(
        scope = scope,
        layerPort = layerPort,
        preloader = preloader,
        mapDispatcher = mapDispatcher,
        frameDurationMs = frameDurationMs,
        maxConcurrentPreloads = maxConcurrentPreloads,
        frameCacheIndex = frameCacheIndex
    ) {
        framePool.isCarMode = isCarMode
    }

    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private val _tileErrorMessage = MutableStateFlow<String?>(null)
    val tileErrorMessage: StateFlow<String?> = _tileErrorMessage.asStateFlow()

    private val lock = Any()
    private val framePool = SlidingRasterFramePool(layerPort = layerPort)
    private val availability = mutableMapOf<Int, FrameAvailability>()
    private var layer: TemporalLayerConfig? = null
    private var frames: List<TemporalFrame> = emptyList()
    private var visibleFrameIndex: Int? = null
    private var activeTargetIndex: Int = 0
    private var lastTimelineAnchor: Instant = Instant.now()
    private var generation = 0L
    private var playbackGeneration = 0L
    private var preloadJob: Job? = null
    private var playbackJob: Job? = null
    private var seekJob: Job? = null
    private var lazyRetryJob: Job? = null

    val mountedFrameCount: Int
        get() = synchronized(lock) { framePool.mountedCount }

    fun clearTileError() {
        synchronized(lock) { _tileErrorMessage.value = null }
    }

    /** Unmounted timestamps naturally retry on the next seek. Rebuild a failed
     * visible window immediately without probing unrelated locations or scans. */
    suspend fun retryMountedFrames(epochs: Collection<Long>) = withContext(mapDispatcher) {
        val target: Int
        val version: Long
        synchronized(lock) {
            if (frames.none { it.timestamp.toEpochMilli() in epochs && framePool.isMounted(it.rasterLayerId) }) {
                return@withContext
            }
            target = activeTargetIndex
            version = generation
            framePool.clearAll()
            visibleFrameIndex = null
        }
        activateIfAvailable(target, version)
    }

    suspend fun onMemoryOrThermalPressure(severe: Boolean) {
        val currentFrames: List<TemporalFrame>
        val config: TemporalLayerConfig?
        val currentIdx: Int
        val expectedGeneration: Long
        synchronized(lock) {
            framePool.severePressure = severe
            currentFrames = frames
            config = layer
            currentIdx = _state.value.currentFrameIndex
            expectedGeneration = generation
        }
        if (config != null && currentFrames.isNotEmpty()) {
            withContext(mapDispatcher) {
                synchronized(lock) {
                    if (generation != expectedGeneration) return@synchronized
                    framePool.syncWindow(
                        frames = currentFrames,
                        activeIndex = currentIdx,
                        tileSize = config.tileSize,
                        maxZoom = maxZoomFor(config),
                        rasterFadeDurationMs = 0L,
                        explicitWindowIndices = playableWindowIndicesLocked(currentIdx, currentFrames.size),
                        protectedIndex = visibleFrameIndex
                    )
                    val visible = visibleFrameIndex?.let(currentFrames::getOrNull)
                    if (visible != null && !framePool.isMounted(visible.rasterLayerId)) {
                        visibleFrameIndex = null
                    }
                }
            }
            activateIfAvailable(currentIdx, expectedGeneration)
        }
    }

    /**
     * Builds and installs a timeline. If observedTimestamps are supplied, their actual
     * uneven spacing is preserved. Otherwise the server extent end anchors cadence-based
     * frames; wall-clock time rounded down to cadence is the fallback.
     */
    suspend fun loadTimeline(
        config: TemporalLayerConfig,
        now: Instant = Instant.now(),
        serverExtent: TemporalExtent? = null,
        observedTimestamps: List<Instant> = emptyList(),
        selectedTimestamp: Instant? = null,
    ) {
        val nextGeneration: Long
        synchronized(lock) {
            generation += 1
            playbackGeneration += 1
            nextGeneration = generation
            preloadJob?.cancel()
            playbackJob?.cancel()
            seekJob?.cancel()
            lazyRetryJob?.cancel()
            preloadJob = null
            playbackJob = null
            seekJob = null
            lazyRetryJob = null
        }

        withContext(mapDispatcher) {
            synchronized(lock) {
                framePool.clearAll()
            }
        }

        val timeline = if (config.wmsTimeParameter &&
            observedTimestamps.isNotEmpty()
        ) {
            observedTimestamps.distinct().sorted().takeLast(config.boundedFrameCount)
        } else {
            generateTimeline(
                now = now,
                cadence = config.cadence,
                maxFrames = config.boundedFrameCount,
                serverExtent = serverExtent,
                observedTimestamps = observedTimestamps
            )
        }
        if (timeline.isEmpty()) {
            synchronized(lock) {
                if (nextGeneration != generation) return
                layer = config
                frames = emptyList()
                visibleFrameIndex = null
                activeTargetIndex = 0
                availability.clear()
                _tileErrorMessage.value = null
                _state.value = PlaybackState()
            }
            return
        }
        val installedFrames = timeline.map { timestamp -> createFrame(config, timestamp) }
        // Without an explicit probe, timestamps are selectable on demand. Only actual
        // viewport requests supply tile health. Never infer coverage from a scan index.
        val initialIndex = selectedTimestamp?.let { timeline.indexOf(it) }?.takeIf { it >= 0 } ?: timeline.lastIndex
        val initialToActivate: Int?
        val pendingIndices: List<Int>
        synchronized(lock) {
            if (nextGeneration != generation) return
            lastTimelineAnchor = now
            layer = config
            frames = installedFrames
            visibleFrameIndex = null
            activeTargetIndex = initialIndex
            availability.clear()
            val loadedCount = availability.values.count { it == FrameAvailability.AVAILABLE }
            val firstPlayable = firstAvailableIndexLocked()
            val latestPlayable = latestAvailableIndexLocked()
            _tileErrorMessage.value = null
            _state.value = PlaybackState(
                phase = if (preloader != null && loadedCount == 0 && timeline.isNotEmpty()) {
                    PlaybackPhase.Seeking
                } else {
                    PlaybackPhase.Paused
                },
                currentFrameIndex = initialIndex,
                timestamps = timeline,
                framesLoaded = loadedCount,
                totalFrames = timeline.size,
                firstPlayableFrameIndex = firstPlayable,
                latestPlayableFrameIndex = latestPlayable,
                hasMissingLatestData = false
            )
            initialToActivate = when {
                preloader == null || availability[initialIndex] == FrameAvailability.AVAILABLE -> initialIndex
                latestPlayable != null -> latestPlayable
                else -> null
            }
            pendingIndices = if (preloader == null) emptyList() else installedFrames.indices
                .filter { availability[it] != FrameAvailability.AVAILABLE }
                .sortedDescending()
        }

        withContext(mapDispatcher) {
            try {
                synchronized(lock) {
                    if (nextGeneration == generation) {
                        framePool.syncWindow(
                            frames = installedFrames,
                            activeIndex = initialIndex,
                            tileSize = config.tileSize,
                            maxZoom = maxZoomFor(config),
                            rasterFadeDurationMs = 0L,
                            explicitWindowIndices = playableWindowIndicesLocked(initialIndex, installedFrames.size)
                        )
                    }
                }
            } catch (error: Exception) {
                _tileErrorMessage.value = error.message ?: "Unable to mount temporal tile layer"
            }
        }

        if (initialToActivate != null) {
            activateIfAvailable(initialToActivate, nextGeneration)
        }

        if (pendingIndices.isNotEmpty()) {
            val indexedPending = pendingIndices.map { idx -> idx to installedFrames[idx] }
            launchNewestFirstPreload(
                expectedGeneration = nextGeneration,
                config = config,
                orderedFrames = indexedPending
            )
        }
    }

    suspend fun loadFromCollection(
        config: TemporalLayerConfig,
        extentClient: TemporalCollectionExtentClient,
        now: Instant = Instant.now(),
        observedTimestamps: List<Instant> = emptyList(),
        selectedTimestamp: Instant? = null,
    ) {
        val extent = config.collectionId?.let { extentClient.fetch(it) }
        loadTimeline(config, now, extent, observedTimestamps, selectedTimestamp)
    }

    /** Slides a live window by retaining overlapping layers and loading only new frames. */
    suspend fun refreshTimeline(config: TemporalLayerConfig, timestamps: List<Instant>) {
        val timeline = timestamps.distinct().sorted()
        if (timeline.isEmpty()) return
        val decision: RefreshDecision = synchronized(lock) {
            if (layer?.layerId != config.layerId || frames.isEmpty()) {
                RefreshDecision.InitialLoad
            } else {
                lastTimelineAnchor = maxOf(lastTimelineAnchor, timeline.last())
                val sameTimeline = frames.map { it.timestamp } == timeline
                if (sameTimeline) {
                    val retryIndices = frames.indices.filter { idx ->
                        val status = availability[idx]
                        status == FrameAvailability.MISSING || status == FrameAvailability.FAILED
                    }
                    // Preserve workers still fetching history. Lazy retries handle gaps meanwhile.
                    if (retryIndices.isEmpty() || preloadJob?.isActive == true) {
                        RefreshDecision.ReturnEarly
                    } else {
                        generation += 1
                        val nextGeneration = generation
                        preloadJob?.cancel()
                        lazyRetryJob?.cancel()
                        preloadJob = null
                        lazyRetryJob = null
                        RefreshDecision.ApplyWindow(
                            nextGeneration = nextGeneration,
                            nextFramesSnapshot = frames,
                            nextCurrentIndex = _state.value.currentFrameIndex.coerceIn(0, frames.lastIndex),
                            added = retryIndices.map { idx -> idx to frames[idx] },
                            activeFrameToDrop = null,
                        )
                    }
                } else {
                    generation += 1
                    val nextGeneration = generation
                    preloadJob?.cancel()
                    lazyRetryJob?.cancel()
                    preloadJob = null
                    lazyRetryJob = null
                    val oldFrames = frames
                    val byTimestamp = oldFrames.associateBy { it.timestamp }
                    val oldAvailability = oldFrames.mapIndexedNotNull { index, frame ->
                        availability[index]?.let { frame.timestamp to it }
                    }.toMap()
                    val nextFrames = timeline.map { timestamp ->
                        byTimestamp[timestamp] ?: createFrame(config, timestamp)
                    }
                    val nextIndices = nextFrames.withIndex().associate { it.value.timestamp to it.index }
                    val added = if (preloader == null) emptyList() else nextFrames.mapIndexedNotNull { index, frame ->
                        val prior = oldAvailability[frame.timestamp]
                        if (frame.timestamp in byTimestamp && prior == FrameAvailability.AVAILABLE) {
                            null
                        } else {
                            index to frame
                        }
                    }
                    val removed = oldFrames.filter { it.timestamp !in nextIndices }
                    val currentTimestamp = _state.value.currentTimestamp
                    val mappedCurrent = currentTimestamp?.let(nextIndices::get)
                    val oldVisible = visibleFrameIndex?.let(oldFrames::getOrNull)
                    val activeFrameToDrop = oldVisible?.takeIf { frame -> removed.any { it.timestamp == frame.timestamp } }
                    frames = nextFrames
                    layer = config
                    availability.clear()
                    nextFrames.forEachIndexed { index, frame ->
                        oldAvailability[frame.timestamp]?.let { availability[index] = it }
                    }
                    val latestAvailable = latestAvailableIndexLocked()
                    val nextCurrentIndex = when {
                        preloader == null && !_state.value.isPlaying &&
                            currentTimestamp == oldFrames.last().timestamp -> nextFrames.lastIndex
                        !_state.value.isPlaying && mappedCurrent != null -> mappedCurrent
                        !_state.value.isPlaying && latestAvailable != null -> latestAvailable
                        mappedCurrent != null -> mappedCurrent
                        else -> latestAvailable ?: nextFrames.lastIndex
                    }
                    visibleFrameIndex = if (activeFrameToDrop != null) null else
                        oldVisible?.let { nextIndices[it.timestamp] }
                    activeTargetIndex = nextCurrentIndex
                    val loadedCount = availability.values.count { it == FrameAvailability.AVAILABLE }
                    val missingIndices = availability.filterValues { it == FrameAvailability.MISSING }.keys
                    val firstPlayable = firstAvailableIndexLocked()
                    val missingLatest = hasMissingLatestDataLocked()
                    val selectedUnloaded = preloader != null && availability[nextCurrentIndex] == null
                    _state.update { current ->
                        val nextPhase = when {
                            current.isPlaying ->
                                if (selectedUnloaded) PlaybackPhase.Buffering else PlaybackPhase.Playing
                            selectedUnloaded && current.phase is PlaybackPhase.Seeking ->
                                PlaybackPhase.Seeking
                            else -> PlaybackPhase.Paused
                        }
                        current.copy(
                            phase = nextPhase,
                            timestamps = timeline,
                            currentFrameIndex = nextCurrentIndex,
                            totalFrames = timeline.size,
                            framesLoaded = loadedCount,
                            missingFrameIndices = missingIndices,
                            firstPlayableFrameIndex = firstPlayable,
                            latestPlayableFrameIndex = latestAvailable,
                            hasMissingLatestData = missingLatest
                        )
                    }
                    RefreshDecision.ApplyWindow(
                        nextGeneration = nextGeneration,
                        nextFramesSnapshot = nextFrames,
                        nextCurrentIndex = nextCurrentIndex,
                        added = added,
                        activeFrameToDrop = activeFrameToDrop,
                    )
                }
            }
        }
        val window = when (decision) {
            RefreshDecision.ReturnEarly -> return
            RefreshDecision.InitialLoad -> {
                loadTimeline(config, now = timeline.last(), observedTimestamps = timeline)
                return
            }
            is RefreshDecision.ApplyWindow -> decision
        }
        withContext(mapDispatcher) {
            try {
                window.activeFrameToDrop?.let { layerPort.setRasterOpacity(it.rasterLayerId, 0f) }
                synchronized(lock) {
                    if (window.nextGeneration == generation) {
                        framePool.syncWindow(
                            frames = window.nextFramesSnapshot,
                            activeIndex = window.nextCurrentIndex,
                            tileSize = config.tileSize,
                            maxZoom = maxZoomFor(config),
                            rasterFadeDurationMs = 0L,
                            explicitWindowIndices = playableWindowIndicesLocked(window.nextCurrentIndex, window.nextFramesSnapshot.size),
                            protectedIndex = visibleFrameIndex
                        )
                    }
                }
            } catch (error: Exception) {
                _tileErrorMessage.value = error.message ?: "Unable to update temporal tile window"
            }
        }
        if (window.added.isNotEmpty()) {
            launchNewestFirstPreload(
                expectedGeneration = window.nextGeneration,
                config = config,
                orderedFrames = window.added.sortedByDescending { it.first }
            )
        }
        if (preloader == null || window.activeFrameToDrop != null) {
            activateIfAvailable(window.nextCurrentIndex, window.nextGeneration)
        }
    }

    private sealed interface RefreshDecision {
        data object ReturnEarly : RefreshDecision
        data object InitialLoad : RefreshDecision
        data class ApplyWindow(
            val nextGeneration: Long,
            val nextFramesSnapshot: List<TemporalFrame>,
            val nextCurrentIndex: Int,
            val added: List<Pair<Int, TemporalFrame>>,
            val activeFrameToDrop: TemporalFrame?,
        ) : RefreshDecision
    }

    fun play() {
        synchronized(lock) {
            if (frames.isEmpty() || _state.value.isPlaying) return
            playbackGeneration += 1
            val expectedPlaybackGeneration = playbackGeneration
            _state.update { it.copy(phase = PlaybackPhase.Playing) }
            playbackJob?.cancel()
            playbackJob = scope.launch { playbackLoop(expectedPlaybackGeneration) }
        }
    }

    fun pause() {
        synchronized(lock) {
            playbackGeneration += 1
            _state.update { current ->
                current.copy(
                    phase = if (frames.isEmpty()) PlaybackPhase.Empty else PlaybackPhase.Paused
                )
            }
            playbackJob?.cancel()
            playbackJob = null
            if (preloader == null && frames.isNotEmpty()) {
                val target = activeTargetIndex
                val version = generation
                scope.launch { syncWindowTo(target, version) }
            }
        }
    }

    fun seekTo(index: Int) {
        synchronized(lock) {
            if (frames.isEmpty()) return
            val rawBounded = index.coerceIn(0, frames.lastIndex)
            val firstPlayable = firstAvailableIndexLocked()
            // Never allow seeking into empty/unloaded slices before the first available timestep.
            val boundedIndex = if (firstPlayable != null && rawBounded < firstPlayable) {
                firstPlayable
            } else {
                rawBounded
            }
            val expectedGeneration = generation
            activeTargetIndex = boundedIndex
            val isUnloaded = preloader != null && availability[boundedIndex] == null
            _state.update { current ->
                val nextPhase = when {
                    current.isPlaying ->
                        if (isUnloaded) PlaybackPhase.Buffering else PlaybackPhase.Playing
                    isUnloaded -> PlaybackPhase.Seeking
                    else -> PlaybackPhase.Paused
                }
                current.copy(
                    phase = nextPhase,
                    currentFrameIndex = boundedIndex,
                )
            }
            seekJob?.cancel()
            seekJob = scope.launch {
                activateIfAvailable(boundedIndex, expectedGeneration)
                syncWindowTo(boundedIndex, expectedGeneration)
            }
        }
    }

    fun setPlaybackSpeed(speed: PlaybackSpeed) {
        synchronized(lock) { _state.update { it.copy(playbackSpeed = speed) } }
    }

    fun setLoopPause(loopPauseMs: Long) {
        val clamped = loopPauseMs.coerceAtLeast(0L)
        synchronized(lock) { _state.update { it.copy(loopPauseMs = clamped) } }
    }

    fun setOpacity(opacity: Float) {
        val boundedOpacity = opacity.coerceIn(0f, 1f)
        val active: Int
        val activeFrame: TemporalFrame
        val expectedGeneration: Long
        synchronized(lock) {
            val wasHidden = layer?.opacity == 0f
            layer = layer?.copy(opacity = boundedOpacity)
            if (preloader == null && wasHidden != (boundedOpacity == 0f)) {
                val target = activeTargetIndex
                val version = generation
                scope.launch {
                    syncWindowTo(target, version)
                    if (!wasHidden) return@launch
                    activateIfAvailable(target, version)
                }
                return
            }
            active = visibleFrameIndex ?: return
            activeFrame = frames.getOrNull(active) ?: return
            expectedGeneration = generation
        }
        scope.launch {
            withContext(mapDispatcher) {
                synchronized(lock) {
                    if (generation == expectedGeneration &&
                        visibleFrameIndex == active &&
                        frames.getOrNull(active)?.rasterLayerId == activeFrame.rasterLayerId
                    ) {
                        layerPort.setRasterOpacity(activeFrame.rasterLayerId, boundedOpacity)
                    }
                }
            }
        }
    }

    suspend fun close() {
        synchronized(lock) {
            generation += 1
            playbackGeneration += 1
            preloadJob?.cancel()
            playbackJob?.cancel()
            seekJob?.cancel()
            lazyRetryJob?.cancel()
            preloadJob = null
            playbackJob = null
            seekJob = null
            lazyRetryJob = null
        }
        withContext(mapDispatcher) {
            synchronized(lock) {
                framePool.clearAll()
            }
        }
        synchronized(lock) {
            layer = null
            frames = emptyList()
            visibleFrameIndex = null
            activeTargetIndex = 0
            availability.clear()
            _tileErrorMessage.value = null
            _state.value = PlaybackState()
        }
    }

    private suspend fun playbackLoop(expectedPlaybackGeneration: Long) {
        while (currentCoroutineContext().isActive) {
            val current: PlaybackState
            val currentFrames: List<TemporalFrame>
            val expectedGeneration: Long
            synchronized(lock) {
                if (playbackGeneration != expectedPlaybackGeneration || !_state.value.isPlaying) {
                    return
                }
                current = _state.value
                currentFrames = frames
                expectedGeneration = generation
            }
            if (currentFrames.isEmpty()) {
                synchronized(lock) {
                    if (playbackGeneration == expectedPlaybackGeneration) {
                        playbackGeneration += 1
                        _state.update { it.copy(phase = PlaybackPhase.Empty) }
                        playbackJob?.cancel()
                        playbackJob = null
                    }
                }
                return
            }

            // Explicit probes can exclude missing frames. On-demand timelines use the service cadence.
            val nextIndex = synchronized(lock) {
                if (playbackGeneration != expectedPlaybackGeneration || !_state.value.isPlaying) {
                    return
                }
                nextPlayableIndex(current.currentFrameIndex, currentFrames.size)
            }
            if (nextIndex == null) {
                synchronized(lock) {
                    if (playbackGeneration != expectedPlaybackGeneration || !_state.value.isPlaying) {
                        return
                    }
                    _state.update { it.copy(phase = PlaybackPhase.Buffering) }
                }
                delay(100L)
                continue
            }
            synchronized(lock) {
                if (playbackGeneration != expectedPlaybackGeneration || !_state.value.isPlaying) {
                    return
                }
                activeTargetIndex = nextIndex
                _state.update { it.copy(phase = PlaybackPhase.Playing, currentFrameIndex = nextIndex) }
            }
            activateIfAvailable(nextIndex, expectedGeneration, expectedPlaybackGeneration)
            syncWindowTo(nextIndex, expectedGeneration, expectedPlaybackGeneration)
            val duration = (frameDurationMs / current.playbackSpeed.multiplier).toLong().coerceAtLeast(1L)
            delay(duration)
            if (nextIndex == lastAvailableIndexSnapshot(currentFrames.size)) {
                delay(_state.value.loopPauseMs)
            }
        }
    }

    /** Must be called while holding [lock]. */
    private fun firstAvailableIndexLocked(): Int? =
        if (preloader == null) frames.indices.firstOrNull() else availability.entries
            .asSequence()
            .filter { it.value == FrameAvailability.AVAILABLE }
            .minOfOrNull { it.key }

    /** Must be called while holding [lock]. */
    private fun latestAvailableIndexLocked(): Int? =
        if (preloader == null) frames.indices.lastOrNull() else availability.entries
            .asSequence()
            .filter { it.value == FrameAvailability.AVAILABLE }
            .maxOfOrNull { it.key }

    /** Must be called while holding [lock]. */
    private fun hasMissingLatestDataLocked(): Boolean {
        if (frames.isEmpty()) return false
        val latestAvailable = latestAvailableIndexLocked()
        val startCheck = if (latestAvailable != null) latestAvailable + 1 else 0
        if (startCheck > frames.lastIndex) return false
        return (startCheck..frames.lastIndex).any { idx ->
            val status = availability[idx]
            status == FrameAvailability.MISSING || status == FrameAvailability.FAILED
        }
    }

    private fun lastAvailableIndexSnapshot(size: Int): Int = synchronized(lock) {
        availability.entries
            .asSequence()
            .filter { it.value == FrameAvailability.AVAILABLE }
            .maxOfOrNull { it.key }
            ?: (size - 1).coerceAtLeast(0)
    }

    /** Must be called while holding [lock]. */
    private fun playableWindowIndicesLocked(activeIndex: Int, totalFrames: Int): List<Int> {
        if (totalFrames <= 0) return emptyList()
        val cap = minOf(
            framePool.capacity,
            if (framePool.isCarMode || framePool.severePressure) {
                SlidingRasterFramePool.MAX_MOUNTED_CONSTRAINED
            } else {
                SlidingRasterFramePool.MAX_MOUNTED_PHONE
            }
        )
        val center = activeIndex.coerceIn(0, totalFrames - 1)
        if (preloader == null) {
            // Keep one upcoming frame warm only during playback. A paused pan must
            // never fan out into requests for hidden timestamps.
            if (layer?.opacity == 0f) return emptyList()
            return if (_state.value.isPlaying && totalFrames > 1 && !framePool.severePressure) {
                listOf(center, (center + 1) % totalFrames)
            } else listOf(center)
        }
        val ordered = ArrayList<Int>(cap)
        ordered.add(center)
        visibleFrameIndex?.takeIf { it in 0 until totalFrames && it !in ordered }?.let(ordered::add)

        // Pre-mount upcoming AVAILABLE playable frames (including wrapping from newest to
        // firstAvailableIndexLocked) so loop wraps never flash an unmounted empty frame.
        // Do not mount unprobed, MISSING, or FAILED frames so MapLibre does not burst
        // viewport tile requests against the host while the latest image is still loading.
        var cursor = center
        val lookaheadLimit = (cap - ordered.size).coerceAtLeast(0)
        repeat(lookaheadLimit) {
            val next = nextPlayableIndex(cursor, totalFrames) ?: return@repeat
            if (next !in ordered) {
                ordered.add(next)
            }
            cursor = next
        }

        // Fill any remaining slots newest-first with AVAILABLE frames only.
        if (ordered.size < cap) {
            for (step in 1 until totalFrames) {
                if (ordered.size >= cap) break
                val olderNeighbor = center - step
                if (olderNeighbor >= 0 &&
                    olderNeighbor !in ordered &&
                    availability[olderNeighbor] == FrameAvailability.AVAILABLE
                ) {
                    ordered.add(olderNeighbor)
                }
            }
        }
        if (ordered.size < cap) {
            for (idx in (totalFrames - 1) downTo 0) {
                if (ordered.size >= cap) break
                if (idx !in ordered && availability[idx] == FrameAvailability.AVAILABLE) {
                    ordered.add(idx)
                }
            }
        }
        return ordered
    }

    /**
     * Fetches the single newest frame first so backfill probes never compete with it for
     * host rate-limit budget, then backfills remaining frames newest-to-oldest.
     */
    private fun launchNewestFirstPreload(
        expectedGeneration: Long,
        config: TemporalLayerConfig,
        orderedFrames: List<Pair<Int, TemporalFrame>>
    ) {
        if (orderedFrames.isEmpty()) return
        val jobToStart = synchronized(lock) {
            if (expectedGeneration == generation && layer != null) {
                scope.launch(start = CoroutineStart.LAZY) {
                    val (latestIndex, latestFrame) = orderedFrames.first()
                    val latestResult = preloadFrameSafely(config, latestFrame)
                    onFramePreloaded(expectedGeneration, latestIndex, latestResult)

                    val backfill = orderedFrames.drop(1)
                    if (backfill.isEmpty()) return@launch
                    val workerCount = minOf(maxConcurrentPreloads.coerceAtLeast(1), backfill.size)
                    // Atomic ascending cursor over descending backfill guarantees strict newest-to-oldest dispatch.
                    val cursor = AtomicInteger(0)
                    coroutineScope {
                        repeat(workerCount) {
                            launch {
                                while (true) {
                                    val pos = cursor.getAndIncrement()
                                    if (pos >= backfill.size) break
                                    val (index, frame) = backfill[pos]
                                    val result = preloadFrameSafely(config, frame)
                                    onFramePreloaded(expectedGeneration, index, result)
                                }
                            }
                        }
                    }
                }.also { preloadJob = it }
            } else {
                null
            }
        }
        jobToStart?.start()
    }

    private suspend fun preloadFrameSafely(
        config: TemporalLayerConfig,
        frame: TemporalFrame
    ): FrameAvailability = try {
        checkNotNull(preloader).preload(config, frame)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        FrameAvailability.FAILED
    }

    /** Must be called while holding [lock]. */
    private fun nextPlayableIndex(currentIndex: Int, size: Int): Int? {
        if (size <= 0) return null
        for (step in 1..size) {
            val candidate = (currentIndex + step) % size
            if (candidate == currentIndex) return null
            if (preloader == null || availability[candidate] == FrameAvailability.AVAILABLE) return candidate
        }
        return null
    }

    private fun createFrame(config: TemporalLayerConfig, timestamp: Instant): TemporalFrame {
        val safeLayerId = config.layerId.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val frameId = "${safeLayerId}-${timestamp.epochSecond}-${timestamp.nano}"
        return TemporalFrame(
            timestamp = timestamp,
            sourceId = "$frameId-source",
            rasterLayerId = "$frameId-layer",
            tileUrlTemplate = when {
                config.wmsTimeParameter -> IemRadarWmsUrlBuilder.build(config.tileUrlTemplate, timestamp)
                else -> TemporalTileUrlBuilder.build(config.tileUrlTemplate, timestamp)
            }
        )
    }

    internal suspend fun onFramePreloaded(
        expectedGeneration: Long,
        index: Int,
        result: FrameAvailability,
        fromLazyRetry: Boolean = false
    ) {
        var recordedFrame: TemporalFrame? = null
        var recordedConfig: TemporalLayerConfig? = null
        var recordedAnchor: Instant? = null
        val indexToActivate: Int?
        val indexToSync: Int?
        synchronized(lock) {
            if (generation != expectedGeneration || index !in frames.indices) return
            if (fromLazyRetry && availability[index] == FrameAvailability.AVAILABLE && result != FrameAvailability.AVAILABLE) {
                return
            }
            // Snapshot from availability before mutating so concurrent completions cannot
            // observe stale _state.value while another worker is inside activateIfAvailable().
            val prevLatestPlayable = latestAvailableIndexLocked()
            val prevHadMissingLatest = hasMissingLatestDataLocked()

            availability[index] = result
            if (result == FrameAvailability.AVAILABLE) {
                recordedFrame = frames[index]
                recordedConfig = layer
                recordedAnchor = lastTimelineAnchor
            }
            val latestPlayable = latestAvailableIndexLocked()

            var nextCurrent = activeTargetIndex.coerceIn(0, frames.lastIndex)
            val selectedStatus = availability[nextCurrent]
            if (!_state.value.isPlaying && latestPlayable != null) {
                if (
                    nextCurrent == frames.lastIndex &&
                    (selectedStatus == FrameAvailability.MISSING || selectedStatus == FrameAvailability.FAILED)
                ) {
                    // Freeze on the last available image when the newest slice is missing/failed.
                    nextCurrent = latestPlayable
                } else if (
                    prevHadMissingLatest &&
                    result == FrameAvailability.AVAILABLE &&
                    index == latestPlayable &&
                    (prevLatestPlayable == null || nextCurrent == prevLatestPlayable || nextCurrent == frames.lastIndex)
                ) {
                    // Once newer data becomes available after a missing-data freeze, advance to it.
                    nextCurrent = latestPlayable
                }
            }
            activeTargetIndex = nextCurrent

            if (result == FrameAvailability.FAILED) {
                val failedFrame = frames.getOrNull(index)
                _tileErrorMessage.value = if (failedFrame != null) {
                    "Tile frame unavailable at ${failedFrame.timestamp}"
                } else {
                    "Tile frame unavailable"
                }
            } else if (result == FrameAvailability.AVAILABLE && availability.values.none { it == FrameAvailability.FAILED }) {
                _tileErrorMessage.value = null
            }
            if (!fromLazyRetry && (result == FrameAvailability.MISSING || result == FrameAvailability.FAILED)) {
                scheduleLazyRetryIfNeededLocked(expectedGeneration)
            }
            indexToActivate = if (
                availability[nextCurrent] == FrameAvailability.AVAILABLE &&
                visibleFrameIndex != nextCurrent
            ) {
                nextCurrent
            } else {
                null
            }
            indexToSync = if (
                indexToActivate == null &&
                result == FrameAvailability.AVAILABLE &&
                index in playableWindowIndicesLocked(nextCurrent, frames.size)
            ) {
                nextCurrent
            } else {
                null
            }
            if (indexToActivate == null && indexToSync == null) {
                publishPreloadStateLocked(nextCurrent)
            }
        }
        if (indexToActivate != null) {
            activateIfAvailable(indexToActivate, expectedGeneration)
            synchronized(lock) {
                if (generation == expectedGeneration && frames.isNotEmpty()) {
                    publishPreloadStateLocked(activeTargetIndex.coerceIn(0, frames.lastIndex))
                }
            }
        } else if (indexToSync != null) {
            syncWindowTo(indexToSync, expectedGeneration)
            synchronized(lock) {
                if (generation == expectedGeneration && frames.isNotEmpty()) {
                    publishPreloadStateLocked(activeTargetIndex.coerceIn(0, frames.lastIndex))
                }
            }
        }
        val frameToRecord = recordedFrame
        val configToRecord = recordedConfig
        val anchorToRecord = recordedAnchor
        if (frameToRecord != null &&
            configToRecord != null &&
            anchorToRecord != null &&
            !frameToRecord.timestamp.isBefore(anchorToRecord.minusSeconds(SIX_HOURS_SECONDS))
        ) {
            val cache = frameCacheIndex ?: return
            withContext(Dispatchers.IO) {
                cache.recordAvailable(
                    layerId = configToRecord.layerId,
                    tileUrlTemplate = configToRecord.tileUrlTemplate,
                    timestamp = frameToRecord.timestamp,
                    now = anchorToRecord
                )
            }
        }
    }

    /** Must be called while holding [lock]. */
    private fun publishPreloadStateLocked(currentIndex: Int) {
        val loadedCount = availability.values.count { it == FrameAvailability.AVAILABLE }
        val missing = availability.filterValues { it == FrameAvailability.MISSING }.keys
        val firstPlayable = firstAvailableIndexLocked()
        val latestPlayable = latestAvailableIndexLocked()
        val missingLatest = hasMissingLatestDataLocked()
        val finalSelectedStatus = availability[currentIndex]
        _state.update { current ->
            val nextPhase = when {
                current.isPlaying ->
                    if (finalSelectedStatus == null) PlaybackPhase.Buffering else PlaybackPhase.Playing
                current.phase is PlaybackPhase.Seeking && finalSelectedStatus == null ->
                    PlaybackPhase.Seeking
                else -> PlaybackPhase.Paused
            }
            current.copy(
                phase = nextPhase,
                currentFrameIndex = currentIndex,
                framesLoaded = loadedCount,
                missingFrameIndices = missing,
                firstPlayableFrameIndex = firstPlayable,
                latestPlayableFrameIndex = latestPlayable,
                hasMissingLatestData = missingLatest,
            )
        }
    }

    /** Must be called while holding [lock]. */
    private fun scheduleLazyRetryIfNeededLocked(expectedGeneration: Long) {
        if (lazyRetryInitialDelayMs <= 0L) return
        if (lazyRetryJob?.isActive == true) return
        val hasPendingRetry = frames.indices.any { idx ->
            val status = availability[idx]
            status == FrameAvailability.MISSING || status == FrameAvailability.FAILED
        }
        if (!hasPendingRetry) return
        lazyRetryJob = scope.launch {
            lazyRetryLoop(expectedGeneration)
        }
    }

    private suspend fun lazyRetryLoop(expectedGeneration: Long) {
        var attempt = 0
        while (attempt < 5) {
            val preloadActive = synchronized(lock) {
                if (generation != expectedGeneration) return
                preloadJob?.isActive == true
            }
            if (preloadActive) {
                delay(minOf(lazyRetryInitialDelayMs, 5_000L))
                continue
            }
            val backoffMs = minOf(lazyRetryInitialDelayMs * (1L shl attempt), 60_000L)
            delay(backoffMs)
            val config: TemporalLayerConfig
            val targets: List<Pair<Int, TemporalFrame>>
            var skipPass = false
            synchronized(lock) {
                if (generation != expectedGeneration) return
                if (preloadJob?.isActive == true) {
                    skipPass = true
                    config = layer ?: return
                    targets = emptyList()
                } else {
                    config = layer ?: return
                    targets = frames.indices
                        .filter { idx ->
                            val status = availability[idx]
                            status == FrameAvailability.MISSING || status == FrameAvailability.FAILED
                        }
                        .sortedDescending()
                        .map { idx -> idx to frames[idx] }
                }
            }
            if (skipPass) continue
            if (targets.isEmpty()) return
            attempt += 1
            for ((idx, frame) in targets) {
                val stillSameGenerationAndIdle = synchronized(lock) {
                    if (generation != expectedGeneration) return
                    preloadJob?.isActive != true
                }
                if (!stillSameGenerationAndIdle) break
                val result = try {
                    checkNotNull(preloader).preload(config, frame)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    FrameAvailability.FAILED
                }
                onFramePreloaded(expectedGeneration, idx, result, fromLazyRetry = true)
            }
        }
    }

    private suspend fun syncWindowTo(
        index: Int,
        expectedGeneration: Long,
        expectedPlaybackGeneration: Long? = null
    ) {
        val config: TemporalLayerConfig
        val currentFrames: List<TemporalFrame>
        synchronized(lock) {
            if (generation != expectedGeneration) return
            if (expectedPlaybackGeneration != null &&
                (playbackGeneration != expectedPlaybackGeneration || !_state.value.isPlaying)
            ) {
                return
            }
            config = layer ?: return
            currentFrames = frames
            if (index !in currentFrames.indices) return
        }
        withContext(mapDispatcher) {
            try {
                synchronized(lock) {
                    if (expectedPlaybackGeneration != null &&
                        (playbackGeneration != expectedPlaybackGeneration || !_state.value.isPlaying)
                    ) {
                        return@withContext
                    }
                    if (generation == expectedGeneration &&
                        layer == config &&
                        frames === currentFrames &&
                        activeTargetIndex == index
                    ) {
                        framePool.syncWindow(
                            frames = currentFrames,
                            activeIndex = index,
                            tileSize = config.tileSize,
                            maxZoom = maxZoomFor(config),
                            rasterFadeDurationMs = 0L,
                            explicitWindowIndices = playableWindowIndicesLocked(index, currentFrames.size),
                            protectedIndex = visibleFrameIndex
                        )
                        val visible = visibleFrameIndex?.let(currentFrames::getOrNull)
                        if (visible != null && !framePool.isMounted(visible.rasterLayerId)) {
                            visibleFrameIndex = null
                        }
                    }
                }
            } catch (error: Exception) {
                _tileErrorMessage.value = error.message ?: "Unable to update temporal tile layer"
            }
        }
    }

    private suspend fun activateIfAvailable(
        index: Int,
        expectedGeneration: Long,
        expectedPlaybackGeneration: Long? = null
    ) {
        withContext(mapDispatcher) {
            try {
                synchronized(lock) {
                    if (generation != expectedGeneration ||
                        activeTargetIndex != index ||
                        (preloader != null && availability[index] != FrameAvailability.AVAILABLE)
                    ) {
                        return@withContext
                    }
                    if (expectedPlaybackGeneration != null &&
                        (playbackGeneration != expectedPlaybackGeneration || !_state.value.isPlaying)
                    ) {
                        return@withContext
                    }
                    val config = layer ?: return@withContext
                    if (preloader == null && config.opacity == 0f) return@withContext
                    val frame = frames.getOrNull(index) ?: return@withContext
                    val previous = visibleFrameIndex?.let(frames::getOrNull)
                    if (!framePool.isMounted(frame.rasterLayerId)) {
                        framePool.syncWindow(
                            frames = frames,
                            activeIndex = index,
                            tileSize = config.tileSize,
                            maxZoom = maxZoomFor(config),
                            explicitWindowIndices = playableWindowIndicesLocked(index, frames.size),
                            protectedIndex = visibleFrameIndex
                        )
                    } else if (visibleFrameIndex == index) {
                        return@withContext
                    }
                    com.geoauto.app.map.PerfTrace.section("geosweep.playback.activateFrame") {
                        layerPort.setRasterOpacity(frame.rasterLayerId, config.opacity)
                        if (previous != null && previous.rasterLayerId != frame.rasterLayerId &&
                            framePool.isMounted(previous.rasterLayerId)) {
                            layerPort.setRasterOpacity(previous.rasterLayerId, 0f)
                        }
                    }
                    visibleFrameIndex = index
                }
            } catch (error: Exception) {
                _tileErrorMessage.value = error.message ?: "Unable to activate temporal tile layer"
            }
        }
    }

    private fun maxZoomFor(config: TemporalLayerConfig): Float =
        if (config.wmsTimeParameter) SlidingRasterFramePool.RADAR_MAX_ZOOM else 18f
}

/**
 * Generates a rolling six-hour timeline. Explicit timestamps retain non-uniform cadence;
 * otherwise frames are cadence-spaced and anchored at the server's latest extent end.
 */
fun generateTimeline(
    now: Instant,
    cadence: Duration,
    maxFrames: Int = MAX_GENERATED_FRAMES,
    serverExtent: TemporalExtent? = null,
    observedTimestamps: List<Instant> = emptyList()
): List<Instant> {
    require(!cadence.isZero && !cadence.isNegative) { "cadence must be positive" }
    val boundedCount = maxFrames.coerceIn(1, MAX_GENERATED_FRAMES)
    val observedLatest = observedTimestamps.maxOrNull()
    val end = serverExtent?.end ?: observedLatest ?: floorToCadence(now, cadence)
    if (boundedCount == 1) return listOf(end)
    val start = end.minusSeconds(SIX_HOURS_SECONDS)

    if (observedTimestamps.isNotEmpty()) {
        val timestamps = observedTimestamps.asSequence()
            .filter { !it.isBefore(start) && !it.isAfter(end) }
            .distinct()
            .sorted()
            .toList()
            .takeLast(boundedCount)
        if (timestamps.isNotEmpty()) return timestamps
    }

    val cadenceMillis = cadence.toMillis().coerceAtLeast(1L)
    val windowMillis = SIX_HOURS_SECONDS * 1_000L
    val estimatedCount = windowMillis / cadenceMillis + 1L
    val candidates = mutableListOf<Instant>()
    if (estimatedCount <= 10_000L) {
        var cursor = end
        while (!cursor.isBefore(start)) {
            candidates.add(cursor)
            cursor = cursor.minusMillis(cadenceMillis)
        }
        candidates.reverse()
        if (candidates.firstOrNull() != start) candidates.add(0, start)
    } else {
        // Avoid allocating an unbounded list for accidentally sub-second cadences.
        repeat(boundedCount) { index ->
            val offset = windowMillis * index / (boundedCount - 1).coerceAtLeast(1)
            candidates.add(start.plusMillis(offset))
        }
    }

    if (candidates.size <= boundedCount) return candidates
    return (0 until boundedCount).map { index ->
        val sourceIndex = index.toLong() * (candidates.lastIndex) / (boundedCount - 1).coerceAtLeast(1)
        candidates[sourceIndex.toInt()]
    }
}

private fun floorToCadence(instant: Instant, cadence: Duration): Instant {
    val millis = cadence.toMillis()
    require(millis > 0) { "cadence must be at least one millisecond" }
    val epochMillis = instant.toEpochMilli()
    return Instant.ofEpochMilli(Math.floorDiv(epochMillis, millis) * millis)
}

/**
 * Builds query parameters using OkHttp so ISO-8601 datetime punctuation is encoded.
 * Existing datetime/f parameters are replaced; OGC `{z}/{y}/{x}` placeholders survive.
 */
object TemporalTileUrlBuilder {
    fun build(template: String, timestamp: Instant): String {
        val tokenMap = mapOf(
            "{z}" to "__TEMPORAL_Z__",
            "{y}" to "__TEMPORAL_Y__",
            "{x}" to "__TEMPORAL_X__"
        )
        var protectedTemplate = template
        tokenMap.forEach { (token, marker) -> protectedTemplate = protectedTemplate.replace(token, marker) }
        val builder = protectedTemplate.toHttpUrl().newBuilder()
            .removeAllQueryParameters("datetime")
            .addQueryParameter("datetime", timestamp.toString())
            .removeAllQueryParameters("f")
            .addQueryParameter("f", "png")
        var result = builder.build().toString()
        tokenMap.forEach { (token, marker) -> result = result.replace(marker, token) }
        return result
    }
}

/** Builds a WMS 1.1.1 tiled request while preserving MapLibre's bbox token. */
object IemRadarWmsUrlBuilder {
    const val ENDPOINT = "https://mesonet.agron.iastate.edu/cgi-bin/wms/nexrad/n0q-t.cgi"
    const val LAYER = "nexrad-n0q-wmst"
    private const val BBOX_TOKEN = "{bbox-epsg-3857}"

    fun build(endpoint: String = ENDPOINT, timestamp: Instant): String {
        val aligned = IemRadarTimeline.floorToFiveMinutes(timestamp)
        val token = "__MAPLIBRE_BBOX_EPSG_3857__"
        val url = endpoint.toHttpUrl().newBuilder()
            .removeAllQueryParameters("SERVICE").addQueryParameter("SERVICE", "WMS")
            .removeAllQueryParameters("VERSION").addQueryParameter("VERSION", "1.1.1")
            .removeAllQueryParameters("REQUEST").addQueryParameter("REQUEST", "GetMap")
            .removeAllQueryParameters("FORMAT").addQueryParameter("FORMAT", "image/png")
            .removeAllQueryParameters("TRANSPARENT").addQueryParameter("TRANSPARENT", "true")
            .removeAllQueryParameters("LAYERS").addQueryParameter("LAYERS", LAYER)
            .removeAllQueryParameters("SRS").addQueryParameter("SRS", "EPSG:3857")
            .removeAllQueryParameters("BBOX").addQueryParameter("BBOX", token)
            .removeAllQueryParameters("WIDTH").addQueryParameter("WIDTH", "256")
            .removeAllQueryParameters("HEIGHT").addQueryParameter("HEIGHT", "256")
            .removeAllQueryParameters("TIME").addQueryParameter("TIME", IemRadarTimeline.formatUtc(aligned))
            .build().toString()
        return url.replace(token, BBOX_TOKEN)
    }
}

/** Five-minute radar frame generation and UTC formatting for the IEM archive. */
object IemRadarTimeline {
    val CADENCE: Duration = Duration.ofMinutes(5)
    val LIVE_WINDOW: Duration = Duration.ofMinutes(30)
    val ARCHIVE_START: Instant = Instant.parse("2012-01-01T00:00:00Z")
    private val UTC_FORMATTER: java.time.format.DateTimeFormatter =
        java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'")
            .withZone(ZoneOffset.UTC)

    fun floorToFiveMinutes(timestamp: Instant): Instant =
        Instant.ofEpochSecond(Math.floorDiv(timestamp.epochSecond, 300L) * 300L)

    fun liveEnd(now: Instant = Instant.now()): Instant =
        floorToFiveMinutes(now.minus(Duration.ofMinutes(3)))

    fun liveEndFromDeviceClock(deviceNow: Instant, serverClockOffsetMs: Long): Instant =
        liveEnd(deviceNow.plusMillis(serverClockOffsetMs))

    fun formatUtc(timestamp: Instant): String =
        UTC_FORMATTER.format(floorToFiveMinutes(timestamp))

    fun range(end: Instant, duration: Duration): List<Instant> {
        require(!duration.isNegative && !duration.isZero) { "duration must be positive" }
        val alignedEnd = floorToFiveMinutes(end)
        val alignedStart = floorToFiveMinutes(alignedEnd.minus(duration))
            .coerceAtLeast(ARCHIVE_START)
        val count = Duration.between(alignedStart, alignedEnd).toMinutes() / 5
        require(count <= MAX_CONFIGURED_FRAMES) { "radar window exceeds 6 hours" }
        return (1..count.toInt()).map { alignedStart.plus(CADENCE.multipliedBy(it.toLong())) }
    }
}

/**
 * Queries `/collections/{id}?f=json` and extracts the newest temporal interval endpoint.
 * Null/open interval ends are treated as unavailable, allowing the caller's fallback.
 */
class TemporalCollectionExtentClient(
    private val baseUrl: String,
    private val httpClient: OkHttpClient
) {
    suspend fun fetch(collectionId: String): TemporalExtent? = withContext(Dispatchers.IO) {
        runCatching {
            val collectionUrl = baseUrl.toHttpUrl().newBuilder()
                .addPathSegment("collections")
                .addPathSegment(collectionId)
                .addQueryParameter("f", "json")
                .build()
            val request = Request.Builder()
                .url(collectionUrl)
                .header("Accept", "application/json")
                .header("X-GeoAuto-Layer-Id", "temporal-metadata")
                .build()
            com.geoauto.app.data.OgcEdrClient.executeCancellable(httpClient.newCall(request)).use { response ->
                if (!response.isSuccessful) return@use null
                val contentType = response.header("Content-Type")?.lowercase().orEmpty()
                if (contentType.contains("text/html")) return@use null
                val responseBody = response.body
                val body = com.geoauto.app.data.OgcEdrClient.readBoundedUtf8(
                    responseBody,
                    com.geoauto.app.data.OgcEdrClient.MAX_EDR_BYTES
                ) ?: return@use null
                parseTemporalExtent(body)
            }
        }.getOrNull()
    }
}

fun parseTemporalExtent(collectionJson: String): TemporalExtent? {
    val root = JSONObject(collectionJson)
    val interval = root.optJSONObject("extent")
        ?.optJSONObject("temporal")
        ?.optJSONArray("interval")
        ?: return null

    var earliest: Instant? = null
    var latest: Instant? = null
    val maxIntervals = minOf(interval.length(), 128)
    for (index in 0 until maxIntervals) {
        val pair = interval.optJSONArray(index) ?: continue
        val start = parseInstant(pair.optString(0))
        val end = parseInstant(pair.optString(1))
        if (start != null && (earliest == null || start.isBefore(earliest))) earliest = start
        if (end != null && (latest == null || end.isAfter(latest))) latest = end
    }
    return if (earliest == null && latest == null) null else TemporalExtent(earliest, latest)
}

private fun parseInstant(value: String?): Instant? {
    if (value.isNullOrBlank() || value.equals("null", ignoreCase = true)) return null
    return try {
        Instant.parse(value)
    } catch (_: DateTimeParseException) {
        try {
            OffsetDateTime.parse(value).toInstant()
        } catch (_: DateTimeParseException) {
            try {
                LocalDateTime.parse(value).toInstant(ZoneOffset.UTC)
            } catch (_: DateTimeParseException) {
                try {
                    LocalDate.parse(value).atStartOfDay().toInstant(ZoneOffset.UTC)
                } catch (_: DateTimeParseException) {
                    null
                }
            }
        }
    }
}

/**
 * Optional endpoint probe. A caller can inject this as the controller preloader; MapLibre
 * still owns viewport tile loading. HTTP 404 and 204 classify a timestamp as a skippable gap.
 */
class OkHttpTemporalFramePreloader(
    private val httpClient: OkHttpClient,
    private val probeBboxEpsg3857: String = DEFAULT_PROBE_BBOX_EPSG3857,
    private val probeBboxProvider: (() -> String)? = null,
    private val probeTileProvider: ((TemporalLayerConfig) -> TemporalTileCoordinate)? = null
) : TemporalFramePreloader {
    override suspend fun preload(
        layer: TemporalLayerConfig,
        frame: TemporalFrame
    ): FrameAvailability = withContext(Dispatchers.IO) {
        val activeBbox = probeBboxProvider?.invoke()?.takeIf { it.isNotBlank() } ?: probeBboxEpsg3857
        val activeTile = probeTileProvider?.invoke(layer) ?: layer.probeTile
        val baseProbeUrl = frame.tileUrlTemplate
            .replace("{z}", activeTile.z.toString())
            .replace("{y}", activeTile.y.toString())
            .replace("{x}", activeTile.x.toString())
            .replace("{bbox-epsg-3857}", activeBbox)
        val url = if (layer.wmsTimeParameter) {
            baseProbeUrl
                .replace("WIDTH=256", "WIDTH=32")
                .replace("HEIGHT=256", "HEIGHT=32")
        } else {
            baseProbeUrl
        }
        val request = Request.Builder()
            .url(url)
            .header("Accept", "image/png, image/webp")
            .header("X-GeoAuto-Layer-Id", "temporal-${layer.layerId}")
            .get()
            .build()
        try {
            com.geoauto.app.data.OgcEdrClient.executeCancellable(httpClient.newCall(request)).use { response ->
                when {
                    response.code == 404 || response.code == 204 -> FrameAvailability.MISSING
                    response.isSuccessful -> {
                        val contentType = response.header("Content-Type").orEmpty()
                        val hasImage = response.body.source().use { body ->
                            if (body.request(com.geoauto.app.networking.SafeRedirectAndSizeInterceptor.MAX_TILE_RESPONSE_BYTES + 1)) false
                            else {
                                val bytes = body.readByteArray()
                                val png = bytes.size >= 20 && bytes.copyOfRange(0, 8).contentEquals(
                                    byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10)
                                ) && bytes.copyOfRange(bytes.size - 8, bytes.size - 4).contentEquals("IEND".toByteArray())
                                val webp = bytes.size >= 16 && bytes.copyOfRange(0, 4).contentEquals("RIFF".toByteArray()) &&
                                    bytes.copyOfRange(8, 12).contentEquals("WEBP".toByteArray())
                                png || webp
                            }
                        } == true
                        if (contentType.substringBefore(';').trim().startsWith("image/") && hasImage) {
                            FrameAvailability.AVAILABLE
                        } else {
                            FrameAvailability.FAILED
                        }
                    }
                    else -> FrameAvailability.FAILED
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            FrameAvailability.FAILED
        }
    }

    companion object {
        const val DEFAULT_PROBE_BBOX_EPSG3857 = "-9800000,4700000,-9700000,4800000"
        private const val HALF_WORLD_METERS = 20_037_508.342789244

        /**
         * Builds a compact EPSG:3857 bbox centered around `(latitude, longitude)` so WMS probes
         * verify availability for the user's current viewport region rather than a fixed box.
         */
        fun bboxForLatLon(latitude: Double, longitude: Double, halfSpanMeters: Double = 50_000.0): String {
            if (!latitude.isFinite() || !longitude.isFinite() || !halfSpanMeters.isFinite() || halfSpanMeters <= 0.0) {
                return DEFAULT_PROBE_BBOX_EPSG3857
            }
            val clampedLat = latitude.coerceIn(-85.05112878, 85.05112878)
            val clampedLon = longitude.coerceIn(-180.0, 180.0)
            val x = clampedLon * HALF_WORLD_METERS / 180.0
            val sinLat = kotlin.math.sin(Math.toRadians(clampedLat))
            val y = kotlin.math.ln((1.0 + sinLat) / (1.0 - sinLat)) * (HALF_WORLD_METERS / (2.0 * Math.PI))
            val minX = (x - halfSpanMeters).coerceIn(-HALF_WORLD_METERS, HALF_WORLD_METERS).toLong()
            val maxX = (x + halfSpanMeters).coerceIn(-HALF_WORLD_METERS, HALF_WORLD_METERS).toLong()
            val minY = (y - halfSpanMeters).coerceIn(-HALF_WORLD_METERS, HALF_WORLD_METERS).toLong()
            val maxY = (y + halfSpanMeters).coerceIn(-HALF_WORLD_METERS, HALF_WORLD_METERS).toLong()
            if (minX >= maxX || minY >= maxY) return DEFAULT_PROBE_BBOX_EPSG3857
            return "$minX,$minY,$maxX,$maxY"
        }

        /** Converts `(latitude, longitude, zoom)` to a Web Mercator tile coordinate. */
        fun tileForLatLon(latitude: Double, longitude: Double, zoom: Int): TemporalTileCoordinate {
            val z = zoom.coerceIn(0, 18)
            val n = 1 shl z
            val clampedLat = latitude.coerceIn(-85.05112878, 85.05112878)
            val clampedLon = ((longitude + 180.0) % 360.0 + 360.0) % 360.0 - 180.0
            val x = (((clampedLon + 180.0) / 360.0) * n).toInt().coerceIn(0, n - 1)
            val latRad = Math.toRadians(clampedLat)
            val y = (((1.0 - kotlin.math.ln(kotlin.math.tan(latRad) + 1.0 / kotlin.math.cos(latRad)) / Math.PI) / 2.0) * n)
                .toInt().coerceIn(0, n - 1)
            return TemporalTileCoordinate(z = z, x = x, y = y)
        }
    }
}
