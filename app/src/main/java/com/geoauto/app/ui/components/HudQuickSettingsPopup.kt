package com.geoauto.app.ui.components

import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.geoauto.app.R
import com.geoauto.app.config.NexradHistoryWindow
import com.geoauto.app.ui.theme.GeoSweepThemeTokens
import com.geoauto.app.ui.theme.ThemeMode

private val PopupChevronRightIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "PopupChevronRight",
        defaultWidth = 18.dp,
        defaultHeight = 18.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
        autoMirror = true,
    ).apply {
        path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            moveTo(9f, 6f)
            lineTo(15f, 12f)
            lineTo(9f, 18f)
        }
    }.build()
}

@Composable
fun HudQuickSettingsPopup(
    themeMode: ThemeMode,
    onSelectTheme: (ThemeMode) -> Unit,
    onOpenOfflineBasemaps: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    modifier: Modifier = Modifier,
    nexradHistoryWindow: NexradHistoryWindow = NexradHistoryWindow.DEFAULT,
    onSelectNexradHistoryWindow: (NexradHistoryWindow) -> Unit = {},
) {
    val colors = GeoSweepThemeTokens.colors

    HudGlassCard(
        modifier = modifier.widthIn(min = 272.dp, max = 324.dp),
        shape = RoundedCornerShape(18.dp),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            QuickPopupNavRow(
                iconRes = R.drawable.ic_hud_offline,
                label = stringResource(R.string.ui_offline_basemaps),
                onClick = onOpenOfflineBasemaps,
            )

            HorizontalDivider(color = colors.borderSubtle.copy(alpha = 0.6f))

            QuickPopupNavRow(
                iconRes = R.drawable.ic_hud_settings,
                label = stringResource(R.string.ui_settings),
                onClick = onOpenSettings,
            )

            NexradHistorySelector(
                selectedWindow = nexradHistoryWindow,
                onSelect = onSelectNexradHistoryWindow,
                compact = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.ui_theme),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.textSecondary,
                    modifier = Modifier.width(46.dp),
                )
                SegmentedOptionRow(
                    options = listOf(
                        ThemeMode.AUTO to "Auto",
                        ThemeMode.DAYLIGHT to "Day",
                        ThemeMode.NIGHT_HUD to "Night",
                    ),
                    selectedOption = themeMode,
                    onSelect = onSelectTheme,
                    modifier = Modifier.weight(1f),
                )
            }

            HorizontalDivider(color = colors.borderSubtle.copy(alpha = 0.6f))

            QuickPopupNavRow(
                iconRes = R.drawable.ic_hud_diagnostics,
                label = stringResource(R.string.ui_diagnostics),
                onClick = onOpenDiagnostics,
            )
        }
    }
}

@Composable
private fun QuickPopupNavRow(
    iconRes: Int,
    label: String,
    onClick: () -> Unit,
) {
    val colors = GeoSweepThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = colors.textPrimary,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                color = colors.textPrimary,
            )
        }
        Icon(
            imageVector = PopupChevronRightIcon,
            contentDescription = null,
            tint = colors.textSecondary,
            modifier = Modifier.size(18.dp),
        )
    }
}
