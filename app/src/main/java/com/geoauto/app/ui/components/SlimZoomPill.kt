package com.geoauto.app.ui.components

import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.geoauto.app.R
import com.geoauto.app.ui.theme.GeoSweepSpacing
import com.geoauto.app.ui.theme.GeoSweepTheme
import com.geoauto.app.ui.theme.GeoSweepThemeTokens
import com.geoauto.app.ui.theme.ThemeMode

/**
 * Slim, unobtrusive vertical + / - zoom control (38dp visual width, 48dp accessible touch height,
 * wrapped in a 48dp accessible touch width). Panning is handled directly via touch drag on the
 * map surface (no on-screen pan buttons).
 */
@Composable
fun SlimZoomPill(
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    canZoomIn: Boolean = true,
    canZoomOut: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val labelZoomIn = stringResource(R.string.hud_zoom_in)
    val labelZoomOut = stringResource(R.string.hud_zoom_out)
    val colors = GeoSweepThemeTokens.colors
    val haptics = LocalHapticFeedback.current

    Surface(
        modifier = modifier.width(GeoSweepSpacing.slimZoomPillVisualWidth),
        shape = RoundedCornerShape(19.dp),
        color = colors.surfaceGlass,
        border = BorderStroke(1.dp, colors.borderSubtle),
        shadowElevation = 4.dp,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .size(width = GeoSweepSpacing.minTouchTarget, height = GeoSweepSpacing.minTouchTarget)
                    .semantics { contentDescription = labelZoomIn }
                    .clickable(enabled = canZoomIn, role = Role.Button) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onZoomIn()
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_hud_zoom_in),
                    contentDescription = null,
                    tint = if (canZoomIn) colors.accentRadar else colors.textSecondary.copy(alpha = 0.4f),
                    modifier = Modifier.size(18.dp),
                )
            }

            HorizontalDivider(thickness = 1.dp, color = colors.borderSubtle)

            Box(
                modifier = Modifier
                    .size(width = GeoSweepSpacing.minTouchTarget, height = GeoSweepSpacing.minTouchTarget)
                    .semantics { contentDescription = labelZoomOut }
                    .clickable(enabled = canZoomOut, role = Role.Button) {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onZoomOut()
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_hud_zoom_out),
                    contentDescription = null,
                    tint = if (canZoomOut) colors.accentRadar else colors.textSecondary.copy(alpha = 0.4f),
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Preview(name = "SlimZoomPill Night")
@Composable
private fun SlimZoomPillNightPreview() {
    GeoSweepTheme(ThemeMode.NIGHT_HUD) {
        SlimZoomPill(onZoomIn = {}, onZoomOut = {})
    }
}

@Preview(name = "SlimZoomPill Daylight")
@Composable
private fun SlimZoomPillDayPreview() {
    GeoSweepTheme(ThemeMode.DAYLIGHT) {
        SlimZoomPill(onZoomIn = {}, onZoomOut = {})
    }
}
