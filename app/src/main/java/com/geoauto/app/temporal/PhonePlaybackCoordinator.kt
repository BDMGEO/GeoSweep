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
        edrBaseUrl: String,
        nexradEnabled: Boolean,
        nexradOpacity: Float,
        radarHistoryEnd: Instant,
        liveWindow: Duration,
        restoredTimestamp: Instant?,
    ) {
        if (playbackLayer == TemporalPlaybackLayer.OBSERVATIONS) {
            if (obsTemplate != null && obsTemplate.contains("{z}") &&
                obsTemplate.contains("{y}") && obsTemplate.contains("{x}")) {
                controller.loadFromCollection(
                    config = TemporalLayerConfig(
                        layerId = "geoauto-observations",
                        layerName = "Observations",
                        tileUrlTemplate = obsTemplate,
                        collectionId = "obs",
                        cadence = Duration.ofMinutes(10),
                        opacity = if (nexradEnabled) nexradOpacity else 0f,
                    ),
                    extentClient = TemporalCollectionExtentClient(
                        baseUrl = edrBaseUrl,
                        httpClient = AppServicesContainer.httpClient,
                    ),
                    now = Instant.now(),
                    selectedTimestamp = restoredTimestamp,
                )
            }
        } else if (nexradEnabled) {
            val end = if (playbackLayer == TemporalPlaybackLayer.RADAR_LIVE) {
                IemRadarTimeline.liveEndFromDeviceClock(Instant.now(), SharedOkHttpFactory.serverClockOffsetMs())
            } else {
                radarHistoryEnd
            }
            val window = if (playbackLayer == TemporalPlaybackLayer.RADAR_LIVE) {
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
