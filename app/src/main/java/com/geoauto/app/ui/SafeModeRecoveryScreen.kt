package com.geoauto.app.ui

import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.geoauto.app.R
import com.geoauto.app.ui.theme.GeoSweepTheme
import com.geoauto.app.ui.theme.GeoSweepThemeTokens
import com.geoauto.app.ui.theme.ThemeMode

private val ExportDiagnosticsIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "ExportDiagnostics",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            moveTo(14f, 4f)
            horizontalLineTo(6f)
            arcToRelative(2f, 2f, 0f, isMoreThanHalf = false, isPositiveArc = false, dx1 = -2f, dy1 = 2f)
            verticalLineTo(18f)
            arcToRelative(2f, 2f, 0f, isMoreThanHalf = false, isPositiveArc = false, dx1 = 2f, dy1 = 2f)
            horizontalLineTo(14f)
            moveTo(10f, 12f)
            horizontalLineTo(20f)
            moveTo(16f, 8f)
            lineTo(20f, 12f)
            lineTo(16f, 16f)
        }
    }.build()
}

private val ResetCatalogIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "ResetCatalog",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            moveTo(3f, 12f)
            arcToRelative(9f, 9f, 0f, isMoreThanHalf = true, isPositiveArc = true, dx1 = 2.64f, dy1 = 6.36f)
            moveTo(3f, 7f)
            verticalLineTo(12f)
            horizontalLineTo(8f)
        }
    }.build()
}

/**
 * Standalone crash-loop recovery UI shown after repeated startup crashes (see CrashLoopSafeModeGuard).
 * Intentionally does NOT initialize MapLibre or OGC networking. Offline maps are never touched.
 */
@Composable
fun SafeModeRecoveryScreen(
    onClearVolatileCache: () -> Unit,
    onResetToDefaultCatalog: () -> Unit,
    onCopySanitizedDiagnostics: () -> Unit,
    onRestartNormally: () -> Unit,
) {
    val colors = GeoSweepThemeTokens.colors
    var catalogResetDone by remember { mutableStateOf(false) }
    var cacheClearedDone by remember { mutableStateOf(false) }
    var diagnosticsExportedDone by remember { mutableStateOf(false) }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = colors.bgCanvas,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 460.dp),
                shape = RoundedCornerShape(24.dp),
                color = colors.surfaceGlass,
                border = BorderStroke(1.dp, colors.borderSubtle),
                shadowElevation = 8.dp,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_shield_verified),
                        contentDescription = null,
                        tint = colors.statusWarn,
                        modifier = Modifier.size(56.dp),
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = stringResource(R.string.ui_safe_mode_recovery),
                        style = MaterialTheme.typography.headlineSmall,
                        color = colors.textPrimary,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.ui_recovery_message),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textSecondary,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(modifier = Modifier.height(24.dp))

                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        RecoveryActionCard(
                            imageVector = ResetCatalogIcon,
                            title = if (catalogResetDone) "Catalog Restored" else "Reset Catalog to Defaults",
                            subtitle = if (catalogResetDone) {
                                "Bundled NOAA/NWS, IEM, and Open-Meteo presets restored"
                            } else {
                                "Restores bundled NOAA/NWS, IEM, and Open-Meteo presets"
                            },
                            isDone = catalogResetDone,
                            onClick = {
                                onResetToDefaultCatalog()
                                catalogResetDone = true
                            },
                        )
                        RecoveryActionCard(
                            painter = painterResource(R.drawable.ic_delete_trash),
                            title = if (cacheClearedDone) "Ephemeral Cache Cleared" else "Clear Ephemeral Tile Cache",
                            subtitle = if (cacheClearedDone) {
                                "Live HTTP cache cleared; offline basemaps intact"
                            } else {
                                "Keeps saved offline basemaps intact"
                            },
                            isDone = cacheClearedDone,
                            onClick = {
                                onClearVolatileCache()
                                cacheClearedDone = true
                            },
                        )
                        RecoveryActionCard(
                            imageVector = ExportDiagnosticsIcon,
                            title = if (diagnosticsExportedDone) "Crash Diagnostics Exported" else "Export Crash Diagnostics",
                            subtitle = if (diagnosticsExportedDone) {
                                "Redacted local diagnostics copied to clipboard"
                            } else {
                                "Local log only, zero trackers"
                            },
                            isDone = diagnosticsExportedDone,
                            onClick = {
                                onCopySanitizedDiagnostics()
                                diagnosticsExportedDone = true
                            },
                        )
                    }

                    Spacer(modifier = Modifier.height(28.dp))

                    Button(
                        onClick = onRestartNormally,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp),
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.accentPrimary,
                            contentColor = Color.White,
                        ),
                    ) {
                        Text(
                            text = stringResource(R.string.ui_restart_geosweep),
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RecoveryActionCard(
    title: String,
    subtitle: String,
    isDone: Boolean,
    onClick: () -> Unit,
    painter: Painter? = null,
    imageVector: ImageVector? = null,
) {
    val colors = GeoSweepThemeTokens.colors
    val iconTint = if (isDone) colors.statusLive else colors.textSecondary
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = colors.surfaceElevated,
        border = BorderStroke(1.dp, if (isDone) colors.statusLive else colors.borderSubtle),
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            when {
                painter != null -> Icon(
                    painter = painter,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(24.dp),
                )
                imageVector != null -> Icon(
                    imageVector = imageVector,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(24.dp),
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.textPrimary,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isDone) colors.statusLive else colors.textSecondary,
                )
            }
        }
    }
}

@Preview(name = "SafeModeRecovery Night", showBackground = true)
@Composable
private fun SafeModeRecoveryNightPreview() {
    GeoSweepTheme(ThemeMode.NIGHT_HUD) {
        SafeModeRecoveryScreen(
            onClearVolatileCache = {},
            onResetToDefaultCatalog = {},
            onCopySanitizedDiagnostics = {},
            onRestartNormally = {},
        )
    }
}

@Preview(name = "SafeModeRecovery Daylight", showBackground = true)
@Composable
private fun SafeModeRecoveryDaylightPreview() {
    GeoSweepTheme(ThemeMode.DAYLIGHT) {
        SafeModeRecoveryScreen(
            onClearVolatileCache = {},
            onResetToDefaultCatalog = {},
            onCopySanitizedDiagnostics = {},
            onRestartNormally = {},
        )
    }
}
