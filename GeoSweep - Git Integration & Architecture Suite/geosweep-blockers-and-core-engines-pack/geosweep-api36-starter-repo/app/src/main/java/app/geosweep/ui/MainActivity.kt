package app.geosweep.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.geosweep.GeoSweepApplication
import app.geosweep.database.security.DiagnosticRedactor
import app.geosweep.map.MapUiState
import app.geosweep.map.MapViewModel
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapView

/**
 * Blocker 1 + D-03 + S-08 + S-09 + S-12 + S-16 + S-27:
 * - Routes to SafeModeRecoveryScreen when 3-strike watchdog fires.
 * - Forwards all MapView lifecycle callbacks via DisposableEffect (D-03).
 * - Clamps incoming widget/deep-link coordinates safely (S-09).
 * - Respects SurfacePriorityArbiter when Android Auto is active (S-08).
 * - Supports zero-state denied-GPS browsing and dynamic on-map attribution (S-16, S-27).
 */
class MainActivity : ComponentActivity() {

    private val mapViewModel: MapViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        val app = application as GeoSweepApplication
        applyIntentViewport(intent)

        setContent {
            MaterialTheme {
                if (app.isSafeModeBoot) {
                    SafeModeRecoveryScreen(
                        onClearVolatileCache = {
                            app.services.tier2TileCacheDir.deleteRecursively()
                            app.services.tier2TileCacheDir.mkdirs()
                        },
                        onResetToDefaultCatalog = {
                            app.resetSafeModeAndClearVolatileCaches()
                        },
                        onCopySanitizedDiagnostics = {
                            copySanitizedDiagnostics(app)
                        },
                        onRestartNormally = {
                            app.resetSafeModeAndClearVolatileCaches()
                            recreate()
                        },
                    )
                } else {
                    LaunchedEffect(Unit) {
                        app.markFirstFrameHealthy()
                    }
                    GeoSweepPhoneRoot(
                        app = app,
                        viewModel = mapViewModel,
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        applyIntentViewport(intent)
    }

    private fun applyIntentViewport(intent: Intent?) {
        intent ?: return
        val lat = intent.getDoubleExtra(EXTRA_LAT, Double.NaN)
        val lon = intent.getDoubleExtra(EXTRA_LON, Double.NaN)
        val zoom = intent.getDoubleExtra(EXTRA_ZOOM, Double.NaN)
        if (lat.isFinite() && lon.isFinite()) {
            val clampedLat = lat.coerceIn(-85.0511, 85.0511)
            val clampedLon = lon.coerceIn(-180.0, 180.0)
            val clampedZoom = if (zoom.isFinite()) zoom.coerceIn(0.0, 22.0) else mapViewModel.uiState.value.cameraZoom
            mapViewModel.onCameraMoved(clampedLat, clampedLon, clampedZoom)
        }
    }

    private fun copySanitizedDiagnostics(app: GeoSweepApplication) {
        val rawSummary = buildString {
            appendLine("# GeoSweep Safe Mode Diagnostics")
            appendLine("safeMode=${app.isSafeModeBoot}")
            appendLine("thermalTier=${app.services.thermalTier.value}")
            appendLine("carSurfaceActive=${app.services.surfacePriorityArbiter.isCarSurfaceActive.value}")
        }
        val clean = DiagnosticRedactor.redact(rawSummary)
        val cm = getSystemService(ClipboardManager::class.java)
        cm?.setPrimaryClip(ClipData.newPlainText("GeoSweep Diagnostics", clean))
    }

    companion object {
        const val EXTRA_LAT = "lat"
        const val EXTRA_LON = "lon"
        const val EXTRA_ZOOM = "zoom"
    }
}

@Composable
private fun GeoSweepPhoneRoot(
    app: GeoSweepApplication,
    viewModel: MapViewModel,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val uiState by viewModel.uiState.collectAsState()
    val thermalTier by app.services.thermalTier.collectAsState()

    val hasFineLocationInitially = remember {
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
    }
    var hasLocationPermission by remember { mutableStateOf(hasFineLocationInitially) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val granted = results[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            results[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        hasLocationPermission = granted
        viewModel.onLocationPermissionResult(granted)
    }

    LaunchedEffect(Unit) {
        viewModel.onLocationPermissionResult(hasFineLocationInitially)
    }

    val mapView = remember {
        MapView(context).apply { onCreate(null) }
    }

    // D-03 & S-08: Proper MapView lifecycle forwarding + dual-surface GL arbitration
    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> {
                    mapView.setMaximumFps(thermalTier.phoneMaxFps.coerceAtLeast(15))
                    mapView.onResume()
                }
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> {
                    mapView.onStop()
                    if (app.services.surfacePriorityArbiter.shouldPausePhoneGlLoop(phoneIsStopped = true)) {
                        mapView.onLowMemory()
                    }
                }
                Lifecycle.Event.ON_DESTROY -> mapView.onDestroy()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView.onDestroy()
        }
    }

    Surface(modifier = Modifier.fillMaxSize()) {
        Box(modifier = Modifier.fillMaxSize()) {
            AndroidView(
                factory = {
                    mapView.apply {
                        getMapAsync { map ->
                            map.setStyle("https://tiles.openfreemap.org/styles/dark")
                            map.cameraPosition = CameraPosition.Builder()
                                .target(LatLng(uiState.cameraLat, uiState.cameraLon))
                                .zoom(uiState.cameraZoom)
                                .build()
                            map.addOnCameraIdleListener {
                                val target = map.cameraPosition.target ?: return@addOnCameraIdleListener
                                viewModel.onCameraMoved(target.latitude, target.longitude, map.cameraPosition.zoom)
                            }
                        }
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )

            // Top HUD: Denied-GPS zero-state chip (S-16)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .safeDrawingPadding()
                    .padding(12.dp)
                    .align(Alignment.TopCenter),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!hasLocationPermission) {
                    AssistChip(
                        onClick = {
                            permissionLauncher.launch(
                                arrayOf(
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION,
                                )
                            )
                        },
                        label = { Text("Enable GPS for Range Rings") },
                    )
                }
            }

            // Bottom HUD: Dynamic on-map attribution badge (S-27)
            PhoneAttributionPill(
                uiState = uiState,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .safeDrawingPadding()
                    .padding(12.dp),
            )
        }
    }
}

@Composable
private fun PhoneAttributionPill(
    uiState: MapUiState,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
        ),
    ) {
        Row(modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)) {
            Text(
                text = uiState.attributionText,
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}
