package com.geoauto.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.geoauto.app.ui.theme.GeoSweepSpacing
import com.geoauto.app.ui.theme.GeoSweepThemeTokens

private val PillShape = RoundedCornerShape(999.dp)

@Composable
fun <T> SegmentedOptionRow(
    options: List<Pair<T, String>>,
    selectedOption: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = GeoSweepThemeTokens.colors
    val containerBorder = remember(colors.borderSubtle) {
        BorderStroke(1.dp, colors.borderSubtle)
    }
    val selectedBorder = remember(colors.accentRadar) {
        BorderStroke(1.dp, colors.accentRadar)
    }
    Surface(
        modifier = modifier,
        shape = PillShape,
        color = colors.bgCanvas.copy(alpha = 0.6f),
        border = containerBorder,
    ) {
        Row(modifier = Modifier.padding(3.dp)) {
            options.forEach { (value, label) ->
                val isSelected = value == selectedOption
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = GeoSweepSpacing.minTouchTarget)
                        .clip(PillShape)
                        .semantics { selected = isSelected }
                        .clickable(role = Role.RadioButton) { onSelect(value) },
                    shape = PillShape,
                    color = if (isSelected) colors.surfaceElevated else Color.Transparent,
                    border = if (isSelected) selectedBorder else null,
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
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
