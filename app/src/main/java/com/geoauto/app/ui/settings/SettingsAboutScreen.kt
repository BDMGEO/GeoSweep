package com.geoauto.app.ui.settings

import androidx.compose.ui.res.stringResource
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.PersistableBundle
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.geoauto.app.BuildConfig
import com.geoauto.app.R
import com.geoauto.app.config.MeasurementSystem
import com.geoauto.app.config.NexradHistoryWindow
import com.geoauto.app.diagnostics.DriveTrackLoggingController
import com.geoauto.app.diagnostics.DriveTrackLoggingState
import com.geoauto.app.ui.components.NexradHistorySelector
import com.geoauto.app.ui.components.SegmentedOptionRow
import com.geoauto.app.ui.theme.GeoSweepMonoStyles
import com.geoauto.app.ui.theme.GeoSweepTheme
import com.geoauto.app.ui.theme.GeoSweepThemeTokens
import com.geoauto.app.ui.theme.ThemeMode
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale

private val ArrowBackIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "ArrowBack",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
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
            moveTo(19f, 12f)
            horizontalLineTo(5f)
            moveTo(12f, 19f)
            lineTo(5f, 12f)
            lineTo(12f, 5f)
        }
    }.build()
}

private val ChevronRightIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "ChevronRight",
        defaultWidth = 20.dp,
        defaultHeight = 20.dp,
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

private val DownloadTrayIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "DownloadTray",
        defaultWidth = 20.dp,
        defaultHeight = 20.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            moveTo(12f, 4f)
            verticalLineTo(15f)
            moveTo(7.5f, 10.5f)
            lineTo(12f, 15f)
            lineTo(16.5f, 10.5f)
            moveTo(4f, 17f)
            verticalLineTo(19f)
            arcToRelative(1.5f, 1.5f, 0f, isMoreThanHalf = false, isPositiveArc = false, dx1 = 1.5f, dy1 = 1.5f)
            horizontalLineTo(18.5f)
            arcToRelative(1.5f, 1.5f, 0f, isMoreThanHalf = false, isPositiveArc = false, dx1 = 1.5f, dy1 = -1.5f)
            verticalLineTo(17f)
        }
    }.build()
}

private val InfoCircleIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "InfoCircle",
        defaultWidth = 20.dp,
        defaultHeight = 20.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            moveTo(21f, 12f)
            arcToRelative(9f, 9f, 0f, isMoreThanHalf = true, isPositiveArc = true, dx1 = -18f, dy1 = 0f)
            arcToRelative(9f, 9f, 0f, isMoreThanHalf = true, isPositiveArc = true, dx1 = 18f, dy1 = 0f)
            moveTo(12f, 11f)
            verticalLineTo(16f)
        }
        path(fill = SolidColor(Color.Black)) {
            moveTo(13f, 8f)
            arcToRelative(1f, 1f, 0f, isMoreThanHalf = true, isPositiveArc = true, dx1 = -2f, dy1 = 0f)
            arcToRelative(1f, 1f, 0f, isMoreThanHalf = true, isPositiveArc = true, dx1 = 2f, dy1 = 0f)
        }
    }.build()
}

private val OpenSourceBookIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "OpenSourceBook",
        defaultWidth = 20.dp,
        defaultHeight = 20.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            moveTo(2f, 6f)
            lineTo(12f, 8f)
            lineTo(22f, 6f)
            verticalLineTo(18f)
            lineTo(12f, 20f)
            lineTo(2f, 18f)
            close()
            moveTo(12f, 8f)
            verticalLineTo(20f)
        }
    }.build()
}

