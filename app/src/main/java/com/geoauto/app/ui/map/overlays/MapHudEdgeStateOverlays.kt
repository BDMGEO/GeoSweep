package com.geoauto.app.ui.map.overlays

import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.geoauto.app.R
import com.geoauto.app.ui.components.HudGlassCard
import com.geoauto.app.ui.theme.CudDbzExtreme
import com.geoauto.app.ui.theme.CudDbzHeavy
import com.geoauto.app.ui.theme.CudDbzLight
import com.geoauto.app.ui.theme.CudDbzModHeavy
import com.geoauto.app.ui.theme.CudDbzModerate
import com.geoauto.app.ui.theme.CudDbzSevere
import com.geoauto.app.ui.theme.GeoSweepMonoStyles
import com.geoauto.app.ui.theme.GeoSweepTheme
import com.geoauto.app.ui.theme.GeoSweepThemeTokens
import com.geoauto.app.ui.theme.ThemeMode

@Composable
fun RateLimitBackoffChip(
    retryAfterSeconds: Int,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val labelDismissLimit = stringResource(R.string.hud_dismiss_limit)
    val colors = GeoSweepThemeTokens.colors
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = colors.surfaceGlass,
        border = BorderStroke(1.dp, colors.statusError.copy(alpha = 0.55f)),
        shadowElevation = 4.dp,
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_warning_triangle),
                contentDescription = null,
                tint = colors.statusError,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = "Rate limited (429) — retrying in ${retryAfterSeconds}s",
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                color = colors.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .semantics { contentDescription = labelDismissLimit }
                    .clickable(role = Role.Button, onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_close),
                    contentDescription = null,
                    tint = colors.textSecondary,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

@Composable
fun SignalLossChip(
    lastFixLabel: String? = null,
    modifier: Modifier = Modifier,
) {
    val colors = GeoSweepThemeTokens.colors
    val text = if (!lastFixLabel.isNullOrBlank()) {
        "SIGNAL LOSS — Last fix $lastFixLabel"
    } else {
        "SIGNAL LOSS — Acquiring GNSS"
    }

    Surface(
        modifier = modifier.semantics(mergeDescendants = true) {},
        shape = RoundedCornerShape(12.dp),
        color = colors.surfaceGlass,
        border = BorderStroke(1.dp, colors.statusWarn.copy(alpha = 0.65f)),
        shadowElevation = 4.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_warning_triangle),
                contentDescription = null,
                tint = colors.statusWarn,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun MissingRadarDataChip(
    lastAvailableLabel: String? = null,
    modifier: Modifier = Modifier,
) {
    val colors = GeoSweepThemeTokens.colors
    val text = if (!lastAvailableLabel.isNullOrBlank()) {
        "MISSING DATA — Frozen at $lastAvailableLabel"
    } else {
        "MISSING DATA — Waiting for radar"
    }

    Surface(
        modifier = modifier.semantics(mergeDescendants = true) {},
        shape = RoundedCornerShape(12.dp),
        color = colors.surfaceGlass,
        border = BorderStroke(1.dp, colors.statusWarn.copy(alpha = 0.65f)),
        shadowElevation = 4.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_warning_triangle),
                contentDescription = null,
                tint = colors.statusWarn,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Color Universal Design (Okabe-Ito) dBZ legend card with monotonic reflectivity breaks.
 */
@Composable
fun CudDbzLegendCard(
    modifier: Modifier = Modifier,
) {
    val colors = GeoSweepThemeTokens.colors
    val stops = listOf(
        CudDbzLight,
        CudDbzModerate,
        CudDbzModHeavy,
        CudDbzHeavy,
        CudDbzSevere,
        CudDbzExtreme,
    )
    val labels = listOf("5", "20", "35", "50", "65", "75 dBZ")

    HudGlassCard(
        modifier = modifier.widthIn(min = 188.dp, max = 216.dp),
        shape = RoundedCornerShape(12.dp),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = stringResource(R.string.ui_cud_dbz),
                style = MaterialTheme.typography.labelSmall,
                color = colors.textPrimary,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp)),
            ) {
                stops.forEach { stopColor ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(8.dp)
                            .background(stopColor),
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                labels.forEach { tick ->
                    Text(
                        text = tick,
                        style = GeoSweepMonoStyles.coordinateBadge,
                        color = colors.textSecondary,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Preview(name = "Edge Overlays Night")
@Composable
private fun EdgeOverlaysPreview() {
    GeoSweepTheme(ThemeMode.NIGHT_HUD) {
        Column(
            modifier = Modifier
                .background(GeoSweepThemeTokens.colors.bgCanvas)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            RateLimitBackoffChip(retryAfterSeconds = 45, onDismiss = {})
            SignalLossChip(lastFixLabel = "19:20 UTC")
            Spacer(modifier = Modifier.height(4.dp))
            CudDbzLegendCard()
        }
    }
}
