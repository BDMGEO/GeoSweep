package com.geoauto.app.ui.map.overlays

import androidx.compose.runtime.Immutable

/**
 * Semantic severity tier for HUD radar feed alerts.
 */
enum class HudAlertSeverity {
    ERROR,
    WARNING,
}

/**
 * Canonical alert categories sorted by root-cause priority.
 */
enum class HudAlertType(val priority: Int) {
    RATE_LIMITED(priority = 1),
    TILE_UNAVAILABLE(priority = 2),
    WAITING_FOR_RADAR(priority = 3),
}

/**
 * Controls what happens when the user taps the dismiss icon (`×`) on the top HUD capsule.
 */
enum class HudDismissBehavior {
    /**
     * Recommended default: dismisses all currently active alert keys from the top capsule so
     * lower-priority cascading errors do not immediately pop up (no whack-a-mole). Full live
     * status remains reachable by tapping the `STALE` freshness pill. Any new 429 window or new
     * failed frame timestamp automatically re-surfaces.
     */
    DISMISS_CURRENT_INCIDENT,

    /**
     * Dismisses only the currently displayed top alert, immediately promoting the next active
     * lower-priority alert into the single capsule slot.
     */
    DISMISS_SINGLE_ALERT,
}

/**
 * Width- and fontScale-aware copy tier selected before ellipsis truncation activates.
 */
enum class SingleLineTextTier {
    FULL,
    COMPACT,
    ULTRA_COMPACT,
}

/**
 * Raw upstream feed signals produced by ViewModels, `FairUseBackoffInterceptor`, and tile loaders.
 */
@Immutable
data class HudFeedRawStatus(
    val rateLimitRemainingSeconds: Int? = null,
    val rateLimitWindowId: Long? = null,
    val failedTileIsoTimestamp: String? = null,
    val failedTileReason: String? = null,
    val isWaitingForRadar: Boolean = false,
    val dismissedKeys: Set<String> = emptySet(),
) {
    val isRateLimited: Boolean
        get() = rateLimitRemainingSeconds != null && rateLimitRemainingSeconds > 0
}

/**
 * A single resolved feed alert ready for rendering in either the single-line HUD capsule
 * or the expanded `FeedStatusBottomSheet`.
 */
@Immutable
sealed interface HudFeedAlert {
    val type: HudAlertType
    val severity: HudAlertSeverity
    val dismissKey: String
    val fullText: String
    val compactText: String
    val ultraCompactText: String
    val sheetTitle: String
    val sheetSubtitle: String
    val canRetryInPill: Boolean
    val canDismissInPill: Boolean

    fun textForTier(tier: SingleLineTextTier): String = when (tier) {
        SingleLineTextTier.FULL -> fullText
        SingleLineTextTier.COMPACT -> compactText
        SingleLineTextTier.ULTRA_COMPACT -> ultraCompactText
    }

    @Immutable
    data class RateLimited(
        val retrySeconds: Int,
        val windowId: Long?,
    ) : HudFeedAlert {
        override val type: HudAlertType = HudAlertType.RATE_LIMITED
        override val severity: HudAlertSeverity = HudAlertSeverity.ERROR
        override val dismissKey: String = "rate_limit:${windowId ?: "active"}"
        override val fullText: String = "Rate limited · ${retrySeconds}s"
        override val compactText: String = "429 · ${retrySeconds}s"
        override val ultraCompactText: String = "429 · ${retrySeconds}s"
        override val sheetTitle: String = "Rate Limited (HTTP 429)"
        override val sheetSubtitle: String = "Retrying automatically in ${retrySeconds}s"
        override val canRetryInPill: Boolean = false
        override val canDismissInPill: Boolean = true
    }

    @Immutable
    data class TileUnavailable(
        val rawIsoTimestamp: String,
        val shortUtcLabel: String?,
        val reason: String? = null,
    ) : HudFeedAlert {
        override val type: HudAlertType = HudAlertType.TILE_UNAVAILABLE
        override val severity: HudAlertSeverity = HudAlertSeverity.ERROR
        override val dismissKey: String = "tile_error:$rawIsoTimestamp"
        override val fullText: String = if (!shortUtcLabel.isNullOrBlank()) {
            "Frame $shortUtcLabel failed"
        } else {
            "Tile frame failed"
        }
        override val compactText: String = "Tile failed"
        override val ultraCompactText: String = "Tile err"
        override val sheetTitle: String = "Tile Frame Unavailable"
        override val sheetSubtitle: String = buildString {
            append(rawIsoTimestamp.ifBlank { "Radar tile frame could not be loaded" })
            if (!reason.isNullOrBlank()) {
                append(" · ")
                append(reason)
            }
        }
        override val canRetryInPill: Boolean = true
        override val canDismissInPill: Boolean = true
    }

    @Immutable
    data object WaitingForRadar : HudFeedAlert {
        override val type: HudAlertType = HudAlertType.WAITING_FOR_RADAR
        override val severity: HudAlertSeverity = HudAlertSeverity.WARNING
        override val dismissKey: String = "waiting_for_radar"
        override val fullText: String = "Waiting for radar…"
        override val compactText: String = "Loading radar…"
        override val ultraCompactText: String = "Loading…"
        override val sheetTitle: String = "Waiting for Radar"
        override val sheetSubtitle: String = "No active radar frames loaded"
        override val canRetryInPill: Boolean = false
        override val canDismissInPill: Boolean = false
    }
}

/**
 * Deterministic output of `HudFeedAlertResolver.resolve`.
 */
@Immutable
data class ResolvedHudFeedStatus(
    val topPillAlert: HudFeedAlert?,
    val suppressedCount: Int,
    val allActiveAlerts: List<HudFeedAlert>,
    val activeRateLimitSeconds: Int?,
) {
    val hasAnyActiveAlert: Boolean
        get() = allActiveAlerts.isNotEmpty()

    val canRetryInSheet: Boolean
        get() = activeRateLimitSeconds == null || activeRateLimitSeconds <= 0

    /**
     * Computes the set of dismiss keys to record when the user dismisses the current pill.
     */
    fun keysToDismissOnPillClose(
        behavior: HudDismissBehavior = HudDismissBehavior.DISMISS_CURRENT_INCIDENT,
    ): Set<String> {
        val current = topPillAlert ?: return emptySet()
        return when (behavior) {
            HudDismissBehavior.DISMISS_CURRENT_INCIDENT -> allActiveAlerts.mapTo(linkedSetOf()) { it.dismissKey }
            HudDismissBehavior.DISMISS_SINGLE_ALERT -> setOf(current.dismissKey)
        }
    }
}
