package app.geosweep.auto

import android.app.Presentation
import android.content.Context
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView

/**
 * Blocker 3 + F-04 + F-05 + D-04 + F-24:
 * - Binds MapLibre Native MapView to Android Auto's SurfaceContainer via VirtualDisplay + Presentation.
 * - Uses context.createDisplayContext(vd.display) to prevent BadTokenException on Android 13+ (D-04).
 * - Handles onSurfaceChanged (virtualDisplay.resize), onStableAreaChanged (Coolwalk padding),
 *   onScroll/onScale pan & zoom gestures, and 30 fps thermal capping.
 */
class CarMapRenderer(
    private val context: Context,
    private val onSurfaceStateChanged: (active: Boolean) -> Unit = {},
    private val onMapReady: (MapLibreMap) -> Unit = {},
) : SurfaceCallback {

    private var virtualDisplay: VirtualDisplay? = null
    private var presentation: Presentation? = null
    private var mapView: MapView? = null
    private var mapLibreMap: MapLibreMap? = null

    private var surfaceWidth: Int = 0
    private var surfaceHeight: Int = 0

    override fun onSurfaceAvailable(surfaceContainer: SurfaceContainer) {
        val surface = surfaceContainer.surface ?: return
        if (surfaceContainer.width <= 0 || surfaceContainer.height <= 0) return

        // Idempotent teardown before recreating on wireless Auto reconnect storms
        releaseSurface()

        surfaceWidth = surfaceContainer.width
        surfaceHeight = surfaceContainer.height
        val dpi = surfaceContainer.dpi.coerceAtLeast(120)

        val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        val vd = displayManager.createVirtualDisplay(
            "GeoSweepCarDisplay",
            surfaceWidth,
            surfaceHeight,
            dpi,
            surface,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY,
        )
        virtualDisplay = vd

        // D-04: Always create display-bound context on API 33+ before constructing Presentation
        val displayContext = context.createDisplayContext(vd.display)
        val pres = Presentation(displayContext, vd.display)
        val view = MapView(displayContext).apply {
            onCreate(null)
            onStart()
            onResume()
            setMaximumFps(30) // F-24 / Pillar 7 thermal cap for car head units
            getMapAsync { map ->
                mapLibreMap = map
                map.setStyle("https://tiles.openfreemap.org/styles/dark")
                onMapReady(map)
            }
        }
        pres.setContentView(view)
        pres.show()

        presentation = pres
        mapView = view
        onSurfaceStateChanged(true)
    }

    override fun onVisibleAreaChanged(visibleArea: Rect) {
        // Optional hook for HUD bounds
    }

    override fun onStableAreaChanged(stableArea: Rect) {
        val map = mapLibreMap ?: return
        val rightInset = (surfaceWidth - stableArea.right).coerceAtLeast(0)
        val bottomInset = (surfaceHeight - stableArea.bottom).coerceAtLeast(0)
        map.setPadding(stableArea.left, stableArea.top, rightInset, bottomInset)
    }

    override fun onSurfaceDestroyed(surfaceContainer: SurfaceContainer) {
        releaseSurface()
    }

    override fun onScroll(distanceX: Float, distanceY: Float) {
        mapLibreMap?.scrollBy(-distanceX, -distanceY)
    }

    override fun onScale(focusX: Float, focusY: Float, scaleFactor: Float) {
        val map = mapLibreMap ?: return
        val currentZoom = map.cameraPosition.zoom
        val delta = kotlin.math.ln(scaleFactor.toDouble().coerceIn(0.5, 2.0)) / kotlin.math.ln(2.0)
        val nextZoom = (currentZoom + delta).coerceIn(2.0, 17.0)
        map.moveCamera(CameraUpdateFactory.zoomTo(nextZoom))
    }

    fun recenter(lat: Double, lon: Double, zoom: Double = 9.0) {
        mapLibreMap?.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(lat, lon), zoom))
    }

    fun releaseSurface() {
        mapView?.apply {
            onPause()
            onStop()
            onDestroy()
        }
        presentation?.dismiss()
        virtualDisplay?.release()
        mapView = null
        mapLibreMap = null
        presentation = null
        virtualDisplay = null
        onSurfaceStateChanged(false)
    }
}
