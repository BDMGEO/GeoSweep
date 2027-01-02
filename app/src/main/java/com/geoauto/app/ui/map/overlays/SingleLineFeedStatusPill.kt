package com.geoauto.app.ui.map.overlays

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.geoauto.app.R

/**
 * Semantic palette for `SingleLineFeedStatusPill` and `FeedStatusBottomSheet`, aligned with
 * GeoSweep's Night HUD and Daylight themes (WCAG AA >= 4.5:1 contrast).
 */
@Immutable
data class HudFeedPillPalette(
    val surface: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val errorAccent: Color,
    val warningAccent: Color,
    val retryTint: Color,
    val dismissTint: Color,
    val borderAlpha: Float,
    val badgeFillAlpha: Float,
    val sheetContainer: Color,
    val sheetCardSurface: Color,
    val sheetCardBorder: Color,
    val sheetPrimaryCtaContainer: Color,
    val sheetPrimaryCtaContent: Color,
) {
    companion object {
        fun nightHud(): HudFeedPillPalette = HudFeedPillPalette(
            surface = Color(0xFF0F172A).copy(alpha = 0.92f),
            textPrimary = Color(0xFFF8FAFC),
            textSecondary = Color(0xFF94A3B8),
            errorAccent = Color(0xFFEF4444),
            warningAccent = Color(0xFFF59E0B),
            retryTint = Color(0xFF38BDF8),
            dismissTint = Color(0xFFCBD5E1),
            borderAlpha = 0.72f,
            badgeFillAlpha = 0.22f,
            sheetContainer = Color(0xFF0F172A),
            sheetCardSurface = Color(0xFF1E293B),
            sheetCardBorder = Color(0xFF334155),
            sheetPrimaryCtaContainer = Color(0xFF06B6D4),
            sheetPrimaryCtaContent = Color(0xFF090F1A),
        )

        fun daylight(): HudFeedPillPalette = HudFeedPillPalette(
            surface = Color(0xFFFFFFFF).copy(alpha = 0.96f),
            textPrimary = Color(0xFF0F172A),
            textSecondary = Color(0xFF475569),
            errorAccent = Color(0xFFDC2626),
            warningAccent = Color(0xFFB45309),
            retryTint = Color(0xFF0369A1),
            dismissTint = Color(0xFF475569),
            borderAlpha = 0.75f,
            badgeFillAlpha = 0.14f,
            sheetContainer = Color(0xFFF8FAFC),
            sheetCardSurface = Color(0xFFFFFFFF),
            sheetCardBorder = Color(0xFFCBD5E1),
            sheetPrimaryCtaContainer = Color(0xFF0284C7),
            sheetPrimaryCtaContent = Color(0xFFFFFFFF),
        )

        fun forTheme(isDarkTheme: Boolean): HudFeedPillPalette =
            if (isDarkTheme) nightHud() else daylight()
    }
}

object HudFeedStatusTestTags {
    const val PILL_CONTAINER = "hud_feed_status_pill"
    const val PILL_MESSAGE = "hud_feed_status_pill_message"
    const val PILL_BADGE = "hud_feed_status_pill_badge"
    const val PILL_RETRY_BUTTON = "hud_feed_status_pill_retry"
    const val PILL_DISMISS_BUTTON = "hud_feed_status_pill_dismiss"
    const val SHEET_CONTAINER = "hud_feed_status_sheet"
    const val SHEET_RETRY_BUTTON = "hud_feed_status_sheet_retry"
    const val SHEET_DIAGNOSTICS_BUTTON = "hud_feed_status_sheet_diagnostics"
}

/**
 * Single-slot priority HUD status capsule anchored beneath the `STALE` / `LIVE` freshness pill.
 *
 * Guarantees a hard single-line layout via:
 * 1. `maxLines = 1`, `softWrap = false`, `overflow = TextOverflow.Ellipsis` on every text node.
 * 2. Width- and `fontScale`-aware copy tiering (`FULL` -> `COMPACT` -> `ULTRA_COMPACT`).
 * 3. Tabular numerals (`tnum`) to eliminate width jitter during ticking countdowns.
 * 4. `Modifier.weight(1f, fill = false)` on the label so action icons never compress or wrap.
 */
