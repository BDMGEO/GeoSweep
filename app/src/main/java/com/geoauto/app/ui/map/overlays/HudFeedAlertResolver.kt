package com.geoauto.app.ui.map.overlays

import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Pure-Kotlin priority resolver, UTC timestamp formatter, and single-line width budget calculator.
 * Contains zero Android framework dependencies so every branch can be verified in fast JVM tests.
 */
object HudFeedAlertResolver {

    private val shortUtcFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("HH:mm'Z'").withZone(ZoneOffset.UTC)

    // Matches HH:mm after 'T' in full or truncated ISO-8601 strings (e.g., 2026-12-27T18:45:00Z).
    private val isoTimeFallbackRegex = Regex("""T([01]\d|2[0-3]):([0-5]\d)""")

    // Matches a numeric timezone offset (e.g., +05:30, -0500, +02) after the time component.
    private val numericOffsetRegex = Regex("""T\d{2}:\d{2}.*[+-]\d{2}(?::?\d{2})?(?:\b|$)""")

    // Matches already-shortened UTC labels (e.g., 18:45Z).
    private val alreadyShortUtcRegex = Regex("""^([01]\d|2[0-3]):([0-5]\d)Z$""")

    /**
     * Resolves all active upstream feed conditions into a single top-priority capsule alert,
     * a suppressed counter (`+N`), and the complete ordered list for `FeedStatusBottomSheet`.
     */
    fun resolve(raw: HudFeedRawStatus): ResolvedHudFeedStatus {
        val activeRateLimitSeconds = raw.rateLimitRemainingSeconds?.takeIf { it > 0 }

        val allActive = buildList {
            if (activeRateLimitSeconds != null) {
                add(
                    HudFeedAlert.RateLimited(
                        retrySeconds = activeRateLimitSeconds,
                        windowId = raw.rateLimitWindowId,
                    ),
                )
            }
            val failedTimestamp = raw.failedTileIsoTimestamp?.trim()
            if (!failedTimestamp.isNullOrEmpty()) {
                add(
                    HudFeedAlert.TileUnavailable(
                        rawIsoTimestamp = failedTimestamp,
                        shortUtcLabel = formatShortUtcTime(failedTimestamp),
                        reason = raw.failedTileReason?.trim()?.takeIf { it.isNotEmpty() },
                    ),
                )
            }
            if (raw.isWaitingForRadar) {
                add(HudFeedAlert.WaitingForRadar)
            }
        }.sortedBy { it.type.priority }

        val visibleInPill = allActive.filterNot { it.dismissKey in raw.dismissedKeys }
        val topPill = visibleInPill.firstOrNull()
        val suppressedCount = if (topPill != null) {
            (allActive.size - 1).coerceAtLeast(0)
        } else {
            0
        }

        return ResolvedHudFeedStatus(
            topPillAlert = topPill,
            suppressedCount = suppressedCount,
            allActiveAlerts = allActive,
            activeRateLimitSeconds = activeRateLimitSeconds,
        )
    }

    /**
     * Removes dismiss keys that are no longer active so future recurrences re-surface cleanly.
     */
    fun pruneStaleDismissKeys(
        dismissedKeys: Set<String>,
        raw: HudFeedRawStatus,
    ): Set<String> {
        if (dismissedKeys.isEmpty()) return emptySet()
        val activeKeys = resolve(raw.copy(dismissedKeys = emptySet()))
            .allActiveAlerts
            .mapTo(hashSetOf()) { it.dismissKey }
        return dismissedKeys.intersect(activeKeys)
    }

    /**
     * Extracts a compact `HH:mmZ` UTC clock label from an ISO-8601 timestamp string.
     * Returns `null` if the string does not contain a valid hour and minute.
     */
    fun formatShortUtcTime(rawTimestamp: String): String? {
        val trimmed = rawTimestamp.trim()
        if (trimmed.isEmpty()) return null

        if (alreadyShortUtcRegex.matches(trimmed)) {
            return trimmed
        }

        runCatching { Instant.parse(trimmed) }
            .getOrNull()
            ?.let { return shortUtcFormatter.format(it) }

        runCatching { OffsetDateTime.parse(trimmed).toInstant() }
            .getOrNull()
            ?.let { return shortUtcFormatter.format(it) }

        if (numericOffsetRegex.containsMatchIn(trimmed)) {
            return null
        }

        val match = isoTimeFallbackRegex.find(trimmed) ?: return null
        val hour = match.groupValues[1]
        val minute = match.groupValues[2]
        return "${hour}:${minute}Z"
    }

    /**
     * Chooses the longest copy tier that fits cleanly on a single horizontal line given the
     * pill's maximum corridor width, current accessibility font scale, and active chrome slots.
     */
    fun selectSingleLineTier(
        availableWidthDp: Float,
        fontScale: Float,
        hasBadge: Boolean,
        hasRetry: Boolean,
        hasDismiss: Boolean,
    ): SingleLineTextTier {
        val safeFontScale = fontScale.coerceAtLeast(0.85f)

        // Fixed horizontal dp consumed by capsule padding, leading icon, gaps, badge, and actions.
        var chromeDp = 10f + 16f + 6f + 12f // start pad + icon + gap + end pad
        if (hasBadge) chromeDp += 32f
        if (hasRetry) chromeDp += 34f
        if (hasDismiss) chromeDp += 34f

        val textBudgetDp = (availableWidthDp - chromeDp).coerceAtLeast(0f)
        val normalizedTextBudgetDp = textBudgetDp / safeFontScale

        return when {
            normalizedTextBudgetDp >= 122f -> SingleLineTextTier.FULL
            normalizedTextBudgetDp >= 74f -> SingleLineTextTier.COMPACT
            else -> SingleLineTextTier.ULTRA_COMPACT
        }
    }
}
