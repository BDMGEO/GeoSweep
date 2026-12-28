package com.geoauto.app.ui.map.overlays

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.geoauto.app.R

/**
 * Tap-to-open Material 3 modal sheet displaying all active radar feed alerts with untruncated
 * descriptions, full ISO-8601 UTC timestamps, cooldown-aware `Retry Now`, and a `Diagnostics`
 * handoff button.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedStatusBottomSheet(
    status: ResolvedHudFeedStatus,
    isDarkTheme: Boolean,
    onRetryNow: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onDismiss: () -> Unit,
    palette: HudFeedPillPalette = HudFeedPillPalette.forTheme(isDarkTheme),
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.sheetContainer,
        contentColor = palette.textPrimary,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    ) {
        FeedStatusBottomSheetContent(
            status = status,
            palette = palette,
            onRetryNow = onRetryNow,
            onOpenDiagnostics = onOpenDiagnostics,
            onDismiss = onDismiss,
        )
    }
}

@Composable
fun FeedStatusBottomSheetContent(
    status: ResolvedHudFeedStatus,
    palette: HudFeedPillPalette,
    onRetryNow: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val retryEnabled = status.canRetryInSheet
    val retryLabel = status.activeRateLimitSeconds?.let { seconds ->
        stringResource(R.string.hud_feed_sheet_retry_cooldown, seconds)
    } ?: stringResource(R.string.hud_feed_sheet_retry_now)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 20.dp)
            .testTag(HudFeedStatusTestTags.SHEET_CONTAINER),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Header row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.hud_feed_sheet_title),
                color = palette.textPrimary,
                style = TextStyle(
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.SansSerif,
                ),
            )

            Surface(
                shape = CircleShape,
                color = palette.sheetCardSurface,
                border = BorderStroke(1.dp, palette.sheetCardBorder),
            ) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_hud_close),
                        contentDescription = stringResource(R.string.hud_feed_sheet_close_a11y),
                        tint = palette.textSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        // Alert cards or healthy state
        if (status.allActiveAlerts.isEmpty()) {
            FeedStatusCard(
                iconRes = R.drawable.ic_hud_alert_warning,
                iconTint = Color(0xFF10B981),
                title = stringResource(R.string.hud_feed_sheet_healthy_title),
                subtitle = stringResource(R.string.hud_feed_sheet_healthy_subtitle),
                palette = palette,
            )
        } else {
            status.allActiveAlerts.forEach { alert ->
                val iconRes = when (alert.type) {
                    HudAlertType.TILE_UNAVAILABLE -> R.drawable.ic_hud_alert_error
                    HudAlertType.RATE_LIMITED,
                    HudAlertType.WAITING_FOR_RADAR,
                    -> R.drawable.ic_hud_alert_warning
                }
                val iconTint = when (alert.severity) {
                    HudAlertSeverity.ERROR -> palette.errorAccent
                    HudAlertSeverity.WARNING -> palette.warningAccent
                }
                FeedStatusCard(
                    iconRes = iconRes,
                    iconTint = iconTint,
                    title = alert.sheetTitle,
                    subtitle = alert.sheetSubtitle,
                    palette = palette,
                )
            }
        }

        // Bottom CTA row: Retry Now + Diagnostics
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Button(
                onClick = onRetryNow,
                enabled = retryEnabled,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.sheetPrimaryCtaContainer,
                    contentColor = palette.sheetPrimaryCtaContent,
                    disabledContainerColor = palette.sheetCardSurface,
                    disabledContentColor = palette.textSecondary,
                ),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag(HudFeedStatusTestTags.SHEET_RETRY_BUTTON),
            ) {
                Text(
                    text = retryLabel,
                    style = TextStyle(
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFeatureSettings = "tnum",
                    ),
                    maxLines = 1,
                )
            }

            OutlinedButton(
                onClick = onOpenDiagnostics,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, palette.sheetCardBorder),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = palette.textPrimary,
                ),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag(HudFeedStatusTestTags.SHEET_DIAGNOSTICS_BUTTON),
            ) {
                Text(
                    text = stringResource(R.string.hud_feed_sheet_diagnostics),
                    style = TextStyle(
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun FeedStatusCard(
    iconRes: Int,
    iconTint: Color,
    title: String,
    subtitle: String,
    palette: HudFeedPillPalette,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = palette.sheetCardSurface,
        border = BorderStroke(1.dp, palette.sheetCardBorder),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier.size(28.dp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(22.dp),
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = title,
                    color = palette.textPrimary,
                    style = TextStyle(
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = FontFamily.SansSerif,
                    ),
                )
                Text(
                    text = subtitle,
                    color = palette.textSecondary,
                    style = TextStyle(
                        fontSize = 13.sp,
                        fontFamily = FontFamily.SansSerif,
                        fontFeatureSettings = "tnum",
                    ),
                )
            }
        }
    }
}

@Preview(name = "Feed Status Sheet - Night", showBackground = true, backgroundColor = 0xFF0F172A, widthDp = 390)
@Composable
private fun PreviewFeedStatusSheetNight() {
    val resolved = HudFeedAlertResolver.resolve(
        HudFeedRawStatus(
            rateLimitRemainingSeconds = 54,
            rateLimitWindowId = 1L,
            failedTileIsoTimestamp = "2026-12-27T18:45:00Z",
            isWaitingForRadar = true,
        ),
    )
    Surface(color = HudFeedPillPalette.nightHud().sheetContainer) {
        FeedStatusBottomSheetContent(
            status = resolved,
            palette = HudFeedPillPalette.nightHud(),
            onRetryNow = {},
            onOpenDiagnostics = {},
            onDismiss = {},
            modifier = Modifier.padding(top = 12.dp),
        )
    }
}

@Preview(name = "Feed Status Sheet - Daylight", showBackground = true, backgroundColor = 0xFFF8FAFC, widthDp = 390)
@Composable
private fun PreviewFeedStatusSheetDaylight() {
    val resolved = HudFeedAlertResolver.resolve(
        HudFeedRawStatus(
            failedTileIsoTimestamp = "2026-12-27T18:45:00Z",
            isWaitingForRadar = true,
        ),
    )
    Surface(color = HudFeedPillPalette.daylight().sheetContainer) {
        FeedStatusBottomSheetContent(
            status = resolved,
            palette = HudFeedPillPalette.daylight(),
            onRetryNow = {},
            onOpenDiagnostics = {},
            onDismiss = {},
            modifier = Modifier.padding(top = 12.dp),
        )
    }
}
