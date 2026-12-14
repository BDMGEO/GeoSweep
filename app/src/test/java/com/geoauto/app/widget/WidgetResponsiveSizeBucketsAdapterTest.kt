package com.geoauto.app.widget

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetResponsiveSizeBucketsAdapterTest {
    @Test
    fun `2x2 minimum resize maps to compact glanceable tier without dense buttons`() {
        val tier = WidgetResponsiveSizeBucketsAdapter.classify(DpSize(110.dp, 110.dp))
        assertEquals(WidgetLayoutTier.COMPACT_2X2, tier)
        assertFalse(WidgetResponsiveSizeBucketsAdapter.showActionStrip(tier))
    }

    @Test
    fun `4x2 and 4x4 tiers enable 48dp action strip`() {
        assertEquals(WidgetLayoutTier.WIDE_4X2, WidgetResponsiveSizeBucketsAdapter.classify(DpSize(250.dp, 110.dp)))
        assertEquals(WidgetLayoutTier.EXPANDED_4X4, WidgetResponsiveSizeBucketsAdapter.classify(DpSize(250.dp, 220.dp)))
        assertTrue(WidgetResponsiveSizeBucketsAdapter.showActionStrip(WidgetLayoutTier.WIDE_4X2))
        assertTrue(WidgetResponsiveSizeBucketsAdapter.showActionStrip(WidgetLayoutTier.EXPANDED_4X4))
    }
}