@Composable
fun SingleLineFeedStatusPill(
    alert: HudFeedAlert,
    suppressedCount: Int,
    isDarkTheme: Boolean,
    onOpenDetails: () -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    palette: HudFeedPillPalette = HudFeedPillPalette.forTheme(isDarkTheme),
    sideRailClearance: Dp = 68.dp,
    onMessageTextLayout: ((TextLayoutResult) -> Unit)? = null,
) {
    val fontScale = LocalDensity.current.fontScale
    // Grow visual height gently at high font scales so enlarged 1-line glyphs never clip vertically.
    val visualPillHeight = (36f * fontScale.coerceIn(1f, 1.45f)).dp

    val pillA11yDescription = if (suppressedCount > 0) {
        pluralStringResource(
            R.plurals.hud_alert_pill_a11y_multiple,
            suppressedCount,
            alert.fullText,
            suppressedCount,
        )
    } else {
        stringResource(R.string.hud_alert_pill_a11y_single, alert.fullText)
    }
    val retryA11y = stringResource(R.string.hud_alert_retry_a11y)
    val dismissA11y = stringResource(R.string.hud_alert_dismiss_a11y)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = sideRailClearance)
            .heightIn(min = 48.dp),
        contentAlignment = Alignment.Center,
    ) {
        val corridorMaxWidth = maxWidth
        val hasBadge = suppressedCount > 0
        val tier = HudFeedAlertResolver.selectSingleLineTier(
            availableWidthDp = corridorMaxWidth.value,
            fontScale = fontScale,
            hasBadge = hasBadge,
            hasRetry = alert.canRetryInPill,
            hasDismiss = alert.canDismissInPill,
        )

        AnimatedContent(
            targetState = alert,
            contentKey = { it.type },
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "hud_feed_pill_transition",
        ) { displayedAlert ->
            val accentColor = when (displayedAlert.severity) {
                HudAlertSeverity.ERROR -> palette.errorAccent
                HudAlertSeverity.WARNING -> palette.warningAccent
            }
            val displayText = displayedAlert.textForTier(tier)
            val endPadding = if (displayedAlert.canDismissInPill || displayedAlert.canRetryInPill) 4.dp else 12.dp

            // Outer 48 dp minimum touch-target envelope wraps the centered 36 dp visual capsule.
            Box(
                modifier = Modifier
                    .widthIn(max = corridorMaxWidth)
                    .heightIn(min = 48.dp)
                    .testTag(HudFeedStatusTestTags.PILL_CONTAINER)
                    .semantics {
                        liveRegion = LiveRegionMode.Polite
                        contentDescription = pillA11yDescription
                    }
                    .clip(RoundedCornerShape(999.dp))
                    .clickable(role = Role.Button, onClick = onOpenDetails),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    modifier = Modifier
                        .widthIn(max = corridorMaxWidth)
                        .height(visualPillHeight),
                    shape = RoundedCornerShape(999.dp),
                    color = palette.surface,
                    border = BorderStroke(1.dp, accentColor.copy(alpha = palette.borderAlpha)),
                    shadowElevation = 3.dp,
                ) {
                    Row(
                        modifier = Modifier.padding(start = 10.dp, end = endPadding),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_hud_alert_warning),
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(16.dp),
                        )

                        Text(
                            text = displayText,
                            color = palette.textPrimary,
                            style = TextStyle(
                                fontSize = 12.sp,
                                lineHeight = 14.sp,
                                fontWeight = FontWeight.Medium,
                                fontFamily = FontFamily.SansSerif,
                                fontFeatureSettings = "tnum",
                            ),
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            onTextLayout = { result -> onMessageTextLayout?.invoke(result) },
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .testTag(HudFeedStatusTestTags.PILL_MESSAGE),
                        )

                        if (hasBadge) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = accentColor.copy(alpha = palette.badgeFillAlpha),
                                modifier = Modifier.testTag(HudFeedStatusTestTags.PILL_BADGE),
                            ) {
                                Text(
                                    text = "+$suppressedCount",
                                    color = accentColor,
                                    style = TextStyle(
                                        fontSize = 10.sp,
                                        lineHeight = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Clip,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                                )
                            }
                        }

                        if (displayedAlert.canRetryInPill) {
                            PillIconAction(
                                iconRes = R.drawable.ic_hud_retry,
                                contentDescription = retryA11y,
                                tint = palette.retryTint,
                                iconSize = 16.dp,
                                testTag = HudFeedStatusTestTags.PILL_RETRY_BUTTON,
                                onClick = onRetry,
                            )
                        }

                        if (displayedAlert.canDismissInPill) {
                            PillIconAction(
                                iconRes = R.drawable.ic_hud_close,
                                contentDescription = dismissA11y,
                                tint = palette.dismissTint,
                                iconSize = 15.dp,
                                testTag = HudFeedStatusTestTags.PILL_DISMISS_BUTTON,
                                onClick = onDismiss,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PillIconAction(
    iconRes: Int,
    contentDescription: String,
    tint: Color,
    iconSize: Dp,
    testTag: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(30.dp)
            .clip(CircleShape)
            .testTag(testTag)
            .semantics { this.contentDescription = contentDescription }
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(iconSize),
        )
    }
}

@Preview(name = "Night HUD - Rate Limited +2", showBackground = true, backgroundColor = 0xFF090F1A, widthDp = 390)
@Composable
private fun PreviewRateLimitedNight() {
    SingleLineFeedStatusPill(
        alert = HudFeedAlert.RateLimited(retrySeconds = 54, windowId = 1L),
        suppressedCount = 2,
        isDarkTheme = true,
        onOpenDetails = {},
        onRetry = {},
        onDismiss = {},
    )
}

@Preview(name = "Night HUD - Frame Failed +1", showBackground = true, backgroundColor = 0xFF090F1A, widthDp = 390)
@Composable
private fun PreviewFrameFailedNight() {
    SingleLineFeedStatusPill(
        alert = HudFeedAlert.TileUnavailable(
            rawIsoTimestamp = "2026-12-27T18:45:00Z",
            shortUtcLabel = "18:45Z",
        ),
        suppressedCount = 1,
        isDarkTheme = true,
        onOpenDetails = {},
        onRetry = {},
        onDismiss = {},
    )
}

@Preview(name = "Night HUD - Waiting", showBackground = true, backgroundColor = 0xFF090F1A, widthDp = 390)
@Composable
private fun PreviewWaitingNight() {
    SingleLineFeedStatusPill(
        alert = HudFeedAlert.WaitingForRadar,
        suppressedCount = 0,
        isDarkTheme = true,
        onOpenDetails = {},
        onRetry = {},
        onDismiss = {},
    )
}

@Preview(name = "Daylight - Frame Failed +1", showBackground = true, backgroundColor = 0xFFE2E8F0, widthDp = 390)
@Composable
private fun PreviewFrameFailedDaylight() {
    SingleLineFeedStatusPill(
        alert = HudFeedAlert.TileUnavailable(
            rawIsoTimestamp = "2026-12-27T18:45:00Z",
            shortUtcLabel = "18:45Z",
        ),
        suppressedCount = 1,
        isDarkTheme = false,
        onOpenDetails = {},
        onRetry = {},
        onDismiss = {},
    )
}

@Preview(
    name = "Narrow 320dp + 2.0x Font Scale",
    showBackground = true,
    backgroundColor = 0xFF090F1A,
    widthDp = 320,
    fontScale = 2.0f,
)
@Composable
private fun PreviewNarrowLargeFont() {
    SingleLineFeedStatusPill(
        alert = HudFeedAlert.TileUnavailable(
            rawIsoTimestamp = "2026-12-27T18:45:00Z",
            shortUtcLabel = "18:45Z",
        ),
        suppressedCount = 1,
        isDarkTheme = true,
        onOpenDetails = {},
        onRetry = {},
        onDismiss = {},
    )
}
