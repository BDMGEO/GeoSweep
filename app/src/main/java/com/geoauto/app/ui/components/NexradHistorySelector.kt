package com.geoauto.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.geoauto.app.R
import com.geoauto.app.config.NexradHistoryWindow
import com.geoauto.app.ui.theme.GeoSweepMonoStyles
import com.geoauto.app.ui.theme.GeoSweepSpacing
import com.geoauto.app.ui.theme.GeoSweepThemeTokens
import kotlin.math.roundToInt

@Composable
fun NexradHistorySelector(
    selectedWindow: NexradHistoryWindow,
    onSelect: (NexradHistoryWindow) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val colors = GeoSweepThemeTokens.colors
    val pillShape = RoundedCornerShape(999.dp)
    val windows = NexradHistoryWindow.entries
    val selectedIndex = windows.indexOf(selectedWindow).coerceAtLeast(0)
    val sliderLabel = stringResource(R.string.ui_nexrad_default_history)

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = if (compact) Alignment.CenterVertically else Alignment.Top,
        ) {
            if (compact) {
                Text(
                    text = sliderLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.textSecondary,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                )
            } else {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = sliderLabel,
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary,
                    )
                    Text(
                        text = stringResource(R.string.ui_default_live_radar_loop_window_5_minute_utc),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                    )
                }
            }

            Surface(
                shape = pillShape,
                color = colors.bgCanvas.copy(alpha = 0.6f),
                border = BorderStroke(1.dp, colors.accentRadar),
            ) {
                Text(
                    text = selectedWindow.label,
                    style = GeoSweepMonoStyles.coordinateBadge,
                    color = colors.accentRadar,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }

        val sliderState = remember(windows.size) {
            SliderState(
                value = selectedIndex.toFloat(),
                steps = (windows.size - 2).coerceAtLeast(0),
                trackRange = 0f..windows.lastIndex.toFloat(),
            )
        }
        LaunchedEffect(selectedIndex) {
            val target = selectedIndex.toFloat()
            if (!sliderState.isDragging && sliderState.value != target) {
                sliderState.value = target
            }
        }
        Slider(
            state = sliderState,
            onValueChange = { rawValue ->
                sliderState.value = rawValue
                val targetIndex = rawValue.roundToInt().coerceIn(0, windows.lastIndex)
                val targetWindow = windows[targetIndex]
                if (targetWindow != selectedWindow) {
                    onSelect(targetWindow)
                }
            },
            colors = SliderDefaults.colors(
                thumbColor = colors.accentRadar,
                activeTrackColor = colors.accentRadar,
                inactiveTrackColor = colors.borderSubtle,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(GeoSweepSpacing.minTouchTarget)
                .semantics {
                    contentDescription = "$sliderLabel ${selectedWindow.accessibilityLabel}"
                    stateDescription = selectedWindow.accessibilityLabel
                },
        )
    }
}
