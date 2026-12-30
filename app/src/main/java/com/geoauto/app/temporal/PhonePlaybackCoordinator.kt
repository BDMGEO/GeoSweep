package com.geoauto.app.temporal

import com.geoauto.app.AppServicesContainer
import com.geoauto.app.networking.SharedOkHttpFactory
import java.time.Duration
import java.time.Instant

/** One instance per controller, scoped to its style and layer. */
internal class PhonePlaybackCoordinator(
    private val controller: TemporalPlaybackController,
    private val playbackLayer: TemporalPlaybackLayer,
    private val radarHistoryHours: Int,
    private val tracker: TimeSliceHealthTracker?,
) {
    private var configured: List<Instant>? = null

    private fun configure(timestamps: List<Instant>, cursor: Instant?) {
        tracker ?: return
        if (configured == timestamps) {
            cursor?.let { tracker.updateActivePlaybackFrame(it.toEpochMilli()) }
            return
        }
        val plan = TimelinePlan.create(playbackLayer, radarHistoryHours, timestamps)
        tracker.configureTimeline(
            plan,
            cursor?.toEpochMilli() ?: plan.active.lastOrNull(),
        )
        configured = timestamps
    }

    suspend fun observeTimeline() {
        controller.state.collect { configure(it.timestamps, it.currentTimestamp) }
    }

    suspend fun load(
        obsTemplate: String?,
        nexradEnabled: Boolean,
        nexradOpacity: Float,
        radarHistoryEnd: Instant,
        liveWindow: Duration,
        restoredTimestamp: Instant?,
    ) {
        if (playbackLayer == TemporalPlaybackLayer.OBSERVATIONS) {
            if (obsTemplate != null && obsTemplate.contains("{z}") &&
                obsTemplate.contains("{y}") && obsTemplate.contains("{x}")) {
                val collection = tileCollection(obsTemplate)
                val extent = collection?.let { (base, id) ->
                    TemporalCollectionExtentClient(base, AppServicesContainer.httpClient).fetch(id)
                }
                controller.loadTimeline(
                    config = TemporalLayerConfig(
                        layerId = "geoauto-observations",
                        layerName = "Observations",
                        tileUrlTemplate = obsTemplate,
                        collectionId = collection?.second,
                        cadence = Duration.ofMinutes(10),
                        opacity = if (nexradEnabled) nexradOpacity else 0f,
                    ),
                    serverExtent = extent,
                    now = SharedOkHttpFactory.serverClockInterceptor.estimatedServerNow(),
                    selectedTimestamp = restoredTimestamp,
                )
            }
        } else if (nexradEnabled) {
            val live = playbackLayer == TemporalPlaybackLayer.RADAR_LIVE
            // The first visible refresh will load a published time when starting hidden.
            if (live && nexradOpacity == 0f) return
            val end = if (live) AppServicesContainer.radarScans.latest() else radarHistoryEnd
            val window = if (live) {
                liveWindow
            } else {
                Duration.ofHours(radarHistoryHours.toLong().coerceIn(1L, 6L))
            }
            val timestamps = IemRadarTimeline.range(end, window)
            // Register before MapLibre starts requesting tiles.
            configure(timestamps, restoredTimestamp)
            controller.loadTimeline(
                config = com.geoauto.app.temporal.IemRadarLayerConfig.create(opacity = nexradOpacity),
                now = end,
                observedTimestamps = timestamps,
                selectedTimestamp = restoredTimestamp,
            )
        }
    }
}
