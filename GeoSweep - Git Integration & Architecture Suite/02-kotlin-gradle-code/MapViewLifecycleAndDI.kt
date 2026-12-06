package app.geosweep.di

import android.app.Application
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.geosweep.ogc.GeoSweepHttpFactory
import app.geosweep.ogc.OgcEdrClient
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import okhttp3.OkHttpClient
import org.maplibre.android.MapLibre
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.module.http.HttpRequestUtil

data class GeofenceAlert(val polygonName: String, val distanceMiles: Double, val bearingDeg: Int) {
    val shortCarMessage: String
        get() = "$polygonName %.1f mi ahead (%03d°)".format(distanceMiles, bearingDeg)
}

data class GeoSweepUiState(
    val latitude: Double = 39.0707,
    val longitude: Double = -75.5602,
    val bearingDeg: Float = 0f,
    val speedMps: Float = 0f,
    val isOffline: Boolean = false,
    val isFeedStale: Boolean = false,
    val isTemporalPlaying: Boolean = false,
    val activeLayerName: String = "NEXRAD Base Reflectivity",
    val lastIdentifySummary: String = "Tap map or Identify"
)

interface LiveGeoRepositoryContract {
    val state: StateFlow<GeoSweepUiState>
    val geofenceAlerts: Flow<GeofenceAlert>
    fun acquireLocationUpdates(consumerId: String)
    fun releaseLocationUpdates(consumerId: String)
    suspend fun identifyCurrentPositionNow(): String
}

interface TemporalPlaybackContract {
    fun togglePlayPause()
}

/**
 * Interface-backed DI root replacing static Kotlin `object` singletons.
 * Swap with fake implementations in unit/UI tests.
 */
interface AppServicesContainer {
    val httpClient: OkHttpClient
    val edrClient: OgcEdrClient
    val liveGeoRepository: LiveGeoRepositoryContract
    val temporalPlaybackController: TemporalPlaybackContract

    companion object {
        fun from(context: Context): AppServicesContainer {
            val app = context.applicationContext as GeoSweepApplication
            return app.services
        }
    }
}

abstract class GeoSweepApplication : Application() {
    abstract val services: AppServicesContainer

    override fun onCreate() {
        super.onCreate()
        MapLibre.getInstance(this)
        // Route MapLibre's internal tile/style HTTP calls through GeoSweep's shared OkHttpClient
        HttpRequestUtil.setOkHttpClient(services.httpClient)
    }
}

/**
 * Lifecycle-safe Compose wrapper for MapLibre MapView (closes D-03 GL memory leak).
 */
@Composable
fun RememberLifecycleAwareMapView(
    modifier: Modifier = Modifier,
    onMapReady: (MapLibreMap) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val mapView = remember { MapView(context).apply { onCreate(null) } }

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
            mapView.apply { getMapAsync(onMapReady) }
        }
    )
}