@Composable
fun SettingsAboutScreen(
    themeMode: ThemeMode,
    unitSystem: MeasurementSystem,
    driveTrackLoggingController: DriveTrackLoggingController,
    onBack: () -> Unit,
    onSelectTheme: (ThemeMode) -> Unit,
    onSelectUnits: (MeasurementSystem) -> Unit,
    onOpenPrivacyPolicy: () -> Unit,
    onOpenSafetyDisclaimer: () -> Unit,
    onOpenOssLicenses: () -> Unit,
    modifier: Modifier = Modifier,
    versionName: String = BuildConfig.VERSION_NAME,
    onOpenOfflineBasemaps: (() -> Unit)? = null,
    onOpenDiagnostics: (() -> Unit)? = null,
    nexradHistoryWindow: NexradHistoryWindow = NexradHistoryWindow.DEFAULT,
    onSelectNexradHistoryWindow: (NexradHistoryWindow) -> Unit = {},
) {
    val context = LocalContext.current
    val trackState by driveTrackLoggingController.state.collectAsState()
    var trackFeedback by remember { mutableStateOf<String?>(null) }

    SettingsAboutScreen(
        themeMode = themeMode,
        unitSystem = unitSystem,
        driveTrackState = trackState,
        versionName = versionName,
        trackFeedbackMessage = trackFeedback,
        onBack = onBack,
        onSelectTheme = onSelectTheme,
        onSelectUnits = onSelectUnits,
        onToggleDriveTracks = { enabled ->
            trackFeedback = null
            driveTrackLoggingController.setEnabled(enabled)
        },
        onExportTracks = {
            trackFeedback = exportDriveTracksToClipboard(context, trackState)
        },
        onDeleteAllTracks = {
            val deleted = driveTrackLoggingController.deleteAllTracks()
            trackFeedback = if (deleted > 0) {
                "Deleted $deleted local drive-track file(s)."
            } else {
                "No local drive-track files to delete."
            }
        },
        onOpenPrivacyPolicy = onOpenPrivacyPolicy,
        onOpenSafetyDisclaimer = onOpenSafetyDisclaimer,
        onOpenOssLicenses = onOpenOssLicenses,
        onOpenOfflineBasemaps = onOpenOfflineBasemaps,
        onOpenDiagnostics = onOpenDiagnostics,
        nexradHistoryWindow = nexradHistoryWindow,
        onSelectNexradHistoryWindow = onSelectNexradHistoryWindow,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsAboutScreen(
    themeMode: ThemeMode,
    unitSystem: MeasurementSystem,
    driveTrackState: DriveTrackLoggingState,
    versionName: String,
    onBack: () -> Unit,
    onSelectTheme: (ThemeMode) -> Unit,
    onSelectUnits: (MeasurementSystem) -> Unit,
    onToggleDriveTracks: (Boolean) -> Unit,
    onExportTracks: () -> Unit,
    onDeleteAllTracks: () -> Unit,
    onOpenPrivacyPolicy: () -> Unit,
    onOpenSafetyDisclaimer: () -> Unit,
    onOpenOssLicenses: () -> Unit,
    modifier: Modifier = Modifier,
    trackFeedbackMessage: String? = null,
    onOpenOfflineBasemaps: (() -> Unit)? = null,
    onOpenDiagnostics: (() -> Unit)? = null,
    nexradHistoryWindow: NexradHistoryWindow = NexradHistoryWindow.DEFAULT,
    onSelectNexradHistoryWindow: (NexradHistoryWindow) -> Unit = {},
) {
    val colors = GeoSweepThemeTokens.colors
    var showDeleteConfirmation by remember { mutableStateOf(false) }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = colors.bgCanvas,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.ui_settings_about)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = ArrowBackIcon,
                            contentDescription = stringResource(R.string.ui_back),
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.bgCanvas,
                    titleContentColor = colors.textPrimary,
                    navigationIconContentColor = colors.textPrimary,
                ),
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Card 1: DISPLAY & UNITS
            item {
                Text(
                    text = stringResource(R.string.ui_display_units),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary,
                )
                Surface(
                    modifier = Modifier.padding(top = 8.dp),
                    shape = RoundedCornerShape(16.dp),
                    color = colors.surfaceElevated,
                    border = BorderStroke(1.dp, colors.borderSubtle),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = stringResource(R.string.ui_theme),
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.textPrimary,
                            )
                            SegmentedOptionRow(
                                options = listOf(
                                    ThemeMode.AUTO to "Auto",
                                    ThemeMode.NIGHT_HUD to "Night HUD",
                                    ThemeMode.DAYLIGHT to "Daylight",
                                ),
                                selectedOption = themeMode,
                                onSelect = onSelectTheme,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        HorizontalDivider(color = colors.borderSubtle.copy(alpha = 0.6f))
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = stringResource(R.string.ui_units),
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.textPrimary,
                            )
                            SegmentedOptionRow(
                                options = listOf(
                                    MeasurementSystem.IMPERIAL to "Imperial (mi)",
                                    MeasurementSystem.METRIC to "Metric (km)",
                                ),
                                selectedOption = unitSystem,
                                onSelect = onSelectUnits,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }

            // Card 2: RADAR PLAYBACK
            item {
                Text(
                    text = stringResource(R.string.ui_radar_playback),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary,
                )
                Surface(
                    modifier = Modifier.padding(top = 8.dp),
                    shape = RoundedCornerShape(16.dp),
                    color = colors.surfaceElevated,
                    border = BorderStroke(1.dp, colors.borderSubtle),
                ) {
                    NexradHistorySelector(
                        selectedWindow = nexradHistoryWindow,
                        onSelect = onSelectNexradHistoryWindow,
                        compact = false,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                    )
                }
            }

            // Card 3: LOCAL DRIVE-TRACK LOGGING
            item {
                Text(
                    text = stringResource(R.string.ui_local_drive_track_logging),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary,
                )
                Surface(
                    modifier = Modifier.padding(top = 8.dp),
                    shape = RoundedCornerShape(16.dp),
                    color = colors.surfaceElevated,
                    border = BorderStroke(1.dp, colors.borderSubtle),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.ui_record_rfc_8142_geojsonl_tracks),
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.textPrimary,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 12.dp),
                            )
                            Switch(
                                checked = driveTrackState.enabled,
                                onCheckedChange = onToggleDriveTracks,
                                colors = SwitchDefaults.colors(
                                    checkedTrackColor = colors.statusLive,
                                    checkedThumbColor = colors.bgCanvas,
                                    uncheckedTrackColor = colors.bgCanvas,
                                    uncheckedBorderColor = colors.borderSubtle,
                                ),
                            )
                        }
                        HorizontalDivider(color = colors.borderSubtle.copy(alpha = 0.6f))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_lock_keystore),
                                contentDescription = null,
                                tint = colors.statusLive,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = stringResource(R.string.ui_track_storage_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.statusLive,
                            )
                        }
                        Text(
                            text = "${driveTrackState.fileCount} file(s) • ${formatTrackBytes(driveTrackState.totalBytes)}",
                            style = GeoSweepMonoStyles.coordinateBadge,
                            color = colors.textSecondary,
                        )
                        if (!trackFeedbackMessage.isNullOrBlank()) {
                            Text(
                                text = trackFeedbackMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.accentRadar,
                            )
                        }
                        OutlinedButton(
                            onClick = onExportTracks,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, colors.borderSubtle),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(stringResource(R.string.ui_export_tracks), color = colors.textPrimary)
                                Icon(
                                    imageVector = DownloadTrayIcon,
                                    contentDescription = null,
                                    tint = colors.textSecondary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = { showDeleteConfirmation = true },
                            enabled = driveTrackState.fileCount > 0,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(
                                1.dp,
                                if (driveTrackState.fileCount > 0) {
                                    colors.statusError.copy(alpha = 0.55f)
                                } else {
                                    colors.borderSubtle
                                },
                            ),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = colors.statusError,
                                disabledContentColor = colors.textSecondary.copy(alpha = 0.6f),
                            ),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_delete_trash),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (driveTrackState.fileCount > 0) {
                                    "Delete All Tracks (${driveTrackState.fileCount})"
                                } else {
                                    "Delete All Tracks"
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            // Card 3: PRIVACY & ATTRIBUTION
            item {
                Text(
                    text = stringResource(R.string.ui_privacy_attribution),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary,
                )
                Surface(
                    modifier = Modifier.padding(top = 8.dp),
                    shape = RoundedCornerShape(16.dp),
                    color = colors.surfaceElevated,
                    border = BorderStroke(1.dp, colors.borderSubtle),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = colors.statusLive.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, colors.statusLive.copy(alpha = 0.50f)),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_shield_verified),
                                    contentDescription = null,
                                    tint = colors.statusLive,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = stringResource(R.string.ui_zero_ad_sdks_zero_analytics_on_device_gps),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.statusLive,
                                )
                            }
                        }

                        Text(
                            text = "GeoSweep v$versionName",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textSecondary,
                        )
                        HorizontalDivider(color = colors.borderSubtle.copy(alpha = 0.6f))
                        SettingsLinkRow(
                            title = stringResource(R.string.ui_privacy_policy),
                            painter = painterResource(R.drawable.ic_lock_keystore),
                            onClick = onOpenPrivacyPolicy,
                        )
                        HorizontalDivider(color = colors.borderSubtle.copy(alpha = 0.6f))
                        SettingsLinkRow(
                            title = stringResource(R.string.ui_safety_disclaimer),
                            imageVector = InfoCircleIcon,
                            onClick = onOpenSafetyDisclaimer,
                        )
                        HorizontalDivider(color = colors.borderSubtle.copy(alpha = 0.6f))
                        SettingsLinkRow(
                            title = stringResource(R.string.ui_open_source_licenses),
                            imageVector = OpenSourceBookIcon,
                            onClick = onOpenOssLicenses,
                        )
                    }
                }
            }

            if (onOpenOfflineBasemaps != null || onOpenDiagnostics != null) {
                item {
                    Text(
                        text = stringResource(R.string.ui_tools_diagnostics),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.textSecondary,
                    )
                    Surface(
                        modifier = Modifier.padding(top = 8.dp),
                        shape = RoundedCornerShape(16.dp),
                        color = colors.surfaceElevated,
                        border = BorderStroke(1.dp, colors.borderSubtle),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            if (onOpenOfflineBasemaps != null) {
                                SettingsLinkRow(
                                    title = stringResource(R.string.ui_offline_basemaps),
                                    painter = painterResource(R.drawable.ic_hud_offline),
                                    onClick = onOpenOfflineBasemaps,
                                )
                            }
                            if (onOpenOfflineBasemaps != null && onOpenDiagnostics != null) {
                                HorizontalDivider(color = colors.borderSubtle.copy(alpha = 0.6f))
                            }
                            if (onOpenDiagnostics != null) {
                                SettingsLinkRow(
                                    title = stringResource(R.string.ui_network_cache_diagnostics),
                                    painter = painterResource(R.drawable.ic_hud_diagnostics),
                                    onClick = onOpenDiagnostics,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDeleteConfirmation) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirmation = false },
            containerColor = colors.surfaceGlass.copy(alpha = 0.98f),
            title = {
                Text(
                    text = stringResource(R.string.ui_delete_all_drive_tracks),
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.textPrimary,
                )
            },
            text = {
                Text(
                    text = "Permanently delete ${driveTrackState.fileCount} local .geojsonl track file(s) (${formatTrackBytes(driveTrackState.totalBytes)}) from on-device storage? This cannot be undone.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirmation = false
                        onDeleteAllTracks()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.statusError,
                        contentColor = Color.White,
                    ),
                ) {
                    Text(stringResource(R.string.ui_delete_all))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirmation = false }) {
                    Text(stringResource(R.string.ui_cancel), color = colors.textSecondary)
                }
            },
        )
    }
}

