package com.geoauto.app.ui

import android.Manifest
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.geoauto.app.data.LiveGeoRepository
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.sources.RasterSource
import org.maplibre.android.style.sources.TileSet

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MapLibre.getInstance(this)

        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    GeoMapPhoneScreen()
                }
            }
        }
    }
}

@Composable
fun GeoMapPhoneScreen() {
    val context = LocalContext.current
    val state by LiveGeoRepository.state.collectAsState()

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        if (grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        ) {
            LiveGeoRepository.startLocationUpdates(context)
        }
    }

    LaunchedEffect(Unit) {
        permissionLauncher.launch(
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                MapView(ctx).apply {
                    getMapAsync { map ->
                        map.setStyle(
                            Style.Builder().fromUri("https://demotiles.maplibre.org/style.json")
                        ) { style ->
                            // OGC API - Tiles order: {tileMatrix}/{tileRow}/{tileCol} -> {z}/{y}/{x}
                            val tileSet = TileSet("2.2.0", state.ogcTileTemplateUrl).apply {
                                minZoom = 0f
                                maxZoom = 18f
                            }
                            val ogcSource = RasterSource("ogc-tiles-src", tileSet, 256)
                            style.addSource(ogcSource)
                            style.addLayer(
                                RasterLayer("ogc-tiles-layer", "ogc-tiles-src").apply {
                                    setProperties(PropertyFactory.rasterOpacity(0.65f))
                                }
                            )
                        }

                        map.cameraPosition = CameraPosition.Builder()
                            .target(LatLng(state.latitude, state.longitude))
                            .zoom(10.0)
                            .build()

                        map.addOnMapClickListener { point ->
                            LiveGeoRepository.identifyAt(point.longitude, point.latitude)
                            true
                        }
                    }
                }
            }
        )

        Card(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .safeDrawingPadding()
                .padding(12.dp)
                .fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)
            )
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "GPS: %.5f, %.5f (%.0f°)".format(state.latitude, state.longitude, state.bearing),
                    style = MaterialTheme.typography.labelMedium
                )
                Text(
                    text = state.lastIdentifySummary,
                    style = MaterialTheme.typography.bodyMedium
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    Button(onClick = { LiveGeoRepository.identifyCurrentPosition() }) {
                        Text("Identify GPS Point")
                    }
                }
            }
        }
    }
}
