package com.geoauto.app.ui.map.overlays

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HudFeedAlertResolverTest {

    @Test
    fun resolve_prioritizesRateLimitOverTileAndWaiting_andSuppressesRetry() {
        val resolved = HudFeedAlertResolver.resolve(
            HudFeedRawStatus(
                rateLimitRemainingSeconds = 54,
                rateLimitWindowId = 100L,
                failedTileIsoTimestamp = "2026-12-27T18:45:00Z",
                isWaitingForRadar = true,
            ),
        )

        val top = resolved.topPillAlert as HudFeedAlert.RateLimited
        assertEquals("Rate limited · 54s", top.fullText)
        assertEquals("429 · 54s", top.compactText)
        assertFalse(top.canRetryInPill)
        assertTrue(top.canDismissInPill)
        assertFalse(resolved.canRetryInSheet)
        assertEquals(2, resolved.suppressedCount)
        assertEquals(3, resolved.allActiveAlerts.size)
        assertEquals(
            listOf(
                HudAlertType.RATE_LIMITED,
                HudAlertType.TILE_UNAVAILABLE,
                HudAlertType.WAITING_FOR_RADAR,
            ),
            resolved.allActiveAlerts.map { it.type },
        )
    }

    @Test
    fun resolve_promotesTileUnavailableWhenNotRateLimited_andEnablesRetry() {
        val resolved = HudFeedAlertResolver.resolve(
            HudFeedRawStatus(
                rateLimitRemainingSeconds = 0,
                failedTileIsoTimestamp = "2026-12-27T18:45:00Z",
                isWaitingForRadar = true,
            ),
        )

        val top = resolved.topPillAlert as HudFeedAlert.TileUnavailable
        assertEquals("Frame 18:45Z failed", top.fullText)
        assertEquals("Tile failed", top.compactText)
        assertEquals("Tile err", top.ultraCompactText)
        assertEquals("2026-12-27T18:45:00Z", top.sheetSubtitle)
        assertTrue(top.canRetryInPill)
        assertTrue(top.canDismissInPill)
        assertTrue(resolved.canRetryInSheet)
        assertEquals(1, resolved.suppressedCount)
    }

    @Test
    fun resolve_showsWaitingForRadarWhenOnlyWaitingIsActive() {
        val resolved = HudFeedAlertResolver.resolve(
            HudFeedRawStatus(isWaitingForRadar = true),
        )

        assertEquals(HudFeedAlert.WaitingForRadar, resolved.topPillAlert)
        assertEquals("Waiting for radar…", resolved.topPillAlert?.fullText)
        assertEquals(0, resolved.suppressedCount)
        assertFalse(resolved.topPillAlert!!.canRetryInPill)
        assertFalse(resolved.topPillAlert!!.canDismissInPill)
    }

    @Test
    fun resolve_dismissCurrentIncidentHidesCascadingAlertsButPreservesSheetAlerts() {
        val initialRaw = HudFeedRawStatus(
            rateLimitRemainingSeconds = 40,
            rateLimitWindowId = 10L,
            failedTileIsoTimestamp = "2026-12-27T18:45:00Z",
            isWaitingForRadar = true,
        )
        val initialResolved = HudFeedAlertResolver.resolve(initialRaw)
        val dismissedKeys = initialResolved.keysToDismissOnPillClose(HudDismissBehavior.DISMISS_CURRENT_INCIDENT)

        val afterDismiss = HudFeedAlertResolver.resolve(initialRaw.copy(dismissedKeys = dismissedKeys))
        assertNull(afterDismiss.topPillAlert)
        assertEquals(0, afterDismiss.suppressedCount)
        assertEquals(3, afterDismiss.allActiveAlerts.size)
        assertTrue(afterDismiss.hasAnyActiveAlert)

        // A new HTTP 429 window ID automatically re-surfaces the pill.
        val newWindowResolved = HudFeedAlertResolver.resolve(
            initialRaw.copy(
                rateLimitRemainingSeconds = 60,
                rateLimitWindowId = 11L,
                dismissedKeys = dismissedKeys,
            ),
        )
        assertTrue(newWindowResolved.topPillAlert is HudFeedAlert.RateLimited)
        assertEquals(2, newWindowResolved.suppressedCount)
    }

    @Test
    fun resolve_dismissSingleAlertPromotesNextAlert() {
        val initialRaw = HudFeedRawStatus(
            rateLimitRemainingSeconds = 40,
            rateLimitWindowId = 10L,
            failedTileIsoTimestamp = "2026-12-27T18:45:00Z",
        )
        val keys = HudFeedAlertResolver.resolve(initialRaw)
            .keysToDismissOnPillClose(HudDismissBehavior.DISMISS_SINGLE_ALERT)

        val next = HudFeedAlertResolver.resolve(initialRaw.copy(dismissedKeys = keys))
        assertTrue(next.topPillAlert is HudFeedAlert.TileUnavailable)
    }

    @Test
    fun formatShortUtcTime_handlesIsoOffsetsAndTruncatedStringsSafely() {
        assertEquals("18:45Z", HudFeedAlertResolver.formatShortUtcTime("2026-12-27T18:45:00Z"))
        assertEquals("18:45Z", HudFeedAlertResolver.formatShortUtcTime("2026-12-27T18:45:00.123Z"))
        assertEquals("19:15Z", HudFeedAlertResolver.formatShortUtcTime("2026-12-27T14:15:00-05:00"))
        assertEquals("18:45Z", HudFeedAlertResolver.formatShortUtcTime("2026-12-27T18:45"))
        assertEquals("18:45Z", HudFeedAlertResolver.formatShortUtcTime("18:45Z"))
        assertEquals("13:15Z", HudFeedAlertResolver.formatShortUtcTime("2026-12-27T18:45+05:30"))
        assertNull(HudFeedAlertResolver.formatShortUtcTime("2026-12-27T18:45+0530"))
        assertNull(HudFeedAlertResolver.formatShortUtcTime("2026-12-27T18:4..."))
        assertNull(HudFeedAlertResolver.formatShortUtcTime(""))
    }

    @Test
    fun selectSingleLineTier_stepsDownOnNarrowCorridorsAndLargeFontScales() {
        // Wide corridor at 1.0x fits FULL even with badge + retry + dismiss
        assertEquals(
            SingleLineTextTier.FULL,
            HudFeedAlertResolver.selectSingleLineTier(
                availableWidthDp = 280f,
                fontScale = 1.0f,
                hasBadge = true,
                hasRetry = true,
                hasDismiss = true,
            ),
        )

        // Narrow 220dp corridor at 1.0x with badge + retry + dismiss steps down to COMPACT
        assertEquals(
            SingleLineTextTier.COMPACT,
            HudFeedAlertResolver.selectSingleLineTier(
                availableWidthDp = 220f,
                fontScale = 1.0f,
                hasBadge = true,
                hasRetry = true,
                hasDismiss = true,
            ),
        )

        // 2.0x accessibility font scale on 230dp corridor steps down to ULTRA_COMPACT
        assertEquals(
            SingleLineTextTier.ULTRA_COMPACT,
            HudFeedAlertResolver.selectSingleLineTier(
                availableWidthDp = 230f,
                fontScale = 2.0f,
                hasBadge = true,
                hasRetry = true,
                hasDismiss = true,
            ),
        )
    }

    @Test
    fun pruneStaleDismissKeys_removesClearedAlerts() {
        val staleKeys = setOf("rate_limit:10", "tile_error:2026-12-27T18:45:00Z")
        val pruned = HudFeedAlertResolver.pruneStaleDismissKeys(
            dismissedKeys = staleKeys,
            raw = HudFeedRawStatus(
                rateLimitRemainingSeconds = 0,
                failedTileIsoTimestamp = "2026-12-27T18:45:00Z",
            ),
        )
        assertEquals(setOf("tile_error:2026-12-27T18:45:00Z"), pruned)
    }
}
