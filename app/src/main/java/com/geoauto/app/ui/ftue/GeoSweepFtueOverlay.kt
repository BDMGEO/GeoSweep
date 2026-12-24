package com.geoauto.app.ui.ftue

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.geoauto.app.R
import com.geoauto.app.ui.FtueUiState
import com.geoauto.app.ui.GeoSweepFtueGate
import com.geoauto.app.ui.theme.GeoSweepTheme
import com.geoauto.app.ui.theme.GeoSweepThemeTokens
import com.geoauto.app.ui.theme.ThemeMode

/**
 * Renders the FTUE safety disclosure, contextual location/notification permission rationales,
 * and non-blocking GPS-off banner driven by [GeoSweepFtueGate] without triggering OS permission
 * dialogs automatically on cold start.
 */
@Composable
fun GeoSweepFtueOverlay(
    gate: GeoSweepFtueGate,
    state: FtueUiState,
    modifier: Modifier = Modifier,
    hasLocationPermission: Boolean = hasAnyLocationPermission(LocalContext.current),
    onLocationPermissionGranted: () -> Unit = {},
    onForegroundTrackingReady: () -> Unit = {},
) {
    val context = LocalContext.current
    val colors = GeoSweepThemeTokens.colors

    var handledLocationNonce by rememberSaveable { mutableIntStateOf(state.locationPermissionRequestNonce) }
    var handledNotificationNonce by rememberSaveable { mutableIntStateOf(state.notificationPermissionRequestNonce) }

    val locationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { results ->
        val granted = results[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            results[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        val shouldShowRationale = (context as? Activity)?.let { activity ->
            ActivityCompat.shouldShowRequestPermissionRationale(
                activity,
                Manifest.permission.ACCESS_FINE_LOCATION,
            )
        } == true
        gate.onLocationPermissionResult(
            granted = granted,
            shouldShowRequestRationale = shouldShowRationale,
        )
        if (granted) {
            onLocationPermissionGranted()
        }
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ ->
        gate.onNotificationRationaleDismissed()
        onForegroundTrackingReady()
    }

    LaunchedEffect(state.locationPermissionRequestNonce) {
        if (state.locationPermissionRequestNonce > handledLocationNonce) {
            handledLocationNonce = state.locationPermissionRequestNonce
            locationLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                ),
            )
        }
    }

    LaunchedEffect(state.notificationPermissionRequestNonce) {
        if (state.notificationPermissionRequestNonce > handledNotificationNonce) {
            handledNotificationNonce = state.notificationPermissionRequestNonce
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                gate.onNotificationRationaleDismissed()
                onForegroundTrackingReady()
            }
        }
    }

    // 1. One-shot Safety & Live Data Notice
    if (state.showSafetyModal) {
        SafetyNoticeModal(
            onAccept = { gate.onSafetyAccepted(hasLocationPermission = hasLocationPermission) },
        )
        return
    }

    // 2. Non-blocking GPS-off banner so users can browse map & radar freely
    if (state.showGpsOffBanner) {
        GpsOffBanner(
            permanentlyDenied = state.openAppSettingsForLocation,
            onActionClick = {
                if (state.openAppSettingsForLocation) {
                    openAppPermissionSettings(context)
                } else {
                    gate.onEnableGpsTapped(hasLocationPermission = hasLocationPermission)
                }
            },
            modifier = modifier,
        )
    }

    // 3. Contextual Pre-Permission Rationale for Fine Location
    if (state.showLocationRationale) {
        AlertDialog(
            onDismissRequest = { gate.onLocationRationaleDismissed() },
            containerColor = colors.surfaceGlass.copy(alpha = 0.96f),
            icon = {
                Icon(
                    painter = painterResource(R.drawable.ic_radar_safety),
                    contentDescription = null,
                    tint = colors.accentRadar,
                    modifier = Modifier.size(32.dp),
                )
            },
            title = {
                Text(
                    text = stringResource(R.string.location_rationale_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.textPrimary,
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.location_rationale_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary,
                )
            },
            confirmButton = {
                Button(
                    onClick = { gate.onLocationRationaleConfirmed() },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.accentPrimary,
                        contentColor = Color.White,
                    ),
                ) {
                    Text(stringResource(R.string.location_rationale_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { gate.onLocationRationaleDismissed() }) {
                    Text(stringResource(R.string.location_rationale_dismiss), color = colors.textSecondary)
                }
            },
        )
    }

    // 4. Contextual Pre-Permission Dialog for POST_NOTIFICATIONS (API 33+)
    if (state.showNotificationRationale && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        AlertDialog(
            onDismissRequest = {
                gate.onNotificationRationaleDismissed()
                onForegroundTrackingReady()
            },
            containerColor = colors.surfaceGlass.copy(alpha = 0.96f),
            title = {
                Text(
                    text = stringResource(R.string.notification_rationale_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.textPrimary,
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.notification_rationale_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textSecondary,
                )
            },
            confirmButton = {
                Button(
                    onClick = { gate.onNotificationRationaleConfirmed() },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.accentPrimary,
                        contentColor = Color.White,
                    ),
                ) {
                    Text(stringResource(R.string.notification_rationale_confirm))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        gate.onNotificationRationaleDismissed()
                        onForegroundTrackingReady()
                    },
                ) {
                    Text(stringResource(R.string.notification_rationale_dismiss), color = colors.textSecondary)
                }
            },
        )
    }
}

