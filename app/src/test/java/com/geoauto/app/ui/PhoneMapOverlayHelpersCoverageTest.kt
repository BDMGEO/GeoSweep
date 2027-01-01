package com.geoauto.app.ui

import android.graphics.Bitmap
import android.os.Looper
import com.geoauto.app.config.MeasurementSystem
import com.geoauto.app.data.LiveGeoState
import com.geoauto.app.data.LocationState
import com.geoauto.app.map.LocationAndRangeOverlayManager
import java.lang.reflect.Proxy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.maplibre.android.LibraryLoader
import org.maplibre.android.maps.Image
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.Layer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.style.sources.Source
import org.maplibre.android.utils.ThreadUtils
import org.maplibre.geojson.FeatureCollection
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow

@Implements(value = Source::class, isInAndroidSdk = false)
open class PhoneMapOverlayShadowSource {
    var sourceId: String = ""
        protected set

    @Implementation
    protected fun nativeGetId(): String = sourceId
}

@Implements(value = GeoJsonSource::class, isInAndroidSdk = false)
class PhoneMapOverlayShadowGeoJsonSource : PhoneMapOverlayShadowSource() {
    val geoJsonStrings: MutableList<String> = mutableListOf()

    @Implementation
    protected fun initialize(layerId: String, options: Any?) {
        this.sourceId = layerId
    }

    @Implementation
    protected fun nativeSetGeoJsonString(json: String) {
        geoJsonStrings += json
    }

    @Implementation
    protected fun nativeSetFeatureCollection(featureCollection: FeatureCollection?) = Unit

    @Implementation(methodName = "finalize")
    @Suppress("unused")
    protected fun shadowFinalize() = Unit
}

@Implements(value = Layer::class, isInAndroidSdk = false)
open class PhoneMapOverlayShadowLayer {
    var layerId: String = ""
        protected set
    var sourceId: String = ""
        protected set
    val paintProperties: MutableMap<String, Any?> = linkedMapOf()
    val layoutProperties: MutableMap<String, Any?> = linkedMapOf()

    @Implementation
    protected fun nativeGetId(): String = layerId

    @Implementation
    protected fun nativeGetSourceId(): String = sourceId

    @Implementation
    protected fun nativeSetPaintProperty(name: String, value: Any?) {
        paintProperties[name] = value
    }

    @Implementation
    protected fun nativeSetLayoutProperty(name: String, value: Any?) {
        layoutProperties[name] = value
    }

    @Implementation
    protected fun nativeSetFilter(filter: Array<Any?>?) = Unit

    @Implementation(methodName = "finalize")
    @Suppress("unused")
    open fun shadowFinalize() = Unit
}

@Implements(value = LineLayer::class, isInAndroidSdk = false)
class PhoneMapOverlayShadowLineLayer : PhoneMapOverlayShadowLayer() {
    @Implementation
    protected fun initialize(layerId: String, sourceId: String) {
        this.layerId = layerId
        this.sourceId = sourceId
    }

    @Implementation(methodName = "finalize")
    @Suppress("unused")
    override fun shadowFinalize() = Unit
}

@Implements(value = SymbolLayer::class, isInAndroidSdk = false)
class PhoneMapOverlayShadowSymbolLayer : PhoneMapOverlayShadowLayer() {
    @Implementation
    protected fun initialize(layerId: String, sourceId: String) {
        this.layerId = layerId
        this.sourceId = sourceId
    }

    @Implementation(methodName = "finalize")
    @Suppress("unused")
    override fun shadowFinalize() = Unit
}

@Implements(value = CircleLayer::class, isInAndroidSdk = false)
class PhoneMapOverlayShadowCircleLayer : PhoneMapOverlayShadowLayer() {
    @Implementation
    protected fun initialize(layerId: String, sourceId: String) {
        this.layerId = layerId
        this.sourceId = sourceId
    }

    @Implementation(methodName = "finalize")
    @Suppress("unused")
    override fun shadowFinalize() = Unit
}

@Implements(value = FillLayer::class, isInAndroidSdk = false)
class PhoneMapOverlayShadowFillLayer : PhoneMapOverlayShadowLayer() {
    @Implementation
    protected fun initialize(layerId: String, sourceId: String) {
        this.layerId = layerId
        this.sourceId = sourceId
    }

    @Implementation(methodName = "finalize")
    @Suppress("unused")
    override fun shadowFinalize() = Unit
}

@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [35],
    application = android.app.Application::class,
    shadows = [
        PhoneMapOverlayShadowSource::class,
        PhoneMapOverlayShadowGeoJsonSource::class,
        PhoneMapOverlayShadowLayer::class,
        PhoneMapOverlayShadowLineLayer::class,
        PhoneMapOverlayShadowSymbolLayer::class,
        PhoneMapOverlayShadowCircleLayer::class,
        PhoneMapOverlayShadowFillLayer::class,
    ],
)
class PhoneMapOverlayHelpersCoverageTest {