@Composable
private fun SettingsLinkRow(
    title: String,
    onClick: () -> Unit,
    painter: Painter? = null,
    imageVector: ImageVector? = null,
) {
    val colors = GeoSweepThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.weight(1f),
        ) {
            when {
                painter != null -> Icon(
                    painter = painter,
                    contentDescription = null,
                    tint = colors.textSecondary,
                    modifier = Modifier.size(18.dp),
                )
                imageVector != null -> Icon(
                    imageVector = imageVector,
                    contentDescription = null,
                    tint = colors.textSecondary,
                    modifier = Modifier.size(18.dp),
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = colors.textPrimary,
            )
        }
        Icon(
            imageVector = ChevronRightIcon,
            contentDescription = null,
            tint = colors.textSecondary,
            modifier = Modifier.size(18.dp),
        )
    }
}

internal const val MAX_CLIPBOARD_TRACK_EXPORT_BYTES = 256 * 1024
private const val EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"

internal data class BoundedTrackExport(
    val payload: String,
    val bytesRead: Int,
    val truncated: Boolean,
)

internal fun readBoundedDriveTracksPayload(
    files: List<File>,
    maxBytes: Int = MAX_CLIPBOARD_TRACK_EXPORT_BYTES,
): BoundedTrackExport {
    val cap = maxBytes.coerceAtLeast(0)
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(8 * 1024)
    var truncated = false

    for (file in files) {
        if (!file.isFile) continue
        val remainingBeforeFile = cap - output.size()
        if (remainingBeforeFile <= 0) {
            if (file.length() > 0L) {
                truncated = true
            }
            break
        }
        val wroteFile = runCatching {
            BufferedInputStream(file.inputStream()).use { input ->
                var wroteAnyForFile = false
                while (true) {
                    val remaining = cap - output.size()
                    if (remaining <= 0) {
                        if (input.read() != -1) {
                            truncated = true
                        }
                        break
                    }
                    val toRead = minOf(buffer.size, remaining)
                    val read = input.read(buffer, 0, toRead)
                    if (read <= 0) break
                    if (!wroteAnyForFile && output.size() > 0) {
                        if (output.size() + 1 >= cap) {
                            truncated = true
                            break
                        }
                        output.write('\n'.code)
                        val adjustedRead = minOf(read, cap - output.size())
                        output.write(buffer, 0, adjustedRead)
                        if (adjustedRead < read) {
                            truncated = true
                            break
                        }
                    } else {
                        output.write(buffer, 0, read)
                    }
                    wroteAnyForFile = true
                }
                wroteAnyForFile
            }
        }.getOrDefault(false)
        if (!wroteFile && truncated) break
    }

    val payload = output.toString(Charsets.UTF_8.name()).trim()
    return BoundedTrackExport(
        payload = payload,
        bytesRead = output.size(),
        truncated = truncated,
    )
}

