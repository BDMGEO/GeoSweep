package com.geoauto.app.temporal

import java.time.Duration
import java.time.Instant

internal const val SIX_HOURS_SECONDS = 6L * 60L * 60L
internal const val MAX_GENERATED_FRAMES = 36
internal const val MAX_CONFIGURED_FRAMES = 73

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
    val end: Instant?,
    val values: List<Instant> = emptyList(),
    val intervals: List<Pair<Instant?, Instant?>> = emptyList(),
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
    /** Synchronous ports are ready on mount. Native sources complete asynchronously. */
    fun isRasterFrameReady(sourceId: String): Boolean = true
    fun setRasterOpacity(rasterLayerId: String, opacity: Float)
    fun removeRasterFrame(sourceId: String, rasterLayerId: String)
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
