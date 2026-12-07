package com.geoauto.app.ui.identify

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.geoauto.app.config.MeasurementSystem
import com.geoauto.app.ui.components.SegmentedOptionRow
import com.geoauto.app.ui.theme.GeoSweepIcons
import com.geoauto.app.ui.theme.GeoSweepMonoStyles
import com.geoauto.app.ui.theme.GeoSweepTheme
import com.geoauto.app.ui.theme.GeoSweepThemeTokens
import com.geoauto.app.ui.theme.ThemeMode
import java.util.Locale

data class IdentifyTelemetryReading(
    val label: String,
    val value: String,
)

sealed interface PointIdentifyUiState {
    data class Loading(val crs84Point: String) : PointIdentifyUiState
    data class Success(
        val crs84Point: String,
        val readings: List<IdentifyTelemetryReading>,
        val attribution: String = "NOAA / NWS OGC API - EDR",
        val isLive: Boolean = true,
    ) : PointIdentifyUiState

    data class Error(
        val crs84Point: String,
        val message: String,
    ) : PointIdentifyUiState
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OgcPointIdentifySheet(
    state: PointIdentifyUiState,
    unitSystem: MeasurementSystem,
    onSelectUnitSystem: (MeasurementSystem) -> Unit,
    onRetry: () -> Unit,
    onSwitchServer: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = GeoSweepThemeTokens.colors
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = colors.surfaceGlass.copy(alpha = 0.96f),
    ) {
        PointIdentifySheetContent(
            state = state,
            unitSystem = unitSystem,
            onSelectUnitSystem = onSelectUnitSystem,
            onRetry = onRetry,
            onSwitchServer = onSwitchServer,
        )
    }
}

@Composable
fun PointIdentifySheetContent(
    state: PointIdentifyUiState,
    unitSystem: MeasurementSystem,
    onSelectUnitSystem: (MeasurementSystem) -> Unit,
    onRetry: () -> Unit,
    onSwitchServer: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = GeoSweepThemeTokens.colors
    val crs84Point = when (state) {
        is PointIdentifyUiState.Loading -> state.crs84Point
        is PointIdentifyUiState.Success -> state.crs84Point
        is PointIdentifyUiState.Error -> state.crs84Point
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "Point Identify",
                    style = MaterialTheme.typography.headlineSmall,
                    color = colors.textPrimary,
                )
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = colors.accentRadar.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, colors.accentRadar.copy(alpha = 0.35f)),
                ) {
                    Text(
                        text = formatDisplayCrs84Point(crs84Point),
                        style = GeoSweepMonoStyles.coordinateBadge,
                        color = colors.accentRadar,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }

            SegmentedOptionRow(
                options = listOf(
                    MeasurementSystem.IMPERIAL to "Imperial",
                    MeasurementSystem.METRIC to "Metric",
                ),
                selectedOption = unitSystem,
                onSelect = onSelectUnitSystem,
                modifier = Modifier.widthIn(min = 136.dp, max = 156.dp),
            )
        }

        when (state) {
            is PointIdentifyUiState.Loading -> {
                val pulseTransition = rememberInfiniteTransition(label = "identifySkeletonPulse")
                val skeletonAlpha by pulseTransition.animateFloat(
                    initialValue = 0.28f,
                    targetValue = 0.56f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(durationMillis = 850),
                        repeatMode = RepeatMode.Reverse,
                    ),
                    label = "skeletonAlpha",
                )
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    repeat(2) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            repeat(2) {
                                SkeletonTelemetryCard(
                                    alpha = skeletonAlpha,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp, bottom = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = colors.accentRadar,
                        )
                        Text(
                            text = "Querying OGC API - EDR…",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary,
                        )
                    }
                }
            }

            is PointIdentifyUiState.Error -> {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp),
                    shape = RoundedCornerShape(16.dp),
                    color = colors.surfaceElevated,
                    border = BorderStroke(1.dp, colors.statusError.copy(alpha = 0.5f)),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "Endpoint unavailable",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.textPrimary,
                        )
                        Text(
                            text = state.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(onClick = onRetry) { Text("Retry") }
                            OutlinedButton(onClick = onSwitchServer) { Text("Switch Server") }
                        }
                    }
                }
            }

            is PointIdentifyUiState.Success -> {
                val rows = state.readings.take(4).chunked(2)
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    rows.forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            rowItems.forEach { item ->
                                TelemetryCard(
                                    label = item.label,
                                    value = item.value,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            if (rowItems.size == 1) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = state.attribution,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 10.dp),
                    )
                    val badgeColor = if (state.isLive) colors.statusLive else colors.statusWarn
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = badgeColor.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.4f)),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(badgeColor),
                            )
                            Text(
                                text = if (state.isLive) "LIVE" else "CACHED",
                                style = MaterialTheme.typography.labelSmall,
                                color = badgeColor,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TelemetryCard(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    val colors = GeoSweepThemeTokens.colors
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = colors.surfaceElevated,
        border = BorderStroke(1.dp, colors.borderSubtle),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = label.uppercase(Locale.ROOT),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    imageVector = telemetryIconForLabel(label),
                    contentDescription = null,
                    tint = colors.textSecondary,
                    modifier = Modifier.size(16.dp),
                )
            }
            Text(
                text = value,
                style = GeoSweepMonoStyles.telemetryValue,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SkeletonTelemetryCard(
    alpha: Float,
    modifier: Modifier = Modifier,
) {
    val colors = GeoSweepThemeTokens.colors
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = colors.surfaceElevated,
        border = BorderStroke(1.dp, colors.borderSubtle),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .width(56.dp)
                        .height(12.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(colors.borderSubtle.copy(alpha = alpha)),
                )
                Box(
                    modifier = Modifier
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(colors.borderSubtle.copy(alpha = alpha)),
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.75f)
                    .height(26.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(colors.borderSubtle.copy(alpha = alpha)),
            )
        }
    }
}