private fun exportDriveTracksToClipboard(
    context: Context,
    state: DriveTrackLoggingState,
): String {
    if (state.fileCount == 0) {
        return "No local drive-track files recorded yet."
    }
    val logDir = File(context.applicationContext.filesDir, "drive_tracks")
    val files = logDir.listFiles { file -> file.isFile && file.name.endsWith(".geojsonl") }
        ?.sortedBy { it.name }
        .orEmpty()
    if (files.isEmpty()) {
        return "No local drive-track files found in storage."
    }
    val export = readBoundedDriveTracksPayload(files)
    if (export.payload.isEmpty()) {
        return "Local drive-track files are empty."
    }
    val clipboard = context.getSystemService(ClipboardManager::class.java)
        ?: return "Unable to access clipboard to export tracks."
    val clip = ClipData.newPlainText("GeoSweep Drive Tracks (.geojsonl)", export.payload).apply {
        description.extras = PersistableBundle().apply {
            putBoolean(EXTRA_IS_SENSITIVE, true)
        }
    }
    val copied = runCatching { clipboard.setPrimaryClip(clip) }.isSuccess
    if (!copied) {
        return "Unable to copy drive tracks to clipboard."
    }
    return if (export.truncated) {
        "Copied first ${formatTrackBytes(export.bytesRead.toLong())} of ${files.size} track file(s) to clipboard (capped at 256 KB)."
    } else {
        "Copied ${files.size} track file(s) (${formatTrackBytes(export.bytesRead.toLong())}) to clipboard."
    }
}

