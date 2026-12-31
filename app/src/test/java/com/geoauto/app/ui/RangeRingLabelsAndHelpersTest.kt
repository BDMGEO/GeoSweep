package com.geoauto.app.ui

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.PointF
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import com.geoauto.app.config.MeasurementSystem
import com.geoauto.app.geo.WebMercator
import com.geoauto.app.map.RangeRingGeometryBuilder
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.maplibre.android.LibraryLoader
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Projection
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.Layer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyValue
import org.maplibre.android.utils.ThreadUtils
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RangeRingLabelsAndHelpersTest {

    private val registerTestActivityRule = object : ExternalResource() {
        override fun before() {
            val app = RuntimeEnvironment.getApplication()
            val component = ComponentName(app, ComponentActivity::class.java)
            val shadowPm = Shadows.shadowOf(app.packageManager)
            shadowPm.addActivityIfNotPresent(component)
            shadowPm.addIntentFilterForActivity(
                component,
                IntentFilter(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_LAUNCHER)
                },
            )
        }
    }

    val composeRule = createComposeRule()

    @get:Rule
    val ruleChain: RuleChain = RuleChain.outerRule(registerTestActivityRule).around(composeRule)

    @Before
    fun setUp() {
        LibraryLoader.setLibraryLoader(object : LibraryLoader() {
            override fun load(name: String) = Unit
        })
        ThreadUtils.init(RuntimeEnvironment.getApplication())
    }

    private fun createProjectedMap(
        projector: (LatLng) -> PointF,
    ): MapLibreMap {
        val nativeMapClass = Class.forName("org.maplibre.android.maps.NativeMap")
        val proxy = Proxy.newProxyInstance(
            nativeMapClass.classLoader,
            arrayOf(nativeMapClass),
        ) { _, method, args ->
            when (method.name) {
                "pixelForLatLng" -> projector(args[0] as LatLng)
                "isDestroyed" -> false
                else -> when (method.returnType) {
                    java.lang.Boolean.TYPE -> false
                    java.lang.Integer.TYPE -> 0
                    java.lang.Long.TYPE -> 0L
                    java.lang.Float.TYPE -> 0f
                    java.lang.Double.TYPE -> 0.0
                    else -> null
                }
            }
        }
        val projectionCtor = Projection::class.java.getDeclaredConstructor(nativeMapClass, MapView::class.java)
        projectionCtor.isAccessible = true
        val projection = projectionCtor.newInstance(proxy, null)

        val mapCtor = MapLibreMap::class.java.declaredConstructors.first { it.parameterCount == 7 }
        mapCtor.isAccessible = true
        return mapCtor.newInstance(proxy, null, null, projection, null, null, emptyList<Any>()) as MapLibreMap
    }

    private fun webMercatorProjector(
        centerLat: Double,
        centerLon: Double,
        zoom: Double,
        widthPx: Float = 360f,
        heightPx: Float = 360f,
    ): (LatLng) -> PointF {
        val worldPx = 256.0 * Math.pow(2.0, zoom)
        val centerX = WebMercator.lonToWorld(centerLon, worldPx)
        val centerY = WebMercator.latToWorld(centerLat, worldPx)
        return { latLng ->
            val x = (widthPx / 2.0 + (WebMercator.lonToWorld(latLng.longitude, worldPx) - centerX)).toFloat()
            val y = (heightPx / 2.0 + (WebMercator.latToWorld(latLng.latitude, worldPx) - centerY)).toFloat()
            PointF(x, y)
        }
    }

    private open class FakeLayer(
        private val layerId: String,
        private val throwOnSetProperties: Boolean = false,
    ) : Layer() {
        val properties = linkedMapOf<String, Any?>()
        var setCalls: Int = 0

        override fun getId(): String = layerId

        override fun setProperties(vararg properties: PropertyValue<*>) {
            setCalls++
            if (throwOnSetProperties) {
                throw IllegalStateException("Simulated layer property failure on $layerId")
            }
            for (prop in properties) {
                this.properties[prop.name] = prop.value
            }
        }

        @Suppress("unused")
        protected override fun finalize() {
            // Prevent GC from invoking native Layer.finalize() in JVM unit tests.
        }
    }

    private fun createStyleWithLayers(layers: List<FakeLayer>): Style {
        val nativeMapClass = Class.forName("org.maplibre.android.maps.NativeMap")
        val proxy = Proxy.newProxyInstance(
            nativeMapClass.classLoader,
            arrayOf(nativeMapClass),
        ) { _, method, args ->
            when (method.name) {
                "getLayers" -> layers
                "getLayer" -> layers.firstOrNull { it.id == args?.get(0) }
                "getSources" -> emptyList<Any>()
                "isDestroyed" -> false
                else -> when (method.returnType) {
                    java.lang.Boolean.TYPE -> false
                    java.lang.Integer.TYPE -> 0
                    java.lang.Long.TYPE -> 0L
                    java.lang.Float.TYPE -> 0f
                    java.lang.Double.TYPE -> 0.0
                    else -> null
                }
            }
        }
        val styleCtor = Style::class.java.getDeclaredConstructor(Style.Builder::class.java, nativeMapClass)
        styleCtor.isAccessible = true
        val style = styleCtor.newInstance(Style.Builder(), proxy)
        val finishMethod = Style::class.java.getDeclaredMethod("onDidFinishLoadingStyle")
        finishMethod.isAccessible = true
        finishMethod.invoke(style)
        return style
    }

    private fun renderComposeFrame(hostView: View) {
        composeRule.waitForIdle()
        composeRule.runOnUiThread {
            val width = hostView.width.coerceAtLeast(1)
            val height = hostView.height.coerceAtLeast(1)
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            hostView.draw(Canvas(bitmap))
        }
    }

    // --- RangeRingLabelsOverlay ---

    @Test
    fun rangeRingLabelsOverlay_skipsCompositionAndProjectionForNonFiniteCoordinates() {
        val projected = mutableListOf<LatLng>()
        val map = createProjectedMap { latLng ->
            projected += latLng
            PointF(180f, 180f)
        }
        var hostView: View? = null

        composeRule.setContent {
            hostView = LocalView.current
            Box(modifier = Modifier.size(360.dp)) {
                RangeRingLabelsOverlay(
                    map = map,
                    latitude = Double.NaN,
                    longitude = -105.0,
                    unitSystem = MeasurementSystem.IMPERIAL,
                    isDarkTheme = true,
                    cameraProjectionTick = { 0L },
                )
                RangeRingLabelsOverlay(
                    map = map,
                    latitude = 40.0,
                    longitude = Double.POSITIVE_INFINITY,
                    unitSystem = MeasurementSystem.METRIC,
                    isDarkTheme = false,
                    cameraProjectionTick = { 0L },
                )
            }
        }
        renderComposeFrame(hostView!!)
        assertTrue("Non-finite coordinates must return before projecting", projected.isEmpty())
    }

    @Test
    fun rangeRingLabelsOverlay_projectsImperialAndMetricPlacementsAcrossDarkAndLightThemes() {
        val centerLat = 39.7392
        val centerLon = -104.9903
        val projected = mutableListOf<LatLng>()
        val baseProjector = webMercatorProjector(centerLat, centerLon, zoom = 11.5)
        val map = createProjectedMap { latLng ->
            projected += latLng
            baseProjector(latLng)
        }

        val unitSystem = mutableStateOf(MeasurementSystem.IMPERIAL)
        val darkTheme = mutableStateOf(true)
        val tick = mutableLongStateOf(1L)
        var hostView: View? = null

        composeRule.setContent {
            hostView = LocalView.current
            Box(modifier = Modifier.size(360.dp)) {
                RangeRingLabelsOverlay(
                    map = map,
                    latitude = centerLat,
                    longitude = centerLon,
                    unitSystem = unitSystem.value,
                    isDarkTheme = darkTheme.value,
                    cameraProjectionTick = { tick.longValue },
                )
            }
        }
        renderComposeFrame(hostView!!)

        val expectedImperial = RangeRingGeometryBuilder.buildRingLabelPlacements(
            centerLat,
            centerLon,
            RangeRingGeometryBuilder.ringsFor(MeasurementSystem.IMPERIAL),
        )
        assertTrue("Expected center + 3 ring placements projected", projected.size >= 4)
        assertEquals(centerLat, projected[0].latitude, 1e-6)
        assertEquals(centerLon, projected[0].longitude, 1e-6)
        expectedImperial.forEachIndexed { idx, placement ->
            assertEquals(placement.latitude, projected[idx + 1].latitude, 1e-6)
            assertEquals(placement.longitude, projected[idx + 1].longitude, 1e-6)
        }

        // Switch to METRIC + daylight theme and increment projection tick
        projected.clear()
        unitSystem.value = MeasurementSystem.METRIC
        darkTheme.value = false
        tick.longValue = 2L
        renderComposeFrame(hostView!!)

        assertTrue("Expected re-projection after unit/theme/tick change", projected.size >= 4)
        val expectedMetric = RangeRingGeometryBuilder.buildRingLabelPlacements(
            centerLat,
            centerLon,
            RangeRingGeometryBuilder.ringsFor(MeasurementSystem.METRIC),
        )
        assertEquals(listOf("1.6 km", "4.0 km", "8.0 km"), expectedMetric.map { it.label })
        expectedMetric.forEachIndexed { idx, placement ->
            assertEquals(placement.latitude, projected[idx + 1].latitude, 1e-6)
            assertEquals(placement.longitude, projected[idx + 1].longitude, 1e-6)
        }
    }

    @Test
    fun rangeRingLabelsOverlay_handlesMinRadiusCullingAndOffscreenMarginClipping() {
        val centerLat = 40.0
        val centerLon = -105.0
        val currentZoom = mutableStateOf(3.0) // Very zoomed out -> all rings < 24.dp minRadiusPx
        val tick = mutableLongStateOf(0L)
        var projectCalls = 0
        val map = createProjectedMap { latLng ->
            projectCalls++
            webMercatorProjector(centerLat, centerLon, zoom = currentZoom.value).invoke(latLng)
        }
        var hostView: View? = null

        composeRule.setContent {
            hostView = LocalView.current
            Box(modifier = Modifier.size(360.dp)) {
                RangeRingLabelsOverlay(
                    map = map,
                    latitude = centerLat,
                    longitude = centerLon,
                    unitSystem = MeasurementSystem.IMPERIAL,
                    isDarkTheme = true,
                    cameraProjectionTick = { tick.longValue },
                )
            }
        }
        renderComposeFrame(hostView!!)
        val callsAtZoom3 = projectCalls
        assertTrue(callsAtZoom3 >= 4)

        // Zoom far in (zoom 16) so all rings project far outside canvas margin bounds
        currentZoom.value = 16.0
        tick.longValue = 1L
        renderComposeFrame(hostView!!)
        assertTrue("Expected redraw on projection tick bump", projectCalls > callsAtZoom3)
    }

    // --- PhoneMapOverlayHelpers.applyBasemapVisibility ---

    @Test
    fun applyBasemapVisibility_togglesOnlyBasemapLayersAndPreservesAllGeoSweepOverlays() {
        val background = FakeLayer("background")
        val water = FakeLayer("water")
        val roads = FakeLayer("roads")
        val ringsOverlay = FakeLayer("geoauto-range-rings-line")
        val radarOverlay = FakeLayer("iem-nexrad-n0q-frame-0")
        val ogcTilesOverlay = FakeLayer("ogc-tiles-primary")
        val identifyOverlay = FakeLayer("map_identify_crosshair_ring")

        val allLayers = listOf(
            background,
            water,
            roads,
            ringsOverlay,
            radarOverlay,
            ogcTilesOverlay,
            identifyOverlay,
        )
        val style = createStyleWithLayers(allLayers)

        // visible = true, opacity > 0.01f -> basemap layers VISIBLE
        applyBasemapVisibility(style, visible = true, opacity = 0.85f)
        for (base in listOf(background, water, roads)) {
            assertEquals(Property.VISIBLE, base.properties["visibility"])
        }
        for (overlay in listOf(ringsOverlay, radarOverlay, ogcTilesOverlay, identifyOverlay)) {
            assertEquals(0, overlay.setCalls)
        }

        // visible = false -> basemap layers NONE
        applyBasemapVisibility(style, visible = false, opacity = 1.0f)
        for (base in listOf(background, water, roads)) {
            assertEquals(Property.NONE, base.properties["visibility"])
        }

        // visible = true, opacity <= 0.01f threshold -> basemap layers NONE
        applyBasemapVisibility(style, visible = true, opacity = 0.01f)
        for (base in listOf(background, water, roads)) {
            assertEquals(Property.NONE, base.properties["visibility"])
        }

        // visible = true, opacity = 0.02f (> 0.01f) -> basemap layers VISIBLE again
        applyBasemapVisibility(style, visible = true, opacity = 0.02f)
        for (base in listOf(background, water, roads)) {
            assertEquals(Property.VISIBLE, base.properties["visibility"])
        }
        for (overlay in listOf(ringsOverlay, radarOverlay, ogcTilesOverlay, identifyOverlay)) {
            assertEquals("GeoSweep overlay ${overlay.id} must never be modified", 0, overlay.setCalls)
        }
    }

    @Test
    fun applyBasemapVisibility_isolatesExceptionsFromIndividualBasemapLayers() {
        val failingLayer = FakeLayer("corrupt-basemap-layer", throwOnSetProperties = true)
        val healthyLayer = FakeLayer("landcover")
        val style = createStyleWithLayers(listOf(failingLayer, healthyLayer))

        applyBasemapVisibility(style, visible = false, opacity = 0.5f)
        assertEquals(1, failingLayer.setCalls)
        assertEquals(Property.NONE, healthyLayer.properties["visibility"])
    }
}