@Composable
fun SafetyNoticeModal(
    onAccept: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = GeoSweepThemeTokens.colors
    Dialog(
        onDismissRequest = { /* Explicit acknowledgment required on first run */ },
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
        ),
    ) {
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            color = colors.surfaceGlass.copy(alpha = 0.96f),
            border = BorderStroke(1.dp, colors.borderSubtle),
            shadowElevation = 12.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(colors.accentRadar.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_radar_safety),
                        contentDescription = null,
                        tint = colors.accentRadar,
                        modifier = Modifier.size(40.dp),
                    )
                }
                Text(
                    text = stringResource(R.string.safety_modal_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.textPrimary,
                    textAlign = TextAlign.Center,
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 280.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        text = stringResource(R.string.safety_modal_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textSecondary,
                        textAlign = TextAlign.Center,
                    )
                }
                Spacer(modifier = Modifier.height(2.dp))
                Button(
                    onClick = onAccept,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.accentPrimary,
                        contentColor = Color.White,
                    ),
                ) {
                    Text(
                        text = stringResource(R.string.safety_modal_accept),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            }
        }
    }
}

@Composable
fun GpsOffBanner(
    permanentlyDenied: Boolean,
    onActionClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = GeoSweepThemeTokens.colors
    val actionDescription = stringResource(R.string.cd_enable_gps_range_rings)
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = colors.surfaceGlass,
        border = BorderStroke(1.dp, colors.borderSubtle),
        shadowElevation = 4.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(R.string.ui_gps_off_viewing_map_and_radar),
                style = MaterialTheme.typography.bodySmall,
                color = colors.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Button(
                onClick = onActionClick,
                shape = RoundedCornerShape(999.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.accentRadar,
                    contentColor = colors.onAccentRadar,
                ),
                modifier = Modifier.semantics {
                    contentDescription = actionDescription
                },
            ) {
                Text(
                    text = if (permanentlyDenied) "Settings" else "Enable GPS",
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                )
            }
        }
    }
}

private fun hasAnyLocationPermission(context: Context): Boolean {
    val fine = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_FINE_LOCATION,
    ) == PackageManager.PERMISSION_GRANTED
    val coarse = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.ACCESS_COARSE_LOCATION,
    ) == PackageManager.PERMISSION_GRANTED
    return fine || coarse
}

private fun openAppPermissionSettings(context: Context) {
    val intent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", context.packageName, null),
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}

@Preview(name = "Safety Notice Night", showBackground = true)
@Composable
private fun SafetyNoticeNightPreview() {
    GeoSweepTheme(ThemeMode.NIGHT_HUD) {
        Surface(color = GeoSweepThemeTokens.colors.bgCanvas) {
            SafetyNoticeModal(onAccept = {})
        }
    }
}

@Preview(name = "GPS Off Banner Night", showBackground = true)
@Composable
private fun GpsOffBannerNightPreview() {
    GeoSweepTheme(ThemeMode.NIGHT_HUD) {
        Surface(color = GeoSweepThemeTokens.colors.bgCanvas, modifier = Modifier.padding(16.dp)) {
            GpsOffBanner(permanentlyDenied = false, onActionClick = {})
        }
    }
}

@Preview(name = "GPS Off Banner Settings Daylight", showBackground = true)
@Composable
private fun GpsOffBannerSettingsDaylightPreview() {
    GeoSweepTheme(ThemeMode.DAYLIGHT) {
        Surface(color = GeoSweepThemeTokens.colors.bgCanvas, modifier = Modifier.padding(16.dp)) {
            GpsOffBanner(permanentlyDenied = true, onActionClick = {})
        }
    }
}