private fun formatTrackBytes(bytes: Long): String {
    val mb = bytes.coerceAtLeast(0L) / (1024.0 * 1024.0)
    return if (mb >= 0.1 || bytes == 0L) {
        String.format(Locale.US, "%.1f MB", mb)
    } else {
        val kb = bytes / 1024.0
        String.format(Locale.US, "%.1f KB", kb)
    }
}

@Preview(name = "SettingsAbout Night", showBackground = true)
@Composable
private fun SettingsAboutNightPreview() {
    GeoSweepTheme(ThemeMode.NIGHT_HUD) {
        SettingsAboutScreen(
            themeMode = ThemeMode.NIGHT_HUD,
            unitSystem = MeasurementSystem.IMPERIAL,
            driveTrackState = DriveTrackLoggingState(
                enabled = true,
                fileCount = 2,
                totalBytes = 1_450_000L,
            ),
            versionName = "1.0.0",
            onBack = {},
            onSelectTheme = {},
            onSelectUnits = {},
            onToggleDriveTracks = {},
            onExportTracks = {},
            onDeleteAllTracks = {},
            onOpenPrivacyPolicy = {},
            onOpenSafetyDisclaimer = {},
            onOpenOssLicenses = {},
            nexradHistoryWindow = NexradHistoryWindow.THIRTY_MINUTES,
            onSelectNexradHistoryWindow = {},
        )
    }
}

@Preview(name = "SettingsAbout Daylight", showBackground = true)
@Composable
private fun SettingsAboutDaylightPreview() {
    GeoSweepTheme(ThemeMode.DAYLIGHT) {
        SettingsAboutScreen(
            themeMode = ThemeMode.DAYLIGHT,
            unitSystem = MeasurementSystem.METRIC,
            driveTrackState = DriveTrackLoggingState(
                enabled = false,
                fileCount = 0,
                totalBytes = 0L,
            ),
            versionName = "1.0.0",
            onBack = {},
            onSelectTheme = {},
            onSelectUnits = {},
            onToggleDriveTracks = {},
            onExportTracks = {},
            onDeleteAllTracks = {},
            onOpenPrivacyPolicy = {},
            onOpenSafetyDisclaimer = {},
            onOpenOssLicenses = {},
            nexradHistoryWindow = NexradHistoryWindow.THREE_HOURS,
            onSelectNexradHistoryWindow = {},
        )
    }
}
