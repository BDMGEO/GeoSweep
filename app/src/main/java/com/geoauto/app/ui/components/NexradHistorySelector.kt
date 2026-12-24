package com.geoauto.app.ui.components

import com.geoauto.app.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.geoauto.app.config.NexradHistoryWindow
import com.geoauto.app.ui.theme.GeoSweepMonoStyles
import com.geoauto.app.ui.theme.GeoSweepSpacing
import com.geoauto.app.ui.theme.GeoSweepThemeTokens

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NexradHistorySelector(
    selectedWindow: NexradHistoryWindow,
    onSelect: (NexradHistoryWindow) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val colors = GeoSweepThemeTokens.colors
    val chipShape = RoundedCornerShape(999.dp)

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 12.dp),
    ) {
        if (compact) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.ui_nexrad_history),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.textSecondary,
                )
                Text(
                    text = selectedWindow.label,
                    style = GeoSweepMonoStyles.coordinateBadge,
                    color = colors.accentRadar,
                )
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = stringResource(R.string.ui_nexrad_default_history),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary,
                    )
                    Text(
                        text = stringResource(R.string.ui_default_live_radar_loop_window_5_minute_utc),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary,
                    )
                }
                Surface(
                    shape = chipShape,
                    color = colors.bgCanvas.copy(alpha = 0.6f),
                    border = BorderStroke(1.dp, colors.accentRadar),
                ) {
                    Text(
                        text = selectedWindow.label,
                        style = GeoSweepMonoStyles.coordinateBadge,
                        color = colors.accentRadar,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
        }

        val itemSpacing = if (compact) 6.dp else 8.dp
        val minChipHeight = if (compact) 40.dp else GeoSweepSpacing.minTouchTarget
        val chipTextStyle = if (compact) {
            MaterialTheme.typography.labelMedium
        } else {
            MaterialTheme.typography.labelLarge
        }
        val horizontalPadding = if (compact) 10.dp else 12.dp
        val verticalPadding = if (compact) 6.dp else 8.dp

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(itemSpacing),
            verticalArrangement = Arrangement.spacedBy(itemSpacing),
        ) {
            NexradHistoryWindow.entries.forEach { window ->
                val isSelected = window == selectedWindow
                Surface(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = minChipHeight)
                        .clip(chipShape)
                        .semantics {
                            selected = isSelected
                            contentDescription = "NEXRAD default history ${window.accessibilityLabel}"
                        }
                        .clickable(role = Role.RadioButton) { onSelect(window) },
                    shape = chipShape,
                    color = if (isSelected) colors.surfaceElevated else colors.bgCanvas.copy(alpha = 0.6f),
                    border = BorderStroke(
                        width = 1.dp,
                        color = if (isSelected) colors.accentRadar else colors.borderSubtle,
                    ),
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = horizontalPadding, vertical = verticalPadding),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = window.label,
                            style = chipTextStyle,
                            color = if (isSelected) colors.textPrimary else colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
