package com.geoauto.app.widget

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

@Composable
fun GeoWidgetConfigScreen(
    settings: WidgetSettings,
    onSettingsChange: (WidgetSettings) -> Unit,
    onSaveWidget: (WidgetSettings) -> Unit,
    modifier: Modifier = Modifier,
) {
    var latInput by remember(settings.locationSource) {
        mutableStateOf(settings.pinnedLat?.toString().orEmpty())
    }
    var lonInput by remember(settings.locationSource) {
        mutableStateOf(settings.pinnedLon?.toString().orEmpty())
    }

    val isPinned = settings.locationSource == WidgetLocationSource.PINNED_COORDINATE
    val parsedLat = latInput.trim().toDoubleOrNull()
    val parsedLon = lonInput.trim().toDoubleOrNull()
    val validPinnedCoords = parsedLat != null && parsedLat in -85.0..85.0 &&
        parsedLon != null && parsedLon in -180.0..180.0
    val canSave = !isPinned || validPinnedCoords

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = "Widget Settings",
            style = MaterialTheme.typography.headlineSmall,
        )

        // 1. Location Mode
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Location", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = !isPinned,
                    onClick = {
                        onSettingsChange(settings.copy(locationSource = WidgetLocationSource.CURRENT_GPS))
                    },
                    label = { Text("Follow GPS") },
                )
                FilterChip(
                    selected = isPinned,
                    onClick = {
                        onSettingsChange(
                            settings.copy(
                                locationSource = WidgetLocationSource.PINNED_COORDINATE,
                                pinnedLabel = settings.pinnedLabel.ifBlank { "Pinned Location" },
                            ),
                        )
                    },
                    label = {
                        Text(
                            if (isPinned && settings.pinnedLabel.isNotBlank() &&
                                settings.pinnedLabel != "Current Location"
                            ) {
                                settings.pinnedLabel
                            } else {
                                "Pick Location"
                            },
                        )
                    },
                )
            }

            if (isPinned) {
                Text(
                    text = "Enter a label and WGS84 coordinates (no saved-places picker is configured yet).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = if (settings.pinnedLabel == "Current Location") "" else settings.pinnedLabel,
                    onValueChange = { label ->
                        onSettingsChange(settings.copy(pinnedLabel = label))
                    },
                    label = { Text("Location label") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = latInput,
                        onValueChange = { value ->
                            latInput = value
                            val lat = value.trim().toDoubleOrNull()
                            onSettingsChange(
                                settings.copy(pinnedLat = lat?.takeIf { it in -85.0..85.0 }),
                            )
                        },
                        label = { Text("Latitude") },
                        placeholder = { Text("39.0707") },
                        isError = latInput.isNotBlank() && (parsedLat == null || parsedLat !in -85.0..85.0),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                        textStyle = TextStyle(fontFeatureSettings = "tnum"),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = lonInput,
                        onValueChange = { value ->
                            lonInput = value
                            val lon = value.trim().toDoubleOrNull()
                            onSettingsChange(
                                settings.copy(pinnedLon = lon?.takeIf { it in -180.0..180.0 }),
                            )
                        },
                        label = { Text("Longitude") },
                        placeholder = { Text("-75.5602") },
                        isError = lonInput.isNotBlank() && (parsedLon == null || parsedLon !in -180.0..180.0),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                        textStyle = TextStyle(fontFeatureSettings = "tnum"),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        // 2. Default Zoom (replaces removed +/- buttons)
        Column {
            Text(
                text = "Map Zoom: Z${settings.zoomLevel.roundToInt()}",
                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
            )
            Slider(
                value = settings.zoomLevel.coerceIn(6f, 12f),
                onValueChange = { onSettingsChange(settings.copy(zoomLevel = it)) },
                valueRange = 6f..12f,
                steps = 5,
            )
        }

        // 3. Buffer / Range Rings vs. Blue Dot Only
        SettingsToggleRow(
            title = "Range Rings (1 mi, 2.5 mi, and 5 mi)",
            subtitle = "Disable to keep the map clean with only your location dot",
            checked = settings.showRangeRings,
            onCheckedChange = { onSettingsChange(settings.copy(showRangeRings = it)) },
        )

        SettingsToggleRow(
            title = "Blue Location Dot",
            subtitle = "Show your position marker on the widget map",
            checked = settings.showBlueLocationDot,
            onCheckedChange = { onSettingsChange(settings.copy(showBlueLocationDot = it)) },
        )

        // 4. Bandwidth Default
        SettingsToggleRow(
            title = "Live Background Updates",
            subtitle = "Tap the top status pill anytime to pause or fetch the latest image only",
            checked = settings.startInLiveMode,
            onCheckedChange = { onSettingsChange(settings.copy(startInLiveMode = it)) },
        )

        Button(
            onClick = {
                val finalSettings = if (isPinned && validPinnedCoords) {
                    settings.copy(
                        pinnedLabel = settings.pinnedLabel.trim().ifBlank { "Pinned Location" },
                        pinnedLat = parsedLat,
                        pinnedLon = parsedLon,
                    )
                } else {
                    settings
                }
                onSettingsChange(finalSettings)
                onSaveWidget(finalSettings)
            },
            enabled = canSave,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
        ) {
            Text("Save Widget")
        }
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
        ) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
