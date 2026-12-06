package app.geosweep.ui.map

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView

/**
 * =============================================================================
 * Lifecycle-Safe MapLibre Host for Jetpack Compose (MapViewLifecycleHost.kt)
 * =============================================================================
 * WHY THIS EXISTS (AUDIT FIX):
 * MapLibre Native's `MapView` is a classic Android View that manages a native
 * OpenGL ES / Vulkan rendering thread. In Compose, simply placing `MapView(ctx)`
 * inside `AndroidView { ... }` WITHOUT forwarding Activity lifecycle events
 * causes two severe bugs on Samsung One UI (S22 Ultra) and Pixel devices:
 *   1. Black screen after locking the phone or switching apps (missing onResume).
 *   2. Native GPU memory leaks & background battery drain (missing onPause/onDestroy).
 *
 * USAGE IN MainActivity.kt:
 *   MapViewLifecycleHost(modifier = Modifier.fillMaxSize()) { map ->
 *       map.setStyle(Style.Builder().fromUri(...)) { style -> ... }
 *   }
 * =============================================================================
 */
@Composable
fun MapViewLifecycleHost(
    modifier: Modifier = Modifier,
    onMapReady: (MapLibreMap) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    // Remember a single MapView instance across recompositions
    val mapView = remember {
        MapView(context).apply {
            onCreate(null)
        }
    }

    // Forward every Android Lifecycle event strictly to MapView
    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                Lifecycle.Event.ON_DESTROY -> mapView.onDestroy()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)

        // Ensure native GL resources are released even if composable leaves tree early
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView.onPause()
            mapView.onStop()
            mapView.onDestroy()
        }
    }

    AndroidView(
        modifier = modifier,
        factory = {
            mapView.apply {
                getMapAsync { map -> onMapReady(map) }
            }
        }
    )
}
