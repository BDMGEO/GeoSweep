package com.geoauto.app.widget

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp

/**
 * Decoupled responsive layout policy reconciling geo_map_widget_info.xml
 * (minResizeWidth = 110dp, minResizeHeight = 110dp) with Glance SizeMode.Responsive.
 *
 * Integration point: pass `WidgetResponsiveSizeBucketsAdapter.SUPPORTED_SIZES`
 * into `SizeMode.Responsive(...)` in GeoMapAppWidget.kt and dispatch layouts
 * using `classify(LocalSize.current)`.
 */
enum class WidgetLayoutTier {
    /** 2x2 (110x110dp): map snapshot + status badge only; full body taps launch MainActivity. */
    COMPACT_2X2,
    /** 3x2 (180x110dp): map snapshot + status + single >=48dp Refresh/Identify pill. */
    MEDIUM_3X2,
    /** 4x2 (250x110dp): map snapshot + 4-pill action bar (>=48dp touch targets). */
    WIDE_4X2,
    /** 4x4 / 5x4 (>=250x220dp): full map snapshot + pan/zoom/GPS/Identify >=48dp controls. */
    EXPANDED_4X4,
}

object WidgetResponsiveSizeBucketsAdapter {
    val SIZE_2X2 = DpSize(110.dp, 110.dp)
    val SIZE_3X2 = DpSize(180.dp, 110.dp)
    val SIZE_4X2 = DpSize(250.dp, 110.dp)
    val SIZE_4X4 = DpSize(250.dp, 220.dp)

    val SUPPORTED_SIZES: Set<DpSize> = setOf(SIZE_2X2, SIZE_3X2, SIZE_4X2, SIZE_4X4)

    fun classify(size: DpSize): WidgetLayoutTier = when {
        size.width < 180.dp -> WidgetLayoutTier.COMPACT_2X2
        size.width < 240.dp -> WidgetLayoutTier.MEDIUM_3X2
        size.height >= 200.dp -> WidgetLayoutTier.EXPANDED_4X4
        else -> WidgetLayoutTier.WIDE_4X2
    }

    fun showActionStrip(tier: WidgetLayoutTier): Boolean =
        tier == WidgetLayoutTier.WIDE_4X2 || tier == WidgetLayoutTier.EXPANDED_4X4
}
