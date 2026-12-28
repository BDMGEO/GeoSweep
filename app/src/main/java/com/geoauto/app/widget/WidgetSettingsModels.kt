package com.geoauto.app.widget

import android.graphics.Bitmap

enum class WidgetFeedMode {
    LIVE,
    PAUSED,
    OFFLINE,
}

enum class WidgetLocationSource {
    CURRENT_GPS,
    PINNED_COORDINATE,
}

data class WidgetSettings(
    val locationSource: WidgetLocationSource = WidgetLocationSource.CURRENT_GPS,
    val pinnedLabel: String = "Current Location",
    val pinnedLat: Double? = null,
    val pinnedLon: Double? = null,
    val zoomLevel: Float = 9f,
    val showRangeRings: Boolean = true,
    val showBlueLocationDot: Boolean = true,
    val startInLiveMode: Boolean = true,
)

data class WidgetRenderState(
    val timestampLabel: String,
    val feedMode: WidgetFeedMode,
    val isFetchingSingleFrame: Boolean = false,
    val frameBitmap: Bitmap?,
)

enum class StatusPillAction {
    NO_OP_IN_FLIGHT,
    PAUSE_AND_CANCEL_PERIODIC,
    FETCH_SINGLE_FRAME_AND_STAY_PAUSED,
}

internal fun resolveStatusPillAction(
    feedMode: WidgetFeedMode,
    isFetchingSingleFrame: Boolean,
): StatusPillAction = when {
    isFetchingSingleFrame -> StatusPillAction.NO_OP_IN_FLIGHT
    feedMode == WidgetFeedMode.LIVE -> StatusPillAction.PAUSE_AND_CANCEL_PERIODIC
    else -> StatusPillAction.FETCH_SINGLE_FRAME_AND_STAY_PAUSED
}
