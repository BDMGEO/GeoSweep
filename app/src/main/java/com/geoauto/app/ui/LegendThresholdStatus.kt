package com.geoauto.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.geoauto.app.config.PhysicalUnit
import com.geoauto.app.config.ThresholdAlertTracker
import com.geoauto.app.config.ThresholdDirection
import com.geoauto.app.config.ThresholdRule
import com.geoauto.app.config.UnitConverter
import com.geoauto.app.ui.components.HudGlassCard
import com.geoauto.app.ui.theme.GeoSweepShapes
import com.geoauto.app.ui.theme.GeoSweepTheme
import com.geoauto.app.ui.theme.TelemetryNumericStyle
import java.util.Locale

/**
 * Displays a continuous raster legend and the latest reading's threshold status.
 *
 * Bounds, readings, and thresholds are provided in [sourceUnit]; the legend converts
 * them to [displayUnit] for presentation.
 */
@Composable
fun LegendThresholdStatus(
    layerName: String,
    minimum: Double,
    maximum: Double,
    sourceUnit: PhysicalUnit,
    displayUnit: PhysicalUnit = sourceUnit,
    threshold: ThresholdRule? = null,
    currentValue: Double? = null,
    modifier: Modifier = Modifier,
    rampColors: List<Color> = DEFAULT_LEGEND_COLORS
) {
    require(layerName.isNotBlank()) { "Layer name cannot be blank" }
    require(minimum.isFinite() && maximum.isFinite() && minimum <= maximum) {
        "Legend bounds must be finite and ordered"
    }
    require(sourceUnit.dimension == displayUnit.dimension) {
        "Source and display units must have the same dimension"
    }
    require(rampColors.size >= 2) { "A color ramp must contain at least two colors" }

    val convertedMinimum = UnitConverter.convert(minimum, sourceUnit, displayUnit)
    val convertedMaximum = UnitConverter.convert(maximum, sourceUnit, displayUnit)
    val validCurrentValue = currentValue?.takeIf { it.isFinite() }
    val convertedCurrentValue = validCurrentValue?.let {
        UnitConverter.convert(it, sourceUnit, displayUnit)
    }
    val convertedThreshold = threshold?.let {
        UnitConverter.convert(it.threshold, sourceUnit, displayUnit)
    }
    val thresholdMet = remember(threshold, validCurrentValue) {
        if (threshold == null || validCurrentValue == null) {
            false
        } else {
            ThresholdAlertTracker(listOf(threshold))
                .update(mapOf(threshold.id to validCurrentValue))
                .isNotEmpty()
        }
    }

    val extendedColors = GeoSweepTheme.extendedColors
    val unitSymbol = unitSymbol(displayUnit)
    val unitName = unitAccessibleName(displayUnit)
    val formattedMinimum = formatLegendValue(convertedMinimum)
    val formattedMaximum = formatLegendValue(convertedMaximum)
    val scaleDescription =
        "$layerName color scale from $formattedMinimum $unitName to $formattedMaximum $unitName"

    HudGlassCard(
        modifier = modifier,
        shape = GeoSweepShapes.medium
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = layerName,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                )
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = extendedColors.hudElevatedSurface,
                    border = BorderStroke(1.dp, extendedColors.hudBorder),
                    modifier = Modifier.semantics {
                        contentDescription = convertedCurrentValue?.let {
                            "Current reading ${formatLegendValue(it)} $unitName"
                        } ?: "Current reading unavailable"
                    }
                ) {
                    Text(
                        text = convertedCurrentValue?.let {
                            "${formatLegendValue(it)} $unitSymbol"
                        } ?: "No reading",
                        style = MaterialTheme.typography.labelSmall.merge(TelemetryNumericStyle),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(12.dp)
                    .clip(CircleShape)
                    .background(Brush.horizontalGradient(rampColors))
                    .border(1.dp, extendedColors.hudBorder, CircleShape)
                    .semantics {
                        contentDescription = scaleDescription
                        role = Role.Image
                    }
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "$formattedMinimum $unitSymbol",
                    style = MaterialTheme.typography.labelSmall.merge(TelemetryNumericStyle),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "$formattedMaximum $unitSymbol",
                    style = MaterialTheme.typography.labelSmall.merge(TelemetryNumericStyle),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (threshold != null) {
                val thresholdState = when {
                    validCurrentValue == null -> "Waiting for reading"
                    thresholdMet && threshold.direction == ThresholdDirection.AT_OR_ABOVE ->
                        "At or above threshold"
                    thresholdMet -> "At or below threshold"
                    threshold.direction == ThresholdDirection.AT_OR_ABOVE -> "Below threshold"
                    else -> "Above threshold"
                }
                val thresholdAccessibleName = when (threshold.direction) {
                    ThresholdDirection.AT_OR_ABOVE -> "at or above"
                    ThresholdDirection.AT_OR_BELOW -> "at or below"
                }
                val indicatorColor = when {
                    thresholdMet -> extendedColors.errorRed
                    validCurrentValue != null -> extendedColors.liveGreen
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                Row(
                    modifier = Modifier.semantics(mergeDescendants = true) {},
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Spacer(
                        modifier = Modifier
                            .size(8.dp)
                            .background(
                                color = indicatorColor,
                                shape = CircleShape
                            )
                    )
                    Text(
                        text = "Threshold: $thresholdState · ${formatLegendValue(convertedThreshold!!)} $unitSymbol",
                        style = MaterialTheme.typography.labelMedium.merge(TelemetryNumericStyle),
                        color = if (thresholdMet) {
                            extendedColors.errorRed
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        modifier = Modifier.semantics {
                            contentDescription =
                                "$thresholdState. Threshold $thresholdAccessibleName " +
                                    "${formatLegendValue(convertedThreshold)} $unitName"
                        }
                    )
                }
            }
        }
    }
}

private val DEFAULT_LEGEND_COLORS = listOf(
    Color(0xFF2C7BB6),
    Color(0xFFABD9E9),
    Color(0xFFFFFFBF),
    Color(0xFFFDAE61),
    Color(0xFFD7191C)
)

private fun formatLegendValue(value: Double): String =
    String.format(Locale.getDefault(), "%.1f", value)

private fun unitSymbol(unit: PhysicalUnit): String = when (unit) {
    PhysicalUnit.METERS_PER_SECOND -> "m/s"
    PhysicalUnit.KILOMETERS_PER_HOUR -> "km/h"
    PhysicalUnit.MILES_PER_HOUR -> "mph"
    PhysicalUnit.KELVIN -> "K"
    PhysicalUnit.CELSIUS -> "°C"
    PhysicalUnit.FAHRENHEIT -> "°F"
}

private fun unitAccessibleName(unit: PhysicalUnit): String = when (unit) {
    PhysicalUnit.METERS_PER_SECOND -> "meters per second"
    PhysicalUnit.KILOMETERS_PER_HOUR -> "kilometers per hour"
    PhysicalUnit.MILES_PER_HOUR -> "miles per hour"
    PhysicalUnit.KELVIN -> "kelvin"
    PhysicalUnit.CELSIUS -> "degrees Celsius"
    PhysicalUnit.FAHRENHEIT -> "degrees Fahrenheit"
}