private fun telemetryIconForLabel(label: String): ImageVector {
    val lower = label.lowercase(Locale.ROOT)
    return when {
        "temp" in lower || "sst" in lower -> IdentifyIcons.Thermometer
        "wind" in lower -> GeoSweepIcons.CompassNorth
        "precip" in lower || "rain" in lower -> IdentifyIcons.RainCloud
        "dew" in lower || "humid" in lower -> IdentifyIcons.Droplet
        else -> GeoSweepIcons.Crosshair
    }
}

private object IdentifyIcons {
    private val stroke = SolidColor(Color.Black)

    val Thermometer: ImageVector by lazy {
        ImageVector.Builder("IdentifyThermometer", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = stroke,
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(14f, 14.76f)
                verticalLineTo(3.5f)
                arcToRelative(2f, 2f, 0f, isMoreThanHalf = false, isPositiveArc = false, dx1 = -4f, dy1 = 0f)
                verticalLineTo(14.76f)
                arcToRelative(4f, 4f, 0f, isMoreThanHalf = true, isPositiveArc = false, dx1 = 4f, dy1 = 0f)
                close()
                moveTo(12f, 17f)
                verticalLineTo(9f)
            }
        }.build()
    }

    val RainCloud: ImageVector by lazy {
        ImageVector.Builder("IdentifyRainCloud", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = stroke,
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(6.5f, 15.5f)
                horizontalLineTo(17.5f)
                arcToRelative(3.5f, 3.5f, 0f, isMoreThanHalf = false, isPositiveArc = false, dx1 = 0.6f, dy1 = -6.95f)
                arcToRelative(5f, 5f, 0f, isMoreThanHalf = false, isPositiveArc = false, dx1 = -9.6f, dy1 = -1.05f)
                arcToRelative(3.5f, 3.5f, 0f, isMoreThanHalf = false, isPositiveArc = false, dx1 = -2f, dy1 = 8f)
                close()
                moveTo(8.5f, 18.5f)
                lineTo(7.5f, 21f)
                moveTo(12.5f, 18.5f)
                lineTo(11.5f, 21f)
                moveTo(16.5f, 18.5f)
                lineTo(15.5f, 21f)
            }
        }.build()
    }

    val Droplet: ImageVector by lazy {
        ImageVector.Builder("IdentifyDroplet", 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = stroke,
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            ) {
                moveTo(12f, 3f)
                curveTo(12f, 3f, 6f, 10.2f, 6f, 14.5f)
                arcToRelative(6f, 6f, 0f, isMoreThanHalf = false, isPositiveArc = false, dx1 = 12f, dy1 = 0f)
                curveTo(18f, 10.2f, 12f, 3f, 12f, 3f)
                close()
            }
        }.build()
    }
}

private val CRS84_POINT_REGEX = Regex(
    """^POINT\(\s*([-+]?\d+(?:\.\d+)?)\s+([-+]?\d+(?:\.\d+)?)\s*\)$""",
    RegexOption.IGNORE_CASE,
)

private fun formatDisplayCrs84Point(raw: String): String {
    val match = CRS84_POINT_REGEX.matchEntire(raw.trim()) ?: return raw
    val lon = match.groupValues[1].toDoubleOrNull() ?: return raw
    val lat = match.groupValues[2].toDoubleOrNull() ?: return raw
    return String.format(Locale.US, "POINT(%.4f %.4f)", lon, lat)
}

@Preview(name = "PointIdentify Night", showBackground = true)
@Composable
private fun PointIdentifyPreview() {
    GeoSweepTheme(ThemeMode.NIGHT_HUD) {
        Surface(color = GeoSweepThemeTokens.colors.surfaceGlass) {
            PointIdentifySheetContent(
                state = PointIdentifyUiState.Success(
                    crs84Point = "POINT(-75.560200 39.070700)",
                    readings = listOf(
                        IdentifyTelemetryReading("Temp", "68.4 °F"),
                        IdentifyTelemetryReading("Wind", "14 kt NW"),
                        IdentifyTelemetryReading("Precip", "0.42 in/hr"),
                        IdentifyTelemetryReading("Dewpoint", "61.0 °F"),
                    ),
                ),
                unitSystem = MeasurementSystem.IMPERIAL,
                onSelectUnitSystem = {},
                onRetry = {},
                onSwitchServer = {},
            )
        }
    }
}

@Preview(name = "PointIdentify Loading", showBackground = true)
@Composable
private fun PointIdentifyLoadingPreview() {
    GeoSweepTheme(ThemeMode.NIGHT_HUD) {
        Surface(color = GeoSweepThemeTokens.colors.surfaceGlass) {
            PointIdentifySheetContent(
                state = PointIdentifyUiState.Loading(crs84Point = "POINT(-75.560200 39.070700)"),
                unitSystem = MeasurementSystem.IMPERIAL,
                onSelectUnitSystem = {},
                onRetry = {},
                onSwitchServer = {},
            )
        }
    }
}
