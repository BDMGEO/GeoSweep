package com.geoauto.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.geoauto.app.ui.theme.GeoSweepMonoStyles
import com.geoauto.app.ui.theme.GeoSweepTheme
import com.geoauto.app.ui.theme.GeoSweepThemeTokens
import com.geoauto.app.ui.theme.ThemeMode

enum class RadarFreshnessStatus {
    LIVE,
    STALE,
    OFFLINE,
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LiveStatusPill(
    status: RadarFreshnessStatus,
    timestampText: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val colors = GeoSweepThemeTokens.colors
    val isWarning = status != RadarFreshnessStatus.LIVE
    val bgColor = if (isWarning) colors.statusWarn else colors.surfaceGlass
    val textColor = if (isWarning) colors.onStatusWarn else colors.textPrimary
    val label = when (status) {
        RadarFreshnessStatus.LIVE -> "LIVE"
        RadarFreshnessStatus.STALE -> "STALE"
        RadarFreshnessStatus.OFFLINE -> "OFFLINE"
    }

    val clickableModifier = if (onClick != null) {
        Modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable(role = Role.Button, onClick = onClick)
    } else {
        Modifier
    }

    Surface(
        modifier = modifier
            .widthIn(min = 160.dp)
            .then(clickableModifier)
            .semantics(mergeDescendants = true) {
                stateDescription = "$label $timestampText"
            },
        shape = RoundedCornerShape(999.dp),
        color = bgColor,
        border = if (isWarning) null else BorderStroke(1.dp, colors.borderSubtle),
        shadowElevation = 4.dp,
    ) {
        FlowRow(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(
                        if (status == RadarFreshnessStatus.LIVE) {
                            colors.statusLive
                        } else {
                            textColor.copy(alpha = 0.85f)
                        },
                    )
                    .align(Alignment.CenterVertically),
            )
            Text(
                text = label,
                style = GeoSweepMonoStyles.timestampPill,
                color = if (status == RadarFreshnessStatus.LIVE) colors.statusLive else textColor,
            )
            Text(
                text = timestampText,
                style = GeoSweepMonoStyles.timestampPill,
                color = textColor,
            )
        }
    }
}

@Preview(name = "Live Pill Night")
@Composable
private fun LiveStatusPillNightPreview() {
    GeoSweepTheme(ThemeMode.NIGHT_HUD) {
        LiveStatusPill(status = RadarFreshnessStatus.LIVE, timestampText = "19:55 UTC")
    }
}

@Preview(name = "Stale Pill Daylight")
@Composable
private fun LiveStatusPillDayPreview() {
    GeoSweepTheme(ThemeMode.DAYLIGHT) {
        LiveStatusPill(status = RadarFreshnessStatus.STALE, timestampText = "-35m")
    }
}
