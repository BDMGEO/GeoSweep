package com.geoauto.app.ui

import androidx.lifecycle.SavedStateHandle
import com.geoauto.app.config.NexradHistoryWindow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MainViewModelTest {

    @Test
    fun savedStateHandleDefaultsAndRestoresNexradHistoryWindow() {
        val handle = SavedStateHandle()
        val viewModel = MainViewModel(handle)

        assertEquals(NexradHistoryWindow.DEFAULT.name, viewModel.nexradHistoryWindowName.value)
        assertEquals("THIRTY_MINUTES", viewModel.nexradHistoryWindowName.value)

        viewModel.setNexradHistoryWindow(NexradHistoryWindow.SIX_HOURS)

        val restored = MainViewModel(handle)
        assertEquals(NexradHistoryWindow.SIX_HOURS.name, restored.nexradHistoryWindowName.value)
    }

    @Test
    fun savedStateHandleRestoresAndBoundsCameraFollowModeTimestampAndKeepScreenOn() {
        val handle = SavedStateHandle()
        val viewModel = MainViewModel(handle)

        assertEquals(MainViewModel.DEFAULT_FOLLOW_MODE, viewModel.followMode.value)
        assertFalse(viewModel.keepScreenOn.value)

        viewModel.updateCamera(lat = 39.7392, lon = -104.9903, zoom = 12.5)
        viewModel.updateFollowMode("FREE_PAN")
        viewModel.updateSelectedTimestampIso("2026-12-07T00:30:00Z")
        viewModel.setKeepScreenOn(true)

        val restored = MainViewModel(handle)
        assertEquals(39.7392, restored.cameraLat.value ?: 0.0, 0.0001)
        assertEquals(-104.9903, restored.cameraLon.value ?: 0.0, 0.0001)
        assertEquals(12.5, restored.cameraZoom.value ?: 0.0, 0.0001)
        assertEquals("FREE_PAN", restored.followMode.value)
        assertEquals("2026-12-07T00:30:00Z", restored.selectedTimestampIso.value)
        assertTrue(restored.keepScreenOn.value)

        // Invalid coordinates are ignored
        restored.updateCamera(lat = 120.0, lon = -104.0, zoom = 10.0)
        assertEquals(39.7392, restored.cameraLat.value ?: 0.0, 0.0001)
    }

    @Test
    fun savedStateHandlePersistsDeduplicatesAndPrunesDismissedFeedAlertKeys() {
        val handle = SavedStateHandle()
        val viewModel = MainViewModel(handle)

        assertTrue(viewModel.dismissedFeedAlertKeys.value.isEmpty())

        viewModel.dismissFeedAlertKeys(setOf("rate_limit:10", "tile_error:2026-12-27T18:45:00Z"))
        viewModel.dismissFeedAlertKeys(setOf("rate_limit:10", "waiting_for_radar"))

        val restored = MainViewModel(handle)
        assertEquals(
            setOf("rate_limit:10", "tile_error:2026-12-27T18:45:00Z", "waiting_for_radar"),
            restored.dismissedFeedAlertKeys.value.toSet(),
        )
        assertEquals(3, restored.dismissedFeedAlertKeys.value.size)

        restored.setDismissedFeedAlertKeys(setOf("tile_error:2026-12-27T18:45:00Z"))
        assertEquals(listOf("tile_error:2026-12-27T18:45:00Z"), restored.dismissedFeedAlertKeys.value)
    }

    @Test
    fun edrRetryHelperDetectsRetryableErrors() {
        assertTrue(isEdrRetryableError("EDR Error: HTTP 500"))
        assertTrue(isEdrRetryableError("EDR timeout — tap to retry"))
        assertFalse(isEdrRetryableError("SST: 14.2 °C"))
    }
}
