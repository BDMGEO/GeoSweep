package com.geoauto.app.ui.diagnostics

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp

private const val PREVIEW_NOW_MS = 1_766_854_000_000L

private val SampleFailure = DiagnosticsAlertSanitizer.createFailureAlert(
    rawMessage = "Recent failure: HTTP request failed",
    occurredAtEpochMs = PREVIEW_NOW_MS - 60_000L,
    rawHostOrUrl = null,
    httpStatusCode = 502,
)

private val SampleCooldown = RateLimitCooldownAlert(
    host = "mesonet.agron.iastate.edu",
    remainingSeconds = 21,
    expiresAtEpochMs = PREVIEW_NOW_MS + 21_000L,
    httpStatusCode = 429,
)

@Preview(name = "Night HUD — Option 2 Actionable Cards", showBackground = true, widthDp = 380)
@Composable
private fun PreviewNightActionableCards() {
    MaterialTheme(colorScheme = darkColorScheme()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF0F172A))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            DiagnosticsRecentFailureBanner(
                alert = SampleFailure,
                visible = true,
                nowEpochMs = PREVIEW_NOW_MS,
                onDismiss = {},
                onRetry = {},
                variant = DiagnosticsAlertVariant.ACTIONABLE_CARD,
                isDarkTheme = true,
            )
            DiagnosticsRateLimitCooldownSection(
                activeCooldowns = listOf(SampleCooldown),
                dismissState = DiagnosticsAlertDismissState(),
                onDismissCooldown = {},
                onRestoreHiddenCooldowns = {},
                variant = DiagnosticsAlertVariant.ACTIONABLE_CARD,
                isDarkTheme = true,
            )
        }
    }
}

@Preview(name = "Night HUD — Option 1 Compact Banners", showBackground = true, widthDp = 380)
@Composable
private fun PreviewNightCompactBanners() {
    MaterialTheme(colorScheme = darkColorScheme()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF0F172A))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            DiagnosticsRecentFailureBanner(
                alert = SampleFailure,
                visible = true,
                nowEpochMs = PREVIEW_NOW_MS,
                onDismiss = {},
                onRetry = null,
                variant = DiagnosticsAlertVariant.COMPACT_BANNER,
                isDarkTheme = true,
            )
            DiagnosticsRateLimitCooldownSection(
                activeCooldowns = listOf(SampleCooldown),
                dismissState = DiagnosticsAlertDismissState(),
                onDismissCooldown = {},
                onRestoreHiddenCooldowns = {},
                variant = DiagnosticsAlertVariant.COMPACT_BANNER,
                isDarkTheme = true,
            )
        }
    }
}

@Preview(name = "Daylight — Option 2 Actionable Cards", showBackground = true, widthDp = 380)
@Composable
private fun PreviewDaylightActionableCards() {
    MaterialTheme(colorScheme = lightColorScheme()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFFFFFFFF))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            DiagnosticsRecentFailureBanner(
                alert = SampleFailure,
                visible = true,
                nowEpochMs = PREVIEW_NOW_MS,
                onDismiss = {},
                onRetry = {},
                variant = DiagnosticsAlertVariant.ACTIONABLE_CARD,
                isDarkTheme = false,
            )
            DiagnosticsRateLimitCooldownSection(
                activeCooldowns = listOf(SampleCooldown),
                dismissState = DiagnosticsAlertDismissState(),
                onDismissCooldown = {},
                onRestoreHiddenCooldowns = {},
                variant = DiagnosticsAlertVariant.ACTIONABLE_CARD,
                isDarkTheme = false,
            )
        }
    }
}

@Preview(
    name = "Night HUD — 1.75x Font Scale Check",
    showBackground = true,
    widthDp = 360,
    fontScale = 1.75f,
)
@Composable
private fun PreviewLargeFontScale() {
    MaterialTheme(colorScheme = darkColorScheme()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF0F172A))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            DiagnosticsRecentFailureBanner(
                alert = SampleFailure,
                visible = true,
                nowEpochMs = PREVIEW_NOW_MS,
                onDismiss = {},
                onRetry = {},
                variant = DiagnosticsAlertVariant.ACTIONABLE_CARD,
                isDarkTheme = true,
            )
            DiagnosticsRateLimitCooldownSection(
                activeCooldowns = listOf(SampleCooldown),
                dismissState = DiagnosticsAlertDismissState(),
                onDismissCooldown = {},
                onRestoreHiddenCooldowns = {},
                variant = DiagnosticsAlertVariant.ACTIONABLE_CARD,
                isDarkTheme = true,
            )
        }
    }
}