    private lateinit var testScope: CoroutineScope

    private class FakeStyleHarness {
        val layers = linkedMapOf<String, Layer>()
        val sources = linkedMapOf<String, Source>()
        val images = linkedMapOf<String, Bitmap>()

        val style: Style

        init {
            val nativeMapClass = Class.forName("org.maplibre.android.maps.NativeMap")
            val nameField = Image::class.java.getDeclaredField("name").apply { isAccessible = true }
            val widthField = Image::class.java.getDeclaredField("width").apply { isAccessible = true }
            val heightField = Image::class.java.getDeclaredField("height").apply { isAccessible = true }

            val proxy = Proxy.newProxyInstance(
                nativeMapClass.classLoader,
                arrayOf(nativeMapClass),
            ) { _, method, args ->
                when (method.name) {
                    "getLayers" -> layers.values.toList()
                    "getLayer" -> layers[args?.get(0) as? String]
                    "addLayer" -> {
                        val layer = args?.get(0) as Layer
                        layers[layer.id] = layer
                        null
                    }
                    "getSources" -> sources.values.toList()
                    "getSource" -> sources[args?.get(0) as? String]
                    "addSource" -> {
                        val source = args?.get(0) as Source
                        sources[source.id] = source
                        null
                    }
                    "addImages" -> {
                        val imgs = args?.get(0) as? Array<*>
                        imgs?.forEach { item ->
                            val img = item as Image
                            val name = nameField.get(img) as String
                            val width = widthField.getInt(img)
                            val height = heightField.getInt(img)
                            images[name] = Bitmap.createBitmap(
                                width.coerceAtLeast(1),
                                height.coerceAtLeast(1),
                                Bitmap.Config.ARGB_8888,
                            )
                        }
                        null
                    }
                    "getImage" -> images[args?.get(0) as? String]
                    "removeImage" -> {
                        images.remove(args?.get(0) as? String)
                        null
                    }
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
            style = styleCtor.newInstance(Style.Builder(), proxy)
            val finishMethod = Style::class.java.getDeclaredMethod("onDidFinishLoadingStyle")
            finishMethod.isAccessible = true
            finishMethod.invoke(style)
        }
    }

    @Before
    fun setUp() {
        LibraryLoader.setLibraryLoader(object : LibraryLoader() {
            override fun load(name: String) = Unit
        })
        ThreadUtils.init(RuntimeEnvironment.getApplication())
        testScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    }

    @After
    fun tearDown() {
        testScope.cancel()
    }

    @Test
    fun installMapOverlays_installsLayersAndUpdatesDarkImperialLiveOverlay() {
        val harness = FakeStyleHarness()
        val geometryScheduler = TestCoroutineScheduler()
        val overlayManager = LocationAndRangeOverlayManager(testScope, StandardTestDispatcher(geometryScheduler))
        val state = LiveGeoState(
            location = LocationState.Live(
                latitude = 39.7392,
                longitude = -104.9903,
                bearing = 90f,
                speedMps = 12f,
                fixTimestampMs = 1_000L,
            ),
            fusedHeadingDegrees = 45f,
        )

        installMapOverlays(
            style = harness.style,
            state = state,
            showRangeRings = true,
            isDarkTheme = true,
            unitSystem = MeasurementSystem.IMPERIAL,
            overlayManager = overlayManager,
        )
        geometryScheduler.runCurrent()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertEquals(
            setOf(
                "geoauto-range-rings-src",
                "geoauto-range-labels-src",
                "geoauto-user-loc-src",
                "geoauto-user-arrow-src",
                "map_identify_crosshair",
            ),
            harness.sources.keys,
        )
        assertEquals(10, harness.layers.size)

        val locSrcShadow = Shadow.extract<PhoneMapOverlayShadowGeoJsonSource>(
            harness.sources.getValue("geoauto-user-loc-src"),
        )
        val locFeature = JSONObject(locSrcShadow.geoJsonStrings.single())
            .getJSONArray("features")
            .getJSONObject(0)
        assertEquals(45.0, locFeature.getJSONObject("properties").getDouble("heading"), 0.001)
        val locCoords = locFeature.getJSONObject("geometry").getJSONArray("coordinates")
        assertEquals(-104.9903, locCoords.getDouble(0), 1e-6)
        assertEquals(39.7392, locCoords.getDouble(1), 1e-6)

        val ringsSrcShadow = Shadow.extract<PhoneMapOverlayShadowGeoJsonSource>(
            harness.sources.getValue("geoauto-range-rings-src"),
        )
        assertEquals(1, ringsSrcShadow.geoJsonStrings.size)

        val ringShadow = Shadow.extract<PhoneMapOverlayShadowLayer>(
            harness.layers.getValue("geoauto-range-rings-line"),
        )
        assertEquals(Property.VISIBLE, ringShadow.layoutProperties["visibility"])
        assertEquals("#38BDF8", ringShadow.paintProperties["line-color"])

        val ringOuterShadow = Shadow.extract<PhoneMapOverlayShadowLayer>(
            harness.layers.getValue("geoauto-range-rings-line-outer"),
        )
        assertEquals(0.75f, ringOuterShadow.paintProperties["line-opacity"])

        val ringLabelsShadow = Shadow.extract<PhoneMapOverlayShadowLayer>(
            harness.layers.getValue("geoauto-range-labels-symbol"),
        )
        assertEquals(Property.NONE, ringLabelsShadow.layoutProperties["visibility"])

        val haloShadow = Shadow.extract<PhoneMapOverlayShadowLayer>(
            harness.layers.getValue("geoauto-user-halo-circle"),
        )
        assertEquals(0.28f, haloShadow.paintProperties["circle-opacity"])

        val dotShadow = Shadow.extract<PhoneMapOverlayShadowLayer>(
            harness.layers.getValue("geoauto-user-dot-circle"),
        )
        assertEquals(1.0f, dotShadow.paintProperties["circle-opacity"])

        assertTrue(harness.images.containsKey("geoauto-ring-label-0"))
        assertTrue(harness.images.containsKey("geoauto-ring-label-1"))
        assertTrue(harness.images.containsKey("geoauto-ring-label-2"))
        overlayManager.cancelRingBuild()
    }

    @Test
    fun installMapOverlays_appliesStaleSignalLightThemeMetricAndHiddenRings() {
        val harness = FakeStyleHarness()
        val geometryScheduler = TestCoroutineScheduler()
        val overlayManager = LocationAndRangeOverlayManager(testScope, StandardTestDispatcher(geometryScheduler))
        val staleState = LiveGeoState(
            location = LocationState.Stale(
                latitude = 40.015,
                longitude = -105.2705,
                lastFixTimestampMs = 500L,
            ),
            fusedHeadingDegrees = 180f,
        )

        installMapOverlays(
            style = harness.style,
            state = staleState,
            showRangeRings = false,
            isDarkTheme = false,
            unitSystem = MeasurementSystem.METRIC,
            overlayManager = overlayManager,
        )
        geometryScheduler.runCurrent()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val haloShadow = Shadow.extract<PhoneMapOverlayShadowLayer>(
            harness.layers.getValue("geoauto-user-halo-circle"),
        )
        assertEquals(0.12f, haloShadow.paintProperties["circle-opacity"])

        val dotShadow = Shadow.extract<PhoneMapOverlayShadowLayer>(
            harness.layers.getValue("geoauto-user-dot-circle"),
        )
        assertEquals(0.35f, dotShadow.paintProperties["circle-opacity"])

        val ringShadow = Shadow.extract<PhoneMapOverlayShadowLayer>(
            harness.layers.getValue("geoauto-range-rings-line"),
        )
        assertEquals(Property.NONE, ringShadow.layoutProperties["visibility"])

        val ringsSrcShadow = Shadow.extract<PhoneMapOverlayShadowGeoJsonSource>(
            harness.sources.getValue("geoauto-range-rings-src"),
        )
        assertTrue(ringsSrcShadow.geoJsonStrings.isEmpty())

        val recoveredState = LiveGeoState(
            location = LocationState.Live(
                latitude = 40.015,
                longitude = -105.2705,
            ),
            fusedHeadingDegrees = 180f,
        )
        installMapOverlays(
            style = harness.style,
            state = recoveredState,
            showRangeRings = true,
            isDarkTheme = false,
            unitSystem = MeasurementSystem.METRIC,
            overlayManager = overlayManager,
        )
        geometryScheduler.runCurrent()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertEquals(Property.VISIBLE, ringShadow.layoutProperties["visibility"])
        assertEquals("#0284C7", ringShadow.paintProperties["line-color"])
        assertEquals(0.28f, haloShadow.paintProperties["circle-opacity"])
        assertEquals(1.0f, dotShadow.paintProperties["circle-opacity"])
        assertEquals(1, ringsSrcShadow.geoJsonStrings.size)
        val ringLabelsShadow = Shadow.extract<PhoneMapOverlayShadowLayer>(
            harness.layers.getValue("geoauto-range-labels-symbol"),
        )
        assertEquals(Property.NONE, ringLabelsShadow.layoutProperties["visibility"])
        overlayManager.cancelRingBuild()
    }
}
